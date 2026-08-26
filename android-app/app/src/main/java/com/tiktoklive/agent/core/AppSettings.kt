package com.tiktoklive.agent.core

import android.content.Context
import android.content.SharedPreferences

/**
 * إعدادات الوكيل — نفس قيم افتراضيات لوحة الويب (config.default.json)
 * محفوظة في SharedPreferences وتُقرأ حياً.
 */
class AppSettings(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("live_agent", Context.MODE_PRIVATE)

    var lastUsername: String
        get() = prefs.getString("last_username", "") ?: ""
        set(value) = prefs.edit().putString("last_username", value).apply()

    // ═══ المفاتيح ═══
    val groqKeys: List<String>
        get() = splitKeys(prefs.getString("groq_keys", "") ?: "")

    val geminiKeys: List<String>
        get() = splitKeys(prefs.getString("gemini_keys", "") ?: "")

    private fun splitKeys(raw: String): List<String> =
        raw.split(",", "،").map { it.trim() }.filter { it.isNotEmpty() }

    // ═══ الشخصية ═══
    val agentName: String get() = prefs.getString("agent_name", "المساعد") ?: "المساعد"
    val dialect: String get() = prefs.getString("dialect", "خليجي") ?: "خليجي"
    val persona: String get() = prefs.getString("persona", "ودود، خفيف الظل، محترم، تاجر محترف يبيع بثقة") ?: ""
    val sellerName: String get() = prefs.getString("seller_name", "") ?: ""
    val productName: String get() = prefs.getString("product_name", "منتجنا الخاص") ?: "منتجنا الخاص"
    val productPrice: String get() = prefs.getString("product_price", "تسعة وتسعين ريال فقط") ?: ""
    val productLink: String get() = prefs.getString("product_link", "الرابط في البايو") ?: ""
    val productNotes: String get() = prefs.getString("product_notes", "التوصيل متاح لكل المدن والدفع عند الاستلام") ?: ""

    val aiDisclosure: String
        get() = prefs.getString(
            "ai_disclosure",
            "للتوضيح يا جماعة، أنا مساعد ذكي صوتي أرد على استفساراتكم"
        ) ?: ""

    val discloseEveryNReplies: Int get() = prefs.getInt("disclose_every_n", 10)

    // ═══ الحدود ═══
    val cooldownSec: Int get() = clamp(prefs.getString("cooldown_sec", "4")?.toIntOrNull() ?: 4, 1, 30)
    val maxRepliesPerMin: Int get() = clamp(prefs.getString("max_rpm", "12")?.toIntOrNull() ?: 12, 1, 60)
    val maxQueue: Int get() = 20
    val replyMaxChars: Int get() = clamp(prefs.getString("reply_chars", "160")?.toIntOrNull() ?: 160, 40, 500)
    val perUserCooldownSec: Int get() = 20

    // ═══ الفلاتر ═══
    val blockLinks: Boolean get() = prefs.getBoolean("block_links", true)
    val ignoreEmojiOnly: Boolean get() = prefs.getBoolean("ignore_emoji", true)
    val maxCommentLen: Int get() = 220
    val dedupeWindowSec: Int get() = 20

    val bannedWords: List<String>
        get() {
            val stored = prefs.getString("banned_words", null)
            val raw = stored ?: DEFAULT_BANNED
            return raw.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        }

    // ═══ الأحداث ═══
    val welcomeJoins: Boolean get() = prefs.getBoolean("welcome_joins", true)
    val welcomeEveryNJoins: Int get() = 6
    val thankFollows: Boolean get() = prefs.getBoolean("thank_follows", true)
    val thankGifts: Boolean get() = prefs.getBoolean("thank_gifts", true)
    val thankLikes: Boolean get() = prefs.getBoolean("thank_likes", true)
    val likeMilestone: Int get() = 5000

    // ═══ النطق ═══
    val readName: Boolean get() = prefs.getBoolean("read_name", true)
    val readComment: Boolean get() = prefs.getBoolean("read_comment", true)
    val announceOnStart: Boolean get() = prefs.getBoolean("announce_on_start", true)

    companion object {
        val DEFAULT_BANNED = """
            كلب
            حمار
            غبي
            احمق
            تافه
            خرا
            قذر
            خنزير
            منحرف
            حقير
            وسخ
            عاهر
            داعر
            زفت
            اسكت
            انسحب
            fuck
            shit
            bitch
            stupid
            idiot
        """.trimIndent()

        private fun clamp(v: Int, lo: Int, hi: Int): Int = v.coerceIn(lo, hi)
    }
}
