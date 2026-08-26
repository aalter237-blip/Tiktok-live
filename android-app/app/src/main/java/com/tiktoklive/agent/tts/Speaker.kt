package com.tiktoklive.agent.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * نطق النظام — TTS أندرويد من السماعة مباشرة.
 * لا استنساخ صوت، لا خدمة خارجية، لا XTTS — محرك النطق المدمج في الجهاز فقط.
 */
class Speaker(context: Context) {

    interface SpeakerListener {
        fun onEngineReady(arabicSupported: Boolean)
        fun onEngineFailed(message: String)
    }

    var listener: SpeakerListener? = null

    @Volatile var ready: Boolean = false
        private set

    @Volatile var arabicSupported: Boolean = false
        private set

    var muted: Boolean = false

    private var tts: TextToSpeech? = null
    private val seq = AtomicInteger(0)

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val engine = tts ?: return@TextToSpeech
                val arResult = engine.setLanguage(Locale("ar"))
                arabicSupported = arResult != TextToSpeech.LANG_MISSING_DATA &&
                    arResult != TextToSpeech.LANG_NOT_SUPPORTED
                if (!arabicSupported) {
                    // نجرّب لغة عربية إقليمية قبل الاستسلام
                    for (loc in listOf(Locale("ar", "SA"), Locale("ar", "EG"), Locale("ar", "MA"))) {
                        val r = engine.setLanguage(loc)
                        if (r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED) {
                            arabicSupported = true
                            break
                        }
                    }
                }
                engine.setSpeechRate(1.0f)
                engine.setPitch(1.0f)
                ready = true
                listener?.onEngineReady(arabicSupported)
            } else {
                ready = false
                listener?.onEngineFailed("تعذر تشغيل محرك نطق النظام — ثبّت بيانات صوتية من إعدادات الهاتف")
            }
        }
    }

    /** أضف نصاً لطابور النطق — من سماعة الهاتف */
    fun say(text: String) {
        if (muted) return
        val engine = tts ?: return
        if (!ready) return
        val clean = cleanForSpeech(text)
        if (clean.isBlank()) return
        engine.speak(clean, TextToSpeech.QUEUE_ADD, null, "agent-${seq.incrementAndGet()}")
    }

    fun stop() {
        try {
            tts?.stop()
        } catch (_: Exception) {
        }
    }

    fun shutdown() {
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
        ready = false
    }

    /**
     * تنظيف النص قبل النطق: حذف الإيموجي والروابط والرموز التي تُربك محركات النطق،
     * وقص الجمل الطويلة.
     */
    private fun cleanForSpeech(text: String): String {
        var t = text
        // حذف الإيموجي والرموز التصويرية
        t = t.replace(Regex("[\\p{So}\\p{Cn}\\p{Cs}]"), "")
        t = t.replace(Regex("[\\u200d\\ufe0f]"), "")
        // حذف الروابط لو تسربت
        t = t.replace(Regex("https?://\\S+"), "")
        t = t.replace(Regex("www\\.\\S+"), "")
        // ضغط المسافات
        t = t.replace(Regex("\\s+"), " ").trim()
        // حد أدنى للأمان حتى لا يعلق النطق في نص طويل جداً
        if (t.length > 400) t = t.take(400)
        return t
    }

}
