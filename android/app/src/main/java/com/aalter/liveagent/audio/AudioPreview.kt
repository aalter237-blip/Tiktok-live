package com.aalter.liveagent.audio

import android.content.Context
import android.media.MediaPlayer
import java.io.File

/** يشغّل مقطع WAV راجع من الخادم (تجربة الصوت بصوتك المستنسخ) */
class AudioPreview(context: Context) {

    private val cacheDir = context.applicationContext.cacheDir
    private var player: MediaPlayer? = null

    val isPlaying: Boolean get() = player?.isPlaying == true

    fun play(bytes: ByteArray, onDone: () -> Unit): Boolean {
        stop()
        return try {
            val file = File(cacheDir, "tts-preview.wav")
            file.writeBytes(bytes)
            val mp = MediaPlayer()
            mp.setDataSource(file.absolutePath)
            mp.setOnCompletionListener { finished ->
                runCatching { finished.release() }
                player = null
                onDone()
            }
            mp.prepare()
            mp.start()
            player = mp
            true
        } catch (e: Exception) {
            false
        }
    }

    fun stop() {
        player?.let {
            runCatching { if (it.isPlaying) it.stop() }
            runCatching { it.release() }
        }
        player = null
    }
}
