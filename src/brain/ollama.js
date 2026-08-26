/**
 * عقل Ollama — مجاني 100% ويعمل محلياً بدون إنترنت (بعد تثبيت الموديل)
 * ثبّته من ollama.com ثم: ollama pull llama3.1
 */

function available(url) {
  return fetch(`${url}/api/tags`, { signal: AbortSignal.timeout(2000) })
    .then((r) => r.ok)
    .catch(() => false);
}

async function generate({ item, history, cfg, log }) {
  const o = cfg.brain?.ollama || {};
  const url = o.url || 'http://127.0.0.1:11434';
  const model = o.model || 'llama3.1';
  const { buildSystemPrompt } = require('./groq');

  const userContent = item.type === 'chat'
    ? `[${item.user}] كتب في الشات: ${item.text}`
    : item.type === 'gift'
      ? `حدث: [${item.user}] أرسل هدية ${item.giftName}${item.repeat > 1 ? ' × ' + item.repeat : ''} — اشكره بكلمة أو جملتين`
      : item.type === 'follow'
        ? `حدث: [${item.user}] صار متابع جديد — رحب فيه بكلمة قصيرة`
        : `حدث عام من [${item.user}]`;

  const messages = [
    { role: 'system', content: buildSystemPrompt(cfg) },
    ...(history || []).map((h) => ({ role: 'assistant', content: h.reply })),
    { role: 'user', content: userContent }
  ];

  const res = await fetch(`${url}/api/chat`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ model, messages, stream: false, options: { temperature: 0.7 } }),
    signal: AbortSignal.timeout(30000)
  });

  if (!res.ok) throw new Error(`Ollama ${res.status}`);
  const data = await res.json();
  let reply = (data.message?.content || '').trim();
  reply = reply.replace(/[*_#`~]/g, '').replace(/<think>[\s\S]*?<\/think>/g, '').trim();
  if (!reply) throw new Error('Ollama رجع رد فارغ');
  return reply;
}

module.exports = { generate, available };
