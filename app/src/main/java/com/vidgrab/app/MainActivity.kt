package com.vidgrab.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDL.UpdateChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val incoming = mutableStateOf("")
    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        handle(intent)
        setContent { VidGrabTheme { Screen(incoming) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        if (i?.action == Intent.ACTION_SEND) {
            i.getStringExtra(Intent.EXTRA_TEXT)?.let { incoming.value = it }
        }
    }
}

private val URL_REGEX = Regex("https?://\\S+")
private val QUALITIES = listOf(0 to "أعلى جودة", 1080 to "1080p", 720 to "720p", 480 to "480p", 360 to "360p")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Screen(incoming: MutableState<String>) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val items by DownloadManager.items.collectAsStateWithLifecycle()

    var text by rememberSaveable { mutableStateOf("") }
    var audio by rememberSaveable { mutableStateOf(false) }
    var quality by rememberSaveable { mutableIntStateOf(0) }
    var updating by remember { mutableStateOf(false) }

    LaunchedEffect(incoming.value) {
        if (incoming.value.isNotBlank()) {
            text = incoming.value
            incoming.value = ""
        }
    }

    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("VidGrab") },
                actions = {
                    IconButton(enabled = !updating, onClick = {
                        updating = true
                        scope.launch {
                            val msg = try {
                                App.ready.await()
                                val r = withContext(Dispatchers.IO) {
                                    YoutubeDL.getInstance().updateYoutubeDL(ctx, UpdateChannel.STABLE)
                                }
                                "تحديث المحرك: $r"
                            } catch (e: Throwable) {
                                "فشل التحديث: ${e.message?.take(120)}"
                            }
                            updating = false
                            toast(msg)
                        }
                    }) { Icon(Icons.Default.Refresh, contentDescription = "تحديث المحرك") }
                }
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp)) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("الصق الرابط (أو أكثر من رابط)") },
                maxLines = 4,
                trailingIcon = {
                    IconButton(onClick = { clipboard.getText()?.text?.let { text = it } }) {
                        Icon(Icons.Default.ContentPaste, contentDescription = "لصق")
                    }
                }
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !audio, onClick = { audio = false }, label = { Text("فيديو") })
                FilterChip(selected = audio, onClick = { audio = true }, label = { Text("صوت MP3") })
            }
            if (!audio) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QUALITIES.forEach { (h, label) ->
                        FilterChip(selected = quality == h, onClick = { quality = h }, label = { Text(label) })
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val urls = URL_REGEX.findAll(text).map { it.value }.toList()
                    if (urls.isEmpty()) {
                        toast("ما لقيت رابط")
                    } else {
                        urls.forEach { DownloadManager.enqueue(ctx, it, audio, quality) }
                        text = ""
                    }
                }
            ) {
                Icon(Icons.Default.Download, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("تحميل")
            }
            Spacer(Modifier.height(12.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(items, key = { it.id }) { ItemCard(it) }
            }
        }
    }
}

@Composable
fun ItemCard(item: DownloadItem) {
    val ctx = LocalContext.current
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                model = item.thumb,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(width = 88.dp, height = 60.dp).clip(RoundedCornerShape(8.dp))
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    item.title.ifBlank { item.url },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium
                )
                val status = when (item.status) {
                    Status.QUEUED -> "بالانتظار"
                    Status.FETCHING -> "جاري جلب المعلومات…"
                    Status.DOWNLOADING -> "${(item.progress * 100).toInt()}%"
                    Status.PROCESSING -> "معالجة (دمج/تحويل)…"
                    Status.DONE -> "تم الحفظ في Downloads/VidGrab"
                    Status.FAILED -> item.message.ifBlank { "فشل" }
                    Status.CANCELLED -> "أُلغي"
                }
                Text(
                    status,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (item.status == Status.FAILED) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.isActive) {
                    Spacer(Modifier.height(4.dp))
                    if (item.status == Status.DOWNLOADING && item.progress > 0f) {
                        LinearProgressIndicator(progress = { item.progress }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            when {
                item.isActive -> IconButton(onClick = { DownloadManager.cancel(item.id) }) {
                    Icon(Icons.Default.Close, contentDescription = "إلغاء")
                }
                item.status == Status.DONE -> {
                    IconButton(onClick = {
                        try {
                            ctx.startActivity(
                                Intent(Intent.ACTION_VIEW)
                                    .setDataAndType(Uri.parse(item.savedUri), item.mime)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            )
                        } catch (_: Exception) {
                            Toast.makeText(ctx, "ما لقيت تطبيق يفتح الملف", Toast.LENGTH_SHORT).show()
                        }
                    }) { Icon(Icons.Default.PlayArrow, contentDescription = "تشغيل") }
                    IconButton(onClick = { DownloadManager.remove(item.id) }) {
                        Icon(Icons.Default.Delete, contentDescription = "إزالة من القائمة")
                    }
                }
                else -> {
                    IconButton(onClick = { DownloadManager.retry(ctx, item) }) {
                        Icon(Icons.Default.Replay, contentDescription = "إعادة")
                    }
                    IconButton(onClick = { DownloadManager.remove(item.id) }) {
                        Icon(Icons.Default.Delete, contentDescription = "إزالة")
                    }
                }
            }
        }
    }
}
