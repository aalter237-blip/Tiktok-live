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

  app.get('/api/logs', (req, res) => res.json(logger.tail(200)));

  app.get('/api/health', (req, res) => res.json({ ok: true, name: 'tiktok-live-voice-agent' }));

  const port = cfg.dashboard?.port || 8080;
  server.listen(port, '0.0.0.0', () => {
    logger.ok(`لوحة التحكم جاهزة: http://localhost:${port}`);
  });

  return { server, wss, broadcast, getState };
}

module.exports = { startDashboard };
