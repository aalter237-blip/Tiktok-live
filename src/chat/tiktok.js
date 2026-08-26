/**
 * الطبقة 1: ملتقط الشات — اتصال حقيقي ببث تيك توك المباشر
 * يقرأ التعليقات والهدايا والفولو والدخول واللايكات لحظة بلحظة، مع إعادة اتصال تلقائية.
 */
const { TikTokLiveConnection, WebcastEvent } = require('tiktok-live-connector');
const EventEmitter = require('events');

function userName(user) {
  if (!user) return 'مشاهد';
  return user.nickname || user.uniqueId || user.displayId || `مستخدم${user.userId || ''}`;
}

class TikTokCapture extends EventEmitter {
  constructor(logger) {
    super();
    this.log = logger;
    this.conn = null;
    this.username = null;
    this.connected = false;
    this.stopping = false;
    this.retryTimer = null;
    this.retryDelay = 5000;
    this.roomInfo = null;
  }

  /** هل الاتصال نشط */
  get isConnected() {
    return this.connected;
  }

  async connect(username) {
    if (!username) throw new Error('اكتب اسم مستخدم تيك توك أولاً');
    this.username = String(username).replace(/^@/, '').trim();
    this.stopping = false;
    return this._connect();
  }

  async _connect() {
    this._cleanup();

    const conn = new TikTokLiveConnection(this.username, {
      processInitialData: false,   // نقرأ الأحداث الحية فقط، لا نعيد بث الأرشيف القديم
      enableExtendedGiftInfo: true // اسم الهدية وعدد الماسات
    });
    this.conn = conn;

    this._registerHandlers(conn);

    try {
      this.log.info(`جاري الاتصال ببث @${this.username} ...`);
      const state = await conn.connect();
      this.connected = true;
      this.retryDelay = 5000;
      this.log.ok(`تم الاتصال بالبث المباشر لـ @${this.username}`);
      this.emit('connected', { username: this.username, state });
      return state;
    } catch (err) {
      this.connected = false;
      const msg = this._friendlyError(err);
      this.log.error(`فشل الاتصال ببث @${this.username}: ${msg}`);
      this.emit('connect_error', { error: msg });
      this._scheduleReconnect();
      throw err;
    }
  }

  _registerHandlers(conn) {
    // 💬 تعليق
    conn.on(WebcastEvent.CHAT, (data) => {
      this.emit('chat', {
        user: userName(data?.user),
        userId: String(data?.user?.userId || data?.user?.id || data?.user?.uniqueId || ''),
        text: data?.content || '',
        ts: Date.now()
      });
    });

    // 🎁 هدية — ننتظر نهاية السلسلة للهدايا المتراكمة
    conn.on(WebcastEvent.GIFT, (data) => {
      try {
        const giftType = data?.gift?.type ?? data?.giftType;
        if (giftType === 1 && !data?.repeatEnd) return; // سلسلة لم تنتهِ بعد
        this.emit('gift', {
          user: userName(data?.user),
          userId: String(data?.user?.userId || data?.user?.id || ''),
          giftName: data?.gift?.name || data?.giftName || 'هدية',
          repeat: data?.repeatCount || 1,
          diamonds: data?.gift?.diamondCount || data?.diamondCount || 0,
          ts: Date.now()
        });
      } catch (_) { /* حدث غير مكتمل */ }
    });

    // ➕ فولو
    conn.on(WebcastEvent.FOLLOW, (data) => {
      this.emit('follow', { user: userName(data?.user), ts: Date.now() });
    });

    // 🚪 دخول مشاهدين
    conn.on(WebcastEvent.MEMBER, (data) => {
      this.emit('join', { user: userName(data?.user), viewers: data?.memberCount || 0, ts: Date.now() });
    });

    // ❤️ لايكات
    conn.on(WebcastEvent.LIKE, (data) => {
      this.emit('like', {
        user: userName(data?.user),
        count: data?.count || 1,
        total: parseInt(data?.total || '0', 10) || 0,
        ts: Date.now()
      });
    });

    // 🔄 مشاركة
    conn.on(WebcastEvent.SHARE, (data) => {
      this.emit('share', { user: userName(data?.user), ts: Date.now() });
    });

    // ❌ نهاية البث / انقطاع
    conn.on(WebcastEvent.STREAM_END, () => {
      this.connected = false;
      this.log.warn('انتهى البث المباشر');
      this.emit('disconnected', { reason: 'stream_end' });
      this._scheduleReconnect();
    });

    conn.on('disconnected', () => {
      if (this.connected) {
        this.connected = false;
        this.log.warn('انقطع الاتصال بالبث');
        this.emit('disconnected', { reason: 'ws_closed' });
        this._scheduleReconnect();
      }
    });

    conn.on('error', (err) => {
      this.log.error(`خطأ في الاتصال: ${err?.message || err}`);
    });
  }

  _scheduleReconnect() {
    if (this.stopping) return;
    if (this.retryTimer) clearTimeout(this.retryTimer);
    const delay = this.retryDelay;
    this.retryDelay = Math.min(this.retryDelay * 2, 60000);
    this.emit('reconnecting', { inMs: delay });
    this.log.info(`إعادة محاولة الاتصال بعد ${Math.round(delay / 1000)} ثانية...`);
    this.retryTimer = setTimeout(() => {
      if (!this.stopping) this._connect().catch(() => { /* الخطأ مسجل داخل _connect */ });
    }, delay);
  }

  async disconnect() {
    this.stopping = true;
    if (this.retryTimer) clearTimeout(this.retryTimer);
    this._cleanup();
    this.log.info('تم فصل الاتصال بتيك توك');
    this.emit('disconnected', { reason: 'manual' });
  }

  _cleanup() {
    if (this.conn) {
      try { this.conn.removeAllListeners(); } catch (_) {}
      try { this.conn.disconnect(); } catch (_) {}
      this.conn = null;
    }
    this.connected = false;
  }

  _friendlyError(err) {
    const name = err?.constructor?.name || '';
    if (name === 'UserOfflineError' || /offline/i.test(err?.message || '')) return 'المستخدم ليس في بث مباشر الآن';
    if (name === 'InvalidUniqueIdError' || /unique id/i.test(err?.message || '')) return 'اسم المستخدم غير صحيح';
    if (name === 'ConnectTimeoutError' || /timeout/i.test(err?.message || '')) return 'انتهت مهلة الاتصال — تأكد أن الحساب يبث الآن';
    if (name === 'SignatureRateLimitError' || /rate limit/i.test(err?.message || '')) return 'تجاوز حد الطلبات — انتظر قليلاً';
    return err?.message || String(err);
  }
}

module.exports = { TikTokCapture, WebcastEvent };
