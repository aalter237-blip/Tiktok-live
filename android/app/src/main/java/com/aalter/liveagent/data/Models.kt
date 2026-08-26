package com.aalter.liveagent.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

/** مطلوب رمز دخول (DASHBOARD_PIN) على الخادم */
class AuthRequiredException : Exception("auth_required")

/** أي خطأ يرجعه الخادم */
class ApiError(message: String) : Exception(message)

/** خادم وجدناه بالاكتشاف التلقائي على الواي فاي */
data class ServerInfo(val url: String, val name: String, val pinRequired: Boolean)

/**
 * حالة الوكيل — تقرأ من /api/mobile/summary (الشكل المضغوط)
 * أو من موضوع «state» عبر WebSocket (الشكل الكامل المتداخل).
 */
data class AgentState(
    val running: Boolean = false,
    val muted: Boolean = false,
    val paused: Boolean = false,
    val connected: Boolean = false,
    val username: String = "",
    val brainProvider: String = "unknown",
    val voiceOnline: Boolean = false,
    val voiceEngine: String = "xtts",
    val voiceError: String = "",
    val events: Int = 0,
    val replies: Int = 0,
    val spoken: Int = 0,
    val blocked: Int = 0,
    val queue: Int = 0,
    val likes: Long = 0,
    val authRequired: Boolean = false,
    val authorized: Boolean = true
) {
    companion object {
        fun from(json: JSONObject): AgentState {
            val tiktok = json.optJSONObject("tiktok")
            val voice = json.optJSONObject("voice")
            val brain = json.optJSONObject("brain")
            val stats = json.optJSONObject("stats")
            return AgentState(
                running = json.optBoolean("running", false),
                muted = json.optBoolean("muted", false),
                paused = json.optBoolean("paused", false),
                connected = tiktok?.optBoolean("connected") ?: json.optBoolean("connected", false),
                username = tiktok?.optString("username", "") ?: json.optString("username", ""),
                brainProvider = brain?.optString("provider", "unknown") ?: json.optString("brain_provider", "unknown"),
                voiceOnline = voice?.optBoolean("online") ?: json.optBoolean("voice_online", false),
                voiceEngine = voice?.optString("engine", "") ?: json.optString("voice_engine", "xtts"),
                voiceError = voice?.optString("error", "") ?: json.optString("voice_error", ""),
                events = stats?.optInt("events") ?: json.optInt("events", 0),
                replies = stats?.optInt("replies") ?: json.optInt("replies", 0),
                spoken = stats?.optInt("spoken") ?: json.optInt("spoken", 0),
                blocked = stats?.optInt("blocked") ?: json.optInt("blocked", 0),
                queue = json.optInt("queue", 0),
                likes = json.optLong("likes", 0L),
                authRequired = json.optBoolean("auth_required", false),
                authorized = json.optBoolean("authorized", true)
            )
        }
    }
}

/** سطر واحد في التدفق الحي */
data class FeedItem(
    val id: Long,
    val kind: String,
    val who: String,
    val text: String,
    val meta: String,
    val ts: Long
) {
    val emoji: String
        get() = when (kind) {
            "chat" -> "💬"
            "gift" -> "🎁"
            "follow" -> "➕"
            "join" -> "🚪"
            "like" -> "❤️"
            "share" -> "🔄"
            "reply" -> "🎙️"
            "blocked" -> "🛡️"
            "skipped" -> "⏭️"
            "merged" -> "🔁"
            else -> "ℹ️"
        }

    companion object {
        private val counter = AtomicLong(0)

        fun from(json: JSONObject): FeedItem {
            val payload = json.optJSONObject("payload") ?: JSONObject()
            val kind = json.optString("kind", "system")
            val who = payload.optString("user", "")
            val repeat = payload.optInt("repeat", 1)
            val text = when (kind) {
                "chat" -> payload.optString("text", "")
                "gift" -> {
                    val name = payload.optString("giftName", "هدية")
                    if (repeat > 1) "أرسل $name ×$repeat" else "أرسل $name"
                }
                "follow" -> "صار متابعاً جديداً"
                "join" -> if (payload.has("viewers")) "دخل البث (${payload.optInt("viewers")} 👁)" else "دخل البث"
                "like" -> "أرسل ${payload.optInt("count", 1)} ❤️"
                "share" -> "شارك البث"
                "reply" -> "«" + payload.optString("utterance", payload.optString("reply", "")) + "»"
                "blocked", "skipped", "merged" -> {
                    val t = payload.optString("text", "")
                    val r = payload.optString("reason", "")
                    if (t.isEmpty()) r else "$t — $r"
                }
                else -> payload.optString("text", payload.optString("reply", ""))
            }
            val meta = when (kind) {
                "reply" -> {
                    val provider = payload.optString("provider", "")
                    val ms = payload.optInt("ms", 0)
                    val spoken = when {
                        payload.optBoolean("muted", false) -> "مكتوم"
                        payload.has("spoken") && !payload.optBoolean("spoken", true) -> "لم يُنطق"
                        else -> ""
                    }
                    listOf(provider, "${ms}ms", spoken).filter { it.isNotEmpty() }.joinToString(" · ")
                }
                "gift" -> if (payload.optInt("diamonds", 0) > 0) "${payload.optInt("diamonds")} 💎" else ""
                else -> ""
            }
            return FeedItem(
                id = counter.incrementAndGet(),
                kind = kind,
                who = who,
                text = text,
                meta = meta,
                ts = json.optLong("ts", System.currentTimeMillis())
            )
        }

        fun fromArray(arr: JSONArray): List<FeedItem> {
            val out = ArrayList<FeedItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(from(o))
            }
            return out
        }
    }
}
