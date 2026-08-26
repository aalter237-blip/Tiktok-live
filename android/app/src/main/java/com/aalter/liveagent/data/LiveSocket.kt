package com.aalter.liveagent.data

import android.os.Handler
import android.os.Looper
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * الاتصال اللحظي بالخادم (/ws) مع إعادة اتصال تلقائية — نفس بروتوكول لوحة التحكم.
 * المواضيع: state | stats | feed | feed_backlog | log | hello
 */
class LiveSocket(
    private val api: Api,
    private val onMessage: (JSONObject) -> Unit,
    private val onStatus: (Boolean) -> Unit
) {
    private val client = OkHttpClient.Builder()
        .pingInterval(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private val handler = Handler(Looper.getMainLooper())
    private var socket: WebSocket? = null
    private var retryMs = 1500L
    private var stopped = true

    fun connect() {
        val url = api.wsUrl()
        if (url.isEmpty()) return
        stopped = false
        runCatching { socket?.cancel() }
        val request = Request.Builder().url(url).build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                retryMs = 1500L
                onStatus(true)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    onMessage(JSONObject(text))
                } catch (e: Exception) {
                    // رسالة ليست JSON — نتجاهلها ولا نقطع الاتصال
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                onStatus(false)
                scheduleRetry()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                onStatus(false)
                scheduleRetry()
            }
        })
    }

    private fun scheduleRetry() {
        if (stopped) return
        handler.postDelayed({ if (!stopped) connect() }, retryMs)
        retryMs = (retryMs * 2).coerceAtMost(10_000L)
    }

    fun disconnect() {
        stopped = true
        handler.removeCallbacksAndMessages(null)
        runCatching { socket?.close(1000, null) }
        socket = null
    }
}
