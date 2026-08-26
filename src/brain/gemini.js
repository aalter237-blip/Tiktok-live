/**
 * عقل Gemini — مجاني عبر Google AI Studio
 * مفتاح مجاني من: https://aistudio.google.com/apikey
 * يدعم عدة مفاتيح (حصة كل مشروع على حدة) بتوزيع تلقائي وتبريد عند الوصول للحد
 */

function buildSystemPrompt(cfg) {
  const a = cfg.agent || {};
  const p = a.product || {};
  const limits = cfg.limits || {};
  const seller = a.seller_name || 'صاحب البث';

  return `أنت مساعد صوتي ذكي يعمل الآن خلال بث مباشر حقيقي على تيك توك، بقالة تبيع أونلاين.
- اسمك: ${a.name || 'المساعد'}
- لهجتك: ${a.dialect || 'عامية بيضاء'}
- شخصيتك: ${a.persona || 'ودود ومحترم'}
- صاحب البث اسمه: ${seller}
- المنتج: ${p.name || 'غير محدد'} — السعر: ${p.price || 'غير محدد'} — الرابط/مكان الطلب: ${p.link || 'غير محدد'} — ملاحظات: ${p.notes || 'لا شيء'}

قواعد صارمة:
1. ردك سينطق صوتياً على الهواء مباشرة، فاجعله جملة أو جملتين فقط وبحد أقصى ${limits.reply_max_chars || 160} حرف.
2. اكتب كما ينطق الناس: بدون إيموجي، بدون نجوم أو رموز، والأرقام اكتبها بالكلمات.
3. لا تخترع أي معلومة غير موجودة أعلاه. إذا السؤال خارج ما تعرفه، وجّه الشخص ليسأل ${seller}.
4. إذا سألك أحد هل أنت إنسان أو بوت، صرّح بوضوح وبدون تردد أنك مساعد ذكي.
5. مزح خفيف مسموح، إهانة أو تجريح ممنوع نهائياً.
6. لا تكرر نفس الرد حرفياً إن سُئل نفس السؤال، نوّع الصياغة.
7. لا تذكر أبداً أنك نسخت صوت أحد أو تقلد شخصاً.`;
}

/** استدعاء واحد لـ Gemini بمفتاح محدد */
async function callGemini({ item, history, cfg, apiKey }) {
  const model = cfg.brain?.gemini?.model || 'gemini-2.5-flash';
  const temperature = cfg.brain?.gemini?.temperature ?? 0.7;

  const userContent = item.type === 'chat'
    ? `[${item.user}] كتب في الشات: ${item.text}`
    : `حدث من [${item.user}]`;

  const messages = [
    { role: 'system', content: buildSystemPrompt(cfg) },
    ...(history || []).map((h) => ({ role: 'assistant', content: h.reply })),
    { role: 'user', content: userContent }
  ];

  // واجهة Gemini المتوافقة مع OpenAI
  const res = await fetch('https://generativelanguage.googleapis.com/v1beta/openai/chat/completions', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${apiKey}`
    },
    body: JSON.stringify({ model, messages, temperature, max_tokens: 120 }),
    signal: AbortSignal.timeout(15000)
  });

  if (!res.ok) {
    const body = await res.text().catch(() => '');
    const err = new Error(`Gemini ${res.status}`);
    err.status = res.status;
    err.body = body;
    throw err;
  }

  const data = await res.json();
  let reply = (data.choices?.[0]?.message?.content || '').trim();
  reply = reply.replace(/[*_#`~]/g, '').replace(/^["「」«»]|["「」«»]$/g, '').trim();
  if (!reply) {
    const err = new Error('Gemini رجع رد فارغ');
    err.status = 0;
    throw err;
  }
  return reply;
}

/**
 * توليد رد مع مجمّع المفاتيح: يجرب حتى 4 مفاتيح وينتقل للتالي فور وصول أحدها حده
 * @param {{item: object, history: array, cfg: object, pool: object, log?: object}} args
 */
async function generate({ item, history, cfg, pool, log }) {
  const maxTries = Math.min(pool.size, 4);
  let lastErr = null;

  for (let i = 0; i < maxTries; i++) {
    const entry = pool.pick();
    if (!entry) break;
    try {
      const reply = await callGemini({ item, history, cfg, apiKey: entry.key });
      pool.reportSuccess(entry);
      return reply;
    } catch (err) {
      lastErr = err;
      const r = pool.reportFailure(entry, err.status, err.body);
      if (r.cooldownMs > 0 && log) {
        const mins = Math.round(r.cooldownMs / 60000);
        log.warn(`[Gemini] المفتاح ${entry.masked} برد ${mins >= 60 ? (mins / 60) + ' ساعة' : mins + ' دقيقة'} (${err.status}${/day|daily|perday/i.test(String(err.body)) ? ' — حد يومي' : ''}) — ${pool.availableCount} مفتاح جاهز`);
      }
      if (!r.retryable) break;
    }
  }

  const err = new Error(
    lastErr
      ? `Gemini فشل: ${lastErr.message}`
      : 'كل مفاتيح Gemini تبرد الآن (وصلت حدودها)'
  );
  throw err;
}

module.exports = { generate, buildSystemPrompt };
