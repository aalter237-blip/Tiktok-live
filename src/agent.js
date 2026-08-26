/**
 * الوكيل — قلب النظام: يستقبل أحداث تيك توك الحية، يفلترها، يرتبها في طابور،
 * يولّد الرد عبر العقل، ثم ينطقه بصوتك مع احترام التبريد والحد الأقصى والإفصاح الذكي.
 */
const { ReplyQueue } = require('./queue');
const { checkComment, dedupeKey } = require('./filters');

class Agent extends (require('events')) {
  constructor(cfg, deps) {
    super();
    this.cfg = cfg;                       // مرجع حي للإعدادات (تتغير من اللوحة)
    this.brain = deps.brain;
    this.voice = deps.voice;
    this.tiktok = deps.tiktok;
    this.log = deps.logger;

    this.queue = new ReplyQueue(cfg);
    this.queue.on('merged', (item) => this._feed('merged', { user: item.user, text: item.text, reason: 'سؤال مكرر — سبق الجواب عليه' }));
    this.queue.on('dropped', (item) => this._feed('skipped', { user: item.user, text: item.text, reason: 'الطابور ممتلئ' }));
    this.running = false;
    this.muted = false;     // كتم: يولّد الردود نصياً بدون صوت
    this.paused = false;    // إيقاف مؤقت كامل

    this.stats = {
      startedAt: null,
      events: 0,
      blocked: 0,
      replies: 0,
      spoken: 0,
      lastReplyAt: 0
    };
    this.replyTimestamps = [];   // للحد الأقصى في الدقيقة
    this.perUser = new Map();    // userId → {lastReplyAt}
    this.history = [];           // آخر ردود للسياق
    this.joinCounter = 0;
    this.likesTotal = 0;
    this.nextLikeMilestone = 0;
    this.workerTimer = null;
    this.processing = false;

    this._wireTikTok();
  }

  // ---------------- التوصيل ----------------

  _wireTikTok() {
    const t = this.tiktok;
    t.on('chat', (e) => this._onEvent(e, 'chat'));
    t.on('gift', (e) => this._onEvent(e, 'gift'));
    t.on('follow', (e) => this._onEvent(e, 'follow'));
    t.on('share', (e) => this._onEvent(e, 'share'));
    t.on('join', (e) => this._onEvent(e, 'join'));
    t.on('like', (e) => this._onEvent(e, 'like'));
  }

  async start(username) {
    if (this.running) return;
    this.running = true;
    this.stats.startedAt = Date.now();

    // اتصال حقيقي بتيك توك
    if (username) this.cfg.tiktok.username = username;
    const user = this.cfg.tiktok?.username;
    if (user) {
      await this.tiktok.connect(user); // الخطأ لا يوقف الوكيل — فيه إعادة اتصال تلقائية
    } else {
      this.log.warn('لم تحدد اسم مستخدم تيك توك — الوكيل يعمل بانتظار الأحداث');
    }

    // الإفصاح الذكي في بداية الجلسة (مطلوب في سياسات تيك توك)
    if (!this.muted && this.cfg.voice?.announce_on_start !== false && this.cfg.agent?.ai_disclosure) {
      this._feed('system', { text: 'إفصاح بدء الجلسة: ' + this.cfg.agent.ai_disclosure });
      const v = await this.voice.say(this.cfg.agent.ai_disclosure);
      if (v.ok) { this.stats.spoken++; this.stats.lastReplyAt = Date.now(); }
    }

    this._startWorker();
    this.log.ok('الوكيل يعمل الآن 🎙');
    this.emit('state');
  }

  async stop() {
    this.running = false;
    this.paused = false;
    this._stopWorker();
    this.queue.clear();
    await this.tiktok.disconnect();
    this.log.info('تم إيقاف الوكيل');
    this.emit('state');
  }

  setMuted(m) {
    this.muted = Boolean(m);
    this.log.info(this.muted ? 'تم كتم الصوت — الردود نصية فقط' : 'تم تشغيل الصوت');
    this.emit('state');
  }

  setPaused(p) {
    this.paused = Boolean(p);
    this.log.info(this.paused ? 'إيقاف مؤقت — ما في ردود جديدة' : 'استئناف العمل');
    this.emit('state');
  }

  // ---------------- استقبال الأحداث ----------------

  _onEvent(e, type) {
    this.stats.events++;
    switch (type) {
      case 'chat':
        return this._onChat(e);
      case 'gift':
        this._feed('gift', e);
        if (this.cfg.events?.thank_gifts !== false) this._enqueue({ type, ...e });
        return;
      case 'follow':
        this._feed('follow', e);
        if (this.cfg.events?.thank_follows !== false) this._enqueue({ type, ...e });
        return;
      case 'join':
        this._feed('join', e);
        if (this.cfg.events?.welcome_joins) {
          this.joinCounter++;
          if (this.joinCounter % (this.cfg.events?.welcome_every_n_joins || 6) === 1) {
            this._enqueue({ type, ...e });
          }
        }
        return;
      case 'like':
        this.likesTotal += e.count || 1;
        if (this.cfg.events?.thank_likes && this.likesTotal >= this._likeMilestone()) {
          this._enqueue({ type: 'like', user: e.user, count: this.likesTotal });
          this.nextLikeMilestone++;
        }
        // لا نغرق اللوحة بكل لايك — نرسلها كإحصائية فقط
        return this._stats();
      case 'share':
        this._feed('share', e);
        return;
    }
  }

  _likeMilestone() {
    const step = this.cfg.events?.like_milestone || 5000;
    return step * (this.nextLikeMilestone + 1);
  }

  _onChat(e) {
    this._feed('chat', e);
    if (!this.running || this.paused) return;

    const verdict = checkComment(e.text, this.cfg.filters || {}, this.perUser, e.userId || e.user);
    if (!verdict.ok) {
      this.stats.blocked++;
      this._feed('blocked', { user: e.user, text: e.text, reason: verdict.reason });
      return;
    }

    this._enqueue({
      type: 'chat',
      user: e.user,
      userId: e.userId,
      text: e.text,
      dedupeKey: dedupeKey(e.text)
    });
  }

  _enqueue(item) {
    if (!this.running) return;
    const added = this.queue.push(item);
    if (added) this._stats();
  }

  // ---------------- عامل الطابور ----------------

  _startWorker() {
    this._stopWorker();
    this.workerTimer = setInterval(() => this._tick(), 300);
  }

  _stopWorker() {
    if (this.workerTimer) clearInterval(this.workerTimer);
    this.workerTimer = null;
  }

  _tick() {
    if (this.processing || this.paused || !this.running) return;
    if (!this.queue.length) return;

    const limits = this.cfg.limits || {};
    const now = Date.now();

    // تبريد بين الردود المنطوقة
    const cooldownMs = (limits.cooldown_sec ?? 4) * 1000;
    if (now - this.stats.lastReplyAt < cooldownMs) return;

    // الحد الأقصى في الدقيقة
    this.replyTimestamps = this.replyTimestamps.filter((t) => now - t < 60000);
    if (this.replyTimestamps.length >= (limits.max_replies_per_min ?? 12)) return;

    const item = this.queue.pop();
    if (item) this._process(item).catch((err) => this.log.error(`خطأ معالجة: ${err.message}`));
  }

  async _process(item) {
    this.processing = true;
    const t0 = Date.now();
    try {
      // 1) العقل يولّد الرد
      const { reply, provider } = await this.brain.generate(item, this.history.slice(-this.cfg.brain?.history_length || 8));
      if (!reply) {
        this._feed('skipped', { user: item.user, text: item.text, reason: 'قرر العقل الصمت (طبيعي)' });
        return;
      }

      // 2) تركيب الجملة المنطوقة: «أحمد يقول: كم السعر؟» + الرد
      const utterance = this._composeUtterance(item, reply);

      // 3) النطق بصوتك (أو نص فقط عند الكتم)
      let spoken = false;
      if (this.muted) {
        this.log.info(`🔇 (مكتوم) ${utterance}`);
        this._feed('reply', { user: item.user, text: item.text, reply, utterance, provider, muted: true, ms: Date.now() - t0 });
      } else {
        const v = await this.voice.say(utterance);
        spoken = v.ok;
        this.log[spoken ? 'ok' : 'warn'](`${spoken ? '🎙️' : '⚠️ لم يُنطق'} ${utterance}`);
        this._feed('reply', { user: item.user, text: item.text, reply, utterance, provider, spoken, error: v.error, ms: Date.now() - t0 });
      }

      // 4) تحديث الحالة والإحصاءات
      const now = Date.now();
      this.stats.replies++;
      if (spoken) this.stats.spoken++;
      this.stats.lastReplyAt = now;
      this.replyTimestamps.push(now);
      this.queue.markAnswered(item);
      if (item.userId) this.perUser.set(item.userId, { lastReplyAt: now });
      if (item.type === 'chat') {
        this.history.push({ user: item.user, comment: item.text, reply });
        if (this.history.length > 30) this.history.shift();
      }

      // 5) الإفصاح الدوري أن فيه مساعد ذكي (شفافية مع الجمهور)
      const every = this.cfg.agent?.disclose_every_n_replies || 0;
      if (every > 0 && this.stats.replies % every === 0 && !this.muted && this.cfg.agent?.ai_disclosure) {
        await this.voice.say(this.cfg.agent.ai_disclosure);
        this._feed('system', { text: `تذكير إفصاح تلقائي (كل ${every} رد)` });
      }

      this._stats();
    } finally {
      this.processing = false;
    }
  }

  _composeUtterance(item, reply) {
    const v = this.cfg.voice || {};
    if (item.type !== 'chat') return reply;

    const isQuestion = /[؟?]/.test(item.text || '');
    let prefix = '';
    if (v.read_name !== false && item.user) {
      prefix = `${item.user} ${isQuestion ? 'يسأل' : 'يقول'}: `;
    }
    // نمنع تكرار علامات الترقيم المتلاصقة («؟.» و« ؟.»)
    const comment = v.read_comment !== false ? `${String(item.text || '').replace(/\s*[.؟?!…]+\s*$/, '')}. ` : '';
    return `${prefix}${comment}${reply}`;
  }

  // ---------------- البث للوحة التحكم ----------------

  _feed(kind, payload) {
    this.emit('feed', { kind, payload, ts: Date.now() });
  }

  _stats() {
    this.emit('stats', {
      running: this.running,
      muted: this.muted,
      paused: this.paused,
      events: this.stats.events,
      blocked: this.stats.blocked,
      replies: this.stats.replies,
      spoken: this.stats.spoken,
      queue: this.queue.length,
      likes: this.likesTotal,
      lastReplyAt: this.stats.lastReplyAt,
      connected: this.tiktok.isConnected
    });
  }

  /** حقن تعليق اختباري (يستخدم نفس مسار المعالجة الحقيقي بالكامل) */
  injectTestComment(user, text) {
    this.tiktok.emit('chat', { user: user || 'مختبر', userId: 'test-' + (user || 'مختبر'), text, ts: Date.now() });
  }
}

module.exports = { Agent };
