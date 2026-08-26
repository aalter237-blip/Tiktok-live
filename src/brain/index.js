/**
 * موجّه العقل — يختار أفضل مزوّد متاح:
 * Groq (مجاني وسريع، عدة مفاتيح) → Gemini (مجاني، عدة مفاتيح) → Ollama (محلي) → قواعد عربية
 * كل مزوّد يوزع طلباته على كل مفاتيحه المتاحة ويبرد المفتاح الذي يوصل حده تلقائياً.
 */
const groq = require('./groq');
const gemini = require('./gemini');
const ollama = require('./ollama');
const rules = require('./rules');
const { KeyPool, keysFromEnv } = require('./keypool');

class Brain {
  constructor(cfg, logger) {
    this.cfg = cfg;
    this.log = logger;
    this.activeProvider = null;
    this._ollamaCache = { ok: false, at: 0 };

    // مجمّعات المفاتيح: كل مفتاح = مشروع/حساب بحصته المستقلة
    this.groqPool = new KeyPool(keysFromEnv('GROQ'), 'Groq');
    this.geminiPool = new KeyPool(keysFromEnv('GEMINI'), 'Gemini');
  }

  async detectProvider() {
    const pref = this.cfg.brain?.provider || 'auto';

    if (pref === 'rules') return 'rules';
    if (pref === 'groq') {
      if (!this.groqPool.size) {
        this.log.warn('اخترت Groq لكن ما في مفاتيح GROQ_API_KEY(S) في ملف .env');
        return 'rules';
      }
      return 'groq';
    }
    if (pref === 'gemini') {
      if (!this.geminiPool.size) {
        this.log.warn('اخترت Gemini لكن ما في مفاتيح GEMINI_API_KEY(S) في ملف .env');
        return 'rules';
      }
      return 'gemini';
    }
    if (pref === 'ollama') return 'ollama';

    // auto: سرعة Groq أولاً ثم حصص Gemini ثم Ollama ثم القواعد
    if (this.groqPool.size) return 'groq';
    if (this.geminiPool.size) return 'gemini';
    if (await this._ollamaUp()) return 'ollama';
    return 'rules';
  }

  /** توليد رد نصي لأي عنصر */
  async generate(item, history) {
    // أحداث الفولو/الهدية/الدخول: قوالب سريعة (أسرع من استدعاء نموذج)
    if (item.type !== 'chat') {
      return { reply: rules.generateEventReply(item, this.cfg), provider: 'templates' };
    }

    const provider = await this.detectProvider();
    this.activeProvider = provider;

    if (provider === 'groq') {
      try {
        const reply = await groq.generate({ item, history, cfg: this.cfg, pool: this.groqPool, log: this.log });
        return { reply: this._clamp(reply), provider: 'groq' };
      } catch (err) {
        this.log.error(`${err.message} — جاري التحويل للمزوّد التالي`);
      }
    }

    // Gemini: اختيار مباشر أو احتياط بعد فشل Groq
    if (provider !== 'ollama' && this.geminiPool.size) {
      try {
        const reply = await gemini.generate({ item, history, cfg: this.cfg, pool: this.geminiPool, log: this.log });
        return { reply: this._clamp(reply), provider: 'gemini' };
      } catch (err) {
        this.log.error(`${err.message} — جاري التحويل للمزوّد التالي`);
      }
    }

    // Ollama: اختيار مباشر أو احتياط
    if (provider === 'ollama' || (provider !== 'ollama' && await this._ollamaUp())) {
      try {
        const reply = await ollama.generate({ item, history, cfg: this.cfg });
        return { reply: this._clamp(reply), provider: 'ollama' };
      } catch (err) {
        this.log.error(`Ollama فشل (${err.message}) — جاري التحويل للقواعد`);
      }
    }

    // المزوّد الأخير: قواعد عربية محلية — لا تفشل أبداً
    const reply = rules.generateRulesReply(item, this.cfg.agent || {});
    return { reply, provider: 'rules' };
  }

  async _ollamaUp() {
    const now = Date.now();
    if (now - this._ollamaCache.at > 60000) {
      this._ollamaCache.ok = await ollama.available(this.cfg.brain?.ollama?.url || 'http://127.0.0.1:11434');
      this._ollamaCache.at = now;
    }
    return this._ollamaCache.ok;
  }

  /** حالة المفاتيح للوحة */
  keyStatus() {
    return {
      groq: { count: this.groqPool.size, available: this.groqPool.availableCount, keys: this.groqPool.status() },
      gemini: { count: this.geminiPool.size, available: this.geminiPool.availableCount, keys: this.geminiPool.status() }
    };
  }

  _clamp(reply) {
    if (!reply) return reply;
    const max = this.cfg.limits?.reply_max_chars || 160;
    if (reply.length <= max) return reply;
    return reply.slice(0, max - 1).replace(/\s+\S*$/, '') + '…';
  }
}

module.exports = { Brain };
