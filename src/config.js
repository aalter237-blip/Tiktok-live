/**
 * محمّل الإعدادات — يقرأ config.json (أو ينشئه من config.default.json)
 */
const fs = require('fs');
const path = require('path');
const dotenv = require('dotenv');

dotenv.config();

const ROOT = path.join(__dirname, '..');
const DEFAULT_PATH = path.join(ROOT, 'config.default.json');
const USER_PATH = path.join(ROOT, 'config.json');

function deepMerge(base, over) {
  const out = Array.isArray(base) ? [...base] : { ...base };
  if (!over || typeof over !== 'object') return out;
  for (const [k, v] of Object.entries(over)) {
    if (v && typeof v === 'object' && !Array.isArray(v) && base && typeof base[k] === 'object' && !Array.isArray(base[k])) {
      out[k] = deepMerge(base[k], v);
    } else {
      out[k] = v;
    }
  }
  return out;
}

function load() {
  const def = JSON.parse(fs.readFileSync(DEFAULT_PATH, 'utf8'));
  let user = {};
  if (fs.existsSync(USER_PATH)) {
    try {
      user = JSON.parse(fs.readFileSync(USER_PATH, 'utf8'));
    } catch (e) {
      console.error('تحذير: config.json تالف، سيتم استخدام الإعدادات الافتراضية —', e.message);
    }
  } else {
    try {
      fs.copyFileSync(DEFAULT_PATH, USER_PATH);
    } catch (_) { /* read-only fs */ }
  }
  const cfg = deepMerge(def, user);

  // تجاوزات من متغيرات البيئة
  if (process.env.VOICE_SERVER_URL) cfg.voice.server_url = process.env.VOICE_SERVER_URL;
  if (process.env.OLLAMA_URL) cfg.brain.ollama.url = process.env.OLLAMA_URL;
  if (process.env.PORT) cfg.dashboard.port = parseInt(process.env.PORT, 10);
  if (process.env.DASHBOARD_PIN) cfg.dashboard.pin = process.env.DASHBOARD_PIN;

  return cfg;
}

function save(cfg) {
  fs.writeFileSync(USER_PATH, JSON.stringify(cfg, null, 2), 'utf8');
}

function userConfigPath() {
  return USER_PATH;
}

module.exports = { load, save, userConfigPath, deepMerge, ROOT };
