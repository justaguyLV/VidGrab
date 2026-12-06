package com.vidgrab.app

import android.app.Application
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                YoutubeDL.getInstance().init(this@App)
                FFmpeg.getInstance().init(this@App)
                ready.complete(Unit)
            } catch (e: Throwable) {
                ready.completeExceptionally(e)
            }
        }
    }

    companion object {
        /** Completes when the yt-dlp engine is unpacked and ready. */
        val ready = CompletableDeferred<Unit>()
    }
}
