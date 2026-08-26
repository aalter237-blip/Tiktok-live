/* لوحة التحكم — تتصل بالخادم عبر WebSocket و REST */
const $ = (id) => document.getElementById(id);
const feedEl = $('feed');

let ws = null;
let wsRetry = 1500;
let state = {};

/* ═══════════ رمز الدخول (DASHBOARD_PIN) — التطبيق واللوحة يتشاركان نفس الآلية ═══════════ */
let authToken = localStorage.getItem('agent_token') || '';

function showPinCard() { const c = $('card-pin'); if (c) c.hidden = false; }
function hidePinCard() { const c = $('card-pin'); if (c) c.hidden = true; }

async function authFetch(path, opts = {}) {
  const headers = { ...(opts.headers || {}) };
  if (authToken) headers['x-agent-token'] = authToken;
  const res = await fetch(path, { ...opts, headers });
  if (res.status === 401) {
    authToken = '';
    localStorage.removeItem('agent_token');
    showPinCard();
    throw new Error('مطلوب رمز الدخول');
  }
  return res;
}

/* ═══════════ الاتصال الحي ═══════════ */
function connectWS() {
  const proto = location.protocol === 'https:' ? 'wss' : 'ws';
  const qs = authToken ? `?token=${encodeURIComponent(authToken)}` : '';
  ws = new WebSocket(`${proto}://${location.host}/ws${qs}`);

  ws.onopen = () => { wsRetry = 1500; refreshState(); };
  ws.onclose = () => {
    setTimeout(connectWS, wsRetry);
    wsRetry = Math.min(wsRetry * 2, 10000);
  };
  ws.onmessage = (e) => {
    let msg;
    try { msg = JSON.parse(e.data); } catch (_) { return; }
    if (msg.topic === 'feed') onFeed(msg.data);
    else if (msg.topic === 'feed_backlog') (msg.data || []).forEach((ev) => onFeed(ev));
    else if (msg.topic === 'stats') onStats(msg.data);
    else if (msg.topic === 'state') onState(msg.data);
    else if (msg.topic === 'log') pushFeed('system', { text: msg.data.msg });
  };
}

async function api(path, body) {
  const res = await authFetch(path, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body || {})
  });
  return res.json();
}

async function refreshState() {
  const s = await authFetch('/api/state').then((r) => r.json()).catch(() => null);
  if (s) onState(s);
  const c = await authFetch('/api/config').then((r) => r.json()).catch(() => null);
  if (c) fillForm(c);
  loadMobileInfo();
}

/* ═══════════ بطاقة تطبيق أندرويد: عنوان الخادم على الشبكة المحلية ═══════════ */
let mobileInfo = null;
async function loadMobileInfo() {
  const info = await fetch('/api/lan-info').then((r) => r.json()).catch(() => null);
  if (!info) return;
  mobileInfo = info;
  const url = info.urls?.[0] || `${location.origin}`;
  $('mobile-url').value = url;
  $('mobile-note').textContent = info.pin_set
    ? '🔐 رمز الدخول مفعّل — التطبيق سيسألك عنه مرة واحدة (نفس DASHBOARD_PIN في ملف .env).'
    : 'ℹ️ بدون رمز دخول: أي جهاز على الواي فاي يتحكم بالوكيل. للحماية ضع DASHBOARD_PIN في .env ثم أعد التشغيل.';
}

/* ═══════════ عرض الحالة ═══════════ */
function onState(s) {
  state = s;

  const tk = $('pill-tiktok');
  if (s.tiktok.connected) { tk.textContent = `تيك توك: متصل @${s.tiktok.username}`; tk.className = 'pill on'; }
  else if (s.running) { tk.textContent = 'تيك توك: يعيد المحاولة...'; tk.className = 'pill off'; }
  else { tk.textContent = 'تيك توك: متوقف'; tk.className = 'pill'; }

  const providers = { groq: 'Groq', gemini: 'Gemini', ollama: 'Ollama', rules: 'قواعد', templates: 'قوالب' };
  const br = $('pill-brain');
  const keyCount = (s.brain.provider === 'groq' ? s.brain.groq_keys : s.brain.gemini_keys) || 0;
  br.textContent = `العقل: ${providers[s.brain.provider] || s.brain.provider}${keyCount > 1 ? ` (${keyCount} مفاتيح)` : ''}`;
  br.className = 'pill ' + (s.brain.provider && s.brain.provider !== 'unknown' ? 'on' : '');

  const vc = $('pill-voice');
  vc.textContent = `الصوت: ${s.voice.online ? (s.voice.engine === 'xtts' ? 'استنساخ XTTS' : s.voice.engine) : 'متوقف'}`;
  vc.className = 'pill ' + (s.voice.online ? 'on' : 'off');

  $('btn-stop').disabled = !s.running;
  $('btn-connect').disabled = s.running;
  $('btn-mute').textContent = s.muted ? '🔊 تشغيل الصوت' : '🔇 كتم الصوت';
  $('btn-pause').textContent = s.paused ? '▶️ استئناف' : '⏸️ إيقاف مؤقت';

  if (s.tiktok.username && !$('tiktok-user').value) $('tiktok-user').value = s.tiktok.username;
}

function onStats(st) {
  $('st-events').textContent = st.events ?? 0;
  $('st-replies').textContent = st.replies ?? 0;
  $('st-spoken').textContent = st.spoken ?? 0;
  $('st-blocked').textContent = st.blocked ?? 0;
  $('st-queue').textContent = st.queue ?? 0;
  $('st-likes').textContent = fmt(st.likes ?? 0);
}

/* ═══════════ التدفق الحي ═══════════ */
const KINDS = {
  chat: { ico: '💬', cls: 'chat' },
  gift: { ico: '🎁', cls: 'gift' },
  follow: { ico: '➕', cls: 'follow' },
  join: { ico: '🚪', cls: 'join' },
  like: { ico: '❤️', cls: 'like' },
  share: { ico: '🔄', cls: 'follow' },
  reply: { ico: '🎙️', cls: 'reply' },
  blocked: { ico: '🛡️', cls: 'blocked' },
  skipped: { ico: '⏭️', cls: 'skipped' },
  system: { ico: 'ℹ️', cls: 'system' }
};

function pushFeed(kind, payload, ts) {
  const k = KINDS[kind] || { ico: '•', cls: '' };
  const div = document.createElement('div');
  div.className = `ev ${k.cls}`;

  const time = ts ? new Date(ts).toLocaleTimeString('ar-SA') : new Date().toLocaleTimeString('ar-SA');
  let html = `<span class="ico">${k.ico}</span><div>`;

  if (kind === 'chat') {
    html += `<span class="who">${esc(payload.user)}</span>: ${esc(payload.text)}`;
  } else if (kind === 'gift') {
    html += `<span class="who">${esc(payload.user)}</span> أرسل ${esc(payload.giftName)}${payload.repeat > 1 ? ' ×' + payload.repeat : ''} ${payload.diamonds ? `(${payload.diamonds} 💎)` : ''}`;
  } else if (kind === 'follow') {
    html += `<span class="who">${esc(payload.user)}</span> صار متابعاً جديداً`;
  } else if (kind === 'join') {
    html += `<span class="who">${esc(payload.user)}</span> دخل البث ${payload.viewers ? `(${fmt(payload.viewers)} 👁️)` : ''}`;
  } else if (kind === 'like') {
    html += `<span class="who">${esc(payload.user)}</span> أرسل ${payload.count} ❤️`;
  } else if (kind === 'share') {
    html += `<span class="who">${esc(payload.user)}</span> شارك البث`;
  } else if (kind === 'blocked') {
    html += `🛡️ محجوب — <span class="who">${esc(payload.user)}</span>: ${esc(payload.text || '')} <span class="meta">(${esc(payload.reason)})</span>`;
  } else if (kind === 'skipped') {
    html += `⏭️ تجاهل تعليق <span class="who">${esc(payload.user)}</span> <span class="meta">(${esc(payload.reason)})</span>`;
  } else if (kind === 'reply') {
    const prov = { groq: 'Groq', gemini: 'Gemini', ollama: 'Ollama', rules: 'قواعد', templates: 'قالب' }[payload.provider] || payload.provider;
    html += `<span class="provider-tag">${prov}</span>`;
    if (payload.spoken === false && !payload.muted) html += `<span class="meta">⚠️ لم يُنطق (خدمة الصوت متوقفة) — </span>`;
    if (payload.muted) html += `<span class="meta">(مكتوم — نص فقط) — </span>`;
    html += `<span class="said">«${esc(payload.utterance || payload.reply)}»</span> <span class="meta">· ${payload.ms || 0}ms</span>`;
  } else {
    html += esc(payload.text || '');
  }

  html += `<div class="meta">${time}</div></div>`;
  div.innerHTML = html;

  feedEl.prepend(div);
  while (feedEl.children.length > 150) feedEl.lastChild.remove();
}

function onFeed({ kind, payload, ts }) {
  if (kind === 'reply') {
    // نعرض التعليق الأصلي ثم الرد
    if (payload.text) pushFeed('chat', { user: payload.user, text: payload.text }, ts);
  }
  pushFeed(kind, payload, ts);
}

function esc(s) {
  return String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
}
function fmt(n) { return Number(n || 0).toLocaleString('en'); }

/* ═══════════ تعبئة النموذج ═══════════ */
function fillForm(c) {
  $('tiktok-user').value = c.tiktok?.username || '';
  $('in-cooldown').value = c.limits?.cooldown_sec ?? 4;
  $('v-cooldown').textContent = c.limits?.cooldown_sec ?? 4;
  $('in-maxmin').value = c.limits?.max_replies_per_min ?? 12;
  $('v-maxmin').textContent = c.limits?.max_replies_per_min ?? 12;
  $('in-readname').checked = c.voice?.read_name !== false;
  $('in-readcomment').checked = c.voice?.read_comment !== false;
  $('in-gifts').checked = c.events?.thank_gifts !== false;
  $('in-follows').checked = c.events?.thank_follows !== false;
  $('in-joins').checked = c.events?.welcome_joins !== false;
  $('in-likes').checked = c.events?.thank_likes !== false;
  $('in-disclosure').checked = (c.agent?.disclose_every_n_replies || 0) > 0;
  $('in-product').value = c.agent?.product?.name || '';
  $('in-price').value = c.agent?.product?.price || '';
  $('in-link').value = c.agent?.product?.link || '';
  $('in-seller').value = c.agent?.seller_name || '';
  $('in-notes').value = c.agent?.product?.notes || '';
  $('in-dialect').value = c.agent?.dialect || 'خليجي';
  $('in-banned').value = (c.filters?.banned_words || []).join('\n');
  $('in-blocklinks').checked = c.filters?.block_links !== false;
}

function collectConfig() {
  return {
    tiktok: { username: $('tiktok-user').value.trim().replace(/^@/, '') },
    limits: {
      cooldown_sec: parseInt($('in-cooldown').value, 10),
      max_replies_per_min: parseInt($('in-maxmin').value, 10)
    },
    voice: { read_name: $('in-readname').checked, read_comment: $('in-readcomment').checked },
    events: {
      thank_gifts: $('in-gifts').checked,
      thank_follows: $('in-follows').checked,
      welcome_joins: $('in-joins').checked,
      thank_likes: $('in-likes').checked
    },
    agent: {
      seller_name: $('in-seller').value.trim(),
      dialect: $('in-dialect').value,
      disclose_every_n_replies: $('in-disclosure').checked ? 10 : 0,
      product: {
        name: $('in-product').value.trim(),
        price: $('in-price').value.trim(),
        link: $('in-link').value.trim(),
        notes: $('in-notes').value.trim()
      }
    },
    filters: {
      block_links: $('in-blocklinks').checked,
      banned_words: $('in-banned').value.split('\n').map((s) => s.trim()).filter(Boolean)
    }
  };
}

/* ═══════════ تسجيل عينة الصوت من داخل التطبيق ═══════════ */
const REC_SECONDS = 18;
let recState = 'idle'; // idle | recording | ready
let mediaRecorder = null;
let recChunks = [];
let recTimer = null;
let recStartAt = 0;
let wavBlob = null;

const recBtn = $('btn-record');
const recTimerEl = $('rec-timer');
const recBar = $('rec-bar');

recBtn.addEventListener('click', async () => {
  if (recState === 'recording') { stopRecording(); return; }
  await startRecording();
});

async function startRecording() {
  if (!navigator.mediaDevices?.getUserMedia) {
    $('rec-status').textContent = '⚠️ متصفحك لا يدعم التسجيل — استخدم كروم، أو سجّل بأمر npm run record';
    return;
  }
  let stream;
  try {
    stream = await navigator.mediaDevices.getUserMedia({ audio: { channelCount: 1, echoCancellation: false, noiseSuppression: false } });
  } catch (err) {
    $('rec-status').textContent = '⚠️ ما قدرت أفتح المايك: ' + (err.name === 'NotAllowedError' ? 'اسمح للمايك من إعدادات المتصفح' : err.message);
    return;
  }

  recChunks = [];
  wavBlob = null;
  try { mediaRecorder = new MediaRecorder(stream, { mimeType: MediaRecorder.isTypeSupported('audio/webm') ? 'audio/webm' : '' }); }
  catch (_) { mediaRecorder = new MediaRecorder(stream); }
  mediaRecorder.ondataavailable = (e) => { if (e.data.size) recChunks.push(e.data); };
  mediaRecorder.onstop = () => finishRecording(stream);

  mediaRecorder.start(250);
  recState = 'recording';
  recStartAt = Date.now();
  recBtn.textContent = '⏹️ أوقف التسجيل';
  recBtn.classList.add('recording');
  $('rec-actions').hidden = true;
  $('rec-preview').hidden = true;
  $('rec-status').textContent = '🔴 يسجّل الآن... اقرأ النص بصوت طبيعي';

  recTimer = setInterval(() => {
    const sec = Math.floor((Date.now() - recStartAt) / 1000);
    recTimerEl.textContent = `00:${String(sec).padStart(2, '0')}`;
    recBar.style.width = Math.min(100, (sec / REC_SECONDS) * 100) + '%';
    if (sec >= REC_SECONDS) stopRecording();
  }, 200);
}

function stopRecording() {
  if (recState !== 'recording') return;
  clearInterval(recTimer);
  try { mediaRecorder.stop(); } catch (_) {}
  recState = 'processing';
  recBtn.textContent = '⏳ جاري المعالجة...';
}

async function finishRecording(stream) {
  stream.getTracks().forEach((t) => t.stop());
  try {
    const blob = new Blob(recChunks, { type: mediaRecorder.mimeType || 'audio/webm' });
    const buf = await blob.arrayBuffer();
    // فك الترميز ثم إعادة ترميز WAV محلياً — كله داخل متصفحك
    const ctx = new (window.AudioContext || window.webkitAudioContext)();
    const audio = await ctx.decodeAudioData(buf);
    wavBlob = encodeWav(audio);
    ctx.close();

    const sec = audio.duration;
    recTimerEl.textContent = `00:${String(Math.floor(sec)).padStart(2, '0')}`;
    recState = 'ready';
    recBtn.textContent = '🔴 أعد التسجيل';
    recBtn.classList.remove('recording');
    const preview = $('rec-preview');
    preview.hidden = false;
    preview.src = URL.createObjectURL(wavBlob);
    $('rec-actions').hidden = false;
    $('rec-status').textContent = sec < 10
      ? `⚠️ التسجيل ${sec.toFixed(0)} ثانية فقط — يفضّل 15 ثانية. اسمع نفسك ثم اعتمد أو أعد`
      : `👌 تسجيل ${sec.toFixed(0)} ثانية — اسمع نفسك ثم اعتمده للاستنساخ`;
  } catch (err) {
    recState = 'idle';
    recBtn.textContent = '🔴 ابدأ التسجيل';
    recBtn.classList.remove('recording');
    $('rec-status').textContent = '⚠️ فشل معالجة التسجيل: ' + err.message;
  }
}

/* ترميز WAV يدوياً (قناة واحدة) — بدون أي مكتبة خارجية */
function encodeWav(audioBuffer) {
  const numCh = audioBuffer.numberOfChannels;
  const rate = audioBuffer.sampleRate;
  const length = audioBuffer.length;
  const mono = new Float32Array(length);
  for (let ch = 0; ch < numCh; ch++) {
    const data = audioBuffer.getChannelData(ch);
    for (let i = 0; i < length; i++) mono[i] += data[i] / numCh;
  }
  const buffer = new ArrayBuffer(44 + length * 2);
  const view = new DataView(buffer);
  const ws = (off, s) => { for (let i = 0; i < s.length; i++) view.setUint8(off + i, s.charCodeAt(i)); };
  ws(0, 'RIFF'); view.setUint32(4, 36 + length * 2, true);
  ws(8, 'WAVE'); ws(12, 'fmt ');
  view.setUint32(16, 16, true); view.setUint16(20, 1, true); view.setUint16(22, 1, true);
  view.setUint32(24, rate, true); view.setUint32(28, rate * 2, true);
  view.setUint16(32, 2, true); view.setUint16(34, 16, true);
  ws(36, 'data'); view.setUint32(40, length * 2, true);
  let off = 44;
  for (let i = 0; i < length; i++, off += 2) {
    const s = Math.max(-1, Math.min(1, mono[i]));
    view.setInt16(off, s < 0 ? s * 0x8000 : s * 0x7FFF, true);
  }
  return new Blob([view], { type: 'audio/wav' });
}

$('btn-redo').addEventListener('click', () => {
  wavBlob = null;
  recState = 'idle';
  $('rec-actions').hidden = true;
  $('rec-preview').hidden = true;
  recTimerEl.textContent = '00:00';
  recBar.style.width = '0%';
  $('rec-status').textContent = 'جاهز لتسجيل جديد';
});

$('btn-upload-sample').addEventListener('click', async () => {
  if (!wavBlob) return;
  const btn = $('btn-upload-sample');
  btn.disabled = true;
  btn.textContent = '⏳ جاري الرفع...';
  try {
    const res = await authFetch('/api/voice/upload', { method: 'POST', body: wavBlob });
    const data = await res.json();
    if (!res.ok) throw new Error(data.error || `HTTP ${res.status}`);
    $('rec-status').textContent = `✅ تم اعتماد العينة (${data.duration_sec} ثانية) — صوتك المستنسخ جاهز الآن`;
    $('rec-actions').hidden = true;
    refreshState();
  } catch (err) {
    $('rec-status').textContent = '❌ فشل الرفع: ' + err.message + ' — تأكد أن خدمة الصوت شغالة (npm run voice)';
  } finally {
    btn.disabled = false;
    btn.textContent = '⬆️ اعتمد العينة للاستنساخ';
  }
});

/* ═══════════ اختبارات حقيقية: تيك توك / العقل / التسخين ═══════════ */
$('btn-tiktok-test').addEventListener('click', async () => {
  const user = $('tiktok-user').value.trim().replace(/^@/, '');
  const out = $('test-results');
  out.innerHTML = user ? '<div class="tr-line">📡 جاري اختبار الاتصال بـ @' + esc(user) + '...</div>' : '<div class="tr-line">اكتب اسم المستخدم أولاً</div>';
  try {
    const res = await authFetch('/api/tiktok/test', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username: user })
    });
    const data = await res.json();
    out.innerHTML = (data.steps || []).map((s) =>
      `<div class="tr-line ${s.ok ? 'ok' : 'bad'}">${s.ok ? '✅' : '❌'} <b>${esc(s.name)}</b>: ${esc(s.detail)}</div>`
    ).join('');
  } catch (err) {
    out.innerHTML = `<div class="tr-line bad">❌ ${esc(err.message)}</div>`;
  }
});

$('btn-brain-test').addEventListener('click', async () => {
  const out = $('test-results');
  out.innerHTML = '<div class="tr-line">🧠 جاري نداء العقل بمفتاحك...</div>';
  try {
    const res = await authFetch('/api/brain/test', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: '{}' });
    const data = await res.json();
    const provNames = { groq: 'Groq', gemini: 'Gemini', ollama: 'Ollama', rules: 'القواعد المحلية' };
    out.innerHTML = `
      <div class="tr-line ${data.real_api_call ? 'ok' : ''}">${data.real_api_call ? '✅' : 'ℹ️'} <b>العقل: ${provNames[data.provider] || data.provider}</b> — رد خلال ${data.ms}ms</div>
      <div class="tr-line">«${esc(data.reply || data.error)}»</div>
      <div class="tr-line dim">${esc(data.note || '')}</div>
      ${data.keys ? `<div class="tr-line dim">مفاتيح: Groq ${data.keys.groq_ready}/${data.keys.groq_keys} جاهز · Gemini ${data.keys.gemini_ready}/${data.keys.gemini_keys} جاهز</div>` : ''}`;
  } catch (err) {
    out.innerHTML = `<div class="tr-line bad">❌ ${esc(err.message)}</div>`;
  }
});

$('btn-warmup').addEventListener('click', async () => {
  const out = $('test-results');
  out.innerHTML = '<div class="tr-line">🔥 جاري تسخين نموذج XTTS في الخلفية (ينزل أول مرة ~1.8GB)...</div>';
  try {
    const res = await authFetch('/api/voice/warmup', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: '{}' });
    const data = await res.json();
    out.innerHTML = res.ok
      ? `<div class="tr-line ok">✅ ${esc(data.message || 'جاري التحميل بالخلفية')} — راقب نافذة خدمة الصوت</div>`
      : `<div class="tr-line bad">❌ ${esc(data.error || data.detail || 'خطأ')}</div>`;
  } catch (err) {
    out.innerHTML = `<div class="tr-line bad">❌ ${esc(err.message)}</div>`;
  }
});

/* ═══════════ الأزرار ═══════════ */
$('btn-connect').addEventListener('click', async () => {
  const user = $('tiktok-user').value.trim().replace(/^@/, '');
  if (!user) { alert('اكتب اسم مستخدم تيك توك أولاً'); return; }
  pushFeed('system', { text: `جاري تشغيل الوكيل على بث @${user}...` });
  await api('/api/agent/start', { username: user });
  refreshState();
});

$('btn-stop').addEventListener('click', async () => {
  await api('/api/agent/stop');
  refreshState();
});

$('btn-mute').addEventListener('click', async () => {
  await api('/api/agent/mute', { muted: !state.muted });
  refreshState();
});

$('btn-pause').addEventListener('click', async () => {
  await api('/api/agent/pause', { paused: !state.paused });
  refreshState();
});

$('btn-save').addEventListener('click', async () => {
  await api('/api/config', collectConfig());
  const el = $('saved-msg');
  el.textContent = '✅ تم الحفظ في config.json';
  setTimeout(() => { el.textContent = ''; }, 2500);
});

$('btn-test').addEventListener('click', async () => {
  const text = $('test-text').value.trim();
  if (!text) return;
  if (!state.running) { pushFeed('system', { text: '⚠️ شغّل الوكيل أولاً حتى يمر التعليق في المسار الكامل' }); }
  await api('/api/test/comment', { user: $('test-user').value.trim() || 'مختبر', text });
});

$('btn-voicetest').addEventListener('click', async () => {
  const audio = $('audio-preview');
  const btn = $('btn-voicetest');
  btn.disabled = true;
  btn.textContent = '⏳ جاري التوليد...';
  try {
    const res = await authFetch('/api/voice/tts', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ text: $('test-text').value || 'مرحباً بكم في البث المباشر' })
    });
    if (!res.ok) throw new Error((await res.json().catch(() => ({}))).error || `HTTP ${res.status}`);
    const blob = await res.blob();
    audio.hidden = false;
    audio.src = URL.createObjectURL(blob);
    audio.play();
  } catch (err) {
    alert('خدمة الصوت غير متاحة: ' + err.message + '\nشغّلها بأمر: npm run voice');
  } finally {
    btn.disabled = false;
    btn.textContent = '🔊 تجربة الصوت';
  }
});

$('in-cooldown').addEventListener('input', (e) => { $('v-cooldown').textContent = e.target.value; });
$('in-maxmin').addEventListener('input', (e) => { $('v-maxmin').textContent = e.target.value; });

/* ═══════════ رمز الدخول + نسخ عنوان التطبيق ═══════════ */
$('btn-pin').addEventListener('click', async () => {
  const pin = $('in-pin').value.trim();
  if (!pin) return;
  const btn = $('btn-pin');
  btn.disabled = true;
  $('pin-status').textContent = '⏳ جاري التحقق...';
  try {
    const res = await fetch('/api/auth', {
      method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ pin })
    });
    const data = await res.json().catch(() => ({}));
    if (!res.ok || !data.ok) { $('pin-status').textContent = '❌ ' + (data.error || 'رمز غير صحيح'); return; }
    authToken = data.token || '';
    if (authToken) localStorage.setItem('agent_token', authToken);
    $('in-pin').value = '';
    $('pin-status').textContent = '✅ تم الدخول';
    hidePinCard();
    connectWS();
    refreshState();
  } catch (err) {
    $('pin-status').textContent = '❌ ' + err.message;
  } finally {
    btn.disabled = false;
  }
});

$('btn-copy-url').addEventListener('click', async () => {
  const url = $('mobile-url').value;
  if (!url) return;
  try { await navigator.clipboard.writeText(url); $('mobile-note').textContent = '✅ تم نسخ العنوان — الصقه في تطبيق أندرويد'; }
  catch (_) { $('mobile-url').select(); }
});

/* ═══════════ الإقلاع ═══════════ */
pushFeed('system', { text: 'تم فتح لوحة التحكم — في انتظار تشغيل الوكيل' });
fetch('/api/auth/status').then((r) => r.json()).then((a) => {
  if (a?.required && !a?.authorized) showPinCard();
}).catch(() => {});
connectWS();
refreshState();
setInterval(refreshState, 15000);
