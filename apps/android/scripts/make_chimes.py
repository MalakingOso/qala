#!/usr/bin/env python3
"""Build the four rest-timer alert sounds into the app's res/raw. Needs python3 and ffmpeg.

imperial is synthesized here (no recording, no film material). The other three are cut from CC0 1.0 recordings, which
need no attribution; they are downloaded once into a temporary folder:
  nuclear   https://commons.wikimedia.org/wiki/File:%D7%90%D7%96%D7%A2%D7%A7%D7%94.ogg  (air-raid siren)
  horn      https://freesound.org/people/mcpable/sounds/131930/  (Industrial Air Horn)
  ringbell  https://freesound.org/people/TRP/sounds/571096/      (boxing bell, the strike at 229.32 s)
"""
import math
import os
import random
import struct
import subprocess
import tempfile
import urllib.request
import wave

SR = 44100
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main", "res", "raw")
ROOT = os.path.join(tempfile.gettempdir(), "qala-chimes")
SOURCES = {
    "src/nuc_azeka.ogg": "https://upload.wikimedia.org/wikipedia/commons/f/fe/%D7%90%D7%96%D7%A2%D7%A7%D7%94.ogg",
    "src/horn_industrial.mp3": "https://cdn.freesound.org/previews/131/131930_1542102-hq.mp3",
    "src/bell_trp.mp3": "https://cdn.freesound.org/previews/571/571096_97550-hq.mp3",
}


def run(cmd):
    print("+", " ".join(cmd))
    subprocess.run(cmd, check=True, cwd=ROOT)


# ---------------------------------------------------------------- imperial
def synth_imperial(path):
    """Two-tone military sci-fi klaxon.

    Saw + pulse oscillator through tanh drive and a resonant low-pass
    whose cutoff kicks open on every tone change, pitch that glides
    between tones like a real horn changing state, breath noise on the
    switches, and a small Schroeder reverb. This is deliberately not a
    stack of sine partials.
    """
    hi, lo = 840.0, 630.0
    tone_dur = 0.36
    seq = [hi, lo, hi, lo, hi, lo]
    total = tone_dur * len(seq) + 0.62  # final tone rings a bit longer
    n = int(total * SR)

    samples = [0.0] * n
    phase = 0.0
    freq = lo
    # state-variable filter state
    f_low = 0.0
    f_band = 0.0
    # one-pole noise state
    noise_lp = 0.0
    rng = random.Random(20270101)

    for i in range(n):
        t = i / SR
        idx = min(int(t / tone_dur), len(seq) - 1)
        target = seq[idx]
        local = t - idx * tone_dur
        # pitch glides towards the new tone (horn spool / switch)
        freq += (target - freq) * (1.0 - math.exp(-1.0 / (0.028 * SR)))
        # slight droop in the last 50 ms before a switch
        seg_end = tone_dur - local
        f = freq * (1.0 - 0.02 * math.exp(-max(seg_end, 0.0) / 0.03)) if idx < len(seq) - 1 else freq
        phase += f / SR
        ph = phase % 1.0

        saw = 2.0 * ph - 1.0
        pulse = 1.0 if ph < 0.42 else -1.0
        osc = 0.72 * saw + 0.38 * pulse + 0.18 * math.sin(2.0 * math.pi * phase)

        # per-tone amplitude: fast attack, shallow dip at switches
        env_tone = min(local / 0.012, 1.0) * (0.86 + 0.14 * min(local / 0.05, 1.0))
        # overall envelope: instant on, long release on the final tone
        if t > total - 0.62:
            env_all = math.exp(-(t - (total - 0.62)) / 0.22)
        else:
            env_all = min(t / 0.006, 1.0)
        env = env_tone * env_all

        driven = math.tanh(1.9 * osc)

        # resonant low-pass, cutoff kicks open at each tone change
        cutoff = 1500.0 + 1900.0 * math.exp(-local / 0.09)
        fc = 2.0 * math.sin(math.pi * min(cutoff, 6000.0) / SR)
        damp = 0.75
        f_low += fc * f_band
        high = driven - f_low - damp * f_band
        f_band += fc * high
        horn = f_low + 0.35 * f_band  # a little band energy = horn edge

        # breath / valve noise burst on switches
        white = rng.uniform(-1.0, 1.0)
        noise_lp += 0.22 * (white - noise_lp)
        burst = noise_lp * 0.16 * math.exp(-local / 0.055)

        samples[i] = (horn * 0.9 + burst) * env

    # Schroeder reverb: parallel feedback combs into series allpasses
    wet = [0.0] * n
    for delay, gain in ((1557, 0.84), (1617, 0.83), (1491, 0.82),
                        (1422, 0.81), (1356, 0.80), (1277, 0.78)):
        buf = [0.0] * delay
        pos = 0
        for i in range(n):
            out_v = buf[pos]
            buf[pos] = samples[i] + gain * out_v
            wet[i] += out_v / 6.0
            pos = (pos + 1) % delay
    for delay, gain in ((556, 0.5), (225, 0.5)):
        buf_x = [0.0] * delay
        buf_y = [0.0] * delay
        pos = 0
        src = wet[:] if delay == 556 else out_ap[:]
        out_ap = [0.0] * n
        for i in range(n):
            xd = buf_x[pos]
            yd = buf_y[pos]
            y = -gain * src[i] + xd + gain * yd
            buf_x[pos] = src[i]
            buf_y[pos] = y
            out_ap[i] = y
            pos = (pos + 1) % delay
        wet = out_ap

    mix = [samples[i] * 0.92 + wet[i] * 0.30 for i in range(n)]
    # gentle master drive, then peak-normalise just under 0 dBFS
    mix = [math.tanh(1.25 * x) for x in mix]
    peak = max(max(mix), -min(mix))
    scale = 0.985 / peak
    pcm = [max(-32767, min(32767, int(x * scale * 32767))) for x in mix]

    os.makedirs(os.path.dirname(path), exist_ok=True)
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(struct.pack("<%dh" % len(pcm), *pcm))


def main():
    for folder in ("src", "work"):
        os.makedirs(os.path.join(ROOT, folder), exist_ok=True)
    for name, url in SOURCES.items():
        path = os.path.join(ROOT, name)
        if not os.path.exists(path):
            request = urllib.request.Request(url, headers={"User-Agent": "chime-build/1.0"})
            with urllib.request.urlopen(request) as response, open(path, "wb") as f:
                f.write(response.read())
    synth_wav = os.path.join(ROOT, "work", "imperial_synth.wav")
    synth_imperial(synth_wav)

    encode = ["-c:a", "libvorbis", "-q:a", "6", "-ac", "1", "-ar", "44100", "-map_metadata", "-1", "-map_metadata:s", "-1"]

    # 1. imperial: original synthesis (above), presence EQ + limiter
    run(["ffmpeg", "-v", "error", "-y", "-i", synth_wav,
         "-af", "highpass=f=280,equalizer=f=2600:width_type=h:width=1400:g=2,"
                "alimiter=limit=0.998:attack=2:release=60:level=false,"
                "volume=0.95",
         *encode, os.path.join(OUT, "chime_imperial.ogg")])

    # 2. nuclear: real air-raid wail (Wikimedia Commons, CC0). One full
    #    wail cycle (0-6.27 s, 350->700->360 Hz) time-compressed to
    #    3.8 s, denoised, presence lifted so it survives a phone speaker.
    run(["ffmpeg", "-v", "error", "-y", "-i", "src/nuc_azeka.ogg",
         "-af", "atrim=start=0:end=6.27,asetpts=N/SR/TB,atempo=1.65,"
                "highpass=f=260,lowpass=f=6800,"
                "afftdn=nr=6:nf=-52,"
                "equalizer=f=1150:width_type=h:width=900:g=3,"
                "equalizer=f=2600:width_type=h:width=1500:g=3,"
                "acompressor=threshold=-19dB:ratio=3.5:attack=25:release=280:makeup=7,"
                "afade=t=in:st=0:d=0.04,afade=t=out:st=3.42:d=0.36,volume=1.45,"
                "alimiter=limit=0.998:attack=2:release=80:level=false,volume=0.97",
         *encode, os.path.join(OUT, "chime_nuclear.ogg")])

    # 3. horn: real industrial air horn (Freesound, CC0). Short toot
    #    then the full blast, both from the one natural recording.
    run(["ffmpeg", "-v", "error", "-y", "-i", "src/horn_industrial.mp3",
         "-filter_complex",
         "[0:a]atrim=start=0.28:end=1.02,asetpts=N/SR/TB,afade=t=out:st=0.62:d=0.12[toot];"
         "[0:a]atrim=start=0.28:end=2.14,asetpts=N/SR/TB[blast];"
         "anullsrc=r=44100:cl=mono,atrim=start=0:end=0.24[sil];"
         "[toot][sil][blast]concat=n=3:v=0:a=1,"
         "highpass=f=170,equalizer=f=2300:width_type=h:width=1300:g=2,"
         "acompressor=threshold=-16dB:ratio=3:attack=8:release=220:makeup=5,"
         "alimiter=limit=0.998:attack=2:release=60:level=false,volume=0.70[out]",
         "-map", "[out]", *encode, os.path.join(OUT, "chime_horn.ogg")])

    # 4. ringbell: real boxing bell (Freesound, CC0). The clean close
    #    strike at 229.32 s, struck three times (0 / 0.9 / 1.8 s) so
    #    the decays overlap like an end-of-round signal.
    run(["ffmpeg", "-v", "error", "-y", "-i", "src/bell_trp.mp3",
         "-filter_complex",
         "[0:a]atrim=start=229.315:end=231.05,asetpts=N/SR/TB,asplit=3[s0][s1][s2];"
         "[s1]adelay=900[d1];[s2]adelay=1800[d2];"
         "[s0][d1][d2]amix=inputs=3:normalize=0,"
         "atrim=start=0:end=3.55,asetpts=N/SR/TB,"
         "highpass=f=480,lowpass=f=9500,"
         "acompressor=threshold=-20dB:ratio=3:attack=4:release=300:makeup=6,"
         "afade=t=out:st=3.18:d=0.36,"
         "alimiter=limit=0.998:attack=2:release=60:level=false,volume=0.89[out]",
         "-map", "[out]", *encode, os.path.join(OUT, "chime_ringbell.ogg")])


if __name__ == "__main__":
    main()
