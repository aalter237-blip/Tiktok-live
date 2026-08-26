# -*- coding: utf-8 -*-
"""
تسجيل عينة صوتك للاستنساخ — 15 ثانية قراءة طبيعية بصوتك
==========================================================
شغّله واقرأ النص الظاهر بصوتك الطبيعي (نبرة البث نفسها):

    python voice-server/record_sample.py

الناتج: voice-server/samples/voice-reference.wav
نصائح ذهبية لجودة الاستنساخ:
- مكان هادئ بدون صدى
- امسك المايك بمسافة ثابتة
- نبرة حيوية مثل ما تتكلم في البث
- 15-20 ثانية مثالية
"""
import os
import sys
import wave
from pathlib import Path

import numpy as np

SECONDS = int(os.getenv("SAMPLE_SECONDS", "18"))
RATE = 44100
OUT = Path(__file__).parent / "samples" / "voice-reference.wav"

TEXT = (
    "يا هلا وغلا فيكم جميعاً في البث المباشر. اليوم عندنا عرض خاص ما تفوتكم، "
    "والتوصيل متوفر لكل المدن. لا تنسون تفاعلكم يفرحنا، وأسئلتكم مرحباً فيها "
    "كل وقت. الله يعطيكم العافية على المتابعة، وبانتظاركم دايماً."
)


def main():
    try:
        import sounddevice as sd
    except ImportError:
        print("ثبّت المكتبات أولاً: pip install -r voice-server/requirements.txt")
        sys.exit(1)

    print("═" * 50)
    print("🎙️  تسجيل عينة صوتك للاستنساخ")
    print("═" * 50)
    print("\nاقرأ هذا النص بصوتك الطبيعي (نبرة البث):\n")
    print(f"「{TEXT}」\n")
    input("اضغط Enter للبدء... ")

    print(f"🔴 يسجل {SECONDS} ثانية... تكلم الآن!")
    audio = sd.rec(int(SECONDS * RATE), samplerate=RATE, channels=1, dtype="int16")
    sd.wait()
    print("✅ انتهى التسجيل")

    OUT.parent.mkdir(exist_ok=True)
    with wave.open(str(OUT), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(audio.tobytes())

    # فحص مستوى الصوت
    peak = np.abs(audio).max() / 32768
    print(f"💾 حُفظت في: {OUT}")
    if peak < 0.1:
        print("⚠️ الصوت خفيف جداً — أعد التسجيل بصوت أعلى أو قرّب المايك")
    elif peak > 0.98:
        print("⚠️ فيه قطع بالصوت (أعلى من اللازم) — ابعد المايك شوي وأعد التسجيل")
    else:
        print(f"👌 مستوى ممتاز (ذروة {peak:.0%}) — العينة جاهزة للاستنساخ")


if __name__ == "__main__":
    main()
