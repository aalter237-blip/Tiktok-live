/**
 * مجمّع مفاتيح API — يوزع الطلبات على عدة مفاتيح لزيادة الحصص المجانية
 * - توزيع round-robin بين المفاتيح المتاحة
 * - تبريد تلقائي: المفتاح الذي يوصل حدّه بالدقيقة يبرد 65 ثانية،
 *   واللي يوصل حده اليومي يبرد ساعتين ثم يجرب من جديد
 * - المفتاح الخاطئ (401/403) يبرد ساعة كاملة
 */

class KeyPool {
  /**
   * @param {string[]} keys قائمة المفاتيح الخام
   * @param {string} name اسم المزوّد (للسجلات)
   */
  constructor(keys, name = 'keypool') {
    this.name = name;
    const uniq = [...new Set((keys || []).map((k) => String(k).trim()).filter((k) => k.length > 10))];
    this.keys = uniq.map((key) => ({
      key,
      masked: key.length > 14 ? `${key.slice(0, 8)}…${key.slice(-4)}` : '***',
      cooldownUntil: 0,
      fails: 0
    }));
    this.rr = 0;
  }

  get size() {
    return this.keys.length;
  }

  /** عدد المفاتيح الجاهزة الآن */
  get availableCount() {
    const now = Date.now();
    return this.keys.filter((k) => now >= k.cooldownUntil).length;
  }

  /** المفتاح التالي المتاح (round-robin) أو null */
  pick() {
    const now = Date.now();
    const avail = this.keys.filter((k) => now >= k.cooldownUntil);
    if (!avail.length) return null;
    return avail[this.rr++ % avail.length];
  }

  reportSuccess(entry) {
    if (entry) entry.fails = 0;
  }

  /**
   * تسجيل فشل مفتاح وضبط فترة تبريده حسب نوع الخطأ
   * @returns {{retryable: boolean, cooldownMs: number}}
   */
  reportFailure(entry, status, body) {
    if (!entry) return { retryable: false, cooldownMs: 0 };
    entry.fails++;
    const text = String(body || '');
    let cooldownMs = 0;

    if (status === 429) {
      // حدّ بالدقيقة → برد قصير | حدّ يومي → برد ساعتين ثم إعادة محاولة
      cooldownMs = /day|daily|perday|tpd|يوم/i.test(text) ? 2 * 3600 * 1000 : 65 * 1000;
    } else if (status === 401 || status === 403) {
      cooldownMs = 3600 * 1000; // مفتاح خاطئ أو ممنوع
    } else if (status >= 500 || !status) {
      cooldownMs = 0; // خطأ سيرفر/شبكة — المفتاح ما له ذنب
    }

    if (cooldownMs > 0) entry.cooldownUntil = Date.now() + cooldownMs;
    return {
      retryable: cooldownMs === 0 || this.availableCount > 0,
      cooldownMs
    };
  }

  /** حالة المفاتيح للعرض */
  status() {
    const now = Date.now();
    return this.keys.map((k) => ({
      key: k.masked,
      cooling: k.cooldownUntil > now,
      cooldownRemainSec: Math.max(0, Math.round((k.cooldownUntil - now) / 1000)),
      fails: k.fails
    }));
  }
}

/**
 * قراءة المفاتيح من متغيرات البيئة بأي صيغة:
 *   GEMINI_API_KEYS=key1,key2,key3   (مفضلة — مفصولة بفواصل أو أسطر)
 *   GEMINI_API_KEY=key1              (توافق خلفي)
 *   GEMINI_API_KEY_2=key2 ... _10    (أرقام اختيارية)
 */
function keysFromEnv(prefix) {
  const keys = [];
  const push = (v) => {
    if (!v) return;
    String(v).split(/[,\n;]/).forEach((k) => {
      k = k.trim();
      if (k) keys.push(k);
    });
  };
  push(process.env[`${prefix}_API_KEYS`]);
  push(process.env[`${prefix}_API_KEY`]);
  for (let i = 2; i <= 10; i++) push(process.env[`${prefix}_API_KEY_${i}`]);
  return [...new Set(keys)];
}

module.exports = { KeyPool, keysFromEnv };
