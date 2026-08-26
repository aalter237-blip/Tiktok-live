package com.tiktoklive.agent.brain

/**
 * مجمّع مفاتيح — مطابق لفكرة نسخة الويب (src/brain/keypool.js):
 * توزيع الطلبات بين المفاتيح، وتبريد المفتاح الذي يصل حدّه (دقيقة أو يوم).
 */
class KeyPool(keys: List<String>, private val name: String) {

    class Entry(val key: String, val masked: String)

    private class State(val entry: Entry) {
        var cooldownUntil = 0L
        var failures = 0
    }

    private val states = keys.distinct().map {
        State(Entry(it, mask(it)))
    }

    private var cursor = 0

    val size: Int get() = states.size

    val availableCount: Int
        get() {
            val now = System.currentTimeMillis()
            return states.count { it.cooldownUntil <= now }
        }

    /** اختيار المفتاح التالي المتاح (توزيع دوري) */
    fun pick(): Entry? {
        if (states.isEmpty()) return null
        val now = System.currentTimeMillis()
        repeat(states.size) {
            val s = states[cursor % states.size]
            cursor++
            if (s.cooldownUntil <= now) return s.entry
        }
        return null
    }

    fun reportSuccess(entry: Entry) {
        stateOf(entry)?.let {
            it.failures = 0
            it.cooldownUntil = 0L
        }
    }

    /**
     * @return مدة التبريد بالملي ثانية (0 = بدون تبريد)، وهل يجوز إعادة المحاولة فوراً بمفتاح آخر
     */
    fun reportFailure(entry: Entry, httpStatus: Int, body: String): Long {
        val s = stateOf(entry) ?: return 0L
        s.failures++
        val now = System.currentTimeMillis()
        val cooldownMs = when {
            httpStatus == 429 -> {
                if (Regex("day|daily|tpd|perday", RegexOption.IGNORE_CASE).containsMatchIn(body)) {
                    2 * 60 * 60 * 1000L   // حد يومي → ساعتان
                } else {
                    65 * 1000L            // حد الدقيقة → دقيقة تقريباً
                }
            }
            httpStatus == 401 || httpStatus == 403 -> {
                // مفتاح غير صالح — برّد طويلاً
                60 * 60 * 1000L
            }
            httpStatus >= 500 || httpStatus == 0 -> 10 * 1000L
            else -> 0L
        }
        if (cooldownMs > 0) s.cooldownUntil = now + cooldownMs
        return cooldownMs
    }

    private fun stateOf(entry: Entry): State? = states.firstOrNull { it.entry === entry }

    private fun mask(key: String): String =
        if (key.length <= 8) "***" else key.take(4) + "…" + key.takeLast(3)

    override fun toString(): String = "$name: $size مفاتيح ($availableCount جاهز)"
}
