package com.tiktoklive.agent.core

/** عنصر في طابور الردود */
data class QueueItem(
    val type: Type,
    val user: String,
    val userId: String = "",
    val text: String = "",
    val giftName: String = "",
    val repeat: Int = 1,
    val dedupeKey: String = ""
) {
    enum class Type { GIFT, FOLLOW, CHAT, SHARE, LIKE, JOIN }
}

/**
 * طابور الردود — مطابق لطابور نسخة الويب (src/queue.js):
 * أولويات (هدية > فولو > تعليق > لايك > دخول)، دمج المكرر، وحد أقصى للحجم.
 */
class ReplyQueue(private val settings: AppSettings) {

    interface QueueListener {
        fun onMerged(item: QueueItem)
        fun onDropped(item: QueueItem)
    }

    var listener: QueueListener? = null

    private val items = ArrayList<QueueItem>()
    private val recentKeys = HashMap<String, Long>()

    val length: Int get() = items.size

    fun push(item: QueueItem): Boolean {
        // دمج التعليقات المتطابقة خلال نافذة زمنية (سؤال واحد = جواب واحد)
        if (item.type == QueueItem.Type.CHAT && item.dedupeKey.isNotEmpty()) {
            val windowMs = settings.dedupeWindowSec * 1000L
            val last = recentKeys[item.dedupeKey]
            if (last != null && System.currentTimeMillis() - last < windowMs) {
                listener?.onMerged(item)
                return false
            }
        }

        if (items.size >= settings.maxQueue) {
            val minIdx = minPriorityIndex()
            if (minIdx != -1 && priority(items[minIdx].type) <= priority(item.type)) {
                val dropped = items.removeAt(minIdx)
                listener?.onDropped(dropped)
            } else {
                listener?.onDropped(item)
                return false
            }
        }

        items.add(item)
        items.sortByDescending { priority(it.type) }
        return true
    }

    /** تسجيل أن تعليقاً أُجيب (لدمج المكرر) */
    fun markAnswered(item: QueueItem) {
        if (item.type == QueueItem.Type.CHAT && item.dedupeKey.isNotEmpty()) {
            recentKeys[item.dedupeKey] = System.currentTimeMillis()
            if (recentKeys.size > 300) {
                val cutoff = System.currentTimeMillis() - 120000L
                recentKeys.entries.removeAll { it.value < cutoff }
            }
        }
    }

    fun pop(): QueueItem? = if (items.isEmpty()) null else items.removeAt(0)

    fun clear() {
        items.clear()
    }

    private fun priority(type: QueueItem.Type): Int = when (type) {
        QueueItem.Type.GIFT -> 30
        QueueItem.Type.FOLLOW -> 20
        QueueItem.Type.CHAT -> 10
        QueueItem.Type.LIKE -> 5
        QueueItem.Type.JOIN -> 2
        QueueItem.Type.SHARE -> 15
    }

    private fun minPriorityIndex(): Int {
        var idx = -1
        var min = Int.MAX_VALUE
        items.forEachIndexed { i, it ->
            val p = priority(it.type)
            if (p < min) {
                min = p
                idx = i
            }
        }
        return idx
    }
}
