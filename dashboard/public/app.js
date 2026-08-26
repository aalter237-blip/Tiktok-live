/* لوحة التحكم — تتصل بالخادم عبر WebSocket و REST */
const $ = (id) => document.getElementById(id);
const feedEl = $('feed');

let ws = null;
let wsRetry = 1500;
let state = {};

/* ═══════════ الاتصال الحي ═══════════ */
function connectWS() {
  const proto = location.protocol === 'https:' ? 'wss' : 'ws';
  ws = new WebSocket(`${proto}://${location.host}/ws`);

  ws.onopen = () => { wsRetry = 1500; refreshState(); };
  ws.onclose = () => {
    setTimeout(connectWS, wsRetry);
    wsRetry = Math.min(wsRetry * 2, 10000);
  };
  ws.onmessage = (e) => {
    let msg;
    try { msg = JSON.parse(e.data); } catch (_) { return; }
    if (msg.topic === 'feed') onFeed(msg.data);
    else if (msg.topic === 'stats') onStats(msg.data);
    else if (msg.topic === 'state') onState(msg.data);
    else if (msg.topic === 'log') pushFeed('system', { text: msg.data.msg });
  };
}

async function api(path, body) {
  const res = await fetch(path, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body || {})
  });
  return res.json();
}

async function refreshState() {
  const s = await fetch('/api/state').then((r) => r.json()).catch(() => null);
  if (s) onState(s);
  const c = await fetch('/api/config').then((r) => r.json()).catch(() => null);
  if (c) fillForm(c);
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
    const res = await fetch('/api/voice/tts', {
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

/* ═══════════ الإقلاع ═══════════ */
pushFeed('system', { text: 'تم فتح لوحة التحكم — في انتظار تشغيل الوكيل' });
connectWS();
refreshState();
setInterval(refreshState, 15000);
