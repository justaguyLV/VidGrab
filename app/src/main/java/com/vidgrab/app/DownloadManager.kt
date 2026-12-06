package com.vidgrab.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.ContextCompat
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

object DownloadManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(2) // max 2 parallel downloads
    private val jobs = ConcurrentHashMap<String, Job>()

    private val _items = MutableStateFlow<List<DownloadItem>>(emptyList())
    val items: StateFlow<List<DownloadItem>> = _items

    private fun update(id: String, f: (DownloadItem) -> DownloadItem) {
        _items.update { list -> list.map { if (it.id == id) f(it) else it } }
    }

    private fun current(id: String) = _items.value.firstOrNull { it.id == id }

    fun enqueue(ctx: Context, url: String, audioOnly: Boolean, maxHeight: Int) {
        val app = ctx.applicationContext
        val id = UUID.randomUUID().toString()
        _items.update { listOf(DownloadItem(id, url, audioOnly, maxHeight)) + it }
        ContextCompat.startForegroundService(app, Intent(app, DownloadService::class.java))
        jobs[id] = scope.launch { gate.withPermit { run(app, id, url, audioOnly, maxHeight) } }
    }

    fun cancel(id: String) {
        jobs.remove(id)?.cancel()
        try { YoutubeDL.getInstance().destroyProcessById(id) } catch (_: Throwable) {}
        update(id) { it.copy(status = Status.CANCELLED, message = "") }
    }

    fun remove(id: String) {
        _items.update { l -> l.filterNot { it.id == id } }
    }

    fun retry(ctx: Context, item: DownloadItem) {
        remove(item.id)
        enqueue(ctx, item.url, item.audioOnly, item.maxHeight)
    }

    private suspend fun run(ctx: Context, id: String, url: String, audioOnly: Boolean, maxHeight: Int) {
        val dir = File(ctx.cacheDir, "dl/$id").apply { mkdirs() }
        try {
            App.ready.await()
            update(id) { it.copy(status = Status.FETCHING) }

            // Title + thumbnail (best effort; the download itself reports real errors)
            try {
                val info = YoutubeDL.getInstance().getInfo(
                    YoutubeDLRequest(url).apply { addOption("--no-playlist") }
                )
                update(id) { it.copy(title = info.title ?: url, thumb = info.thumbnail) }
            } catch (_: Exception) {
            }

            val req = YoutubeDLRequest(url).apply {
                addOption("--no-playlist")
                addOption("--no-mtime")
                addOption("-o", "${dir.absolutePath}/%(title).120B.%(ext)s")
                if (audioOnly) {
                    addOption("-x")
                    addOption("--audio-format", "mp3")
                    addOption("--audio-quality", "0")
                } else {
                    val h = if (maxHeight > 0) "[height<=$maxHeight]" else ""
                    addOption("-f", "bv*$h+ba/b$h/b")
                    addOption("-S", "res,vcodec:h264,acodec:m4a")
                    addOption("--merge-output-format", "mp4")
                }
            }

            update(id) { it.copy(status = Status.DOWNLOADING) }
            YoutubeDL.getInstance().execute(req, id, callback = { progress, _, line ->
                val processing = line.contains("[Merger]") || line.contains("[ExtractAudio]") ||
                    line.contains("[VideoConvertor]") || line.contains("[FixupM3u8]")
                update(id) {
                    when {
                        processing -> it.copy(status = Status.PROCESSING, progress = 1f)
                        progress >= 0f -> it.copy(status = Status.DOWNLOADING, progress = progress / 100f)
                        else -> it
                    }
                }
            })

            update(id) { it.copy(status = Status.PROCESSING, progress = 1f) }
            val out = dir.listFiles()
                ?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
                ?.maxByOrNull { it.length() }
                ?: throw IllegalStateException("ما انحفظ أي ملف")

            val ext = out.extension.lowercase()
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, out.name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/VidGrab")
            }
            val resolver = ctx.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("ما قدرت أكتب في Downloads")
            resolver.openOutputStream(uri)!!.use { o -> out.inputStream().use { it.copyTo(o) } }

            update(id) {
                it.copy(
                    status = Status.DONE, progress = 1f, savedUri = uri.toString(), mime = mime,
                    title = if (it.title.isBlank()) out.nameWithoutExtension else it.title
                )
            }
        } catch (e: CancellationException) {
            update(id) { it.copy(status = Status.CANCELLED) }
            throw e
        } catch (e: Throwable) {
            if (current(id)?.status != Status.CANCELLED) {
                update(id) { it.copy(status = Status.FAILED, message = cleanError(e)) }
            }
        } finally {
            jobs.remove(id)
            dir.deleteRecursively()
        }
    }

    private fun cleanError(e: Throwable): String {
        val m = e.message ?: return "خطأ غير معروف"
        return m.lines().lastOrNull { it.contains("ERROR") }?.take(250) ?: m.take(250)
    }
}
