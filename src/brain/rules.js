/**
 * عقل القواعد العربي — يعمل فوراً بدون أي مفتاح API أو إنترنت
 * يغطي: السعر، الرابط، الترحيب، التوصيل، سؤال البوت، الشكر، المديح، وردود عامة
 */

const pick = (arr) => arr[Math.floor(Math.random() * arr.length)];

function matches(text, words) {
  // فصل الكلمات مع تنظيف الترقيم حتى «بوت؟» تطابق «بوت»
  const tokens = text.replace(/[^\p{L}\p{N}\s]/gu, ' ').split(/\s+/).filter(Boolean);
  for (const w of words) {
    // الكلمات القصيرة (جم، كم، كام) تطابق فقط ككلمة كاملة حتى ما تنطلي على «جملة» أو «كمّي»
    if (w.length <= 3) {
      if (tokens.includes(w)) return true;
    } else if (text.includes(w)) {
      return true;
    }
  }
  return false;
}

const INTENTS = {
  price: ['كم السعر', 'كم سعر', 'بكم', 'بكام', 'وش السعر', 'وش سعر', 'السعر', 'السعر كم', 'سعره', 'سعرها', 'بقد ايه', 'قد ايه', 'جم', 'كام', 'تكلف', 'price', 'how much', 'howmuch'],
  link: ['الرابط', 'رابط', 'لينك', 'اللينك', 'لينكك', 'كيف اطلب', 'كيف اشتري', 'وين اطلب', 'وين القاه', 'وين الاقيه', 'وين نلقاه', 'حسابكم', 'حسابك', 'موقعكم', 'موقعك', 'بايو', 'البايو', 'link', 'bio', 'اطلب', 'أطلب', 'order', 'كيف نطلب'],
  greeting: ['هلا', 'هلو', 'هاي', 'مرحبا', 'مرحبتين', 'السلام عليكم', 'سلام عليكم', 'صباح الخير', 'مساء الخير', 'مسا الخير', 'اهلا', 'أهلا', 'حيالله', 'ياهلا', 'نورتو', 'نورتوا', 'hello', 'hi ', 'hi', 'هايي'],
  shipping: ['توصيل', 'شحن', 'دليفري', 'توصلون', 'توصلكم', 'التوصيل', 'deliver', 'shipping', 'وين توصلون', 'دفع عند الاستلام', 'كاش'],
  bot: ['بوت', 'روبوت', 'روبت', 'ذكاء اصطناعي', 'ذكاء', 'انسان', 'إنسان', 'حقيقي', 'انت واحد', 'انتي', 'مين يرد', 'مين يكلمي', 'ردك الياي', 'robot', 'bot ', 'ai ', 'ذكيا'],
  thanks: ['يعطيك العافية', 'الله يعطيك', 'شكرا', 'مشكور', 'تسلم', 'يسلمو', 'ثانكس', 'thanks', 'thank you', 'جزاك الله'],
  praise: ['حلو', 'جميل', 'ممتاز', 'رهيب', 'ما شاء الله', 'ماشاء الله', 'قمر', 'فنان', 'كفو', 'ودي', 'ابداع', 'إبداع', 'تحفه', 'تحفة', 'روعه', 'روعة', 'أحلى', 'احلى'],
  questionMark: ['؟', '?'],
  questionWords: ['وش ', 'ليش ', 'متى ', 'وين ', 'كيف ', 'هل ', 'ايش ', 'إيش ', 'امتى ', 'ليش', 'شنو ']
};

function detectIntent(text, norm) {
  if (matches(norm, INTENTS.bot)) return 'bot';
  if (matches(norm, INTENTS.price)) return 'price';
  if (matches(norm, INTENTS.link)) return 'link';
  if (matches(norm, INTENTS.shipping)) return 'shipping';
  if (matches(norm, INTENTS.thanks)) return 'thanks';
  if (matches(norm, INTENTS.praise)) return 'praise';
  if (matches(norm, INTENTS.greeting)) return 'greeting';
  if (INTENTS.questionMark.some((q) => text.includes(q)) || matches(norm, INTENTS.questionWords)) return 'question';
  return 'general';
}

/**
 * توليد رد بقواعد اللغة العربية
 * @returns {string|null} الرد، أو null إذا الأفضل الصمت
 */
function generateRulesReply(item, agentCfg, chanceBaseline = 0.35) {
  const norm = require('../filters').normalizeArabic(item.text || '');
  const intent = detectIntent(item.text || '', norm);
  const p = agentCfg.product || {};
  const seller = agentCfg.seller_name || 'صاحب البث';

  switch (intent) {
    case 'price':
      if (p.price) {
        return pick([
          `السعر ${p.price}${p.notes ? '، و' + p.notes : ''}`,
          `سؤال متكرر، السعر ${p.price} والتوصيل متوفر`,
          `يا هلا، السعر ${p.price}`
        ]);
      }
      return `سؤال حلو، ${seller} بيفصّلك كل التفاصيل`;

    case 'link':
      if (p.link) {
        return pick([
          `تلقونه ${p.link}`,
          `الطلب من ${p.link}`
        ]);
      }
      return `كل التفاصيل والطلب من ${seller} مباشرة`;

    case 'shipping':
      if (p.notes) return `${p.notes}`;
      return `التوصيل متوفر، واسأل ${seller} عن منطقتك`;

    case 'greeting':
      return pick([
        'يا هلا وغلا فيك',
        'حياك الله، نورت البث',
        'أهلا فيك، تفضل معنا'
      ]);

    case 'bot':
      return 'صراحة أنا مساعد ذكي صوتي، أساعد في الرد على استفساراتكم خلال البث';

    case 'thanks':
      return pick(['الله يعافيك', 'تسلم يا غالي', 'يا هلا فيك']);

    case 'praise':
      return pick(['الله يسلمك', 'تسلم، ذوقك العالي', 'يا بعد حيي']);

    case 'question':
      return pick([
        `سؤال واضح، ${seller} بيجاوبك بالتفصيل`,
        'وش رايك تخلي السؤال بصوت عالي عشان نرد عليك'
      ]);

    case 'general':
    default: {
      // ما نرد على كل تعليق — نسبة قابلة للضبط حتى ما يصير إزعاج
      if (Math.random() < chanceBaseline) {
        return pick([
          'سمعناك يا بطل',
          'كلامك سمعناه',
          'تفاعل جميل، يسعدنا',
          'حياك الله'
        ]);
      }
      return null;
    }
  }
}

/** ردود الأحداث (هدية/فولو/دخول/لايك) — بدون LLM لأنها قوالب */
function generateEventReply(item, agentCfg) {
  const name = item.user || '';
  switch (item.type) {
    case 'gift': {
      const gift = item.giftName || 'هدية';
      const cnt = item.repeat > 1 ? ` × ${item.repeat}` : '';
      return pick([
        `الله يعطيك العافية ${name} على ${gift}${cnt}، تسلم يدك`,
        `يا سلام عليك ${name}، ${gift}${cnt} وصلت، ما قصرت`,
        `مشكور ${name} على ${gift}${cnt}، ذوقك الرفيع`
      ]);
    }
    case 'follow':
      return pick([
        `حياك الله ${name} كمتابع جديد، نورت العائلة`,
        `أهلا بك ${name}، فرحنا بفولوك`,
        `${name} من متابعينا الجدد، يا هلا فيك`
      ]);
    case 'share':
      return pick([
        `مشكور ${name} على المشاركة، ما قصرت`,
        `${name} شارك البث، الله يجزاك خير`
      ]);
    case 'join':
      return pick([
        'يا هلا بالجالسين الجدد، نورتوا البث',
        'أهلا فيكم جميعاً، تفضلوا معنا'
      ]);
    case 'like':
      return pick([
        'اللايكات واصلة، الله يجزاكم خير',
        'قلوبكم وصلت، ما شاء الله'
      ]);
    default:
      return null;
  }
}

module.exports = { generateRulesReply, generateEventReply, detectIntent };
