#!/usr/bin/env bash
# وكيل البث المباشر — تشغيل شامل (Linux / macOS)
cd "$(dirname "$0")"

echo "═══════════════════════════════════════════════"
echo "   🎙️  وكيل البث المباشر — تشغيل شامل"
echo "═══════════════════════════════════════════════"

PYTHON=${PYTHON:-python3}
command -v $PYTHON >/dev/null || PYTHON=python

# مكتبات Node
if [ ! -d node_modules ]; then
    echo "[1/3] تثبيت مكتبات Node..."
    npm install
fi

# ملف الإعدادات
[ -f config.json ] || cp config.default.json config.json

# مكتبات الصوت
if [ ! -f voice-server/.installed ]; then
    echo "[2/3] تثبيت مكتبات الصوت..."
    if $PYTHON -m pip install -r voice-server/requirements.txt; then
        touch voice-server/.installed
    else
        echo "⚠️ فشل تثبيت مكتبات الصوت — الوكيل سيعمل بالردود النصية فقط"
    fi
fi

# تشغيل خدمة الصوت في الخلفية
echo "[3/3] تشغيل الخدمات..."
$PYTHON voice-server/server.py &
VOICE_PID=$!
sleep 3

# تشغيل الوكيل
node src/index.js
kill $VOICE_PID 2>/dev/null
