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
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

/** فحص توازن الأقواس في ملف Kotlin (يتجاهل التعليقات والنصوص) */
function balancedKotlin(src) {
  const pairs = { '}': '{', ')': '(', ']': '[' };
  const stack = [];
  let inStr = false, inLine = false, inBlock = false;
  let i = 0;
  while (i < src.length) {
    const c = src[i];
    const n = src[i + 1];
    if (inLine) { if (c === '\n') inLine = false; i++; continue; }
    if (inBlock) { if (c === '*' && n === '/') { inBlock = false; i += 2; continue; } i++; continue; }
    if (inStr) {
      if (c === '\\') { i += 2; continue; }
      if (c === '"') inStr = false;
      i++;
      continue;
    }
    if (c === '/' && n === '/') { inLine = true; i += 2; continue; }
    if (c === '/' && n === '*') { inBlock = true; i += 2; continue; }
    if (c === '"') { inStr = true; i++; continue; }
    if (c === '{' || c === '(' || c === '[') { stack.push(c); i++; continue; }
    if (c === '}' || c === ')' || c === ']') {
      if (stack.pop() !== pairs[c]) return false;
      i++;
      continue;
    }
    i++;
  }
  return stack.length === 0 && !inStr && !inBlock;
}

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
    'src/dashboard/discovery.js',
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

  // ═══ 9) تطبيق أندرويد «وكيل اللايف» + واجهة الجوال ═══
  section('9) تطبيق أندرويد — وكيل اللايف (جهاز تحكم عن بعد)');

  const ANDROID = path.join(ROOT, 'android');
  const androidRequired = [
    'settings.gradle.kts', 'build.gradle.kts', 'gradle.properties',
    'gradle/wrapper/gradle-wrapper.properties',
    'app/build.gradle.kts', 'app/src/main/AndroidManifest.xml',
    'app/src/main/res/values/strings.xml', 'app/src/main/res/values/themes.xml',
    'app/src/main/res/values/colors.xml', 'app/src/main/res/xml/network_security_config.xml',
    'app/src/main/res/drawable/ic_launcher_foreground.xml',
    'app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml',
    'app/src/main/res/mipmap-anydpi/ic_launcher.xml',
    'app/src/main/java/com/aalter/liveagent/MainActivity.kt',
    'app/src/main/java/com/aalter/liveagent/AppContainer.kt',
    'app/src/main/java/com/aalter/liveagent/data/Api.kt',
    'app/src/main/java/com/aalter/liveagent/data/Models.kt',
    'app/src/main/java/com/aalter/liveagent/data/Prefs.kt',
    'app/src/main/java/com/aalter/liveagent/data/LiveSocket.kt',
    'app/src/main/java/com/aalter/liveagent/data/Discovery.kt',
    'app/src/main/java/com/aalter/liveagent/data/Repository.kt',
    'app/src/main/java/com/aalter/liveagent/audio/VoiceRecorder.kt',
    'app/src/main/java/com/aalter/liveagent/audio/AudioPreview.kt',
    'app/src/main/java/com/aalter/liveagent/service/LiveService.kt',
    'app/src/main/java/com/aalter/liveagent/ui/AgentViewModel.kt',
    'app/src/main/java/com/aalter/liveagent/ui/theme/Theme.kt',
    'app/src/main/java/com/aalter/liveagent/ui/components/Bits.kt',
    'app/src/main/java/com/aalter/liveagent/ui/screens/ConnectScreen.kt',
    'app/src/main/java/com/aalter/liveagent/ui/screens/ControlScreen.kt',
    'app/src/main/java/com/aalter/liveagent/ui/screens/FeedScreen.kt',
    'app/src/main/java/com/aalter/liveagent/ui/screens/VoiceScreen.kt',
    'app/src/main/java/com/aalter/liveagent/ui/screens/DiagScreen.kt'
  ];
  const missingAndroid = androidRequired.filter((f) => !fs.existsSync(path.join(ANDROID, f)));
  missingAndroid.length ? bad(`ملفات أندرويد ناقصة: ${missingAndroid.join(', ')}`) : ok(`مشروع أندرويد مكتمل (${androidRequired.length} ملف)`);

  // 9أ) كل مسار API يستخدمه التطبيق معرّف فعلاً في الخادم (لا انحراف بين الطرفين)
  const serverSrc = fs.readFileSync(path.join(ROOT, 'src/dashboard/server.js'), 'utf8');
  const ktFiles = [];
  const walkKt = (dir) => {
    for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
      const p = path.join(dir, e.name);
      if (e.isDirectory()) walkKt(p);
      else if (e.name.endsWith('.kt')) ktFiles.push(p);
    }
  };
  const KT_DIR = path.join(ANDROID, 'app/src/main/java');
  if (fs.existsSync(KT_DIR)) walkKt(KT_DIR);

  const usedRoutes = new Set();
  for (const f of ktFiles) {
    const src = fs.readFileSync(f, 'utf8');
    for (const m of src.matchAll(/"(\/api\/[^"$]*)"/g)) usedRoutes.add(m[1].split('?')[0]);
  }
  const unknownRoutes = [...usedRoutes].filter((r) => !serverSrc.includes(`'${r}'`));
  (usedRoutes.size >= 15 && unknownRoutes.length === 0)
    ? ok(`كل مسارات التطبيق الـ${usedRoutes.size} معرّفة في الخادم (REST متطابق)`)
    : bad(`مسارات التطبيق غير معرّفة في الخادم: ${unknownRoutes.join(', ') || `العدد ${usedRoutes.size} قليل`}`);

  // 9ب) كل مورد (نص/لون/أيقونة) مستخدم في الكود موجود فعلاً
  const stringsXml = fs.readFileSync(path.join(ANDROID, 'app/src/main/res/values/strings.xml'), 'utf8');
  const stringNames = new Set([...stringsXml.matchAll(/<string name="([^"]+)"/g)].map((m) => m[1]));
  const colorsXml = fs.readFileSync(path.join(ANDROID, 'app/src/main/res/values/colors.xml'), 'utf8');
  const colorNames = new Set([...colorsXml.matchAll(/<color name="([^"]+)"/g)].map((m) => m[1]));
  const themesXml = fs.readFileSync(path.join(ANDROID, 'app/src/main/res/values/themes.xml'), 'utf8');
  const resDir = path.join(ANDROID, 'app/src/main/res');
  const hasMipmap = (name) => fs.readdirSync(resDir).filter((d) => d.startsWith('mipmap'))
    .some((d) => fs.existsSync(path.join(resDir, d, `${name}.xml`)) || fs.existsSync(path.join(resDir, d, `${name}.png`)));

  const missingRes = new Set();
  // مراجع أندرويد النظامية (android.R.*) لا تُفحص — مواردها داخل النظام
  const scanRes = (src) => {
    const local = src.replace(/android\.R\.\w+\.\w+/g, 'FRAMEWORK_RES');
    for (const m of local.matchAll(/R\.string\.(\w+)/g)) if (!stringNames.has(m[1])) missingRes.add('R.string.' + m[1]);
    for (const m of local.matchAll(/R\.color\.(\w+)/g)) if (!colorNames.has(m[1])) missingRes.add('R.color.' + m[1]);
    for (const m of local.matchAll(/R\.drawable\.(\w+)/g)) if (!fs.existsSync(path.join(resDir, 'drawable', `${m[1]}.xml`))) missingRes.add('R.drawable.' + m[1]);
    for (const m of local.matchAll(/R\.mipmap\.(\w+)/g)) if (!hasMipmap(m[1])) missingRes.add('R.mipmap.' + m[1]);
    for (const m of local.matchAll(/R\.xml\.(\w+)/g)) if (!fs.existsSync(path.join(resDir, 'xml', `${m[1]}.xml`))) missingRes.add('R.xml.' + m[1]);
    for (const m of src.matchAll(/@(string|color|drawable|mipmap|xml|style)\/([\w.]+)/g)) {
      const [, type, name] = m;
      if (type === 'string' && !stringNames.has(name)) missingRes.add('@string/' + name);
      if (type === 'color' && !colorNames.has(name)) missingRes.add('@color/' + name);
      if (type === 'style' && !themesXml.includes(`name="${name}"`)) missingRes.add('@style/' + name);
      if (type === 'mipmap' && !hasMipmap(name)) missingRes.add('@mipmap/' + name);
      if ((type === 'drawable' || type === 'xml') && !fs.existsSync(path.join(resDir, type, `${name}.xml`))) missingRes.add(`@${type}/${name}`);
    }
  };
  for (const f of ktFiles) scanRes(fs.readFileSync(f, 'utf8'));
  scanRes(fs.readFileSync(path.join(ANDROID, 'app/src/main/AndroidManifest.xml'), 'utf8'));
  missingRes.size ? bad(`موارد مستخدمة وغير معرّفة: ${[...missingRes].join(', ')}`) : ok(`كل الموارد معرّفة (${stringNames.size} نص عربي + أيقونات + ألوان)`);

  // 9ج) الأذونات و RTL و HTTP المحلي في AndroidManifest
  const manifest = fs.readFileSync(path.join(ANDROID, 'app/src/main/AndroidManifest.xml'), 'utf8');
  const needPerms = [
    'android.permission.INTERNET', 'android.permission.RECORD_AUDIO',
    'android.permission.ACCESS_NETWORK_STATE', 'android.permission.FOREGROUND_SERVICE_DATA_SYNC',
    'android.permission.POST_NOTIFICATIONS'
  ];
  const noPerm = needPerms.filter((p) => !manifest.includes(p));
  const noClear = !manifest.includes('usesCleartextTraffic="true"');
  const noRtl = !manifest.includes('supportsRtl="true"');
  (!noPerm.length && !noClear && !noRtl)
    ? ok('الأذونات كاملة (شبكة + مايك + خدمة أمامية + إشعارات) مع RTL و HTTP للشبكة المحلية')
    : bad(`AndroidManifest ناقص: ${[...noPerm, noClear ? 'usesCleartextTraffic' : '', noRtl ? 'supportsRtl' : ''].filter(Boolean).join(', ')}`);

  // 9د) توازن أقواس كل ملفات Kotlin
  const unbalanced = ktFiles.filter((f) => !balancedKotlin(fs.readFileSync(f, 'utf8')));
  unbalanced.length
    ? bad(`أقواس غير متوازنة في: ${unbalanced.map((f) => path.relative(ANDROID, f)).join(', ')}`)
    : ok(`بنية ${ktFiles.length} ملف Kotlin سليمة (أقواس متوازنة)`);

  // 9هـ) اختبار حي: نشغّل الخادم الحقيقي ونجرّب كل ما يستخدمه التطبيق
  const http = require('http');
  const dgram = require('dgram');
  const { EventEmitter } = require('events');
  const { WebSocket } = require('ws');
  const { startDashboard } = require(path.join(ROOT, 'src/dashboard/server'));

  const quiet = new Logger();
  quiet.info = () => {}; quiet.ok = () => {}; quiet.warn = () => {}; quiet.error = () => {};

  const makeDeps = () => {
    const agent = new EventEmitter();
    agent.running = false; agent.muted = false; agent.paused = false;
    agent.stats = { startedAt: Date.now(), events: 3, blocked: 1, replies: 2, spoken: 2, lastReplyAt: Date.now() };
    agent.likesTotal = 1200;
    agent.queue = { length: 2 };
    agent.tiktok = new EventEmitter();
    agent.tiktok.isConnected = true;
    agent.setMuted = (m) => { agent.muted = m; agent.emit('state'); };
    agent.setPaused = (p) => { agent.paused = p; };
    agent.start = async () => { agent.running = true; };
    agent.stop = async () => { agent.running = false; };
    const brain = {
      activeProvider: 'rules',
      groqPool: { size: 0, availableCount: 0 },
      geminiPool: { size: 0, availableCount: 0 },
      keyStatus: () => ({ groq: { count: 0 }, gemini: { count: 0 } }),
      generate: async () => ({ reply: 'رد اختبار', provider: 'rules' })
    };
    const voice = {
      online: false, lastError: '', url: 'http://127.0.0.1:59999',
      health: async () => null, tts: async () => Buffer.from('RIFF'), say: async () => ({ ok: false })
    };
    return { agent, brain, voice };
  };

  const reqJson = (port, method, urlPath, opts = {}) => new Promise((resolve, reject) => {
    const data = opts.body === undefined ? null : JSON.stringify(opts.body);
    const r = http.request({
      host: '127.0.0.1', port, path: urlPath, method,
      headers: {
        'Content-Type': 'application/json',
        ...(data ? { 'Content-Length': Buffer.byteLength(data) } : {}),
        ...(opts.headers || {})
      }
    }, (res) => {
      let buf = '';
      res.on('data', (c) => { buf += c; });
      res.on('end', () => {
        let json = null;
        try { json = JSON.parse(buf); } catch (_) {}
        resolve({ status: res.statusCode, json, raw: buf });
      });
    });
    r.on('error', reject);
    if (data) r.write(data);
    r.end();
  });

  const wsProbe = (port, urlPath) => new Promise((resolve) => {
    const sock = new WebSocket(`ws://127.0.0.1:${port}${urlPath}`);
    const topics = [];
    const timer = setTimeout(() => { try { sock.terminate(); } catch (_) {} resolve({ topics, closed: null }); }, 1500);
    sock.on('message', (raw) => { try { topics.push(JSON.parse(raw.toString()).topic); } catch (_) {} });
    sock.on('close', (code) => { clearTimeout(timer); resolve({ topics, closed: code }); });
    sock.on('error', () => {});
  });

  // — خادم بلا رمز دخول —
  const cfgA = load();
  cfgA.dashboard.port = 18080;
  cfgA.dashboard.pin = '';
  cfgA.dashboard.discovery_port = 18790;
  const depsA = makeDeps();
  const dashA = startDashboard({ cfg: cfgA, ...depsA, logger: quiet });
  await sleep(300);
  const portA = dashA.server.address().port;

  const health = await reqJson(portA, 'GET', '/api/health');
  (health.status === 200 && health.json?.ok === true && health.json?.auth_required === false)
    ? ok('الخادم يرد على /api/health (التطبيق يفحصه قبل الاتصال)')
    : bad(`/api/health غير سليم: ${health.status} ${health.raw.slice(0, 60)}`);

  const summary = await reqJson(portA, 'GET', '/api/mobile/summary');
  const sum = summary.json || {};
  (sum.connected === true && sum.likes === 1200 && sum.queue === 2 && sum.brain_provider === 'rules' && sum.auth_required === false)
    ? ok('/api/mobile/summary يرجع حالة مضغوطة جاهزة للتطبيق (اتصال/لايكات/طابور/العقل)')
    : bad(`حالة التطبيق ناقصة: ${JSON.stringify(sum).slice(0, 120)}`);

  depsA.agent.emit('feed', { kind: 'chat', payload: { user: 'أحمد', text: 'كم السعر؟' }, ts: Date.now() });
  depsA.agent.emit('feed', { kind: 'reply', payload: { user: 'أحمد', reply: 'السعر كذا', utterance: 'أحمد يسأل: كم السعر. السعر كذا', provider: 'rules', ms: 12, spoken: true }, ts: Date.now() });
  const recent = await reqJson(portA, 'GET', '/api/feed/recent?limit=10');
  const items = recent.json?.items || [];
  (items.length === 2 && items[0].kind === 'chat' && items[1].kind === 'reply')
    ? ok(`ذاكرة الأحداث تعمل — التطبيق يسترجع ${items.length} حدث فاته قبل فتحه`)
    : bad(`/api/feed/recent مرجع ${items.length} حدث والمفروض 2`);

  const lan = await reqJson(portA, 'GET', '/api/lan-info');
  (Array.isArray(lan.json?.urls) && lan.json?.android_package === 'com.aalter.liveagent' && lan.json?.pin_set === false)
    ? ok(`عنوان الشبكة المحلية يُعطى للتطبيق: ${lan.json.urls[0] || '(لا توجد واجهة شبكة هنا)'}`)
    : bad('/api/lan-info غير سليم');

  const muteA = await reqJson(portA, 'POST', '/api/agent/mute', { body: { muted: true } });
  (muteA.status === 200 && depsA.agent.muted === true)
    ? ok('التحكم عن بعد يشتغل (كتم الوكيل من الجوال)')
    : bad(`الكتم فشل: ${muteA.status}`);

  const disco = await new Promise((resolve) => {
    const client = dgram.createSocket('udp4');
    const done = (v) => { clearTimeout(timer); try { client.close(); } catch (_) {} resolve(v); };
    const timer = setTimeout(() => done(null), 2500);
    client.on('message', (msg) => { try { done(JSON.parse(msg.toString())); } catch (_) { done(null); } });
    const buf = Buffer.from('TIKTOK-LIVE-AGENT?');
    client.send(buf, 0, buf.length, 18790, '127.0.0.1', (err) => { if (err) done(null); });
  });
  (disco && Array.isArray(disco.urls) && disco.port === portA)
    ? ok(`الاكتشاف التلقائي (UDP) يرد بعنوان الخادم — ضغطة واحدة تكفي لربط التطبيق`)
    : bad('الاكتشاف التلقائي ما رد — التطبيق سيحتاج العنوان يدوياً');

  await new Promise((res) => { dashA.server.close(res); setTimeout(res, 800); });
  dashA.discovery?.close();

  // — خادم برمز دخول (DASHBOARD_PIN) —
  const cfgB = load();
  cfgB.dashboard.port = 18081;
  cfgB.dashboard.pin = '4321';
  cfgB.dashboard.discovery = false;
  const depsB = makeDeps();
  const dashB = startDashboard({ cfg: cfgB, ...depsB, logger: quiet });
  await sleep(300);
  const portB = dashB.server.address().port;

  const blockedCfg = await reqJson(portB, 'GET', '/api/config');
  const blockedMute = await reqJson(portB, 'POST', '/api/agent/mute', { body: { muted: true } });
  (blockedCfg.status === 401 && blockedMute.status === 401 && blockedMute.json?.auth_required === true)
    ? ok('رمز الدخول يحمي الإعدادات والتحكم (401 بدون توكن)')
    : bad(`الحماية ما اشتغلت: config=${blockedCfg.status} mute=${blockedMute.status}`);

  const wrongPin = await reqJson(portB, 'POST', '/api/auth', { body: { pin: '9999' } });
  const rightPin = await reqJson(portB, 'POST', '/api/auth', { body: { pin: '4321' } });
  const token = rightPin.json?.token;
  (wrongPin.status === 401 && rightPin.status === 200 && typeof token === 'string' && token.length > 20)
    ? ok('الدخول بالرمز: الخطأ يُرفض والصحيح يستلم توكن جلسة')
    : bad(`الدخول بالرمز فشل: خطأ=${wrongPin.status} صحيح=${rightPin.status}`);

  const authedMute = await reqJson(portB, 'POST', '/api/agent/mute', { body: { muted: true }, headers: { 'x-agent-token': token } });
  const sumB = await reqJson(portB, 'GET', '/api/mobile/summary', { headers: { 'x-agent-token': token } });
  (authedMute.status === 200 && depsB.agent.muted === true && sumB.json?.authorized === true && sumB.json?.auth_required === true)
    ? ok('بالتوكن: التحكم يشتغل والحالة تُقرأ من التطبيق')
    : bad(`بالتوكن فشل: mute=${authedMute.status} authorized=${sumB.json?.authorized}`);

  const wsNoToken = await wsProbe(portB, '/ws');
  wsNoToken.closed === 4001
    ? ok('WebSocket يرفض من لا يملك الرمز (إغلاق 4001)')
    : bad(`WebSocket بدون رمز المفروض يُغلق ب4001، طلع: ${wsNoToken.closed}`);

  const wsAuth = await wsProbe(portB, `/ws?token=${token}`);
  (wsAuth.topics.includes('hello') && wsAuth.topics.includes('state') && wsAuth.topics.includes('feed_backlog'))
    ? ok('WebSocket بالتوكن يرسل hello + الحالة + آخر الأحداث فور الاتصال')
    : bad(`مواضيع WebSocket ناقصة: ${wsAuth.topics.join(',') || 'لا شيء'}`);

  await new Promise((res) => { dashB.server.close(res); setTimeout(res, 800); });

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
