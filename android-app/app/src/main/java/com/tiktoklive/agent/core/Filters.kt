package com.tiktoklive.agent.core

/**
 * فلاتر الحماية — مطابقة لفلاتر نسخة الويب (src/filters.js):
 * تطبيع عربي، كشف روابط، إيموجي فقط، كلمات ممنوعة، تبريد لكل مستخدم.
 */
object Filters {

    private val DIACRITICS = Regex("[\u0610-\u061A\u064B-\u065F\u0670\u06D6-\u06ED\u0640]")
    private val INVISIBLE = Regex("[\u200c\u200d\u200e\u200f\u202a-\u202e]")

    private val LINK_PATTERNS = listOf(
        Regex("https?://", RegexOption.IGNORE_CASE),
        Regex("www\\.", RegexOption.IGNORE_CASE),
        Regex("\\b[\\w.-]+\\.(com|net|org|io|co|me|tv|xyz|shop|store|online|site|app|link|info|biz)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(t\\.me|bit\\.ly|cutt\\.ly|tinyurl|is\\.gd|shorturl)\\b", RegexOption.IGNORE_CASE),
        Regex("(دوت|نقطه|نقطة)\\s*(كوم|com)", RegexOption.IGNORE_CASE),
        Regex("\\b(واتس|واتساب|whatsapp|wa\\.me|تيليجرام|تيليقرام|تلغرام|telegram|انستقرام|انستا|instagram|سناب|snapchat|تيك توك|تيكتوك)\\s*[:：]?\\s*[\\w@+]", RegexOption.IGNORE_CASE)
    )

    /** تطبيع النص العربي: حذف التشكيل وتوحيد الألف والهمزات والتاء المربوطة */
    fun normalizeArabic(text: String?): String {
        if (text.isNullOrEmpty()) return ""
        return text
            .replace(DIACRITICS, "")
            .replace(Regex("[أإآٱ]"), "ا")
            .replace("ى", "ي")
            .replace("ؤ", "و")
            .replace("ئ", "ي")
            .replace("ة", "ه")
            .replace(INVISIBLE, "")
            .lowercase()
            .trim()
    }

    fun hasLink(text: String): Boolean = LINK_PATTERNS.any { it.containsMatchIn(text) }

    fun isEmojiOnly(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return true
        // كل حرف يجب أن يكون إيموجي أو مسافة أو واصلة عرض
        for (ch in t) {
            if (ch.isWhitespace()) continue
            if (ch == '\u200D' || ch == '\uFE0F') continue
            val type = Character.getType(ch)
            val isSymbol = type == Character.OTHER_SYMBOL.toInt() ||
                type == Character.SURROGATE.toInt() ||
                type == Character.FORMAT.toInt() ||
                type == Character.MODIFIER_SYMBOL.toInt() ||
                type == Character.OTHER_PUNCTUATION.toInt() && (ch == '\u2049' || ch == '\u203C')
            // نطاقات الإيموجي الشائعة
            val inEmojiRange = (ch.code in 0x1F000..0x1FAFF) ||
                (ch.code in 0x2600..0x27BF) ||
                (ch.code in 0x2190..0x21FF) ||
                (ch.code in 0x2B00..0x2BFF) ||
                (ch.code in 0xFE00..0xFE0F) ||
                (ch.code in 0x1F1E6..0x1F1FF) ||
                ch == '\u2764' || ch == '\u270C' || ch == '\u270B' || ch == '\u270A' ||
                ch == '\u261D' || ch == '\u2600' || ch == '\u26A0' || ch == '\u00A9' || ch == '\u00AE'
            if (!isSymbol && !inEmojiRange) return false
        }
        return true
    }

    fun containsBanned(text: String, bannedWords: List<String>): String? {
        val norm = normalizeArabic(text)
        for (raw in bannedWords) {
            val w = normalizeArabic(raw)
            if (w.isNotEmpty() && norm.contains(w)) return raw
        }
        return null
    }

    data class Verdict(val ok: Boolean, val reason: String = "")

    /**
     * فحص تعليق قبل دخوله الطابور
     * @param perUserLastReply وقت آخر رد لكل مستخدم (للتبريد)
     */
    fun checkComment(
        text: String,
        settings: AppSettings,
        perUserLastReply: Map<String, Long>,
        userId: String,
        now: Long = System.currentTimeMillis()
    ): Verdict {
        val t = text.trim()
        if (t.isEmpty()) return Verdict(false, "فارغ")
        if (t.length > settings.maxCommentLen) return Verdict(false, "تعليق طويل جداً")
        if (settings.ignoreEmojiOnly && isEmojiOnly(t)) return Verdict(false, "إيموجي فقط")
        if (settings.blockLinks && hasLink(t)) return Verdict(false, "يحتوي رابط")
        val banned = containsBanned(t, settings.bannedWords)
        if (banned != null) return Verdict(false, "كلمة ممنوعة")

        val last = perUserLastReply[userId]
        if (last != null) {
            val elapsed = now - last
            val limit = settings.perUserCooldownSec * 1000L
            if (elapsed < limit) {
                return Verdict(false, "تبريد مستخدم (${(limit - elapsed + 999) / 1000}ث)")
            }
        }
        return Verdict(true)
    }

    /** مفتاح لدمج التعليقات المتكررة (نفس السؤال من ناس مختلفين) */
    fun dedupeKey(text: String): String {
        return normalizeArabic(text)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(80)
    }
}
