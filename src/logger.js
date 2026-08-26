/** مسجّل موحّد: يطبع في الطرفية ويحتفظ بآخر 500 سطر للوحة */
class Logger {
  constructor() {
    this.lines = [];
  }

  _push(level, msg) {
    const line = { ts: new Date().toISOString(), level, msg };
    this.lines.push(line);
    if (this.lines.length > 500) this.lines.shift();
    const tag = { info: 'ℹ️ ', ok: '✅', warn: '⚠️ ', error: '❌' }[level] || '';
    console.log(`${tag}${msg}`);
    return line;
  }

  info(msg) { return this._push('info', msg); }
  ok(msg) { return this._push('ok', msg); }
  warn(msg) { return this._push('warn', msg); }
  error(msg) { return this._push('error', msg); }
  tail(n = 100) { return this.lines.slice(-n); }
}

module.exports = { Logger };
