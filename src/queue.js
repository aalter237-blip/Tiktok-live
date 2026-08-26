/**
 * طابور الردود — أولويات + دمج المكرر + احترام حدود الإزعاج
 */
const EventEmitter = require('events');

const PRIORITY = {
  gift: 30,      // الهدايا أول شيء
  follow: 20,
  chat: 10,
  like: 5,
  join: 2
};

class ReplyQueue extends EventEmitter {
  constructor(cfg) {
    super();
    this.cfg = cfg;
    this.items = [];
    this.recentKeys = new Map(); // مفتاح الدمج → وقت آخر رد
  }

  get length() {
    return this.items.length;
  }

  /** إضافة عنصر للطابور */
  push(item) {
    const limits = this.cfg.limits || {};
    const filters = this.cfg.filters || {};

    // دمج التعليقات المتطابقة خلال نافذة زمنية (سؤال واحد = جواب واحد)
    if (item.type === 'chat' && item.dedupeKey) {
      const win = (filters.dedupe_window_sec || 20) * 1000;
      const last = this.recentKeys.get(item.dedupeKey);
      if (last && Date.now() - last < win) {
        this.emit('merged', item);
        return false;
      }
    }

    if (this.items.length >= (limits.max_queue || 20)) {
      // الطابور ممتلئ: نرمي أقل أولوية (الموجود وليس الجديد إن كان الجديد أهم)
      const minIdx = this._minIndex();
      if (minIdx !== -1 && PRIORITY[this.items[minIdx].type] <= (PRIORITY[item.type] || 0)) {
        const dropped = this.items.splice(minIdx, 1)[0];
        this.emit('dropped', dropped);
      } else {
        this.emit('dropped', item);
        return false;
      }
    }

    item.enqueuedAt = Date.now();
    this.items.push(item);
    this.items.sort((a, b) => (PRIORITY[b.type] || 0) - (PRIORITY[a.type] || 0));
    return true;
  }

  /** تسجيل أن هذا النوع اتنطق (للدمج) */
  markAnswered(item) {
    if (item.type === 'chat' && item.dedupeKey) {
      this.recentKeys.set(item.dedupeKey, Date.now());
      // تنظيف دوري
      if (this.recentKeys.size > 300) {
        const cutoff = Date.now() - 120000;
        for (const [k, t] of this.recentKeys) if (t < cutoff) this.recentKeys.delete(k);
      }
    }
  }

  _minIndex() {
    let idx = -1;
    let min = Infinity;
    this.items.forEach((it, i) => {
      const p = PRIORITY[it.type] || 0;
      if (p < min) { min = p; idx = i; }
    });
    return idx;
  }

  pop() {
    return this.items.shift() || null;
  }

  clear() {
    this.items = [];
  }
}

module.exports = { ReplyQueue, PRIORITY };
