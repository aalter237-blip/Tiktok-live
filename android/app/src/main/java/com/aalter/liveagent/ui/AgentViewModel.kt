package com.aalter.liveagent.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aalter.liveagent.AppContainer
import com.aalter.liveagent.data.AgentState
import com.aalter.liveagent.data.FeedItem
import com.aalter.liveagent.data.ServerInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** وسيط الشاشات: يغلّف المخزن ويحوّل الأخطاء لرسائل عربية جاهزة للعرض */
class AgentViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = AppContainer.repository(app)

    val ui = repo.ui
    val feed = repo.feed

    private val _discovering = MutableStateFlow(false)
    val discovering: StateFlow<Boolean> = _discovering.asStateFlow()

    private val _foundServers = MutableStateFlow<List<ServerInfo>>(emptyList())
    val foundServers: StateFlow<List<ServerInfo>> = _foundServers.asStateFlow()

    private val _recording = MutableStateFlow(false)
    val recording: StateFlow<Boolean> = _recording.asStateFlow()

    private val _sampleReady = MutableStateFlow(false)
    val sampleReady: StateFlow<Boolean> = _sampleReady.asStateFlow()

    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing.asStateFlow()

    private val _diagLines = MutableStateFlow<List<String>>(emptyList())
    val diagLines: StateFlow<List<String>> = _diagLines.asStateFlow()

    private val _diagBusy = MutableStateFlow(false)
    val diagBusy: StateFlow<Boolean> = _diagBusy.asStateFlow()

    val savedUrl: String get() = repo.prefs.serverUrl
    val savedUser: String get() = repo.prefs.lastUser
    val keepAlive: Boolean get() = repo.prefs.keepAlive

    fun setKeepAlive(value: Boolean) {
        repo.prefs.keepAlive = value
    }

    /** التدفق معكوس: الأحدث فوق (مثل لوحة التحكم) */
    val feedNewestFirst: StateFlow<List<FeedItem>> = feed
        .map { it.asReversed() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ─────────── الخادم ───────────

    fun connect(url: String, pin: String, onResult: (Boolean, String) -> Unit) {
        repo.setServer(url)
        if (pin.isNotBlank()) {
            repo.login(pin, onResult)
        } else {
            repo.connect()
            onResult(true, "")
        }
    }

    fun disconnect() = repo.disconnect()

    fun logout() = repo.logout()

    fun discover() {
        if (_discovering.value) return
        _discovering.value = true
        _foundServers.value = emptyList()
        viewModelScope.launch {
            val found = repo.discover()
            _foundServers.value = found
            _discovering.value = false
        }
    }

    fun pickServer(info: ServerInfo) {
        repo.setServer(info.url)
        repo.connect()
        repo.refresh()
    }

    fun refresh() = repo.refresh()

    // ─────────── التحكم ───────────

    fun start(username: String) = repo.start(username)
    fun stop() = repo.stop()
    fun toggleMute(state: AgentState) = repo.mute(!state.muted)
    fun togglePause(state: AgentState) = repo.pause(!state.paused)
    fun saveConfig(patch: org.json.JSONObject) = repo.saveConfig(patch)
    fun loadConfig(force: Boolean) = repo.loadConfig(force)
    fun testComment(user: String, text: String) = repo.testComment(user, text)

    // ─────────── الصوت والتشخيص ───────────

    fun warmup() {
        _diagBusy.value = true
        viewModelScope.launch {
            val line = try {
                "🔥 ${repo.warmup()}"
            } catch (e: Exception) {
                "❌ ${e.message}"
            }
            _diagLines.value = listOf(line) + _diagLines.value
            _diagBusy.value = false
        }
    }

    fun uploadSample(wav: ByteArray) {
        _diagBusy.value = true
        viewModelScope.launch {
            val line = try {
                "✅ ${repo.uploadSample(wav)}"
            } catch (e: Exception) {
                "❌ ${e.message}"
            }
            _diagLines.value = listOf(line) + _diagLines.value
            _diagBusy.value = false
            repo.refresh()
        }
    }

    fun tiktokTest(username: String) {
        _diagBusy.value = true
        viewModelScope.launch {
            val lines = try {
                repo.tiktokTest(username)
            } catch (e: Exception) {
                listOf("❌ ${e.message}")
            }
            _diagLines.value = lines + _diagLines.value
            _diagBusy.value = false
        }
    }

    fun brainTest() {
        _diagBusy.value = true
        viewModelScope.launch {
            val lines = try {
                repo.brainTest().split("\n")
            } catch (e: Exception) {
                listOf("❌ ${e.message}")
            }
            _diagLines.value = lines + _diagLines.value
            _diagBusy.value = false
        }
    }

    fun loadLogs() {
        _diagBusy.value = true
        viewModelScope.launch {
            val lines = try {
                repo.logs()
            } catch (e: Exception) {
                listOf("❌ ${e.message}")
            }
            _diagLines.value = lines
            _diagBusy.value = false
        }
    }

    fun clearDiag() {
        _diagLines.value = emptyList()
    }

    fun clearFeed() = repo.clearFeed()

    fun setMessage(msg: String) = repo.setMessage(msg)

    fun setRecording(value: Boolean) {
        _recording.value = value
    }

    fun setSampleReady(value: Boolean) {
        _sampleReady.value = value
    }

    fun setPlaying(value: Boolean) {
        _playing.value = value
    }

    suspend fun tts(text: String): ByteArray? = try {
        repo.tts(text)
    } catch (e: Exception) {
        setMessage("❌ ${e.message}")
        null
    }

    override fun onCleared() {
        super.onCleared()
        // المخزن يبقى حيّاً مع AppContainer — الخدمة الأمامية تحتاجه
    }
}
