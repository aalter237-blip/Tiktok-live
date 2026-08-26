package com.aalter.liveagent.data

import android.content.Context
import com.aalter.liveagent.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/** كل ما تحتاجه الشاشات: حالة الوكيل + التدفق الحي + رسائل الخطأ */
data class UiState(
    val agent: AgentState = AgentState(),
    val serverOnline: Boolean = false,
    val socketConnected: Boolean = false,
    val connecting: Boolean = false,
    val busy: Boolean = false,
    val message: String = "",
    val lastError: String = "",
    val config: JSONObject = JSONObject()
)

/**
 * مخزن الحالة — يملك WebSocket + استطلاع احتياطي، ويُستخدم من الشاشات ومن الخدمة الأمامية معاً.
 */
class Repository(context: Context, private val scope: CoroutineScope) {

    private val appContext = context.applicationContext
    val prefs = Prefs(appContext)
    val api = Api(prefs)

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private val _feed = MutableStateFlow<List<FeedItem>>(emptyList())
    val feed: StateFlow<List<FeedItem>> = _feed.asStateFlow()

    private var socket: LiveSocket? = null
    private var pollJob: Job? = null
    private var started = false

    val hasServer: Boolean get() = prefs.serverUrl.isNotBlank()

    private fun update(block: (UiState) -> UiState) {
        _ui.value = block(_ui.value)
    }

    fun setMessage(msg: String) = update { it.copy(message = msg) }

    // ─────────── الاتصال ───────────

    fun setServer(url: String) {
        prefs.serverUrl = url
    }

    fun connect() {
        if (prefs.serverUrl.isBlank()) return
        started = true
        update { it.copy(connecting = true, lastError = "") }
        socket?.disconnect()
        socket = LiveSocket(api, ::onSocketMessage) { online ->
            update { s -> s.copy(socketConnected = online, serverOnline = online || s.serverOnline, connecting = false) }
        }
        socket?.connect()
        if (pollJob?.isActive != true) pollJob = scope.launch { pollLoop() }
        refresh()
    }

    fun disconnect() {
        started = false
        socket?.disconnect()
        socket = null
        pollJob?.cancel()
        pollJob = null
        update { it.copy(serverOnline = false, socketConnected = false, connecting = false) }
    }

    private suspend fun pollLoop() {
        while (true) {
            delay(5000)
            if (started) refresh()
        }
    }

    fun refresh() {
        if (prefs.serverUrl.isBlank()) return
        scope.launch {
            try {
                val s = api.summary()
                val needConfig = _ui.value.config.length() == 0
                update { it.copy(agent = s, serverOnline = true, connecting = false, lastError = "") }
                if (needConfig) loadConfig(false)
            } catch (e: AuthRequiredException) {
                update {
                    it.copy(
                        agent = it.agent.copy(authRequired = true, authorized = false),
                        serverOnline = true,
                        connecting = false,
                        lastError = appContext.getString(R.string.err_auth)
                    )
                }
            } catch (e: Exception) {
                update {
                    it.copy(
                        serverOnline = false,
                        connecting = false,
                        lastError = appContext.getString(R.string.err_network)
                    )
                }
            }
        }
    }

    fun loadConfig(force: Boolean) {
        if (prefs.serverUrl.isBlank()) return
        scope.launch {
            try {
                val c = api.config()
                if (force || _ui.value.config.length() == 0) update { it.copy(config = c) }
            } catch (e: Exception) {
                // الإعدادات غير حرجة — الحالة أهم
            }
        }
    }

    fun login(pin: String, onResult: (Boolean, String) -> Unit) {
        scope.launch {
            try {
                api.login(pin)
                onResult(true, appContext.getString(R.string.status_connected))
                connect()
            } catch (e: Exception) {
                onResult(false, e.message ?: appContext.getString(R.string.err_auth))
            }
        }
    }

    fun logout() {
        scope.launch { api.logout() }
        disconnect()
    }

    suspend fun discover(): List<ServerInfo> = Discovery.find()

    // ─────────── التحكم بالوكيل ───────────

    private fun runAction(block: suspend () -> Unit) {
        scope.launch {
            update { it.copy(busy = true) }
            try {
                block()
                update { it.copy(busy = false, lastError = "", message = "") }
                refresh()
            } catch (e: AuthRequiredException) {
                update { it.copy(busy = false, lastError = appContext.getString(R.string.err_auth)) }
            } catch (e: Exception) {
                update { it.copy(busy = false, lastError = e.message ?: "HTTP error") }
            }
        }
    }

    fun start(username: String) = runAction {
        if (username.isNotBlank()) prefs.lastUser = username
        api.start(username)
    }

    fun stop() = runAction { api.stop() }

    fun mute(muted: Boolean) = runAction { api.mute(muted) }

    fun pause(paused: Boolean) = runAction { api.pause(paused) }

    fun saveConfig(patch: JSONObject) = runAction {
        api.saveConfig(patch)
        loadConfig(true)
    }

    fun testComment(user: String, text: String) = runAction { api.testComment(user, text) }

    // ─────────── الصوت والتشخيص (ترجع نتائج للشاشة) ───────────

    suspend fun warmup(): String {
        val r = api.warmup()
        return r.optString("message", r.optString("status", "ok"))
    }

    suspend fun tts(text: String): ByteArray = api.tts(text)

    suspend fun uploadSample(wav: ByteArray): String {
        val r = api.uploadSample(wav)
        val dur = r.optDouble("duration_sec", 0.0)
        return if (dur > 0) "${r.optString("status", "ok")} · ${dur.toInt()}s" else r.optString("status", "ok")
    }

    suspend fun tiktokTest(username: String): List<String> {
        val steps = api.tiktokTest(username).optJSONArray("steps") ?: return emptyList()
        return (0 until steps.length()).map { i ->
            val o = steps.optJSONObject(i) ?: return@map ""
            val mark = if (o.optBoolean("ok", false)) "✅" else "❌"
            "$mark ${o.optString("name", "")}: ${o.optString("detail", "")}"
        }.filter { it.isNotEmpty() }
    }

    suspend fun brainTest(): String {
        val r = api.brainTest()
        val err = r.optString("error", "")
        if (err.isNotEmpty()) return "❌ $err"
        val keys = r.optJSONObject("keys")
        val keysLine = if (keys != null) {
            "مفاتيح: Groq ${keys.optInt("groq_ready")}/${keys.optInt("groq_keys")} · Gemini ${keys.optInt("gemini_ready")}/${keys.optInt("gemini_keys")}"
        } else ""
        return listOf(
            "العقل: ${r.optString("provider", "?")} — ${r.optInt("ms", 0)}ms",
            "«${r.optString("reply", "")}»",
            r.optString("note", ""),
            keysLine
        ).filter { it.isNotEmpty() }
    }

    suspend fun logs(): List<String> = api.logs()

    // ─────────── التدفق الحي ───────────

    fun clearFeed() {
        _feed.value = emptyList()
    }

    private fun addFeed(items: List<FeedItem>, prepend: Boolean = false) {
        if (items.isEmpty()) return
        val current = _feed.value
        val merged = if (prepend) items + current else current + items
        _feed.value = if (merged.size > MAX_FEED) merged.takeLast(MAX_FEED) else merged
    }

    private fun onSocketMessage(json: JSONObject) {
        when (json.optString("topic")) {
            "state" -> {
                val data = json.optJSONObject("data") ?: return
                val s = AgentState.from(data)
                update { it.copy(agent = s, serverOnline = true, connecting = false) }
            }

            "stats" -> {
                val d = json.optJSONObject("data") ?: return
                update {
                    it.copy(
                        agent = it.agent.copy(
                            running = d.optBoolean("running", it.agent.running),
                            muted = d.optBoolean("muted", it.agent.muted),
                            paused = d.optBoolean("paused", it.agent.paused),
                            connected = d.optBoolean("connected", it.agent.connected),
                            events = d.optInt("events", it.agent.events),
                            replies = d.optInt("replies", it.agent.replies),
                            spoken = d.optInt("spoken", it.agent.spoken),
                            blocked = d.optInt("blocked", it.agent.blocked),
                            queue = d.optInt("queue", it.agent.queue),
                            likes = d.optLong("likes", it.agent.likes)
                        )
                    )
                }
            }

            "feed" -> {
                val d = json.optJSONObject("data") ?: return
                addFeed(listOf(FeedItem.from(d)))
            }

            "feed_backlog" -> {
                val arr = json.optJSONArray("data") ?: return
                addFeed(FeedItem.fromArray(arr), prepend = true)
            }

            "log" -> {
                val d = json.optJSONObject("data") ?: return
                val text = d.optString("msg", "")
                if (text.isEmpty()) return
                val wrapped = JSONObject()
                    .put("kind", "system")
                    .put("ts", System.currentTimeMillis())
                    .put("payload", JSONObject().put("text", text))
                addFeed(listOf(FeedItem.from(wrapped)))
            }
        }
    }

    companion object {
        private const val MAX_FEED = 200
    }
}
