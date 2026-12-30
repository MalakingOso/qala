"""Pack build_runner.py's frames into WebP sprite sheets and fit the skin tints.

    python3 assets/3d/pack_runner.py RENDERS OUT [--heights 540,320,150] [--quality 90] [--still GAIT]

The Android app's sheets are
`RENDERS apps/android/app/src/main/assets/runner --heights 150 --quality 82 --still stand`:
standing is one frame there, since its breathing cannot be seen at puck size.

Writes `{outfit}_{gait}_{base|skin}_{height}.webp` (frames in a grid, all cropped
by the same box so every sheet lines up) and `runner.json`: the frame size and count,
where the feet meet the ground, and one (gain, offset) pair per channel for each
skin tone, fitted from the true-colour renders (`--tones`). A tone is applied to
the skin sheet as `gain * pixel + offset`, then added onto the base sheet.
Needs Pillow and numpy.
"""

import json
import os
import re
import sys

import numpy as np
from PIL import Image

src, dst = sys.argv[1:3]
opt = lambda n, d: sys.argv[sys.argv.index(n) + 1] if n in sys.argv else d
HEIGHTS, QUALITY = [int(h) for h in opt("--heights", "540,320,150").split(",")], int(opt("--quality", "90"))
COLS = 10
GAITS = ("run", "walk", "stand")
os.makedirs(dst, exist_ok=True)

names = [f for f in os.listdir(src) if f.endswith(".png")]
frames = {}  # (outfit, gait) -> sorted frame numbers
for f in names:
    m = re.fullmatch(r"(\w+?)_(run|walk|stand)_(\d\d)_base\.png", f)
    if m:
        frames.setdefault((m[1], m[2]), []).append(int(m[3]))


def load(outfit, gait, n, layer):
    return Image.open(os.path.join(src, f"{outfit}_{gait}_{n:02d}_{layer}.png")).convert("RGBA")


for key in frames:  # a --still gait ships its first frame alone
    if key[1] == opt("--still", ""):
        frames[key] = sorted(frames[key])[:1]

# one crop box for every frame, so sheets line up with each other
box = None
for (outfit, gait), ns in frames.items():
    for n in ns:
        for layer in ("base", "skin"):
            b = load(outfit, gait, n, layer).getchannel("A").point(lambda a: 255 if a > 6 else 0).getbbox()
            if b:
                box = b if box is None else (min(box[0], b[0]), min(box[1], b[1]), max(box[2], b[2]), max(box[3], b[3]))
box = (box[0] - 3, box[1] - 3, box[2] + 3, box[3] + 3)
widths = {h: round((box[2] - box[0]) * h / (box[3] - box[1])) for h in HEIGHTS}

total = {h: 0 for h in HEIGHTS}
for (outfit, gait), ns in sorted(frames.items()):
    for layer in ("base", "skin"):
        # premultiplied while resizing, so transparent pixels do not darken the edges
        crops = [load(outfit, gait, n, layer).crop(box).convert("RGBa") for n in sorted(ns)]
        for h, w in widths.items():
            sheet = Image.new("RGBA", (w * COLS, h * -(-len(crops) // COLS)))
            for i, im in enumerate(crops):
                sheet.paste(im.resize((w, h), Image.LANCZOS).convert("RGBA"), (i % COLS * w, i // COLS * h))
            path = os.path.join(dst, f"{outfit}_{gait}_{layer}_{h}.webp")
            sheet.save(path, "WEBP", quality=QUALITY, method=4)
            total[h] += os.path.getsize(path)

# fit each tone against true renders: true = gain * neutral + offset on solid skin pixels
samples = {}
for f in names:
    m = re.fullmatch(r"(\w+?_(?:run|walk|stand)_\d\d)_true_(\w+)\.png", f)
    if not m:
        continue
    true = np.asarray(Image.open(os.path.join(src, f)).convert("RGBA"), np.float32) / 255
    skin = np.asarray(Image.open(os.path.join(src, m[1] + "_skin.png")).convert("RGBA"), np.float32) / 255
    solid = skin[..., 3] > 0.99
    samples.setdefault(m[2], []).append((skin[..., :3][solid], true[..., :3][solid]))
tones = {}
for tone, pairs in samples.items():
    x, y = (np.concatenate([p[i] for p in pairs]) for i in (0, 1))
    fit = [np.polyfit(x[:, c], y[:, c], 1) for c in range(3)]
    err = np.mean([np.abs(np.clip(np.polyval(fit[c], x[:, c]), 0, 1) - y[:, c]).mean() for c in range(3)]) * 255
    tones[tone] = {"gain": [round(float(f[0]), 4) for f in fit], "offset": [round(float(f[1]), 4) for f in fit]}
    print(f"{tone}: mean error {err:.1f} of 255")

# where to put a contact shadow: the lowest foot in a typical walking frame (the camera sees the near foot lower)
foot = np.median([load(o, g, n, "base").getchannel("A").point(lambda a: 255 if a > 128 else 0).getbbox()[3]
                  for (o, g), ns in frames.items() if g == "walk" for n in ns])
meta = {"cols": COLS, "widths": widths, "ground": round(float(foot - box[1]) / (box[3] - box[1]), 4),
        "frames": {g: len(ns) for (_, g), ns in frames.items()}, "tones": tones}
json.dump(meta, open(os.path.join(dst, "runner.json"), "w"), indent=1)
for h, size in total.items():
    print(f"{len(frames) * 2} sheets of {widths[h]}x{h} frames: {size / 1024:.0f} KB")
