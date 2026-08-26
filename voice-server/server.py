# -*- coding: utf-8 -*-
"""
الطبقة 3: محرك الصوت — خدمة محلية مجانية بالكامل
================================================
- محرك XTTS-v2: استنساخ صوتك من عينة قصيرة (voice-server/samples/voice-reference.wav)
  ويعيد نطق أي نص بنفس نبرتك، محلياً 100% بدون إنترنت وبعد التنزيل الأول.
- محرك Edge (احتياطي): صوت عصبي فوري مجاني من مايكروسوفت (بدون استنساخ)
  للتجربة السريعة أو الأجهزة الضعيفة.
- يشغّل الصوت على جهاز الإخراج المختار (مثل VB-CABLE) حتى يسمعه الجمهور في البث.
- يقسّم النص لجمل ويشغّل كل جملة فور توليدها = زمن استجابة أقصر.

تشغيل:  python voice-server/server.py
"""

import io
import os
import queue
import re
import threading
import time
import wave
from pathlib import Path

import numpy as np
from fastapi import FastAPI, HTTPException, UploadFile, File, Request
from fastapi.responses import Response
from pydantic import BaseModel

# ---------- الإعدادات من البيئة ----------
BASE_DIR = Path(__file__).parent
SAMPLE_PATH = BASE_DIR / "samples" / "voice-reference.wav"
OUTPUT_DIR = BASE_DIR / "output"
OUTPUT_DIR.mkdir(exist_ok=True)

VOICE_LANG = os.getenv("VOICE_LANG", "ar")
EDGE_VOICE = os.getenv("EDGE_VOICE", "ar-SA-HamedNeural")   # رجل سعودي | امرأة: ar-SA-ZariyahNeural
OUTPUT_DEVICE = os.getenv("OUTPUT_DEVICE", "")               # اسم أو رقم جهاز الإخراج (VB-CABLE)
DISABLE_PLAYBACK = os.getenv("DISABLE_PLAYBACK", "0") == "1" # للخوادم بدون كرت صوت
SAVE_CLIPS = os.getenv("SAVE_CLIPS", "1") == "1"             # حفظ المقاطع للمراجعة
MAX_CLIP_FILES = 50
XTTS_MODEL = os.getenv("XTTS_MODEL", "tts_models/multilingual/multi-dataset/xtts_v2")

app = FastAPI(title="Voice Engine — محرك الصوت المستنسخ")


@app.exception_handler(Exception)
async def unhandled_error(request, exc):
    """إرجاع نص الخطأ الحقيقي حتى يظهر في لوحة التحكم."""
    from fastapi.responses import JSONResponse
    return JSONResponse(status_code=500, content={"detail": str(exc)})

# ---------- حالة المحركات ----------
_state = {
    "engine_current": None,
    "xtts": None,          # نموذج XTTS بعد التحميل
    "xtts_loading": False,
    "xtts_error": None,
    "last_generated_at": None,
    "clips": 0,
}

_play_q: "queue.Queue[tuple[np.ndarray, int] | None]" = queue.Queue()
_play_lock = threading.Lock()


# ============================================================
#  جهاز الإخراج الصوتي
# ============================================================
def _resolve_device():
    """يرجع رقم الجهاز من اسمه أو رقمه المباشر."""
    if not OUTPUT_DEVICE:
        return None
    try:
        import sounddevice as sd
        devs = sd.query_devices()
        for i, d in enumerate(devs):
            if d.get("max_output_channels", 0) > 0 and OUTPUT_DEVICE.lower() in str(d["name"]).lower():
                return i
        return int(OUTPUT_DEVICE)  # ربما أعطى رقم مباشرة
    except Exception:
        return None


def _player_thread():
    """عامل تشغيل متسلسل — يمنع تراكب الأصوات."""
    while True:
        item = _play_q.get()
        if item is None:
            break
        samples, sr = item
        try:
            import sounddevice as sd
            sd.play(samples, sr, device=_resolve_device())
            sd.wait()
        except Exception as e:
            # ما فيه كرت صوت أو الجهاز غلط — نطبع ونكمل (وضع الخادم)
            print(f"[playback] تعذر التشغيل: {e}")


threading.Thread(target=_player_thread, daemon=True).start()


# ============================================================
#  توليد الكلام — XTTS (استنساخ صوتك)
# ============================================================
def _load_xtts():
    if _state["xtts"] is not None or _state["xtts_loading"]:
        return
    _state["xtts_loading"] = True
    try:
        from TTS.api import TTS  # pip install coqui-tts
        print("[xtts] جاري تحميل نموذج XTTS-v2 (أول مرة ينزل ~1.8GB)...")
        tts = TTS(XTTS_MODEL)
        _state["xtts"] = tts
        print("[xtts] النموذج جاهز ✅")
    except Exception as e:
        _state["xtts_error"] = str(e)
        print(f"[xtts] فشل التحميل: {e}")
    finally:
        _state["xtts_loading"] = False


def _xtts_generate(text: str) -> tuple[np.ndarray, int]:
    if not SAMPLE_PATH.exists():
        raise HTTPException(400, f"عينة الصوت غير موجودة: {SAMPLE_PATH} — سجلها بأمر: python voice-server/record_sample.py")
    _load_xtts()
    if _state["xtts"] is None:
        raise HTTPException(503, f"XTTS غير متاح: {_state['xtts_error']}")
    tts = _state["xtts"]
    wav = tts.tts(text=text, speaker_wav=str(SAMPLE_PATH), language=VOICE_LANG)
    sr = 24000  # XTTS معدل الإخراج الثابت
    return np.array(wav, dtype=np.float32), sr


# ============================================================
#  توليد الكلام — Edge (احتياطي مجاني فوري)
# ============================================================
async def _edge_generate(text: str) -> tuple[np.ndarray, int]:
    import edge_tts
    import miniaudio

    communicate = edge_tts.Communicate(text, EDGE_VOICE)
    mp3 = bytearray()
    async for chunk in communicate.stream():
        if chunk["type"] == "audio":
            mp3.extend(chunk["data"])

    decoded = miniaudio.decode(bytes(mp3), nchannels=1, sample_rate=24000,
                               output_format=miniaudio.SampleFormat.SIGNED16)
    samples = np.array(decoded.samples, dtype=np.int16)
    return samples.astype(np.float32) / 32768.0, 24000


# ============================================================
#  أدوات
# ============================================================
_SENTENCE_SPLIT = re.compile(r"(?<=[.!?؟،:؛])\s+")


def split_sentences(text: str):
    """تقسيم النص لجمل قصيرة = أول صوت يطلع أسرع."""
    parts = [p.strip() for p in _SENTENCE_SPLIT.split(text) if p.strip()]
    return parts or [text]


def _save_clip(samples: np.ndarray, sr: int) -> None:
    if not SAVE_CLIPS:
        return
    try:
        pcm16 = np.clip(samples, -1.0, 1.0)
        pcm16 = (pcm16 * 32767).astype(np.int16)
        name = OUTPUT_DIR / f"clip_{int(time.time() * 1000)}.wav"
        with wave.open(str(name), "wb") as w:
            w.setnchannels(1)
            w.setsampwidth(2)
            w.setframerate(sr)
            w.writeframes(pcm16.tobytes())
        _state["clips"] += 1
        # حذف الأقدم عند التجاوز
        clips = sorted(OUTPUT_DIR.glob("clip_*.wav"))
        for old in clips[:-MAX_CLIP_FILES]:
            try:
                old.unlink()
            except Exception:
                pass
    except Exception as e:
        print(f"[save] {e}")


def _wav_bytes(samples: np.ndarray, sr: int) -> bytes:
    pcm16 = (np.clip(samples, -1.0, 1.0) * 32767).astype(np.int16)
    buf = io.BytesIO()
    with wave.open(buf, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(sr)
        w.writeframes(pcm16.tobytes())
    return buf.getvalue()


async def _generate_chunk(text: str, engine: str):
    if engine == "xtts":
        return _xtts_generate(text)
    return await _edge_generate(text)


# ============================================================
#  واجهة HTTP
# ============================================================
class SayRequest(BaseModel):
    text: str
    engine: str = "xtts"
    language: str = "ar"
    edge_voice: str | None = None


@app.get("/health")
async def health():
    return {
        "ok": True,
        "engine": _state["engine_current"] or "none",
        "sample_exists": SAMPLE_PATH.exists(),
        "sample_path": str(SAMPLE_PATH),
        "xtts_loaded": _state["xtts"] is not None,
        "xtts_loading": _state["xtts_loading"],
        "xtts_error": _state["xtts_error"],
        "edge_voice": EDGE_VOICE,
        "playback": not DISABLE_PLAYBACK,
        "output_device": OUTPUT_DEVICE or "default",
        "clips": _state["clips"],
    }


@app.get("/devices")
async def devices():
    """قائمة أجهزة الإخراج — اختر منها VB-CABLE."""
    try:
        import sounddevice as sd
        out = []
        for i, d in enumerate(sd.query_devices()):
            if d.get("max_output_channels", 0) > 0:
                out.append({"index": i, "name": d["name"]})
        return {"devices": out}
    except Exception as e:
        return {"devices": [], "error": str(e)}


@app.post("/say")
async def say(req: SayRequest):
    """توليد الكلام + تشغيله على جهاز الإخراج (VB-CABLE) — يرجع بعد انتهاء التشغيل."""
    text = (req.text or "").strip()
    if not text:
        raise HTTPException(400, "نص فارغ")

    engine = req.engine or "xtts"
    global EDGE_VOICE
    if req.edge_voice:
        EDGE_VOICE = req.edge_voice

    # سقوط تلقائي إلى Edge إذا XTTS معطل ولا توجد عينة
    if engine == "xtts" and (not SAMPLE_PATH.exists() or os.getenv("FORCE_EDGE", "0") == "1"):
        engine = "edge"
    _state["engine_current"] = engine

    started = time.time()
    sentences = split_sentences(text)
    total_samples = 0
    sr_out = 24000

    with _play_lock:
        for sent in sentences:
            samples, sr = await _generate_chunk(sent, engine)
            sr_out = sr
            total_samples += len(samples)
            _save_clip(samples, sr)
            if DISABLE_PLAYBACK:
                continue
            # تشغيل فوري لكل جملة فور توليدها — الجمهور يسمع أول جملة بسرعة
            try:
                import sounddevice as sd
                sd.play(samples, sr, device=_resolve_device())
                sd.wait()
            except Exception as e:
                print(f"[playback] {e}")

    _state["last_generated_at"] = time.time()
    duration = total_samples / sr_out if sr_out else 0
    return {"ok": True, "engine": engine, "sentences": len(sentences),
            "duration": round(duration, 2), "took_ms": int((time.time() - started) * 1000)}


@app.post("/tts")
async def tts(req: SayRequest):
    """توليد الكلام وإرجاع ملف WAV — للمعاينة في المتصفح."""
    text = (req.text or "").strip()
    if not text:
        raise HTTPException(400, "نص فارغ")

    engine = req.engine or "xtts"
    global EDGE_VOICE
    if req.edge_voice:
        EDGE_VOICE = req.edge_voice
    if engine == "xtts" and not SAMPLE_PATH.exists():
        engine = "edge"
    _state["engine_current"] = engine

    samples, sr = await _generate_chunk(text, engine)
    _save_clip(samples, sr)
    return Response(content=_wav_bytes(samples, sr), media_type="audio/wav")


@app.post("/upload-sample")
async def upload_sample(file: UploadFile = File(...)):
    """رفع عينة الصوت (10-20 ثانية من صوتك) للاستنساخ."""
    SAMPLE_PATH.parent.mkdir(exist_ok=True)
    data = await file.read()
    info = _validate_sample(data)
    SAMPLE_PATH.write_bytes(data)
    # مسح النموذج المحمّل حتى يعيد الاستنساخ بالعينة الجديدة
    _state["xtts"] = None
    return {"ok": True, "path": str(SAMPLE_PATH), "size": len(data), **info}


@app.post("/upload-sample-raw")
async def upload_sample_raw(request: Request):
    """رفع عينة صوت من المتصفح مباشرة (bytes بصيغة WAV من لوحة التحكم)."""
    data = await request.body()
    if len(data) < 10000:
        raise HTTPException(400, "التسجيل قصير جداً — المطلوب 10 ثوانٍ على الأقل")
    info = _validate_sample(data)
    SAMPLE_PATH.parent.mkdir(exist_ok=True)
    SAMPLE_PATH.write_bytes(data)
    _state["xtts"] = None
    return {"ok": True, "size": len(data), **info}


def _validate_sample(data: bytes) -> dict:
    """فحص أن الملف WAV سليم ومدته كافية — يرجع معلومات الملف."""
    if not data.startswith(b"RIFF") or data[8:12] != b"WAVE":
        raise HTTPException(400, "الملف ليس بصيغة WAV الصحيحة")
    try:
        import struct
        # بحث عن chunk الـ fmt و data
        pos = 12
        fmt = None
        data_size = None
        while pos + 8 <= len(data):
            cid = data[pos:pos + 4]
            size = struct.unpack("<I", data[pos + 4:pos + 8])[0]
            if cid == b"fmt ":
                fmt = struct.unpack("<HHIIHH", data[pos + 8:pos + 24])
            elif cid == b"data":
                data_size = size
                break
            pos += 8 + size + (size % 2)
        if not fmt or not data_size:
            raise HTTPException(400, "بنية WAV غير سليمة")
        channels, rate, bits = fmt[1], fmt[2], fmt[5]
        duration = data_size / (rate * channels * (bits // 8))
        if duration < 5:
            raise HTTPException(400, f"مدة التسجيل {duration:.1f} ثانية — المطلوب 10 ثوانٍ على الأقل من كلامك")
        return {"duration_sec": round(duration, 1), "sample_rate": rate, "channels": channels}
    except HTTPException:
        raise
    except Exception as e:
        raise HTTPException(400, f"تعذر تحليل ملف الصوت: {e}")


@app.post("/warmup")
async def warmup():
    """تحميل نموذج XTTS مسبقاً قبل البث حتى أول رد يطلع بسرعة."""
    if not SAMPLE_PATH.exists():
        raise HTTPException(400, "سجل عينة صوتك أولاً")
    threading.Thread(target=_load_xtts, daemon=True).start()
    return {"ok": True, "message": "جاري التحميل في الخلفية..."}


if __name__ == "__main__":
    import uvicorn
    port = int(os.getenv("VOICE_PORT", "8001"))
    host = os.getenv("VOICE_HOST", "0.0.0.0")
    print("═" * 55)
    print("  🎙️  محرك الصوت — استنساخ XTTS + احتياطي Edge")
    print(f"  العنوان: http://127.0.0.1:{port}")
    print(f"  العينة: {SAMPLE_PATH} {'✅' if SAMPLE_PATH.exists() else '❌ غير موجودة — npm run record'}")
    print(f"  التشغيل: {'معطل (وضع خادم)' if DISABLE_PLAYBACK else OUTPUT_DEVICE or 'الجهاز الافتراضي'}")
    print("═" * 55)
    # تسخين اختياري عند الإقلاع
    if os.getenv("WARMUP_ON_START", "0") == "1" and SAMPLE_PATH.exists():
        threading.Thread(target=_load_xtts, daemon=True).start()
    uvicorn.run(app, host=host, port=port, log_level="warning")
