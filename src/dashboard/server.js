/**
 * الطبقة 5: خادم لوحة التحكم — Express + WebSocket للتحديث اللحظي
 */
const express = require('express');
const http = require('http');
const path = require('path');
const { WebSocketServer } = require('ws');

function startDashboard({ cfg, agent, brain, voice, logger }) {
  const app = express();
  app.use(express.json({ limit: '2mb' }));
  app.use(express.static(path.join(__dirname, '..', '..', 'dashboard', 'public')));

  const server = http.createServer(app);
  const wss = new WebSocketServer({ server, path: '/ws' });

  const broadcast = (topic, data) => {
    const msg = JSON.stringify({ topic, data });
    for (const ws of wss.clients) {
      if (ws.readyState === 1) ws.send(msg);
    }
  };

  // تمرير أحداث الوكيل للمتصفحين
  agent.on('feed', ({ kind, payload, ts }) => broadcast('feed', { kind, payload, ts }));
  agent.on('stats', (s) => broadcast('stats', s));
  agent.on('state', () => broadcast('state', getState()));

  const tiktok = agent.tiktok;
  tiktok.on('connected', (d) => { broadcast('state', getState()); broadcast('log', { msg: `متصل ببث @${d.username}` }); });
  tiktok.on('disconnected', () => broadcast('state', getState()));
  tiktok.on('connect_error', (d) => { broadcast('state', getState()); broadcast('log', { msg: `خطأ اتصال: ${d.error}` }); });
  tiktok.on('reconnecting', (d) => broadcast('log', { msg: `إعادة اتصال بعد ${Math.round(d.inMs / 1000)} ثانية...` }));
  tiktok.on('chat', () => broadcast('state', getState()));

  function getState() {
    return {
      running: agent.running,
      muted: agent.muted,
      paused: agent.paused,
      tiktok: {
        username: cfg.tiktok?.username || '',
        connected: tiktok.isConnected
      },
      brain: {
        provider: brain.activeProvider || 'unknown',
        groq_keys: brain.groqPool.size,
        gemini_keys: brain.geminiPool.size,
        keys: brain.keyStatus()
      },
      voice: { online: voice.online, error: voice.lastError, engine: cfg.voice?.engine },
      stats: agent.stats,
      likes: agent.likesTotal
    };
  }

  // ---------- REST API ----------

  app.get('/api/state', (req, res) => res.json(getState()));

  app.get('/api/config', (req, res) => res.json(cfg));

  app.post('/api/config', (req, res) => {
    const { deepMerge } = require('../config');
    const merged = deepMerge(cfg, req.body || {});
    Object.keys(cfg).forEach((k) => delete cfg[k]);
    Object.assign(cfg, merged);
    require('../config').save(cfg);
    logger.ok('تم حفظ الإعدادات من لوحة التحكم');
    res.json({ ok: true });
  });

  app.post('/api/agent/start', async (req, res) => {
    try {
      await agent.start(req.body?.username);
      res.json({ ok: true });
    } catch (err) {
      // الاتصال بتيك توك ممكن يفشل والوكيل يبقى شغال بإعادة محاولة تلقائية
      res.json({ ok: agent.running, warning: err?.message });
    }
  });

  app.post('/api/agent/stop', async (req, res) => {
    await agent.stop();
    res.json({ ok: true });
  });

  app.post('/api/agent/mute', (req, res) => {
    agent.setMuted(Boolean(req.body?.muted));
    res.json({ ok: true, muted: agent.muted });
  });

  app.post('/api/agent/pause', (req, res) => {
    agent.setPaused(Boolean(req.body?.paused));
    res.json({ ok: true, paused: agent.paused });
  });

  // تعليق اختباري — يمشي في نفس مسار المعالجة الحقيقي بالكامل
  app.post('/api/test/comment', (req, res) => {
    agent.injectTestComment(req.body?.user, req.body?.text);
    res.json({ ok: true });
  });

  app.get('/api/voice/status', async (req, res) => {
    const h = await voice.health();
    res.json({ online: voice.online, health: h, error: voice.lastError });
  });

  // معاينة صوتية في المتصفح — يمر عبر خدمة الصوت الحقيقية
  app.post('/api/voice/tts', async (req, res) => {
    try {
      const buf = await voice.tts(req.body?.text || 'مرحباً، هذا اختبار للصوت');
      res.set('Content-Type', 'audio/wav');
      return res.send(buf);
    } catch (err) {
      res.status(502).json({ error: err.message });
    }
  });

  // ═══ رفع عينة الصوت المسجلة من المتصفح (بايتات WAV خام) ═══
  app.post('/api/voice/upload', express.raw({ type: () => true, limit: '25mb' }), async (req, res) => {
    try {
      const r = await fetch(`${voice.url}/upload-sample-raw`, {
        method: 'POST',
        headers: { 'Content-Type': 'audio/wav' },
        body: req.body,
        signal: AbortSignal.timeout(15000)
      });
      const data = await r.json().catch(() => ({}));
      if (!r.ok) return res.status(r.status).json({ error: data.detail || data.error || `HTTP ${r.status}` });
      logger.ok('تم رفع عينة صوت جديدة من لوحة التحكم — الاستنساخ جاهز');
      res.json(data);
    } catch (err) {
      res.status(502).json({ error: 'تعذر الوصول لخدمة الصوت: ' + err.message });
    }
  });

  // ═══ تسخين نموذج XTTS قبل البث (أول رد يطلع بسرعة) ═══
  app.post('/api/voice/warmup', async (req, res) => {
    try {
      const r = await fetch(`${voice.url}/warmup`, { method: 'POST', signal: AbortSignal.timeout(8000) });
      const data = await r.json().catch(() => ({}));
      if (!r.ok) return res.status(r.status).json({ error: data.detail || `HTTP ${r.status}` });
      res.json(data);
    } catch (err) {
      res.status(502).json({ error: 'تعذر الوصول لخدمة الصوت: ' + err.message });
    }
  });

  // ═══ اختبار الاتصال الحقيقي بتيك توك — يعمل من جهازك ═══
  app.post('/api/tiktok/test', async (req, res) => {
    const username = String(req.body?.username || cfg.tiktok?.username || '').replace(/^@/, '').trim();
    const steps = [];
    const step = async (name, fn) => {
      try {
        const detail = await fn();
        steps.push({ name, ok: true, detail });
        return true;
      } catch (err) {
        steps.push({ name, ok: false, detail: err.message });
        return false;
      }
    };

    if (!username) return res.json({ steps: [{ name: 'اسم المستخدم', ok: false, detail: 'اكتب اسم مستخدم تيك توك أولاً' }] });

    // 1) صيغة الاسم
    await step('صيغة اسم المستخدم', async () => {
      if (!/^[a-zA-Z0-9._]{2,30}$/.test(username)) throw new Error('الاسم يحتوي رموزاً غير صالحة');
      return `@${username} صالح`;
    });
    if (steps[0] && !steps[0].ok) return res.json({ steps });

    // 2) الوصول لتيك توك من شبكتك
    await step('الوصول لتيك توك من شبكتك', async () => {
      let r;
      try {
        r = await fetch(`https://www.tiktok.com/@${username}`, {
          redirect: 'follow',
          signal: AbortSignal.timeout(8000),
          headers: { 'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64)' }
        });
      } catch (err) {
        if (/fetch failed|ENOTFOUND|ECONNREFUSED|timeout/i.test(err?.message || '')) {
          throw new Error('شبكتك ما توصل لتيك توك (تحجبه أو ما في إنترنت) — تحقق من الاتصال أو جرّب VPN ثم أعد الاختبار');
        }
        throw err;
      }
      if (r.status === 404) throw new Error('الحساب غير موجود — تأكد من الاسم');
      if (!r.ok && r.status !== 403) throw new Error(`تيك توك رد بكود ${r.status}`);
      return r.ok ? 'تيك توك متاح من شبكتك ✅' : `تيك توك رد بكود ${r.status} (غالباً يمر عبر المكتبة)`;
    });

    // 3) اتصال المكتبة بالبث (الخطوة الحاسمة)
    await step('جلب معلومات البث', async () => {
      const { TikTokLiveConnection } = require('tiktok-live-connector');
      const conn = new TikTokLiveConnection(username, { processInitialData: false });
      try {
        const state = await conn.connect();
        const live = state?.roomInfo?.status === 2 || state?.roomInfo?.status === 3 || state?.isLive;
        try { await conn.disconnect(); } catch (_) {}
        if (live === false) throw new Error('الحساب موجود لكنه ليس في بث مباشر الآن — شغّل البث ثم أعد الاختبار');
        return live ? 'متصل — البث مباشر الآن ويعمل ✅' : 'متصل بالبث';
      } catch (err) {
        try { await conn.disconnect(); } catch (_) {}
        const name = err?.constructor?.name || '';
        if (name === 'UserOfflineError') throw new Error('الحساب ليس في بث مباشر الآن');
        if (name === 'ConnectTimeoutError') throw new Error('مهلة اتصال — شبكتك بطيئة أو تحجب تيك توك');
        if (name === 'SignatureRateLimitError') throw new Error('تجاوزت حد الطلبات — انتظر دقيقة وأعد المحاولة');
        throw new Error(err?.message || String(err));
      }
    });

    res.json({ steps, reachable: steps.every((s) => s.ok) });
  });

  // ═══ اختبار العقل والمفتاح الفعلي — نداء حقيقي بمفتاحك ═══
  app.post('/api/brain/test', async (req, res) => {
    const t0 = Date.now();
    const poolInfo = {
      groq_keys: brain.groqPool.size,
      gemini_keys: brain.geminiPool.size,
      groq_ready: brain.groqPool.availableCount,
      gemini_ready: brain.geminiPool.availableCount
    };
    try {
      const { reply, provider } = await brain.generate(
        { type: 'chat', user: 'اختبار', text: 'هلا والله، عطنا جملة ترحيب قصيرة بالزوار' },
        []
      );
      const cloudKey = provider === 'groq' || provider === 'gemini';
      res.json({
        provider,
        ms: Date.now() - t0,
        reply,
        keys: poolInfo,
        real_api_call: cloudKey,
        note: cloudKey
          ? 'هذا رد حقيقي من API بمفتاحك — العقل السحابي يعمل'
          : 'رد من القواعد المحلية (بدون استهلاك حصة). لو أضفت مفتاحاً في .env سيرد السحابي هنا'
      });
    } catch (err) {
      res.json({ provider: 'error', ms: Date.now() - t0, error: err.message, keys: poolInfo });
    }
  });

  app.get('/api/logs', (req, res) => res.json(logger.tail(200)));

  app.get('/api/health', (req, res) => res.json({ ok: true, name: 'tiktok-live-voice-agent' }));

  const port = cfg.dashboard?.port || 8080;
  server.listen(port, '0.0.0.0', () => {
    logger.ok(`لوحة التحكم جاهزة: http://localhost:${port}`);
  });

  return { server, wss, broadcast, getState };
}

module.exports = { startDashboard };
