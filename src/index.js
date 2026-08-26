/**
 * نقطة الدخول — يشغّل الطبقات الخمس معاً:
 * ملتقط الشات (تيك توك) + العقل (Groq/Ollama/قواعد) + محرك الصوت (XTTS) + الوكيل + لوحة التحكم
 */
const { load } = require('./config');
const { Logger } = require('./logger');
const { TikTokCapture } = require('./chat/tiktok');
const { Brain } = require('./brain');
const { VoiceClient } = require('./voice/client');
const { Agent } = require('./agent');
const { startDashboard } = require('./dashboard/server');

async function main() {
  const cfg = load();
  const logger = new Logger();

  console.log('╔══════════════════════════════════════════════════╗');
  console.log('║   🎙️  وكيل البث المباشر — تيك توك + صوتك المستنسخ  ║');
  console.log('╚══════════════════════════════════════════════════╝');

  const tiktok = new TikTokCapture(logger);
  const brain = new Brain(cfg, logger);
  const voice = new VoiceClient(cfg, logger);
  const agent = new Agent(cfg, { brain, voice, tiktok, logger });

  const dash = startDashboard({ cfg, agent, brain, voice, logger });

  // فحص أولي للمزودين
  const provider = await brain.detectProvider();
  brain.activeProvider = provider;
  const providerNames = {
    groq: 'Groq (مجاني وسريع ⚡)',
    gemini: 'Gemini (مجاني)',
    ollama: 'Ollama (محلي)',
    rules: 'قواعد عربية مدمجة'
  };
  logger.ok(`العقل النشط: ${providerNames[provider] || provider}`);

  // عرض مجمّعات المفاتيح
  const ks = brain.keyStatus();
  if (ks.groq.count > 0) logger.ok(`مفاتيح Groq: ${ks.groq.count} (${ks.groq.count > 1 ? 'حصص متراكمة' : 'مفتاح واحد'})`);
  if (ks.gemini.count > 0) {
    logger.ok(`مفاتيح Gemini: ${ks.gemini.count} — الحصة اليومية التقديرية ~${ks.gemini.count * 250} طلب`);
  }
  if (provider === 'rules' && !ks.groq.count && !ks.gemini.count) {
    logger.warn('للحصول على ردود أذكى مجاناً: أضف GROQ_API_KEY (الأسرع، من console.groq.com/keys) أو GEMINI_API_KEY (من aistudio.google.com/apikey) في ملف .env');
    logger.warn('💡 نصيحة: عدة مفاتيح Gemini (مشاريع مختلفة) = حصص متراكمة: GEMINI_API_KEYS=مفتاح1,مفتاح2,مفتاح3');
  }

  const vh = await voice.health();
  if (vh) {
    const wantEngine = cfg.voice?.engine || 'xtts';
    if (wantEngine === 'xtts') {
      if (vh.sample_exists) logger.ok('محرك الصوت جاهز: استنساخ صوتك (XTTS) — شغّل /warmup قبل البث للتسخين');
      else logger.warn('محرك الصوت شغال لكن عينة صوتك غير موجودة — سجّلها بأمر: npm run record');
    } else {
      logger.ok(`محرك الصوت جاهز: ${wantEngine} (${vh.edge_voice || ''})`);
    }
  } else {
    logger.warn('خدمة الصوت غير شغالة — شغّلها بأمر: npm run voice  (بدونها الردود نصية فقط)');
  }

  // اتصال تلقائي إذا كان مفعّلاً في الإعدادات
  if (cfg.tiktok?.auto_connect_on_start && cfg.tiktok?.username) {
    agent.start(cfg.tiktok.username).catch(() => {});
  }

  const shutdown = async () => {
    logger.info('جاري الإيقاف...');
    try { await agent.stop(); } catch (_) {}
    dash.server.close();
    process.exit(0);
  };
  process.on('SIGINT', shutdown);
  process.on('SIGTERM', shutdown);
}

main().catch((err) => {
  console.error('فشل الإقلاع:', err);
  process.exit(1);
});
