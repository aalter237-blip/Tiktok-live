package com.tiktoklive.agent.brain

import com.tiktoklive.agent.core.AppSettings
import com.tiktoklive.agent.core.QueueItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * العقل — سلسلة مزودين مطابقة لنسخة الويب (src/brain/index.js):
 * Groq (مجاني وسريع) → Gemini (مجاني) → قواعد عربية محلية لا تفشل أبداً.
 * الأحداث غير التعليقية تُرد بقوالب جاهزة بدون أي نموذج.
 */
class Brain(private val settings: AppSettings) {

    data class HistoryEntry(val user: String, val comment: String, val reply: String)

    data class Result(val reply: String?, val provider: String)

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private var groqPool: KeyPool? = null
    private var geminiPool: KeyPool? = null
    private var poolsLoadedFor: String = ""

    var activeProvider: String = "rules"
        private set

    private fun ensurePools() {
        // نعيد بناء المجمعات لو تغيرت المفاتيح من الإعدادات
        val fingerprint = settings.groqKeys.joinToString(",") + "|" + settings.geminiKeys.joinToString(",")
        if (fingerprint == poolsLoadedFor) return
        groqPool = KeyPool(settings.groqKeys, "Groq")
        geminiPool = KeyPool(settings.geminiKeys, "Gemini")
        poolsLoadedFor = fingerprint
    }

    /** توليد رد نصي لأي عنصر في الطابور */
    suspend fun generate(item: QueueItem, history: List<HistoryEntry>): Result {
        ensurePools()

        // أحداث اللايف: قوالب سريعة — لا تستهلك أي حصة
        if (item.type != QueueItem.Type.CHAT) {
            return Result(Rules.generateEventReply(item), "templates")
        }

        val groq = groqPool
        if (groq != null && groq.size > 0) {
            try {
                val reply = generateWithOpenAiCompatible(
                    url = "https://api.groq.com/openai/v1/chat/completions",
                    model = "llama-3.3-70b-versatile",
                    item = item,
                    history = history,
                    pool = groq,
                    providerName = "Groq"
                )
                activeProvider = "groq"
                return Result(clamp(reply), "groq")
            } catch (e: Exception) {
                // ننتقل للمزوّد التالي
            }
        }

        val gemini = geminiPool
        if (gemini != null && gemini.size > 0) {
            try {
                val reply = generateWithOpenAiCompatible(
                    url = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
                    model = "gemini-2.5-flash",
                    item = item,
                    history = history,
                    pool = gemini,
                    providerName = "Gemini"
                )
                activeProvider = "gemini"
                return Result(clamp(reply), "gemini")
            } catch (e: Exception) {
                // نقع على القواعد
            }
        }

        activeProvider = "rules"
        return Result(Rules.generateRulesReply(item.text, settings), "rules")
    }

    /**
     * نداء واحد بمجمّع مفاتيح — يجرب حتى 4 مفاتيح، والمفتاح الذي يصل حدّه يبرد فوراً.
     * الواجهات: Groq و Gemini كلاهما متوافق مع OpenAI chat/completions.
     */
    private suspend fun generateWithOpenAiCompatible(
        url: String,
        model: String,
        item: QueueItem,
        history: List<HistoryEntry>,
        pool: KeyPool,
        providerName: String
    ): String {
        val maxTries = minOf(pool.size, 4)
        var lastErr: String? = null

        repeat(maxTries) {
            val entry = pool.pick() ?: return@repeat
            try {
                val reply = callOpenAiCompatible(url, model, entry.key, item, history)
                pool.reportSuccess(entry)
                return reply
            } catch (e: ApiException) {
                lastErr = e.message
                pool.reportFailure(entry, e.status, e.body ?: "")
            } catch (e: Exception) {
                lastErr = e.message
                pool.reportFailure(entry, 0, e.message ?: "")
            }
        }

        throw Exception(
            lastErr?.let { "$providerName فشل: $it" }
                ?: "كل مفاتيح $providerName في تبريد الآن (وصلت حدودها)"
        )
    }

    private class ApiException(val status: Int, val body: String?, message: String) : Exception(message)

    private suspend fun callOpenAiCompatible(
        url: String,
        model: String,
        apiKey: String,
        item: QueueItem,
        history: List<HistoryEntry>
    ): String = withContext(Dispatchers.IO) {

        val userContent = "[${item.user}] كتب في الشات: ${item.text}"

        val messages = JSONArray()
        messages.put(JSONObject().put("role", "system").put("content", buildSystemPrompt()))
        for (h in history) {
            messages.put(JSONObject().put("role", "assistant").put("content", h.reply))
        }
        messages.put(JSONObject().put("role", "user").put("content", userContent))

        val body = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("temperature", 0.7)
            .put("max_tokens", 120)

        val request = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer $apiKey")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

        http.newCall(request).execute().use { response ->
            val text = response.body?.string() ?: ""
            if (!response.isSuccessful) {
                throw ApiException(response.code, text, "$model رد بكود ${response.code}")
            }
            val json = JSONObject(text)
            var reply = json.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                ?.trim() ?: ""

            // تنظيف الرد من رموز التنسيق وعلامات الاقتباس
            reply = reply.replace(Regex("[*_#`~]"), "")
            reply = Regex("^[\"«»「」]|[\"«»「」]$").replace(reply, "").trim()

            if (reply.isEmpty()) throw ApiException(0, null, "رد فارغ")
            reply
        }
    }

    /** نفس تعليمات النظام في نسخة الويب — شخصية الوكيل وسياق المتجر */
    private fun buildSystemPrompt(): String {
        val seller = settings.sellerName.ifBlank { "صاحب البث" }
        return """
أنت مساعد صوتي ذكي يعمل الآن خلال بث مباشر حقيقي على تيك توك، بقالة تبيع أونلاين.
- اسمك: ${settings.agentName}
- لهجتك: ${settings.dialect}
- شخصيتك: ${settings.persona}
- صاحب البث اسمه: $seller
- المنتج: ${settings.productName} — السعر: ${settings.productPrice} — الرابط/مكان الطلب: ${settings.productLink} — ملاحظات: ${settings.productNotes}

قواعد صارمة:
1. ردك سينطق صوتياً على الهواء مباشرة، فاجعله جملة أو جملتين فقط وبحد أقصى ${settings.replyMaxChars} حرف.
2. اكتب كما ينطق الناس: بدون إيموجي، بدون نجوم أو رموز، والأرقام اكتبها بالكلمات.
3. لا تخترع أي معلومة غير موجودة أعلاه. إذا السؤال خارج ما تعرفه، وجّه الشخص ليسأل $seller.
4. إذا سألك أحد هل أنت إنسان أو بوت، صرّح بوضوح وبدون تردد أنك مساعد ذكي.
5. مزح خفيف مسموح، إهانة أو تجريح ممنوع نهائياً.
6. لا تكرر نفس الرد حرفياً إن سُئل نفس السؤال، نوّع الصياغة.
7. لا تذكر أبداً أنك نسخت صوت أحد أو تقلد شخصاً.
""".trim()
    }

    /** قص الرد على الحد الأقصى مع قطع عند فراغ */
    private fun clamp(reply: String?): String? {
        if (reply.isNullOrEmpty()) return reply
        val max = settings.replyMaxChars
        if (reply.length <= max) return reply
        return reply.take(max - 1).replace(Regex("\\s+\\S*$"), "") + "…"
    }
}
