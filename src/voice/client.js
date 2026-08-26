/**
 * الطبقة 3 (العميل): محرك الصوت — يتصل بخدمة الاستنساخ المحلية
 * الخدمة تولّد الكلام بصوتك المستنسخ (XTTS) وتشغّله على جهاز الإخراج (VB-CABLE)
 */
class VoiceClient {
  constructor(cfg, logger) {
    this.cfg = cfg;
    this.log = logger;
    this.online = false;
    this.lastError = null;
    this._checking = false;
  }

  get url() {
    return (this.cfg.voice?.server_url || 'http://127.0.0.1:8001').replace(/\/+$/, '');
  }

  /** فحص حالة خدمة الصوت */
  async health() {
    try {
      const res = await fetch(`${this.url}/health`, { signal: AbortSignal.timeout(3000) });
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      const data = await res.json();
      this.online = true;
      this.lastError = null;
      return data;
    } catch (err) {
      this.online = false;
      this.lastError = err.message;
      return null;
    }
  }

  /**
   * نطق نص بصوت المستنسخ — ينتظر انتهاء التشغيل أو يرجع مدة تقديرية
   * @returns {{ok: boolean, duration?: number, error?: string}}
   */
  async say(text) {
    try {
      const started = Date.now();
      const res = await fetch(`${this.url}/say`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          text,
          engine: this.cfg.voice?.engine || 'xtts',
          language: this.cfg.voice?.language || 'ar',
          edge_voice: this.cfg.voice?.edge_voice || 'ar-SA-HamedNeural'
        }),
        signal: AbortSignal.timeout(45000)
      });
      if (!res.ok) {
        const body = await res.text().catch(() => '');
        throw new Error(body.slice(0, 200) || `HTTP ${res.status}`);
      }
      const data = await res.json();
      this.online = true;
      this.lastError = null;
      return { ok: true, duration: data.duration || (Date.now() - started) / 1000 };
    } catch (err) {
      this.online = false;
      this.lastError = err.message;
      this.log.error(`خدمة الصوت غير متاحة: ${err.message}`);
      return { ok: false, error: err.message };
    }
  }

  /** توليد مقطع صوتي للمعاينة في المتصفح */
  async tts(text) {
    const res = await fetch(`${this.url}/tts`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        text,
        engine: this.cfg.voice?.engine || 'xtts',
        language: this.cfg.voice?.language || 'ar',
        edge_voice: this.cfg.voice?.edge_voice || 'ar-SA-HamedNeural'
      }),
      signal: AbortSignal.timeout(45000)
    });
    if (!res.ok) {
      const body = await res.text().catch(() => '');
      throw new Error(body.slice(0, 200) || `HTTP ${res.status}`);
    }
    const buf = Buffer.from(await res.arrayBuffer());
    this.online = true;
    return buf; // bytes بصيغة wav
  }
}

module.exports = { VoiceClient };
