@echo off
chcp 65001 >nul
title TikTok Live Voice Agent
cd /d "%~dp0"

echo ═══════════════════════════════════════════════
echo    🎙️  وكيل البث المباشر — تشغيل شامل
echo ═══════════════════════════════════════════════

REM ── تثبيت مكتبات Node (مرة واحدة) ──
if not exist node_modules (
    echo [1/3] تثبيت مكتبات Node...
    call npm install
)

REM ── إنشاء ملف الإعدادات ──
if not exist config.json copy config.default.json config.json

REM ── تثبيت مكتبات الصوت (مرة واحدة) ──
if not exist voice-server\.installed (
    echo [2/3] تثبيت مكتبات الصوت...
    python -m pip install -r voice-server\requirements.txt
    if errorlevel 1 (
        echo ⚠️ فشل تثبيت مكتبات الصوت — الوكيل سيعمل بالردود النصية فقط
    ) else (
        echo ok> voice-server\.installed
    )
)

REM ── تشغيل خدمة الصوت في نافذة منفصلة ──
echo [3/3] تشغيل الخدمات...
start "محرك الصوت" cmd /k python voice-server\server.py

timeout /t 4 /nobreak >nul

REM ── تشغيل الوكيل ولوحة التحكم ──
node src\index.js

pause
