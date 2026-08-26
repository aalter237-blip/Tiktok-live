package com.tiktoklive.agent.tiktok

/**
 * فك رسائل «ويب كاست» من تيك توك.
 * أرقام الحقول مستخرجة من مخططات tiktok-live-proto v3 الرسمية (المستخدمة في tiktok-live-connector).
 * نقرأ الحقول التي تهم الوكيل فقط ونتجاوز الباقي بأمان.
 */

data class PushFrame(
    val seqId: Long,
    val logId: Long,
    val payloadEncoding: String,
    val payloadType: String,
    val payload: ByteArray
)

/** رسالة داخلية داخل نتيجة الجلب */
data class InnerMessage(
    val method: String,
    val payload: ByteArray,
    val msgId: Long
)

/** نتيجة الجلب (الرسالة الأم في كل دفعة) */
data class FetchResult(
    val cursor: String,
    val internalExt: String,
    val needAck: Boolean,
    val pushServer: String,
    val heartbeatDuration: Long,
    val routeParams: Map<String, String>,
    val messages: List<InnerMessage>
)

data class TtUser(
    val id: Long,
    val nickname: String,
    val displayId: String,
    val idStr: String
) {
    val displayName: String
        get() = nickname.ifBlank { displayId.ifBlank { idStr.ifBlank { "مشاهد" } } }
}

data class GiftInfo(
    val id: Long,
    val name: String,
    val diamondCount: Int,
    val type: Int
)

// ═══════════════════ الإطارات ═══════════════════

fun decodePushFrame(bytes: ByteArray): PushFrame {
    val r = ProtoReader(bytes)
    var seqId = 0L
    var logId = 0L
    var encoding = ""
    var type = ""
    var payload = ByteArray(0)
    while (!r.isAtEnd()) {
        val tag = r.readTag()
        if (tag == 0) break
        when (tag ushr 3) {
            1 -> seqId = r.readVarint()
            2 -> logId = r.readVarint()
            3, 4 -> r.readVarint()           // service, method
            6 -> encoding = r.readString()
            7 -> type = r.readString()
            8 -> payload = r.readLengthDelimited()
            else -> r.skip(tag and 7)
        }
    }
    return PushFrame(seqId, logId, encoding, type, payload)
}

fun decodeFetchResult(bytes: ByteArray): FetchResult {
    val r = ProtoReader(bytes)
    var cursor = ""
    var internalExt = ""
    var needAck = false
    var pushServer = ""
    var heartbeatDuration = 0L
    val routeParams = HashMap<String, String>()
    val messages = ArrayList<InnerMessage>()
    while (!r.isAtEnd()) {
        val tag = r.readTag()
        if (tag == 0) break
        when (tag ushr 3) {
            1 -> messages.add(decodeInnerMessage(r.readLengthDelimited()))
            2 -> cursor = r.readString()
            5 -> internalExt = r.readString()
            7 -> {
                val (k, v) = decodeRouteParamsEntry(r.readLengthDelimited())
                if (k.isNotEmpty()) routeParams[k] = v
            }
            8 -> heartbeatDuration = r.readVarint()
            9 -> needAck = r.readBool()
            10 -> pushServer = r.readString()
            else -> r.skip(tag and 7)
        }
    }
    return FetchResult(cursor, internalExt, needAck, pushServer, heartbeatDuration, routeParams, messages)
}

private fun decodeInnerMessage(bytes: ByteArray): InnerMessage {
    val r = ProtoReader(bytes)
    var method = ""
    var payload = ByteArray(0)
    var msgId = 0L
    while (!r.isAtEnd()) {
        val tag = r.readTag()
        if (tag == 0) break
        when (tag ushr 3) {
            1 -> method = r.readString()
            2 -> payload = r.readLengthDelimited()
            3 -> msgId = r.readVarint()
            else -> r.skip(tag and 7)
        }
    }
    return InnerMessage(method, payload, msgId)
}

private fun decodeRouteParamsEntry(bytes: ByteArray): Pair<String, String> {
    val r = ProtoReader(bytes)
    var key = ""
    var value = ""
    while (!r.isAtEnd()) {
        val tag = r.readTag()
        if (tag == 0) break
        when (tag ushr 3) {
            1 -> key = r.readString()
            2 -> value = r.readString()
            else -> r.skip(tag and 7)
        }
    }
    return key to value
}

// ═══════════════════ المستخدم ═══════════════════

fun decodeUser(bytes: ByteArray): TtUser {
    val r = ProtoReader(bytes)
    var id = 0L
    var nickname = ""
    var displayId = ""
    var idStr = ""
    while (!r.isAtEnd()) {
        val tag = r.readTag()
        if (tag == 0) break
        when (tag ushr 3) {
            1 -> id = r.readVarint()
            3 -> nickname = r.readString()
            38 -> displayId = r.readString()
            1028 -> idStr = r.readString()
            else -> r.skip(tag and 7)
        }
    }
    return TtUser(id, nickname, displayId, idStr)
}

private fun TtUser.userId(): String =
    idStr.ifBlank { if (id != 0L) id.toString() else displayId }

// ═══════════════════ رسائل الأحداث ═══════════════════

/** تعليق — الحقول: 2=المستخدم، 3=النص */
data class ChatData(val user: String, val userId: String, val text: String)

fun decodeChat(bytes: ByteArray): ChatData {
    val r = ProtoReader(bytes)
    var user = TtUser(0, "", "", "")
    var text = ""
    while (!r.isAtEnd()) {
        val tag = r.readTag()
        if (tag == 0) break
        when (tag ushr 3) {
            2 -> user = decodeUser(r.readLengthDelimited())
            3 -> text = r.readString()
            else -> r.skip(tag and 7)
        }
    }
    return ChatData(user.displayName, user.userId(), text)
}

/** هدية — 2=رقم الهدية، 5=التكرار، 7=المرسل، 9=نهاية السلسلة، 15=تفاصيل الهدية */
data class GiftData(
    val user: String,
    val userId: String,
    val giftId: Long,
    val giftName: String,
    val diamonds: Int,
    val repeatCount: Int,
    val repeatEnd: Boolean,
    val giftType: Int,
    val groupId: Long
)

fun decodeGift(bytes: ByteArray): GiftData {
    val r = ProtoReader(bytes)
    var user = TtUser(0, "", "", "")
    var giftId = 0L
    var repeatCount = 1
    var repeatEnd = false
    var groupId = 0L
    var gift: GiftInfo? = null
    while (!r.isAtEnd()) {
        val tag = r.readTag()
        if (tag == 0) break
        when (tag ushr 3) {
            2 -> giftId = r.readVarint()
            5 -> repeatCount = r.readInt32()
            7 -> user = decodeUser(r.readLengthDelimited())
            9 -> repeatEnd = r.readInt32() != 0
            11 -> groupId = r.readVarint()
            15 -> gift = decodeGiftStruct(r.readLengthDelimited())
            else -> r.skip(tag and 7)
        }
    }
    return GiftData(
        user = user.displayName,
        userId = user.userId(),
        giftId = giftId,
        giftName = gift?.name?.ifBlank { null } ?: "هدية",
        diamonds = gift?.diamondCount ?: 0,
        repeatCount = if (repeatCount > 0) repeatCount else 1,
        repeatEnd = repeatEnd,
        giftType = gift?.type ?: 0,
        groupId = groupId
    )
}

/** تفاصيل الهدية — 5=الرقم، 11=النوع، 12=الماس، 16=الاسم */
private fun decodeGiftStruct(bytes: ByteArray): GiftInfo {
    val r = ProtoReader(bytes)
    var id = 0L
    var name = ""
    var diamonds = 0
    var type = 0
    while (!r.isAtEnd()) {
        val tag = r.readTag()
        if (tag == 0) break
        when (tag ushr 3) {
            5 -> id = r.readVarint()
            11 -> type = r.readInt32()
            12 -> diamonds = r.readInt32()
            16 -> name = r.readString()
            else -> r.skip(tag and 7)
        }
    }
    return GiftInfo(id, name, diamonds, type)
}

/** لايكات — 2=الدفعة، 3=الإجمالي، 5=المستخدم */
data class LikeData(val user: String, val count: Int, val total: Long)

fun decodeLike(bytes: ByteArray): LikeData {
    val r = ProtoReader(bytes)
    var user = TtUser(0, "", "", "")
    var count = 0
    var total = 0L
    while (!r.isAtEnd()) {
        val tag = r.readTag()
        if (tag == 0) break
        when (tag ushr 3) {
            2 -> count = r.readInt32()
            3 -> total = r.readVarint()
            5 -> user = decodeUser(r.readLengthDelimited())
            else -> r.skip(tag and 7)
        }
    }
    return LikeData(user.displayName, if (count > 0) count else 1, total)
}

/** دخول مشاهد — 2=المستخدم، 3=عدد المشاهدين */
data class MemberData(val user: String, val memberCount: Int)

fun decodeMember(bytes: ByteArray): MemberData {
    val r = ProtoReader(bytes)
    var user = TtUser(0, "", "", "")
    var count = 0
    while (!r.isAtEnd()) {
        val tag = r.readTag()
        if (tag == 0) break
        when (tag ushr 3) {
            2 -> user = decodeUser(r.readLengthDelimited())
            3 -> count = r.readInt32()
            else -> r.skip(tag and 7)
        }
    }
    return MemberData(user.displayName, count)
}

/** اجتماعي (فولو/مشاركة) — 2=المستخدم، 3=نوع المشاركة، 4=الفعل، 6=عدد المتابعين */
data class SocialData(val user: String, val shareType: Long, val action: Long, val followCount: Long)

fun decodeSocial(bytes: ByteArray): SocialData {
    val r = ProtoReader(bytes)
    var user = TtUser(0, "", "", "")
    var shareType = 0L
    var action = 0L
    var followCount = 0L
    while (!r.isAtEnd()) {
        val tag = r.readTag()
        if (tag == 0) break
        when (tag ushr 3) {
            2 -> user = decodeUser(r.readLengthDelimited())
            3 -> shareType = r.readVarint()
            4 -> action = r.readVarint()
            6 -> followCount = r.readVarint()
            else -> r.skip(tag and 7)
        }
    }
    return SocialData(user.displayName, shareType, action, followCount)
}

/** عدد المشاهدين — 3=الإجمالي، 7=المستخدمون الكلي */
data class ViewersData(val total: Long, val totalUser: Long)

fun decodeViewers(bytes: ByteArray): ViewersData {
    val r = ProtoReader(bytes)
    var total = 0L
    var totalUser = 0L
    while (!r.isAtEnd()) {
        val tag = r.readTag()
        if (tag == 0) break
        when (tag ushr 3) {
            3 -> total = r.readVarint()
            7 -> totalUser = r.readVarint()
            else -> r.skip(tag and 7)
        }
    }
    return ViewersData(total, totalUser)
}

/** تحكم بالبث — 2=الفعل (3 = انتهى البث) */
fun decodeControlAction(bytes: ByteArray): Int {
    val r = ProtoReader(bytes)
    var action = 0
    while (!r.isAtEnd()) {
        val tag = r.readTag()
        if (tag == 0) break
        when (tag ushr 3) {
            2 -> action = r.readInt32()
            else -> r.skip(tag and 7)
        }
    }
    return action
}

/** اشتراك شهري — 2=المستخدم، 4=عدد الأشهر */
data class SubData(val user: String, val months: Long)

fun decodeSubNotify(bytes: ByteArray): SubData {
    val r = ProtoReader(bytes)
    var user = TtUser(0, "", "", "")
    var months = 0L
    while (!r.isAtEnd()) {
        val tag = r.readTag()
        if (tag == 0) break
        when (tag ushr 3) {
            2 -> user = decodeUser(r.readLengthDelimited())
            4 -> months = r.readVarint()
            else -> r.skip(tag and 7)
        }
    }
    return SubData(user.displayName, months)
}

/** تعليق إيموجي — 2=المستخدم */
fun decodeEmoteChatUser(bytes: ByteArray): String {
    val r = ProtoReader(bytes)
    var user = TtUser(0, "", "", "")
    while (!r.isAtEnd()) {
        val tag = r.readTag()
        if (tag == 0) break
        when (tag ushr 3) {
            2 -> user = decodeUser(r.readLengthDelimited())
            else -> r.skip(tag and 7)
        }
    }
    return user.displayName
}

// ═══════════════════ إطارات نرسلها نحن ═══════════════════

/** إطار الإقرار بأننا استلمنا الدفعة */
fun buildAckFrame(logId: Long, internalExt: String): ByteArray {
    val payload = internalExt.toByteArray(Charsets.UTF_8)
    return ProtoWriter()
        .varint(2, logId)
        .string(6, "pb")
        .string(7, "ack")
        .bytes(8, payload)
        .toByteArray()
}

/** إطار النبض (كل 10 ثوانٍ حتى لا يقطعنا الخادم) */
fun buildHeartbeatFrame(roomId: String, seqId: Long): ByteArray {
    val hb = ProtoWriter()
        .varint(1, roomId.toLongOrNull() ?: 0L)
        .varint(2, seqId)
        .toByteArray()
    return ProtoWriter()
        .string(6, "pb")
        .string(7, "hb")
        .bytes(8, hb)
        .toByteArray()
}

/** إطار دخول الغرفة — مطلوب بعد فتح الويب سوكت مباشرة */
fun buildEnterRoomFrame(roomId: String, enterUniqueId: Long): ByteArray {
    val msg = ProtoWriter()
        .varint(1, roomId.toLongOrNull() ?: 0L)
        .varint(4, 12L)                  // liveId ثابت لكل البثوث
        .string(5, "audience")           // identity
        .varint(8, enterUniqueId)
        .string(9, "0")                  // filterWelcomeMsg
        .toByteArray()
    return ProtoWriter()
        .string(6, "pb")
        .string(7, "im_enter_room")
        .bytes(8, msg)
        .toByteArray()
}
