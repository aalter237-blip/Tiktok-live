package com.tiktoklive.agent.tiktok

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.URLEncoder
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import kotlin.math.min
import kotlin.random.Random

/**
 * ملتقط اللايف — اتصال حقيقي ببث تيك توك مباشرة من الهاتف، بدون كمبيوتر.
 *
 * نفس تدفق مكتبة tiktok-live-connector (Node) لكن مكتوب أصلياً بالكوتلن:
 *  1) جلب رقم الغرفة: صفحة اللايف (SIGI_STATE) ← API fallback ← خدمة Euler العامة
 *  2) جلب رابط الويب سوكت الموقّع من خدمة التوقيع العامة (api.eulerstream.com)
 *  3) فتح الويب سوكت، إرسال دخول الغرفة، نبض كل بضع ثوانٍ، وإقرار كل دفعة
 *  4) فك رسائل البروتوباف وإطلاق أحداث اللايف
 *
 * الخدمة العامة هنا إنترنت عالمية (مثل استدعاء أي API) — لا واي فاي محلي ولا كمبيوتر.
 */
class TikTokLiveClient(
    uniqueId: String,
    private val listener: Listener,
    private val log: (String) -> Unit
) {

    interface Listener {
        fun onConnecting()
        fun onConnected(roomId: String)
        fun onLiveEvent(event: LiveEvent)
        fun onDisconnected(reason: String)
        fun onError(message: String)
    }

    class OfflineException(message: String) : Exception(message)
    class RateLimitException(message: String) : Exception(message)

    companion object {
        private const val EULER_API = "https://api.eulerstream.com"
        private const val TIKTOK_WEB = "https://www.tiktok.com"
        private const val LIBRARY_IDENTITY = "ttlive-node"
        private const val SIGN_UA_HEADER = "tiktok-live-connector/2.4.4 android"

        private const val BROWSER_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/129.0.0.0 Safari/537.36"

        private val SIGI_REGEX =
            Regex("<script id=\"SIGI_STATE\" type=\"application/json\">(.*?)</script>", RegexOption.DOT_MATCHES_ALL)
        private val ROOM_ID_REGEX = Regex("\"roomId\"\\s*:\\s*\"(\\d+)\"")

        private const val ACTION_FOLLOW = 3L

        private fun gunzip(bytes: ByteArray): ByteArray {
            GZIPInputStream(ByteArrayInputStream(bytes)).use { return it.readBytes() }
        }
    }

    private val username: String = uniqueId.replace("@", "").trim()

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .pingInterval(0, TimeUnit.MILLISECONDS)
        .build()

    /** مخزن الكوكيز — يبدأ بـ tt-target-idc كما في المكتبة الأصلية */
    private val cookies = ConcurrentHashMap<String, String>().apply {
        put("tt-target-idc", "useast1a")
    }

    @Volatile private var stopping = false
    @Volatile private var connected = false
    private var ws: WebSocket? = null
    private var clientThread: Thread? = null
    private var heartbeatThread: Thread? = null
    private var hbSeq = 1L

    fun start() {
        stopping = false
        clientThread = Thread({
            connectionLoop()
        }, "tiktok-live-client").also { it.start() }
    }

    fun stop() {
        stopping = true
        heartbeatThread?.interrupt()
        ws?.close(1000, "agent-stop")
        ws?.cancel()
        clientThread?.interrupt()
    }

    // ═══════════════════ حلقة الاتصال وإعادة المحاولة ═══════════════════

    private fun connectionLoop() {
        var retryDelay = 5000L
        while (!stopping) {
            listener.onConnecting()
            val closeReason = try {
                val reason = connectOnce()
                retryDelay = 5000L
                reason
            } catch (e: Exception) {
                listener.onError(friendlyError(e))
                e.message ?: "خطأ في الاتصال"
            }
            connected = false
            heartbeatThread?.interrupt()
            if (stopping) break
            listener.onDisconnected(closeReason)
            try {
                Thread.sleep(retryDelay)
            } catch (_: InterruptedException) {
                break
            }
            retryDelay = min(retryDelay * 2, 60000L)
        }
    }

    /** يرجع سبب الانقطاع بعد إغلاق الويب سوكت */
    private fun connectOnce(): String {
        // 1) رقم الغرفة
        val roomId = resolveRoomId()
        log("رقم الغرفة: $roomId")

        // 2) رابط الويب سوكت الموقّع + الكوكيز
        val signed = fetchSignedConnection(roomId)
        val finalRoomId = signed.roomIdHeader ?: roomId

        // 3) فتح الويب سوكت
        val request = buildWebSocketRequest(finalRoomId, signed.result)
        val opened = CompletableFuture<Unit>()
        val closed = CompletableFuture<String>()

        val socket = http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                connected = true
                webSocket.send(buildEnterRoomFrame(finalRoomId, randomUniqueId()).toByteString())
                startHeartbeat(finalRoomId, signed.result.heartbeatDuration)
                listener.onConnected(finalRoomId)
                opened.complete(Unit)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                handleFrame(bytes.toByteArray())
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                connected = false
                if (!opened.isDone) opened.completeExceptionally(t)
                else closed.complete(t.message ?: "انقطاع غير معروف")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                connected = false
                closed.complete("انقطع الاتصال ($code)")
            }
        })
        ws = socket

        try {
            opened.get(20, TimeUnit.SECONDS)
        } catch (e: Exception) {
            socket.cancel()
            throw Exception("فشل فتح الويب سوكت: ${e.cause?.message ?: e.message}")
        }

        // نبقى هنا حتى ينقطع الاتصال
        val reason = try {
            closed.get()
        } catch (_: Exception) {
            "انقطاع"
        }
        heartbeatThread?.interrupt()
        return reason
    }

    // ═══════════════════ 1) رقم الغرفة ═══════════════════

    private fun resolveRoomId(): String {
        // الطريقة 1: صفحة اللايف — أسرع وأخف على الحصة
        try {
            val html = httpGetString(
                "$TIKTOK_WEB/@$username/live",
                tiktokWebHeaders()
            )
            val sigi = SIGI_REGEX.find(html)
            if (sigi != null) {
                try {
                    val json = JSONObject(sigi.groupValues[1])
                    val lru = json.optJSONObject("LiveRoom")?.optJSONObject("liveRoomUserInfo")
                    if (lru != null) {
                        val status = lru.optJSONObject("liveRoom")?.optInt("status", 0) ?: 0
                        if (status == 4) throw OfflineException("الحساب @$username ليس في بث مباشر الآن")
                        val rid = lru.optJSONObject("user")?.optString("roomId") ?: ""
                        if (rid.isNotBlank() && rid != "0") return rid
                    }
                } catch (e: OfflineException) {
                    throw e
                } catch (_: Exception) { /* JSON تغير — نجرب البديل */ }
            }
            ROOM_ID_REGEX.find(html)?.let {
                val rid = it.groupValues[1]
                if (rid != "0") return rid
            }
        } catch (e: OfflineException) {
            throw e
        } catch (e: Exception) {
            log("طريقة الصفحة: ${e.message}")
        }

        // الطريقة 2: واجهة تيك توك api-live
        try {
            val url = "$TIKTOK_WEB/api-live/user/room/?aid=1988&app_name=tiktok_web" +
                "&device_platform=web_pc&uniqueId=${urlEnc(username)}&sourceType=54"
            val json = JSONObject(httpGetString(url, tiktokWebHeaders()))
            val data = json.optJSONObject("data")
            val status = data?.optJSONObject("liveRoom")?.optInt("status", 0) ?: 0
            if (status == 4) throw OfflineException("الحساب @$username ليس في بث مباشر الآن")
            val rid = data?.optJSONObject("user")?.optString("roomId") ?: ""
            if (rid.isNotBlank() && rid != "0") return rid
        } catch (e: OfflineException) {
            throw e
        } catch (e: Exception) {
            log("طريقة api-live: ${e.message}")
        }

        // الطريقة 3: خدمة Euler العامة
        val json = JSONObject(
            httpGetString(
                "$EULER_API/webcast/anchors/${urlEnc(username)}/room_id",
                eulerHeaders(acceptJson = true)
            )
        )
        if (!json.optBoolean("ok", false)) {
            throw Exception("خدمة التوقيع رفضت الطلب: ${json.optString("message", "بدون تفاصيل")}")
        }
        if (json.has("is_live") && !json.optBoolean("is_live", true)) {
            throw OfflineException("الحساب @$username ليس في بث مباشر الآن")
        }
        val rid = json.optString("room_id", "")
        if (rid.isBlank() || rid == "0") {
            throw OfflineException("الحساب @$username ليس في بث مباشر الآن")
        }
        return rid
    }

    // ═══════════════════ 2) الرابط الموقّع ═══════════════════

    private data class SignedConnection(
        val result: FetchResult,
        val roomIdHeader: String?
    )

    private fun fetchSignedConnection(roomId: String): SignedConnection {
        val url = "$EULER_API/webcast/rooms/${urlEnc(roomId)}/connect" +
            "?client=${urlEnc(LIBRARY_IDENTITY)}" +
            "&user_agent=${urlEnc(BROWSER_UA)}" +
            "&client_enter=true" +
            "&platform=web"

        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/protobuf,application/json")
            .header("User-Agent", SIGN_UA_HEADER)
            .build()

        http.newCall(request).execute().use { response ->
            when (response.code) {
                429 -> throw RateLimitException("تجاوزت حد الطلبات من خدمة التوقيع — انتظر دقيقة وأعد المحاولة")
                402 -> throw Exception("خدمة التوقيع تطلب اشتراكاً مدفوعاً لهذه الميزة (402)")
                403 -> throw Exception("خدمة التوقيع منعت الطلب (403)")
            }
            if (!response.isSuccessful) {
                throw Exception("خدمة التوقيع ردت بكود ${response.code}")
            }
            val body = response.body?.bytes() ?: throw Exception("رد فارغ من خدمة التوقيع")

            // الكوكيز التي أعادتها الخدمة نضيفها لمخزننا
            response.header("x-set-tt-cookie")?.let { processCookieHeader(it) }

            return SignedConnection(
                result = decodeFetchResult(body),
                roomIdHeader = response.header("x-room-id")
            )
        }
    }

    // ═══════════════════ 3) بناء رابط الويب سوكت ═══════════════════

    private fun buildWebSocketRequest(roomId: String, fr: FetchResult): Request {
        val pushServer = fr.pushServer.ifBlank { "wss://webcast-ws.tiktok.com/webcast/im/push/v2/" }

        val params = LinkedHashMap<String, String>()
        params["version_code"] = "180800"
        params["aid"] = "1988"
        params["app_language"] = "en"
        params["app_name"] = "tiktok_web"
        params["browser_platform"] = "Win32"
        params["browser_language"] = "en-DE"
        params["browser_name"] = "Mozilla"
        params["browser_version"] = "Chrome/129.0.0.0"
        params["browser_online"] = "true"
        params["cookie_enabled"] = "true"
        params["tz_name"] = "Europe/Berlin"
        params["device_platform"] = "web"
        params["identity"] = "audience"
        params["live_id"] = "12"
        params["webcast_language"] = "en"
        params["ws_direct"] = "0"
        params["sup_ws_ds_opt"] = "1"
        params["update_version_code"] = "2.0.0"
        params["did_rule"] = "3"
        params["screen_height"] = "1080"
        params["screen_width"] = "1920"
        params["heartbeat_duration"] = "0"
        params["resp_content_type"] = "protobuf"
        params["history_comment_count"] = "6"
        params["client_enter"] = "1"
        params["last_rtt"] = (Random.nextInt(100, 200)).toString()

        // البارامترات الديناميكية من نتيجة الجلب
        params["compress"] = "gzip"
        params["room_id"] = roomId
        if (fr.internalExt.isNotBlank()) params["internal_ext"] = fr.internalExt
        if (fr.cursor.isNotBlank()) params["cursor"] = fr.cursor
        for ((k, v) in fr.routeParams) {
            if (v.isNotBlank()) params[k] = v
        }

        // نبني الرابط يدوياً — نفس ترتيب المكتبة الأصلية مع إضافة النسخة الأحدث في النهاية
        val sb = StringBuilder(pushServer)
        sb.append(if (pushServer.contains('?')) '&' else '?')
        for ((k, v) in params) {
            sb.append(urlEnc(k)).append('=').append(urlEnc(v)).append('&')
        }
        sb.append("version_code=270000")

        return Request.Builder()
            .url(sb.toString())
            .header("User-Agent", BROWSER_UA)
            .header("Cookie", cookieString())
            .build()
    }

    // ═══════════════════ 4) معالجة الدفعات ═══════════════════

    private fun handleFrame(bytes: ByteArray) {
        try {
            val frame = decodePushFrame(bytes)
            if (frame.payloadType == "im_enter_room_resp") return

            if (frame.payloadEncoding == "pb" && frame.payload.isNotEmpty()) {
                var payload = frame.payload
                if (payload.size > 2 &&
                    payload[0] == 0x1f.toByte() &&
                    payload[1] == 0x8b.toByte() &&
                    payload[2] == 0x08.toByte()
                ) {
                    payload = gunzip(payload)
                }
                val result = decodeFetchResult(payload)
                if (result.needAck && frame.logId != 0L && result.internalExt.isNotEmpty()) {
                    ws?.send(buildAckFrame(frame.logId, result.internalExt).toByteString())
                }
                for (msg in result.messages) {
                    dispatchMessage(msg)
                }
            }
        } catch (e: Exception) {
            // دفعة غير مفهومة — نتجاوزها ولا نُسقط الاتصال
            log("تعذر فك دفعة: ${e.message}")
        }
    }

    private fun dispatchMessage(msg: InnerMessage) {
        try {
            when (msg.method) {
                "WebcastChatMessage" -> {
                    val c = decodeChat(msg.payload)
                    if (c.text.isNotBlank()) {
                        listener.onLiveEvent(LiveEvent.Chat(c.user, c.userId, c.text))
                    }
                }

                "WebcastGiftMessage" -> {
                    val g = decodeGift(msg.payload)
                    // هدايا السلاسل: ننتظر نهاية السلسلة حتى لا نشكر على كل إطار
                    if (g.giftType == 1 && !g.repeatEnd) return
                    listener.onLiveEvent(
                        LiveEvent.Gift(g.user, g.userId, g.giftName, g.repeatCount, g.diamonds)
                    )
                }

                "WebcastLikeMessage" -> {
                    val l = decodeLike(msg.payload)
                    listener.onLiveEvent(LiveEvent.Like(l.user, l.count, l.total))
                }

                "WebcastMemberMessage" -> {
                    val m = decodeMember(msg.payload)
                    listener.onLiveEvent(LiveEvent.Join(m.user, m.memberCount))
                }

                "WebcastSocialMessage" -> {
                    val s = decodeSocial(msg.payload)
                    if (s.action == ACTION_FOLLOW) {
                        listener.onLiveEvent(LiveEvent.Follow(s.user))
                    } else if (s.shareType > 0) {
                        listener.onLiveEvent(LiveEvent.Share(s.user))
                    }
                }

                "WebcastRoomUserSeqMessage" -> {
                    val v = decodeViewers(msg.payload)
                    val count = if (v.totalUser > 0) v.totalUser else v.total
                    if (count > 0) listener.onLiveEvent(LiveEvent.Viewers(count))
                }

                "WebcastControlMessage" -> {
                    if (decodeControlAction(msg.payload) == 3) {
                        listener.onLiveEvent(LiveEvent.StreamEnded)
                    }
                }

                "WebcastSubNotifyMessage" -> {
                    val s = decodeSubNotify(msg.payload)
                    listener.onLiveEvent(LiveEvent.Subscribed(s.user, s.months))
                }

                "WebcastEmoteChatMessage" -> {
                    listener.onLiveEvent(LiveEvent.Emote(decodeEmoteChatUser(msg.payload)))
                }
            }
        } catch (e: Exception) {
            log("تعذر فك رسالة ${msg.method}: ${e.message}")
        }
    }

    // ═══════════════════ النبض ═══════════════════

    private fun startHeartbeat(roomId: String, heartbeatDurationMs: Long) {
        heartbeatThread?.interrupt()
        val intervalMs = when {
            heartbeatDurationMs in 5000..30000 -> heartbeatDurationMs
            else -> 10000L
        }
        hbSeq = 1L
        heartbeatThread = Thread({
            try {
                while (!Thread.currentThread().isInterrupted && connected) {
                    Thread.sleep(intervalMs)
                    ws?.send(buildHeartbeatFrame(roomId, hbSeq++).toByteString())
                }
            } catch (_: InterruptedException) {
            }
        }, "tiktok-heartbeat").also { it.start() }
    }

    // ═══════════════════ أدوات HTTP والكوكيز ═══════════════════

    private fun httpGetString(url: String, headers: Map<String, String>): String {
        val builder = Request.Builder().url(url)
        for ((k, v) in headers) builder.header(k, v)
        http.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw Exception("HTTP ${response.code} من $url")
            }
            return response.body?.string() ?: ""
        }
    }

    private fun tiktokWebHeaders(): Map<String, String> = mapOf(
        "User-Agent" to BROWSER_UA,
        "Accept" to "text/html,application/json,application/protobuf",
        "Accept-Language" to "en-US,en;q=0.9",
        "Referer" to "$TIKTOK_WEB/",
        "Cookie" to cookieString()
    )

    private fun eulerHeaders(acceptJson: Boolean): Map<String, String> = mapOf(
        "User-Agent" to SIGN_UA_HEADER,
        "Accept" to if (acceptJson) "application/json" else "application/protobuf,application/json"
    )

    private fun cookieString(): String =
        cookies.entries.joinToString("; ") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }

    private fun processCookieHeader(header: String) {
        // نفس سلوك المكتبة الأصلية: نأخذ أول زوج اسم=قيمة فقط
        val first = header.split(";").firstOrNull() ?: return
        val idx = first.indexOf('=')
        if (idx <= 0) return
        val name = first.substring(0, idx).trim()
        val value = first.substring(idx + 1).trim()
        if (name.isNotEmpty()) {
            try {
                cookies[java.net.URLDecoder.decode(name, "UTF-8")] =
                    java.net.URLDecoder.decode(value, "UTF-8")
            } catch (_: Exception) {
                cookies[name] = value
            }
        }
    }

    private fun randomUniqueId(): Long {
        val v = Random.nextLong() and Long.MAX_VALUE
        return if (v == 0L) 1L else v
    }

    private fun urlEnc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun friendlyError(e: Exception): String = when (e) {
        is OfflineException -> e.message ?: "الحساب ليس في بث مباشر الآن"
        is RateLimitException -> e.message ?: "تجاوزت حد الطلبات — انتظر قليلاً"
        else -> e.message ?: "خطأ غير معروف"
    }
}
