#!/usr/bin/env python3
"""Synthesizes the rest-timer chimes into app/src/main/res/raw/chime_*.ogg. Original sounds, so no licence to carry."""
import math, pathlib, struct, subprocess, wave

RATE = 44100
OUT = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/res/raw"


def tone(buf, at, freq, dur, decay, partials=((1, 1.0),), attack=0.004):
    start = int(at * RATE)
    n = int(dur * RATE)
    buf.extend([0.0] * max(0, start + n - len(buf)))
    for i in range(n):
        t = i / RATE
        env = min(1.0, t / attack) * min(1.0, (dur - t) / 0.01) * math.exp(-t * decay)
        buf[start + i] += env * sum(a * math.sin(2 * math.pi * freq * k * t) for k, a in partials)


def chime(name, notes):
    buf = []
    for note in notes:
        tone(buf, *note)
    peak = max(map(abs, buf))
    wav = OUT / f"chime_{name}.wav"
    with wave.open(str(wav), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(b"".join(struct.pack("<h", int(v / peak * 0.7 * 32767)) for v in buf))
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", str(wav), "-c:a", "libvorbis", "-q:a", "5", str(wav.with_suffix(".ogg"))], check=True)
    wav.unlink()


square = ((1, 1.0), (3, 0.33), (5, 0.2), (7, 0.14))
bell = ((1, 1.0), (2.0, 0.6), (3.0, 0.25), (4.2, 0.18), (5.4, 0.1))
wood = ((1, 1.0), (3.9, 0.3), (9.2, 0.08))
chime("pips", [(0.0, 1047, 0.12, 2), (0.2, 1047, 0.12, 2), (0.4, 1568, 0.3, 4)])
chime("bell", [(0.0, 880, 1.6, 3.2, bell)])
chime("marimba", [(0.0, 784, 0.5, 9, wood), (0.16, 1047, 0.7, 7, wood)])
chime("rise", [(i * 0.11, f, 0.5 if i < 3 else 0.9, 5, ((1, 1.0), (2, 0.25))) for i, f in enumerate((523, 659, 784, 1047))])
chime("bowl", [(0.0, 392, 2.2, 1.6, ((1, 1.0), (1.006, 0.8), (2.71, 0.35), (5.2, 0.1)), 0.02)])
chime("buzzer", [(0.0, 233, 0.22, 0.5, square), (0.3, 233, 0.45, 0.5, square)])
