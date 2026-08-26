package com.aalter.liveagent.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import kotlin.concurrent.thread

/**
 * تسجيل عينة صوتك على الجوال بصيغة WAV (قناة واحدة 22050Hz) ثم رفعها لخدمة XTTS على الكمبيوتر.
 */
class VoiceRecorder(context: Context) {

    private val cacheDir = context.applicationContext.cacheDir
    private val sampleRate = 22050

    private var recorder: AudioRecord? = null
    private var output: FileOutputStream? = null
    private var worker: Thread? = null
    private var lastFile: File? = null
    private var bytesWritten = 0L

    @Volatile
    private var recording = false

    val isRecording: Boolean get() = recording

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (recording) return true
        val minBuffer = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) return false

        val rec = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuffer * 4
            )
        } catch (e: SecurityException) {
            return false // إذن المايك غير ممنوح
        } catch (e: IllegalArgumentException) {
            return false
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return false
        }

        val file = File(cacheDir, "voice-sample.wav")
        val fos = try {
            FileOutputStream(file)
        } catch (e: Exception) {
            rec.release()
            return false
        }
        fos.write(ByteArray(HEADER_SIZE)) // مكان الترويسة — تُكتب عند الإيقاف

        recorder = rec
        output = fos
        lastFile = file
        bytesWritten = 0
        recording = true
        rec.startRecording()

        worker = thread(name = "voice-recorder", isDaemon = true) {
            val chunk = ByteArray(4096)
            while (recording) {
                val read = rec.read(chunk, 0, chunk.size)
                if (read > 0) {
                    try {
                        fos.write(chunk, 0, read)
                        bytesWritten += read
                    } catch (e: Exception) {
                        recording = false
                    }
                }
            }
        }
        return true
    }

    /** يوقف التسجيل ويرجع ملف WAV جاهز للرفع */
    fun stop(): File? {
        if (!recording) return lastFile
        recording = false
        worker?.join(1500)
        worker = null
        runCatching { recorder?.stop() }
        recorder?.release()
        recorder = null
        runCatching { output?.flush() }
        runCatching { output?.close() }
        output = null
        val file = lastFile ?: return null
        writeHeader(file, bytesWritten)
        return file
    }

    fun release() {
        stop()
        lastFile = null
    }

    private fun writeHeader(file: File, dataLen: Long) {
        val channels = 1
        val bitsPerSample = 16
        val byteRate = sampleRate.toLong() * channels * bitsPerSample / 8
        val header = ByteArray(HEADER_SIZE)
        val riff = "RIFF".toByteArray()
        val wave = "WAVE".toByteArray()
        val fmt = "fmt ".toByteArray()
        val data = "data".toByteArray()
        System.arraycopy(riff, 0, header, 0, 4)
        writeInt(header, 4, (36 + dataLen).toInt())
        System.arraycopy(wave, 0, header, 8, 4)
        System.arraycopy(fmt, 0, header, 12, 4)
        writeInt(header, 16, 16)
        writeShort(header, 20, 1)
        writeShort(header, 22, channels)
        writeInt(header, 24, sampleRate)
        writeInt(header, 28, byteRate.toInt())
        writeShort(header, 32, channels * bitsPerSample / 8)
        writeShort(header, 34, bitsPerSample)
        System.arraycopy(data, 0, header, 36, 4)
        writeInt(header, 40, dataLen.toInt())
        try {
            RandomAccessFile(file, "rw").use { raf ->
                raf.seek(0)
                raf.write(header)
            }
        } catch (e: Exception) {
            // ملف بلا ترويسة — الخادم سيرفضه ويظهر الخطأ للمستخدم
        }
    }

    private fun writeInt(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value shr 8) and 0xFF).toByte()
        buf[offset + 2] = ((value shr 16) and 0xFF).toByte()
        buf[offset + 3] = ((value shr 24) and 0xFF).toByte()
    }

    private fun writeShort(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value shr 8) and 0xFF).toByte()
    }

    companion object {
        private const val HEADER_SIZE = 44
    }
}
