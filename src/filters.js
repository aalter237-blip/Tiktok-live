/**
 * فلاتر الحماية — تمنع قراءة السبام والروابط والإهانات على الهواء
 */

// تطبيع النص العربي: حذف التشكيل والتطويل وتوحيد الألف والهمزات
const DIACRITICS = /[\u0610-\u061A\u064B-\u065F\u0670\u06D6-\u06ED\u0640]/g;

function normalizeArabic(text) {
  if (!text) return '';
  return String(text)
    .replace(DIACRITICS, '')
    .replace(/[أإآٱ]/g, 'ا')
    .replace(/ى/g, 'ي')
    .replace(/ؤ/g, 'و')
    .replace(/ئ/g, 'ي')
    .replace(/ة/g, 'ه')
    .replace(/[\u200c\u200d\u200e\u200f\u202a-\u202e]/g, '')
    .toLowerCase()
    .trim();
}

// كشف الروابط بأشكالها (حتى المكتوبة بطرق ملتوية)
const LINK_PATTERNS = [
  /https?:\/\//i,
  /www\./i,
  /\b[\w.-]+\.(com|net|org|io|co|me|tv|xyz|shop|store|online|site|app|link|info|biz)\b/i,
  /\b(t\.me|bit\.ly|cutt\.ly|tinyurl|is\.gd|shorturl)\b/i,
  /(دوت|نقطه|نقطة)\s*(كوم|com)/i,
  /\b(واتس|واتساب|whatsapp|wa\.me|تيليجرام|تيليقرام|تلغرام|telegram|انستقرام|انستا|instagram|سناب|snapchat|تيك توك|تيكتوك)\s*[:：]?\s*[\w@+]/i
];

const EMOJI_ONLY = /^[\p{Extended_Pictographic}\p{Emoji_Component}\s\u200d\ufe0f]*$/u;

function hasLink(text) {
  return LINK_PATTERNS.some((re) => re.test(text));
}

function isEmojiOnly(text) {
  const t = (text || '').trim();
  if (!t) return true;
  return EMOJI_ONLY.test(t);
}

function containsBanned(text, bannedWords) {
  const norm = normalizeArabic(text);
  for (const raw of bannedWords || []) {
    const w = normalizeArabic(raw);
    if (w && norm.includes(w)) return raw;
  }
  return null;
}

/**
 * فحص تعليق قبل دخوله الطابور
 * @returns {{ok: boolean, reason?: string, matched?: string}}
 */
function checkComment(text, filtersCfg, perUserState, userId, now = Date.now()) {
  const text_ = (text || '').trim();

  if (!text_) return { ok: false, reason: 'فارغ' };
  if (text_.length > (filtersCfg.max_comment_len || 220)) return { ok: false, reason: 'تعليق طويل جداً' };

  if (filtersCfg.ignore_emoji_only !== false && isEmojiOnly(text_)) return { ok: false, reason: 'إيموجي فقط' };

  if (filtersCfg.block_links !== false && hasLink(text_)) return { ok: false, reason: 'يحتوي رابط' };

  const banned = containsBanned(text_, filtersCfg.banned_words || []);
  if (banned) return { ok: false, reason: 'كلمة ممنوعة', matched: banned };

  // تبريد لكل مستخدم حتى ما واحد يعرقل البث
  if (perUserState) {
    const st = perUserState.get(userId);
    if (st && now - st.lastReplyAt < ((filtersCfg.per_user_cooldown_sec || 20) * 1000)) {
      return { ok: false, reason: `تبريد مستخدم (${Math.ceil(((filtersCfg.per_user_cooldown_sec || 20) * 1000 - (now - st.lastReplyAt)) / 1000)}ث)` };
    }
  }

  return { ok: true };
}

// تطبيع لدمج التعليقات المتكررة (نفس السؤال من ناس مختلفين)
function dedupeKey(text) {
  return normalizeArabic(text)
    .replace(/[^\p{L}\p{N}\s]/gu, '')   // حذف كل الترقيم بما فيه علامات الاستفهام
    .replace(/\s+/g, ' ')
    .trim()
    .slice(0, 80);
}

module.exports = { normalizeArabic, hasLink, isEmojiOnly, containsBanned, checkComment, dedupeKey };
