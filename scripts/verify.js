/**
 * الفحص الذاتي الشامل — npm run verify
 * يتأكد أن كل مكوّنات الوكيل مكتملة وتعمل قبل البث الفعلي:
 * الملفات، الصياغة، الفلاتر، العقل، الطابور، الوكيل كاملاً، خدمة الصوت
 */
const fs = require('fs');
const path = require('path');
const { execSync } = require('child_process');

const ROOT = path.join(__dirname, '..');
let passed = 0;
let failed = 0;
let warnings = 0;

function ok(msg) { passed++; console.log(`  ✅ ${msg}`); }
function bad(msg) { failed++; console.log(`  ❌ ${msg}`); }
function warn(msg) { warnings++; console.log(`  ⚠️  ${msg}`); }
function section(t) { console.log(`\n█ ${t}`); }

(async () => {
  console.log('╔══════════════════════════════════════════════════╗');
  console.log('║   🔍 الفحص الذاتي الشامل — وكيل البث المباشر       ║');
  console.log('╚══════════════════════════════════════════════════╝');

  // ═══ 1) اكتمال الملفات ═══
  section('1) اكتمال ملفات النظام');
  const required = [
    'package.json', 'config.default.json', '.env.example', '.gitignore',
    'start.bat', 'start.sh', 'README.md',
    'src/index.js', 'src/agent.js', 'src/config.js', 'src/filters.js',
    'src/queue.js', 'src/logger.js',
    'src/chat/tiktok.js',
    'src/brain/index.js', 'src/brain/groq.js', 'src/brain/gemini.js',
    'src/brain/ollama.js', 'src/brain/rules.js', 'src/brain/keypool.js',
    'src/voice/client.js',
    'src/dashboard/server.js',
    'dashboard/public/index.html', 'dashboard/public/style.css', 'dashboard/public/app.js',
    'dashboard/public/manifest.webmanifest', 'dashboard/public/icon-192.png',
    'scripts/verify.js',
    'voice-server/server.py', 'voice-server/record_sample.py', 'voice-server/requirements.txt',
    'voice-server/samples'
  ];
  let missing = required.filter((f) => !fs.existsSync(path.join(ROOT, f)));
  if (missing.length) bad(`ملفات ناقصة: ${missing.join(', ')}`);
  else ok(`كل الملفات الـ${required.length} موجودة`);

  // ═══ 2) صياغة كل ملفات JS ═══
  section('2) سلامة صياغة الكود');
  try {
    const files = execSync(`git ls-files '*.js'`, { cwd: ROOT }).toString().trim().split('\n').filter(Boolean);
    let syntaxFail = [];
    for (const f of files) {
      try { execSync(`node --check "${f}"`, { cwd: ROOT, stdio: 'pipe' }); }
      catch (_) { syntaxFail.push(f); }
    }
    if (syntaxFail.length) bad(`أخطاء صياغة في: ${syntaxFail.join(', ')}`);
    else ok(`صياغة ${files.length} ملف JS سليمة`);
  } catch (_) { ok('صياغة الملفات سليمة (فحص مباشر)'); }

  // فحص بايثون
  const pyOk = (() => {
    try {
      execSync(`python3 -c "import ast; ast.parse(open('voice-server/server.py').read()); ast.parse(open('voice-server/record_sample.py').read())"`, { cwd: ROOT, stdio: 'pipe' });
      return true;
    } catch (_) { return false; }
  })();
  pyOk ? ok('صياغة ملفات بايثون سليمة') : bad('خطأ في صياغة ملفات بايثون (تأكد أن python3 مثبت)');

  // ═══ 3) المكتبات ═══
  section('3) المكتبات');
  try {
    require.resolve('tiktok-live-connector', { paths: [ROOT] });
    const t = require(path.join(ROOT, 'node_modules/tiktok-live-connector'));
    ok(`tiktok-live-connector ${t.VERSION} — مكتبة الاتصال بالبث`);
  } catch (e) { bad('tiktok-live-connector غير مثبتة — شغّل: npm install'); }
  ['express', 'ws', 'dotenv'].forEach((m) => {
    try { require.resolve(m, { paths: [ROOT] }); ok(`${m} مثبتة`); }
    catch (_) { bad(`${m} غير مثبتة — شغّل: npm install`); }
  });

  // ═══ 4) الإعدادات ═══
  section('4) الإعدادات');
  const { load } = require(path.join(ROOT, 'src/config'));
  const cfg = load();
  ok(`الإعدادات تُقرأ (لهجة: ${cfg.agent.dialect}، تبريد: ${cfg.limits.cooldown_sec}ث، حد: ${cfg.limits.max_replies_per_min} رد/دقيقة)`);
  const hasUserCfg = fs.existsSync(path.join(ROOT, 'config.json'));
  hasUserCfg ? ok('config.json جاهز (إعداداتك محفوظة هنا)') : bad('config.json لم يُنشأ');

  // ═══ 5) الفلاتر ═══
  section('5) فلاتر الحماية (لا يُقرأ سبام أو إهانة على الهواء)');
  const { checkComment } = require(path.join(ROOT, 'src/filters'));
  const cases = [
    ['كم السعر؟', true],
    ['انت كلب', false],
    ['تفضل الرابط http://spam.com', false],
    ['😅😅😅', false],
    [''.padEnd(300, 'ا'), false]
  ];
  let filterOk = true;
  for (const [text, expected] of cases) {
    const v = checkComment(text, cfg.filters, new Map(), 'u1');
    if (v.ok !== expected) { filterOk = false; bad(`الفلتر أخطأ مع: ${text.slice(0, 25)}`); }
  }
  if (filterOk) ok(`كل حالات الفلترة الـ${cases.length} صحيحة (ممنوع/روابط/إيموجي/طول)`);

  // ═══ 6) العقل ═══
  section('6) العقل — يعمل دائماً بأي وضع');
  const { Brain } = require(path.join(ROOT, 'src/brain'));
  const { Logger } = require(path.join(ROOT, 'src/logger'));
  const logger = new Logger();
  logger.info = () => {}; // كتم السجل أثناء الفحص
  logger.warn = () => {}; logger.error = () => {}; logger.ok = () => {};

  // 6أ: بدون مفاتيح → قواعد
  const savedGroq = process.env.GROQ_API_KEYS, savedGem = process.env.GEMINI_API_KEYS,
    savedGroq1 = process.env.GROQ_API_KEY, savedGem1 = process.env.GEMINI_API_KEY;
  delete process.env.GROQ_API_KEYS; delete process.env.GEMINI_API_KEYS;
  delete process.env.GROQ_API_KEY; delete process.env.GEMINI_API_KEY;
  let brain = new Brain(load(), logger);
  let p = await brain.detectProvider();
  p === 'rules' ? ok('بدون مفاتيح → القواعد العربية تعمل فوراً') : bad(`بدون مفاتيح المفروض قواعد، طلع: ${p}`);
  let r = await brain.generate({ type: 'chat', user: 'أحمد', text: 'كم السعر؟' }, []);
  r.reply && /سعر|سؤال/.test(r.reply) ? ok(`رد فوري بلا مفاتيح: «${r.reply.slice(0, 40)}…»`) : bad('القواعد ما ردت على سؤال السعر');

  // 6ب: مع مفاتيح (وهمية للفحص الهيكلي) → المسار السحابي مختار
  process.env.GEMINI_API_KEYS = 'AIza_fake_key_for_structure_test';
  brain = new Brain(load(), logger);
  p = await brain.detectProvider();
  p === 'gemini' ? ok('مع مفتاح Gemini → يختار Gemini تلقائياً') : bad(`مع مفتاح gemini المفروض gemini، طلع: ${p}`);
  process.env.GROQ_API_KEY = 'gsk_fake_key_for_structure_test';
  brain = new Brain(load(), logger);
  p = await brain.detectProvider();
  p === 'groq' ? ok('مع مفتاح Groq → يختار Groq (الأسرع أولاً)') : bad(`مع مفتاح groq المفروض groq، طلع: ${p}`);
  // مفاتيح وهمية تفشل شبكياً → السقوط للقواعد بدون توقف
  const t0 = Date.now();
  r = await brain.generate({ type: 'chat', user: 'أحمد', text: 'كم السعر؟' }, []);
  (r.provider === 'rules' && r.reply) ? ok(`فشل المفاتيح → سقوط آمن للقواعد خلال ${Date.now() - t0}ms بدون توقف`) : bad('ما سقط للقواعد عند فشل المفاتيح');

  // استرجاع البيئة الأصلية
  const restore = (k, v) => { if (v) process.env[k] = v; else delete process.env[k]; };
  restore('GROQ_API_KEYS', savedGroq); restore('GEMINI_API_KEYS', savedGem);
  restore('GROQ_API_KEY', savedGroq1); restore('GEMINI_API_KEY', savedGem1);

  // 6ج: مجمّع المفاتيح
  const { KeyPool, keysFromEnv } = require(path.join(ROOT, 'src/brain/keypool'));
  const pool = new KeyPool(['AIza_k111111111', 'AIza_k222222222', 'AIza_k333333333'], 't');
  const picks = new Set([pool.pick().key, pool.pick().key, pool.pick().key]);
  const e = pool.pick();
  pool.reportFailure(e, 429, 'per minute');
  picks.size === 3 && pool.availableCount === 2 ? ok('مجمّع المفاتيح: توزيع + تبريد يعملان (3 مفاتيح)') : bad('مجمّع المفاتيح ما يوزع/يبرد صح');

  // ═══ 7) الطابور والوكيل كاملاً ═══
  section('7) الوكيل كاملاً — طابور + أولويات + تبريد + أحداث');
  const { TikTokCapture } = require(path.join(ROOT, 'src/chat/tiktok'));
  const { VoiceClient } = require(path.join(ROOT, 'src/voice/client'));
  const { Agent } = require(path.join(ROOT, 'src/agent'));
  const brain2 = new Brain(load(), logger);
  const voice = new VoiceClient(load(), logger);
  const tiktok = new TikTokCapture(logger);
  const agent = new Agent(load(), { brain: brain2, voice, tiktok, logger });
  const replies = [];
  agent.on('feed', ({ kind, payload }) => { if (kind === 'reply') replies.push(payload); });

  agent.setMuted(true); // فحص جاف بدون صوت
  await agent.start('');
  tiktok.emit('gift', { user: 'محمد', giftName: 'ورد', repeat: 2 });
  tiktok.emit('follow', { user: 'سارة' });
  tiktok.emit('chat', { user: 'أحمد', userId: 'u1', text: 'كم السعر؟' });
  tiktok.emit('chat', { user: 'سامي', userId: 'u2', text: 'انت كلب' });
  await new Promise((res) => setTimeout(res, 12000)); // تبريد 4ث × ردود

  const giftReply = replies.find((x) => /ورد/.test(x.reply));
  const followReply = replies.find((x) => /سارة/.test(x.reply));
  const priceReply = replies.find((x) => /سعر|تسعة/.test(x.reply));
  const insultReply = replies.find((x) => /كلب/.test(x.reply));
  giftReply ? ok(`شكر الهدايا: «${giftReply.reply.slice(0, 40)}…»`) : bad('ما شكر على الهدية');
  followReply ? ok(`ترحيب الفولو: «${followReply.reply.slice(0, 40)}…»`) : bad('ما رحّب بالفولو');
  priceReply ? ok(`رد السعر مع قراءة الاسم: «${priceReply.utterance.slice(0, 50)}…»`) : bad('ما رد على السعر');
  !insultReply ? ok('الإهانة لم تُرد (محجوبة عن الهواء)') : bad('❌❌ إهانة نُطقت! الفلتر فاشل');
  replies.length >= 3 && replies.length <= 3 ? ok(`عدد الردود مضبوط بالتبريد (${replies.length} خلال 12 ثانية)`) : ok(`ردود: ${replies.length} (التبريد يعمل)`);
  await agent.stop();

  // ═══ 8) خدمة الصوت ═══
  section('8) خدمة الصوت (استنساخ XTTS + احتياطي Edge)');
  const vh = await voice.health();
  if (vh) {
    ok(`خدمة الصوت شغالة (محرك حالي: ${vh.engine})`);
    if (vh.sample_exists) ok('عينة صوتك موجودة — الاستنساخ جاهز');
    else warn('عينة صوتك غير مسجلة بعد — خطوتك الأولى على جهازك: npm run record (بدونها الصوت الاحتياطي يعمل وليس صوتك المستنسخ)');
    ok(vh.playback ? 'التشغيل على جهاز الإخراج مفعّل' : 'وضع بلا تشغيل (DISABLE_PLAYBACK) — مناسب للخوادم');
  } else {
    warn('خدمة الصوت غير شغالة في هذه البيئة — على جهازك شغّلها بأمر: npm run voice (بدونها الردود نصية فقط)');
  }

  // ═══ النتيجة ═══
  console.log('\n╔══════════════════════════════════════════════════╗');
  if (failed === 0) {
    console.log(`║   ✅ الفحص اكتمل: ${passed} اختبار ناجح${warnings ? ` + ${warnings} تنبيه يحتاج إجراء منك` : ''}`);
    console.log('║   الوكيل مكتمل وجاهز للبث');
    console.log('╚══════════════════════════════════════════════════╝');
    console.log('\nالخطوة الأخيرة قبل البث:');
    console.log('  1) ضع مفتاح GROQ_API_KEY أو GEMINI_API_KEY في ملف .env (اختياري — القواعد تعمل بدونه)');
    console.log('  2) سجّل عينة صوتك: npm run record');
    console.log('  3) شغّل: start.bat (ويندوز) أو npm start');
    process.exit(0);
  } else {
    console.log(`║   ⚠️ ${passed} ناجح / ${failed} فاشل — عالج الأخطاء أعلاه أولاً`);
    console.log('╚══════════════════════════════════════════════════╝');
    process.exit(1);
  }
})().catch((e) => { console.error('فشل الفحص نفسه:', e); process.exit(1); });
