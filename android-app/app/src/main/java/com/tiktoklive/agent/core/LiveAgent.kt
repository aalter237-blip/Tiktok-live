package com.tiktoklive.agent.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.tiktoklive.agent.brain.Brain
import com.tiktoklive.agent.tiktok.LiveEvent
import com.tiktoklive.agent.tiktok.TikTokLiveClient
import com.tiktoklive.agent.tts.Speaker
import com.tiktoklive.agent.ui.FeedItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * الوكيل — قلب النظام على الهاتف، مطابق لمنطق نسخة الويب (src/agent.js):
 * يسمع الشات ← يفلتر ← يرتب في طابور ← يولّد الرد ← يعرضه وينطقه من السماعة،
 * مع التبريد والحد الأقصى والإفصاح الذكي. لا كمبيوتر ولا خوادم محلية.
 */
class LiveAgent(
    context: Context,
    private val settings: AppSettings,
    private val ui: UiCallback
) : TikTokLiveClient.Listener {

    enum class ConnState { IDLE, CONNECTING, CONNECTED, ERROR }

    data class Stats(
        val viewers: Long,
        val likes: Long,
        val replies: Int,
        val queueLen: Int,
        val events: Int,
        val blocked: Int
    )

    interface UiCallback {
        fun onFeedItem(item: FeedItem)
        fun onStats(stats: Stats)
        fun onConnectionState(state: ConnState, detail: String)
    }

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val speaker = Speaker(context)
    private val brain = Brain(settings)
    private val queue = ReplyQueue(settings)
    private var client: TikTokLiveClient? = null

    var running = false
        private set
    var paused = false
        private set

    val ttsMuted: Boolean get() = speaker.muted

    private var username = ""
    private var announced = false

    // إحصاءات
    private var statsEvents = 0
    private var statsBlocked = 0
    private var statsReplies = 0
    private var statsSpoken = 0
    private var likesTotal = 0L
    private var viewers = 0L
    private var lastReplyAt = 0L
    private var nextLikeMilestone = 0
    private var joinCounter = 0
    private val replyTimestamps = ArrayList<Long>()
    private val perUserLastReply = HashMap<String, Long>()
    private val history = ArrayList<Brain.HistoryEntry>()
    private var processing = false
    private var workerJob: Job? = null

    init {
        queue.listener = object : ReplyQueue.QueueListener {
            override fun onMerged(item: QueueItem) {
                feed(FeedItem.Kind.SKIPPED, "${item.user}: سؤال مكرر — سبق الجواب عليه")
            }
            override fun onDropped(item: QueueItem) {
                feed(FeedItem.Kind.SKIPPED, "${item.user}: الطابور ممتلئ")
            }
        }

        speaker.listener = object : Speaker.SpeakerListener {
            override fun onEngineReady(arabicSupported: Boolean) {
                main.post {
                    if (arabicSupported) {
                        feed(FeedItem.Kind.SYSTEM, "محرك نطق النظام جاهز بالعربية ✅ الصوت يخرج من سماعة الهاتف")
                    } else {
                        feed(FeedItem.Kind.SYSTEM, "⚠️ محرك نطق النظام لا يدعم العربية — ثبّت بيانات صوت عربي من إعدادات الهاتف")
                    }
                }
            }
            override fun onEngineFailed(message: String) {
                main.post { feed(FeedItem.Kind.ERROR, message) }
            }
        }
    }

    // ═══════════════════ التحكم ═══════════════════

    fun start(username: String) {
        if (running) return
        this.username = username
        settings.lastUsername = username
        running = true
        paused = false
        announced = false

        statsEvents = 0; statsBlocked = 0; statsReplies = 0; statsSpoken = 0
        likesTotal = 0; viewers = 0; lastReplyAt = 0; nextLikeMilestone = 0; joinCounter = 0
        replyTimestamps.clear(); perUserLastReply.clear(); history.clear()
        queue.clear()

        client = TikTokLiveClient(username, this) { msg ->
            main.post { feed(FeedItem.Kind.SYSTEM, msg) }
        }
        client?.start()
        startWorker()

        feed(FeedItem.Kind.SYSTEM, "بدأ الوكيل — يقرأ الشات ويعرض الردود وينطقها من سماعة الهاتف مباشرة")
        emitStats()
    }

    fun stop() {
        if (!running && client == null) return
        running = false
        client?.stop()
        client = null
        workerJob?.cancel()
        workerJob = null
        queue.clear()
        speaker.stop()
        ui.onConnectionState(ConnState.IDLE, "")
        feed(FeedItem.Kind.SYSTEM, "تم إيقاف الوكيل")
    }

    fun setPaused(p: Boolean) {
        paused = p
        feed(FeedItem.Kind.SYSTEM, if (p) "إيقاف مؤقت — لا ردود جديدة" else "استئناف العمل")
    }

    fun setTtsMuted(m: Boolean) {
        speaker.muted = m
        if (m) speaker.stop()
        feed(FeedItem.Kind.SYSTEM, if (m) "تم كتم النطق — الردود نصية فقط" else "النطق يعمل من السماعة")
    }

    fun speakTest(text: String) {
        if (!speaker.ready) {
            feed(FeedItem.Kind.ERROR, "محرك النطق غير جاهز بعد — انتظر لحظة")
            return
        }
        val wasMuted = speaker.muted
        speaker.muted = false
        speaker.say(text)
        speaker.muted = wasMuted
        feed(FeedItem.Kind.SYSTEM, "🔊 تجربة الصوت: $text")
    }

    fun destroy() {
        stop()
        scope.cancel()
        speaker.shutdown()
    }

    // ═══════════════════ استقبال أحداث اللايف ═══════════════════

    // ملاحظة: استرجاعات العميل تصل من خيوط الشبكة — ننقلها كلها للخيط الرئيسي
    override fun onConnecting() {
        main.post { ui.onConnectionState(ConnState.CONNECTING, username) }
    }

    override fun onConnected(roomId: String) {
        main.post {
            ui.onConnectionState(ConnState.CONNECTED, username)
            feed(FeedItem.Kind.SYSTEM, "تم الاتصال بالبث المباشر ✅ الغرفة $roomId")
            // الإفصاح عند البدء — شفافية مع الجمهور (سياسات تيك توك)
            if (!announced && settings.announceOnStart && settings.aiDisclosure.isNotBlank()) {
                announced = true
                feed(FeedItem.Kind.SYSTEM, "إفصاح بدء الجلسة: ${settings.aiDisclosure}")
                speaker.say(settings.aiDisclosure)
            }
        }
    }

    override fun onDisconnected(reason: String) {
        main.post {
            ui.onConnectionState(ConnState.CONNECTING, username)
            feed(FeedItem.Kind.SYSTEM, "انقطاع: $reason — إعادة المحاولة تلقائياً")
        }
    }

    override fun onError(message: String) {
        main.post {
            ui.onConnectionState(ConnState.ERROR, message)
            feed(FeedItem.Kind.ERROR, message)
        }
    }

    override fun onLiveEvent(event: LiveEvent) {
        main.post { handleEvent(event) }
    }

    private fun handleEvent(event: LiveEvent) {
        statsEvents++
        when (event) {
            is LiveEvent.Chat -> {
                feed(FeedItem.Kind.CHAT, "${event.user}: ${event.text}")
                if (!running || paused) return
                val verdict = Filters.checkComment(event.text, settings, perUserLastReply, event.userId)
                if (!verdict.ok) {
                    statsBlocked++
                    feed(FeedItem.Kind.BLOCKED, "${event.user}: ${event.text} — (${verdict.reason})")
                    emitStats()
                    return
                }
                enqueue(
                    QueueItem(
                        type = QueueItem.Type.CHAT,
                        user = event.user,
                        userId = event.userId,
                        text = event.text,
                        dedupeKey = Filters.dedupeKey(event.text)
                    )
                )
            }

            is LiveEvent.Gift -> {
                val diamonds = if (event.diamonds > 0) " 💎${event.diamonds}" else ""
                val repeat = if (event.repeat > 1) " ×${event.repeat}" else ""
                feed(FeedItem.Kind.GIFT, "${event.user} أرسل ${event.giftName}$repeat$diamonds")
                if (settings.thankGifts) {
                    enqueue(
                        QueueItem(
                            type = QueueItem.Type.GIFT,
                            user = event.user,
                            userId = event.userId,
                            giftName = event.giftName,
                            repeat = event.repeat
                        )
                    )
                }
            }

            is LiveEvent.Follow -> {
                feed(FeedItem.Kind.FOLLOW, "${event.user} تابعك الآن")
                if (settings.thankFollows) enqueue(QueueItem(QueueItem.Type.FOLLOW, event.user))
            }

            is LiveEvent.Share -> {
                feed(FeedItem.Kind.SHARE, "${event.user} شارك البث")
            }

            is LiveEvent.Join -> {
                feed(FeedItem.Kind.JOIN, "${event.user} دخل البث")
                if (settings.welcomeJoins) {
                    joinCounter++
                    if (joinCounter % settings.welcomeEveryNJoins == 1) {
                        enqueue(QueueItem(QueueItem.Type.JOIN, event.user))
                    }
                }
            }

            is LiveEvent.Like -> {
                likesTotal += event.count
                if (event.total > likesTotal) likesTotal = event.total
                if (settings.thankLikes && likesTotal >= settings.likeMilestone.toLong() * (nextLikeMilestone + 1)) {
                    nextLikeMilestone++
                    enqueue(QueueItem(QueueItem.Type.LIKE, event.user))
                }
                emitStats()
            }

            is LiveEvent.Viewers -> {
                viewers = event.count
                emitStats()
            }

            is LiveEvent.Subscribed -> {
                feed(FeedItem.Kind.SYSTEM, "${event.user} اشترك في البث")
            }

            is LiveEvent.Emote -> {
                feed(FeedItem.Kind.CHAT, "${event.user}: [إيموجي]")
            }

            is LiveEvent.StreamEnded -> {
                feed(FeedItem.Kind.SYSTEM, "انتهى البث المباشر — سيواصل الوكيل المحاولة لو عاد البث")
            }
        }
    }

    private fun enqueue(item: QueueItem) {
        if (!running) return
        queue.push(item)
        emitStats()
    }

    // ═══════════════════ عامل الطابور ═══════════════════

    private fun startWorker() {
        workerJob?.cancel()
        workerJob = scope.launch {
            while (isActive) {
                tick()
                delay(300)
            }
        }
    }

    private suspend fun tick() {
        if (processing || paused || !running) return
        if (queue.length == 0) return

        val now = System.currentTimeMillis()
        val cooldownMs = settings.cooldownSec * 1000L
        if (now - lastReplyAt < cooldownMs) return

        val cutoff = now - 60000L
        replyTimestamps.removeAll { it < cutoff }
        if (replyTimestamps.size >= settings.maxRepliesPerMin) return

        val item = queue.pop() ?: return
        processing = true
        try {
            processItem(item)
        } catch (e: Exception) {
            feed(FeedItem.Kind.ERROR, "خطأ معالجة: ${e.message}")
        } finally {
            processing = false
        }
        emitStats()
    }

    private suspend fun processItem(item: QueueItem) {
        // 1) العقل يولّد الرد
        val result = brain.generate(item, history.takeLast(8))
        val reply = result.reply
        if (reply.isNullOrEmpty()) {
            feed(FeedItem.Kind.SKIPPED, "${item.user}: قرر العقل الصمت (طبيعي)")
            return
        }

        // 2) تركيب الجملة المنطوقة: «أحمد يسأل: كم السعر؟» + الرد
        val utterance = composeUtterance(item, reply)

        // 3) العرض + النطق من سماعة الهاتف
        if (speaker.muted) {
            feed(FeedItem.Kind.REPLY, "${item.user} ← $reply [${result.provider}] (مكتوم)")
        } else {
            speaker.say(utterance)
            statsSpoken++
            feed(FeedItem.Kind.REPLY, "${item.user} ← $reply [${result.provider}]")
        }

        // 4) الحالة والإحصاءات
        val now = System.currentTimeMillis()
        statsReplies++
        lastReplyAt = now
        replyTimestamps.add(now)
        queue.markAnswered(item)
        if (item.userId.isNotEmpty()) perUserLastReply[item.userId] = now
        if (item.type == QueueItem.Type.CHAT) {
            history.add(Brain.HistoryEntry(item.user, item.text, reply))
            if (history.size > 30) history.removeAt(0)
        }

        // 5) الإفصاح الدوري أن هناك مساعد ذكي
        val every = settings.discloseEveryNReplies
        if (every > 0 && statsReplies % every == 0 && !speaker.muted && settings.aiDisclosure.isNotBlank()) {
            speaker.say(settings.aiDisclosure)
            feed(FeedItem.Kind.SYSTEM, "تذكير إفصاح تلقائي (كل $every رد)")
        }
    }

    private fun composeUtterance(item: QueueItem, reply: String): String {
        if (item.type != QueueItem.Type.CHAT) return reply
        val isQuestion = item.text.contains('؟') || item.text.contains('?')
        var prefix = ""
        if (settings.readName && item.user.isNotBlank()) {
            prefix = "${item.user} ${if (isQuestion) "يسأل" else "يقول"}: "
        }
        val comment = if (settings.readComment) {
            item.text.replace(Regex("\\s*[.؟?!…]+$"), "") + ". "
        } else ""
        return "$prefix$comment$reply"
    }

    // ═══════════════════ البث للواجهة ═══════════════════

    private fun feed(kind: FeedItem.Kind, text: String) {
        ui.onFeedItem(FeedItem(System.currentTimeMillis(), kind, text))
    }

    private fun emitStats() {
        ui.onStats(
            Stats(
                viewers = viewers,
                likes = likesTotal,
                replies = statsReplies,
                queueLen = queue.length,
                events = statsEvents,
                blocked = statsBlocked
            )
        )
    }
}
