package com.aalter.liveagent.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

/**
 * اكتشاف تلقائي: نبثّ حزمة UDP على المنفذ 8790 والخادم على الكمبيوتر يجيب بعنوانه
 * (src/dashboard/discovery.js) — فيكفي ضغطة بدل كتابة IP الكمبيوتر.
 */
object Discovery {

    const val PORT = 8790
    private const val MAGIC = "TIKTOK-LIVE-AGENT?"

    suspend fun find(timeoutMs: Long = 2500L): List<ServerInfo> = withContext(Dispatchers.IO) {
        val found = LinkedHashMap<String, ServerInfo>()
        try {
            val socket = DatagramSocket(null)
            socket.reuseAddress = true
            socket.broadcast = true
            socket.soTimeout = 500

            val payload = MAGIC.toByteArray()
            val packet = DatagramPacket(payload, payload.size, InetAddress.getByName("255.255.255.255"), PORT)
            socket.send(packet)

            val buf = ByteArray(4096)
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                try {
                    val reply = DatagramPacket(buf, buf.size)
                    socket.receive(reply)
                    val json = JSONObject(String(reply.data, 0, reply.length, Charsets.UTF_8))
                    val urls = json.optJSONArray("urls")
                    val first = json.optString("url", "").ifEmpty { urls?.optString(0, "") ?: "" }
                    if (first.isNotEmpty()) {
                        found[first] = ServerInfo(
                            url = first,
                            name = json.optString("name", ""),
                            pinRequired = json.optBoolean("pin_required", false)
                        )
                    }
                } catch (e: SocketTimeoutException) {
                    // لا رد بعد — نعيد البث مرة أخرى حتى تنتهي المهلة
                    runCatching { socket.send(packet) }
                }
            }
            socket.close()
        } catch (e: Exception) {
            // الواي فاي مقفل أو البث ممنوع — نرجع ما جمعناه
        }
        found.values.toList()
    }
}
