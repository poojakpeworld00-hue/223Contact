"""Draws 5 house-ad icons and banners, one colour per ad. Run: python3 make_house_art.py ../../../app/src/main/res/font .
Draws 5 house-ad icons (512x512) and 5 banners (1200x630) in the app's green style. Usage: house_art.py <fonts dir> <out dir>"""
import os, sys
from PIL import Image, ImageDraw, ImageFont, ImageFilter

FONTS, OUT = sys.argv[1], sys.argv[2]
os.makedirs(OUT, exist_ok=True)
S = 4  # supersample
TOP, BOT = (10, 143, 103), (6, 95, 70)  # app band gradient #0A8F67 -> #065F46
INK = (6, 78, 59)

# Per ad: gradient top, gradient bottom (135deg), and a light tint for body text.
COLORS = {
    "lookup": ((10, 143, 103), (6, 95, 70), (214, 243, 232)),     # app green
    "callerid": ((37, 99, 235), (30, 58, 138), (219, 234, 254)),  # blue
    "spam": ((220, 38, 38), (153, 27, 27), (254, 226, 226)),      # red
    "save": ((124, 58, 237), (76, 29, 149), (237, 233, 254)),     # purple
    "dialer": ((234, 88, 12), (154, 52, 18), (255, 237, 213)),    # orange
}

ADS = [
    ("lookup", "Who called you?", "Look up any number: location,\ncarrier and name.", "Look up"),
    ("callerid", "Name unknown callers", "See who is calling\nbefore you answer.", "Turn on"),
    ("spam", "Spot spam calls", "See likely scam and spam\nnumbers before you answer.", "Check now"),
    ("save", "Save contacts fast", "Turn any recent caller into\na saved contact.", "Save now"),
    ("dialer", "A faster dialer", "Smart keypad with your\nfrequent contacts on top.", "Open"),
]


def font(name, px):
    return ImageFont.truetype(os.path.join(FONTS, name), px)


def gradient(w, h, a=TOP, b=BOT):
    W, H = w, h
    w, h = max(2, w // 32), max(2, h // 32)  # smooth: draw small, scale up
    g = Image.new("RGB", (w, h))
    px = g.load()
    for y in range(h):
        for x in range(w):
            t = (x / w + y / h) / 2  # 135deg
            px[x, y] = tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))
    return g.resize((W, H), Image.BILINEAR)


def glyph(d, kind, cx, cy, r, col, bg):
    """A simple line glyph centred at (cx, cy), about 2r wide."""
    lw = max(2, int(r * 0.16))
    if kind == "lookup":  # magnifier
        c = r * 0.55
        d.ellipse([cx - c - r * .15, cy - c - r * .15, cx + c - r * .15, cy + c - r * .15], outline=col, width=lw)
        d.line([cx + r * .28, cy + r * .28, cx + r * .85, cy + r * .85], fill=col, width=int(lw * 1.3))
    elif kind == "callerid":  # id card
        d.rounded_rectangle([cx - r, cy - r * .7, cx + r, cy + r * .7], radius=r * .18, outline=col, width=lw)
        d.ellipse([cx - r * .7, cy - r * .38, cx - r * .22, cy + r * .1], fill=col)
        d.pieslice([cx - r * .82, cy + r * .05, cx - r * .1, cy + r * .65], 180, 360, fill=col)
        for i, wd in enumerate((.55, .4)):
            y = cy - r * .2 + i * r * .38
            d.rounded_rectangle([cx + r * .08, y - lw / 2, cx + r * (.08 + wd), y + lw / 2], radius=lw / 2, fill=col)
    elif kind == "spam":  # shield + check
        pts = [(cx, cy - r), (cx + r * .82, cy - r * .62), (cx + r * .72, cy + r * .3), (cx, cy + r),
               (cx - r * .72, cy + r * .3), (cx - r * .82, cy - r * .62)]
        d.polygon(pts, fill=col)
        d.line([(cx - r * .38, cy), (cx - r * .08, cy + r * .3), (cx + r * .42, cy - r * .28)], fill=bg, width=lw, joint="curve")
    elif kind == "save":  # person +
        d.ellipse([cx - r * .62, cy - r * .85, cx + r * .08, cy - r * .15], fill=col)
        d.pieslice([cx - r * .95, cy - r * .05, cx + r * .4, cy + r * 1.3], 180, 360, fill=col)
        px, py, a = cx + r * .62, cy - r * .1, r * .32
        d.line([px - a, py, px + a, py], fill=col, width=lw)
        d.line([px, py - a, px, py + a], fill=col, width=lw)
    elif kind == "dialer":  # 3x3 keypad + 0
        s, dot = r * .52, r * .17
        for i in range(3):
            for j in range(3):
                x, y = cx + (j - 1) * s, cy + (i - 1.5) * s
                d.ellipse([x - dot, y - dot, x + dot, y + dot], fill=col)
        y = cy + 1.5 * s
        d.ellipse([cx - dot, y - dot, cx + dot, y + dot], fill=col)


def icon(kind):
    n = 512 * S
    top, bot, _ = COLORS[kind]
    im = gradient(n, n, top, bot)
    d = ImageDraw.Draw(im)
    glyph(d, kind, n / 2, n / 2, n * .3, (255, 255, 255), bot)
    # Square, no rounding: the app clips it to a 12 dp rounded square.
    return im.resize((512, 512), Image.LANCZOS)


def banner(kind, title, body, cta):
    w, h = 1200 * S, 630 * S
    top, bot, tint = COLORS[kind]
    im = gradient(w, h, top, bot).convert("RGBA")
    deco = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    dd = ImageDraw.Draw(deco)
    for (x, y, r, a) in [(1.02, .05, .32, 40), (.9, 1.0, .22, 30), (.05, 1.05, .18, 26), (.62, -.08, .1, 28)]:
        dd.ellipse([w * x - h * r, h * y - h * r, w * x + h * r, h * y + h * r], fill=(255, 255, 255, a))
    im = Image.alpha_composite(im, deco)
    d = ImageDraw.Draw(im)
    # Right: white tile with the green glyph, soft shadow.
    t, tx, ty = h * .5, w * .7, h * .25
    sh = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    ImageDraw.Draw(sh).rounded_rectangle([tx, ty + 30 * S, tx + t, ty + t + 30 * S], radius=t * .28, fill=tuple(c // 3 for c in bot) + (120,))
    im = Image.alpha_composite(im, sh.filter(ImageFilter.GaussianBlur(28 * S)))
    d = ImageDraw.Draw(im)
    d.rounded_rectangle([tx, ty, tx + t, ty + t], radius=t * .28, fill=(255, 255, 255))
    glyph(d, kind, tx + t / 2, ty + t / 2, t * .3, top, (255, 255, 255))
    # Left: title, body, CTA pill.
    x = 80 * S
    tf = font("jakarta_extrabold.ttf", 70 * S)
    words, lines = title.split(), [""]
    for wd in words:  # wrap the title to the space left of the tile
        test = (lines[-1] + " " + wd).strip()
        if d.textlength(test, font=tf) > tx - x - 50 * S and lines[-1]:
            lines.append(wd)
        else:
            lines[-1] = test
    y = 120 * S if len(lines) > 1 else 160 * S
    for ln in lines:
        d.text((x, y), ln, font=tf, fill=(255, 255, 255))
        y += 84 * S
    bf = font("inter_medium.ttf", 34 * S)
    y += 14 * S
    d.multiline_text((x, y), body, font=bf, fill=tint, spacing=12 * S)
    y += 2 * 46 * S + 44 * S
    cf = font("jakarta_bold.ttf", 34 * S)
    cw = d.textlength(cta, font=cf) + 76 * S
    d.rounded_rectangle([x, y, x + cw, y + 84 * S], radius=42 * S, fill=(255, 255, 255))
    d.text((x + cw / 2, y + 42 * S), cta, font=cf, fill=bot, anchor="mm")
    return im.convert("RGB").resize((1200, 630), Image.LANCZOS)


for i, (kind, title, body, cta) in enumerate(ADS, 1):
    icon(kind).save(os.path.join(OUT, f"icon_{i}_{kind}.png"), optimize=True)
    banner(kind, title, body, cta).save(os.path.join(OUT, f"banner_{i}_{kind}.png"), optimize=True)
    print(i, kind)
