from PIL import Image, ImageDraw, ImageFont, ImageFilter
import os

import sys
RAW = sys.argv[1] if len(sys.argv) > 1 else '/mnt/user-data/uploads/N64 Emulator/store-assets/screenshots/raw/'
OUT = sys.argv[2] if len(sys.argv) > 2 else '/home/claude/d64_shots/out/'
os.makedirs(OUT, exist_ok=True)
W, H = 1080, 1920
FD = '/usr/share/fonts/opentype/inter/'
def font(w, s): return ImageFont.truetype(FD + f'Inter-{w}.otf', s)

TOP = (17, 21, 46)        # #11152E
BOT = (37, 44, 88)        # #252C58
GOLD = (232, 178, 74)     # #E8B24A
TEAL = (94, 188, 178)     # #5EBCB2
WHITE = (244, 244, 248)
DIM = (176, 180, 204)

def background():
    bg = Image.new('RGB', (1, H))
    for y in range(H):
        t = y / (H - 1)
        bg.putpixel((0, y), tuple(int(TOP[i] + (BOT[i] - TOP[i]) * t) for i in range(3)))
    bg = bg.resize((W, H))
    # soft glow behind the phone area
    glow = Image.new('L', (W // 4, H // 4), 0)
    ImageDraw.Draw(glow).ellipse((W // 4 * 0.1, H // 4 * 0.3, W // 4 * 0.9, H // 4 * 0.95), fill=70)
    glow = glow.filter(ImageFilter.GaussianBlur(40)).resize((W, H))
    bg = Image.composite(Image.new('RGB', (W, H), (44, 96, 120)), bg, glow)
    return bg

def rmask(size, r, ss=3):
    w, h = size
    m = Image.new('L', (w * ss, h * ss), 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, w * ss - 1, h * ss - 1), r * ss, fill=255)
    return m.resize(size, Image.LANCZOS)

def fit_line(text, maxw, start=96, weight='ExtraBold'):
    s = start
    while s > 40:
        f = font(weight, s)
        if f.getlength(text) <= maxw: return f
        s -= 2
    return font(weight, s)

def caption(img, l1, l2, y=78, maxw=990):
    d = ImageDraw.Draw(img)
    f1 = fit_line(l1, maxw); f2 = fit_line(l2, maxw)
    s = min(f1.size, f2.size); f1 = font('ExtraBold', s); f2 = f1
    for i, (t, c) in enumerate(((l1, WHITE), (l2, GOLD))):
        w = f1.getlength(t)
        d.text(((W - w) / 2, y + i * (s * 1.18)), t, font=f1, fill=c)
    return y + 2 * s * 1.18

def crop_shot(name, top=150, bottom=160):
    im = Image.open(RAW + name).convert('RGB')
    return im.crop((14, top, im.width - 14, im.height - bottom))

def phone(img, shot, cx, top, maxh, maxw=None, bezel=18, radius=58):
    sw, sh = shot.size
    h = int(maxh - 2 * bezel)
    w = round(sw * h / sh)
    if maxw and w + 2 * bezel > maxw:
        w = maxw - 2 * bezel; h = round(sh * w / sw)
    fw, fh = w + 2 * bezel, h + 2 * bezel
    x0 = int(cx - fw / 2); y0 = int(top)
    # shadow
    sh_l = Image.new('L', (W // 4, H // 4), 0)
    ImageDraw.Draw(sh_l).rounded_rectangle(((x0 + 6) / 4, (y0 + 30) / 4, (x0 + fw - 6) / 4, (y0 + fh + 24) / 4), radius / 4, fill=150)
    sh_l = sh_l.filter(ImageFilter.GaussianBlur(9)).resize((W, H))
    img.paste(Image.new('RGB', (W, H), (5, 7, 18)), (0, 0), sh_l)
    # bezel
    frame = Image.new('RGB', (fw, fh), (10, 12, 24))
    img.paste(frame, (x0, y0), rmask((fw, fh), radius))
    edge = Image.new('RGB', (fw - 4, fh - 4), (58, 64, 100))
    inner = Image.new('RGB', (fw - 8, fh - 8), (10, 12, 24))
    img.paste(edge, (x0 + 2, y0 + 2), rmask((fw - 4, fh - 4), radius - 2))
    img.paste(inner, (x0 + 4, y0 + 4), rmask((fw - 8, fh - 8), radius - 4))
    scr = shot.resize((w, h), Image.LANCZOS)
    img.paste(scr, (x0 + bezel, y0 + bezel), rmask((w, h), radius - bezel + 4))
    return (x0 + bezel, y0 + bezel, w / sw)   # screen origin + scale

def ring(img, cx, cy, r, color=GOLD, width=7):
    ss = 3
    r = int(r); pad = r + width + 4
    m = Image.new('L', (pad * 2 * ss, pad * 2 * ss), 0)
    ImageDraw.Draw(m).ellipse(((pad - r) * ss, (pad - r) * ss, (pad + r) * ss, (pad + r) * ss), outline=255, width=width * ss)
    m = m.resize((pad * 2, pad * 2), Image.LANCZOS)
    img.paste(Image.new('RGB', m.size, color), (int(cx - pad), int(cy - pad)), m)

def pill(img, x, y, text, f, fill, fg, padx=30, h=70):
    w = int(f.getlength(text) + 2 * padx)
    img.paste(Image.new('RGB', (w, h), fill), (int(x), int(y)), rmask((w, h), h // 2))
    ImageDraw.Draw(img).text((x + padx, y + h / 2), text, font=f, fill=fg, anchor='lm')
    return w

def feature_shot(n, l1, l2, raw, top=150, bottom=160, marks=()):
    img = background()
    cy = caption(img, l1, l2)
    shot = crop_shot(raw, top, bottom)
    ptop = cy + 40
    ox, oy, sc = phone(img, shot, W / 2, ptop, H - ptop - 60)
    for (x, y, r) in marks:   # device px -> canvas
        ring(img, ox + (x - 14) * sc, oy + (y - top) * sc, r * sc)
    img.save(OUT + n, 'PNG')
    return img

