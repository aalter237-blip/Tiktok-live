/**
 * عقل Gemini — مجاني عبر Google AI Studio
 * مفتاح مجاني من: https://aistudio.google.com/apikey
 * يدعم نفس واجهة OpenAI — نفس بنية Groq تقريباً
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

async function generate({ item, history, cfg, apiKey, log }) {
  const model = cfg.brain?.gemini?.model || 'gemini-2.5-flash';
  const temperature = cfg.brain?.gemini?.temperature ?? 0.7;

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

  // واجهة Gemini المتوافقة مع OpenAI
  const res = await fetch('https://generativelanguage.googleapis.com/v1beta/openai/chat/completions', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${apiKey}`
    },
    body: JSON.stringify({
      model,
      messages,
      temperature,
      max_tokens: 120
    }),
    signal: AbortSignal.timeout(15000)
  });

  if (!res.ok) {
    const body = await res.text().catch(() => '');
    throw new Error(`Gemini ${res.status}: ${body.slice(0, 200)}`);
  }

  const data = await res.json();
  let reply = (data.choices?.[0]?.message?.content || '').trim();
  reply = reply
    .replace(/[*_#`~]/g, '')
    .replace(/^["「」«»]|["「」«»]$/g, '')
    .trim();

  if (!reply) throw new Error('Gemini رجع رد فارغ');
  return reply;
}

/** فحص توفر المفتاح */
function available(apiKey) {
  return Boolean(apiKey && apiKey.length > 10);
}

module.exports = { generate, available, buildSystemPrompt };
