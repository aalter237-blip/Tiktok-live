package com.aalter.liveagent.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * كل نداءات الخادم المحلي: REST + تحويل عنوان WebSocket.
 * الخادم هو نفسه لوحة التحكم (src/dashboard/server.js) — لا شيء مكرر هنا.
 */
class Api(private val prefs: Prefs) {

    private val jsonType: MediaType = "application/json; charset=utf-8".toMediaType()
    private val wavType: MediaType = "audio/wav".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    fun baseUrl(): String {
        var u = prefs.serverUrl.trim()
        if (u.isEmpty()) return ""
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "http://$u"
        while (u.endsWith("/")) u = u.dropLast(1)
        return u
    }

    fun wsUrl(): String {
        val b = baseUrl()
        if (b.isEmpty()) return ""
        val wsBase = if (b.startsWith("https://")) {
            b.replaceFirst("https://", "wss://")
        } else {
            b.replaceFirst("http://", "ws://")
        }
        val t = prefs.token
        return if (t.isEmpty()) "$wsBase/ws" else "$wsBase/ws?token=$t"
    }

    private fun request(path: String): Request.Builder {
        val builder = Request.Builder().url(baseUrl() + path)
        if (prefs.token.isNotEmpty()) builder.header("x-agent-token", prefs.token)
        return builder
    }

    private fun parse(body: String, code: Int): JSONObject {
        if (code == 401) throw AuthRequiredException()
        val obj = try {
            JSONObject(body)
        } catch (e: Exception) {
            JSONObject()
        }
        if (code !in 200..299) throw ApiError(obj.optString("error", "HTTP $code"))
        return obj
    }

    private suspend fun get(path: String): JSONObject = withContext(Dispatchers.IO) {
        client.newCall(request(path).get().build()).execute().use { r ->
            parse(r.body?.string() ?: "", r.code)
        }
    }

    private suspend fun getRaw(path: String): String = withContext(Dispatchers.IO) {
        client.newCall(request(path).get().build()).execute().use { r ->
            val body = r.body?.string() ?: ""
            if (r.code == 401) throw AuthRequiredException()
            if (r.code !in 200..299) throw ApiError("HTTP ${r.code}")
            body
        }
    }

    private suspend fun post(path: String, payload: JSONObject = JSONObject()): JSONObject =
        withContext(Dispatchers.IO) {
            val body = payload.toString().toRequestBody(jsonType)
            client.newCall(request(path).post(body).build()).execute().use { r ->
                parse(r.body?.string() ?: "", r.code)
            }
        }

    private suspend fun postBytes(path: String, bytes: ByteArray, type: MediaType): ByteArray =
        withContext(Dispatchers.IO) {
            client.newCall(request(path).post(bytes.toRequestBody(type)).build()).execute().use { r ->
                val raw = r.body?.bytes() ?: ByteArray(0)
                if (r.code == 401) throw AuthRequiredException()
                if (r.code !in 200..299) {
                    val msg = try {
                        JSONObject(String(raw)).optString("error")
                    } catch (e: Exception) {
                        ""
                    }
                    throw ApiError(if (msg.isNotEmpty()) msg else "HTTP ${r.code}")
                }
                raw
            }
        }

    // ─────────── الحالة والمصادقة ───────────

    suspend fun health(): JSONObject = get("/api/health")

    suspend fun authStatus(): JSONObject = get("/api/auth/status")

    /** يستبدل رمز الدخول بتوكن جلسة ويُحفظ محلياً */
    suspend fun login(pin: String) {
        val res = post("/api/auth", JSONObject().put("pin", pin))
        if (!res.optBoolean("ok", false)) throw ApiError(res.optString("error", "رمز غير صحيح"))
        val token = res.optString("token", "")
        if (token.isNotEmpty()) prefs.token = token
    }

    suspend fun logout() {
        runCatching { post("/api/auth/logout") }
        prefs.token = ""
    }

    suspend fun summary(): AgentState = AgentState.from(get("/api/mobile/summary"))

    suspend fun lanInfo(): JSONObject = get("/api/lan-info")

    // ─────────── التحكم بالوكيل ───────────

    suspend fun config(): JSONObject = get("/api/config")

    suspend fun saveConfig(patch: JSONObject): JSONObject = post("/api/config", patch)

    suspend fun start(username: String): JSONObject =
        post("/api/agent/start", JSONObject().put("username", username))

    suspend fun stop(): JSONObject = post("/api/agent/stop")

    suspend fun mute(muted: Boolean): JSONObject = post("/api/agent/mute", JSONObject().put("muted", muted))

    suspend fun pause(paused: Boolean): JSONObject = post("/api/agent/pause", JSONObject().put("paused", paused))

    suspend fun testComment(user: String, text: String): JSONObject =
        post("/api/test/comment", JSONObject().put("user", user).put("text", text))

    // ─────────── التدفق الحي ───────────

    suspend fun recent(limit: Int = 50): List<FeedItem> {
        val arr = get("/api/feed/recent?limit=$limit").optJSONArray("items") ?: JSONArray()
        return FeedItem.fromArray(arr)
    }

    // ─────────── الصوت ───────────

    suspend fun voiceStatus(): JSONObject = get("/api/voice/status")

    suspend fun warmup(): JSONObject = post("/api/voice/warmup")

    suspend fun tts(text: String): ByteArray =
        postBytes("/api/voice/tts", JSONObject().put("text", text).toString().toByteArray(), jsonType)

    suspend fun uploadSample(wavBytes: ByteArray): JSONObject = withContext(Dispatchers.IO) {
        client.newCall(request("/api/voice/upload").post(wavBytes.toRequestBody(wavType)).build())
            .execute().use { r -> parse(r.body?.string() ?: "", r.code) }
    }

    // ─────────── التشخيص ───────────

    suspend fun tiktokTest(username: String): JSONObject =
        post("/api/tiktok/test", JSONObject().put("username", username))

    suspend fun brainTest(): JSONObject = post("/api/brain/test")

    suspend fun logs(limit: Int = 60): List<String> {
        val raw = getRaw("/api/logs")
        return try {
            val arr = JSONArray(raw)
            val start = if (arr.length() > limit) arr.length() - limit else 0
            (start until arr.length()).map { i ->
                val o = arr.optJSONObject(i)
                if (o == null) arr.optString(i) else "${o.optString("level", "")}: ${o.optString("msg", "")}"
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}
