package com.tiktoklive.agent.ui

/** سطر واحد في التدفق الحي */
data class FeedItem(
    val ts: Long,
    val kind: Kind,
    val text: String
) {
    enum class Kind {
        CHAT, REPLY, GIFT, FOLLOW, SHARE, JOIN, LIKE, BLOCKED, SKIPPED, SYSTEM, ERROR
    }
}
