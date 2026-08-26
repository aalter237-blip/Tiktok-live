package com.tiktoklive.agent.tiktok

/** أحداث اللايف الحية بعد فكها من رسائل تيك توك */
sealed class LiveEvent {

    data class Chat(val user: String, val userId: String, val text: String) : LiveEvent()

    data class Gift(
        val user: String,
        val userId: String,
        val giftName: String,
        val repeat: Int,
        val diamonds: Int
    ) : LiveEvent()

    data class Follow(val user: String) : LiveEvent()

    data class Share(val user: String) : LiveEvent()

    data class Join(val user: String, val viewers: Int) : LiveEvent()

    data class Like(val user: String, val count: Int, val total: Long) : LiveEvent()

    data class Viewers(val count: Long) : LiveEvent()

    data class Subscribed(val user: String, val months: Long) : LiveEvent()

    data class Emote(val user: String) : LiveEvent()

    /** انتهى البث المباشر */
    object StreamEnded : LiveEvent()
}
