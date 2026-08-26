/**
 * الاكتشاف التلقائي على الشبكة المحلية (UDP)
 * تطبيق أندرويد يرسل حزمة «TIKTOK-LIVE-AGENT?» على المنفذ 8790 → الخادم يجيب بعنوانه
 * فيكفي ضغطة «اكتشاف الخادم» في التطبيق بدل كتابة IP الكمبيوتر يدوياً.
 */
const dgram = require('dgram');

const MAGIC = 'TIKTOK-LIVE-AGENT?';

function startDiscovery({ port = 8790, logger, info }) {
  const socket = dgram.createSocket({ type: 'udp4', reuseAddr: true });
  let closed = false;

  socket.on('error', (err) => {
    // المنفذ مشغول أو ممنوع — لا يُسقط الوكيل، فقط يتوقف الاكتشاف
    if (!closed) logger?.warn?.(`الاكتشاف التلقائي متوقف (${err.message}) — اكتب عنوان الخادم يدوياً في التطبيق`);
    close();
  });

  socket.on('message', (msg, rinfo) => {
    if (!msg.toString('utf8').trim().startsWith('TIKTOK-LIVE')) return;
    let payload;
    try {
      payload = Buffer.from(JSON.stringify(typeof info === 'function' ? info() : info || {}), 'utf8');
    } catch (_) { return; }
    socket.send(payload, rinfo.port, rinfo.address, (err) => {
      if (err && !closed) logger?.warn?.(`تعذر الرد على طلب اكتشاف: ${err.message}`);
    });
  });

  socket.bind(port, '0.0.0.0', () => {
    try { socket.setBroadcast(true); } catch (_) { /* غير مدعوم على بعض الأنظمة */ }
    logger?.ok?.(`الاكتشاف التلقائي للتطبيق جاهز (UDP ${port})`);
  });

  function close() {
    if (closed) return;
    closed = true;
    try { socket.close(); } catch (_) { /* مغلَق مسبقاً */ }
  }

  return { socket, port, close };
}

module.exports = { startDiscovery, MAGIC };
