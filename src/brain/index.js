/**
 * موجّه العقل — يختار أفضل مزوّد متاح:
 * Groq (مجاني وسريع) → Gemini (مجاني) → Ollama (محلي) → قواعد عربية (بدون أي شيء)
 */
const groq = require('./groq');
const gemini = require('./gemini');
const ollama = require('./ollama');
const rules = require('./rules');

class Brain {
  constructor(cfg, logger) {
    this.cfg = cfg;
    this.log = logger;
    this.activeProvider = null;
    this._ollamaCache = { ok: false, at: 0 };
  }

  async detectProvider() {
    const pref = this.cfg.brain?.provider || 'auto';
    const groqKey = process.env.GROQ_API_KEY || '';
    const geminiKey = process.env.GEMINI_API_KEY || '';

    if (pref === 'rules') return 'rules';
    if (pref === 'groq') {
      if (!groq.available(groqKey)) {
        this.log.warn('اخترت Groq لكن مفتاح GROQ_API_KEY غير موجود في ملف .env');
        return 'rules';
      }
      return 'groq';
    }
    if (pref === 'gemini') {
      if (!gemini.available(geminiKey)) {
        this.log.warn('اخترت Gemini لكن مفتاح GEMINI_API_KEY غير موجود في ملف .env');
        return 'rules';
      }
      return 'gemini';
    }
    if (pref === 'ollama') return 'ollama';

    // auto: سرعة Groq أولاً ثم حصة Gemini ثم Ollama ثم القواعد
    if (groq.available(groqKey)) return 'groq';
    if (gemini.available(geminiKey)) return 'gemini';

    const now = Date.now();
    if (now - this._ollamaCache.at > 60000) {
      this._ollamaCache.ok = await ollama.available(this.cfg.brain?.ollama?.url || 'http://127.0.0.1:11434');
      this._ollamaCache.at = now;
    }
    if (this._ollamaCache.ok) return 'ollama';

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
        const reply = await groq.generate({
          item, history, cfg: this.cfg, apiKey: process.env.GROQ_API_KEY
        });
        return { reply: this._clamp(reply), provider: 'groq' };
      } catch (err) {
        this.log.error(`Groq فشل (${err.message}) — جاري التحويل للمزوّد التالي`);
      }
    }

    if ((provider === 'gemini' || (provider === 'groq' && gemini.available(process.env.GEMINI_API_KEY))) && provider !== 'ollama') {
      // Gemini: اختيار مباشر أو احتياط بعد فشل Groq
      if (gemini.available(process.env.GEMINI_API_KEY || '')) {
        try {
          const reply = await gemini.generate({
            item, history, cfg: this.cfg, apiKey: process.env.GEMINI_API_KEY
          });
          return { reply: this._clamp(reply), provider: 'gemini' };
        } catch (err) {
          this.log.error(`Gemini فشل (${err.message}) — جاري التحويل للمزوّد التالي`);
        }
      }
    }

    if ((provider === 'ollama') || (provider !== 'ollama' && await this._ollamaUp())) {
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

  _clamp(reply) {
    if (!reply) return reply;
    const max = this.cfg.limits?.reply_max_chars || 160;
    if (reply.length <= max) return reply;
    return reply.slice(0, max - 1).replace(/\s+\S*$/, '') + '…';
  }
}

module.exports = { Brain };
