#!/usr/bin/env python3
"""Generate placeholder art (bg.jpg, subject.png, thumb.jpg) for every scene dir that lacks them.
Runs inside the sandbox with Pillow. Never overwrites existing (real) files."""
import json, math, os, sys
from PIL import Image, ImageDraw, ImageFilter, ImageFont

W, H = 1440, 3200
root = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/assets/scenes"
DEFAULT = ((20, 14, 10), (90, 60, 40), (10, 8, 6))

def gradient(top, bot):
    g = Image.linear_gradient("L").resize((W, H))
    return Image.composite(Image.new("RGB", (W, H), bot), Image.new("RGB", (W, H), top), g)

def silhouette(tint):
    im = Image.new("RGBA", (W, H), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    c = tint + (255,)
    d.ellipse((W*0.38, H*0.36, W*0.62, H*0.47), fill=c)                 # head
    d.rectangle((W*0.46, H*0.46, W*0.54, H*0.50), fill=c)               # neck
    d.polygon([(W*0.18, H), (W*0.24, H*0.56), (W*0.36, H*0.49), (W*0.64, H*0.49), (W*0.76, H*0.56), (W*0.82, H)], fill=c)  # torso
    d.rounded_rectangle((W*0.36, H*0.57, W*0.64, H*0.70), radius=30, outline=(255, 210, 120, 255), width=10)  # "card"/prop rim
    return im.filter(ImageFilter.GaussianBlur(2))

for sid in sorted(os.listdir(root)):
    d = os.path.join(root, sid)
    if not os.path.isfile(os.path.join(d, "scene.json")): continue
    top, bot, tint = DEFAULT
    p = lambda f: os.path.join(d, f)
    if not os.path.exists(p("bg.jpg")):
        bg = gradient(top, bot); dr = ImageDraw.Draw(bg)
        for i in range(12):  # soft blobs so parallax is visible
            x, y, r = (i * 397) % W, (i * 811) % H, 120 + (i * 53) % 200
            dr.ellipse((x-r, y-r, x+r, y+r), outline=tuple(min(255, v+40) for v in bot), width=6)
        bg.save(p("bg.jpg"), quality=88)
    if not os.path.exists(p("subject.png")):
        silhouette(tint).save(p("subject.png"))
    if not os.path.exists(p("thumb.jpg")):
        th = Image.open(p("bg.jpg")).convert("RGB")
        th.paste(Image.open(p("subject.png")).convert("RGBA"), (0, 0), Image.open(p("subject.png")).convert("RGBA"))
        th.resize((360, 800)).save(p("thumb.jpg"), quality=85)
print("placeholders ok")
