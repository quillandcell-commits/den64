# Den64 store screenshots: composes the raw emulator captures into 8 Play Store images.
# Adapted from Cartridge Den's compose.py / compose_landscape.py (same look, Den colours).
# usage: python3 compose_d64.py <raw dir/> <out dir/>
import os, sys
exec(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'd64_helpers.py')).read())
from PIL import Image, ImageDraw, ImageFilter

CORAL = (240, 138, 93)


def crop_raw(name, top=0, bottom=0, side=0):
    im = Image.open(RAW + name).convert('RGB')
    return im.crop((side, top, im.width - side, im.height - bottom))


def box_outline(img, x0, y0, x1, y1, color=GOLD, width=7, r=26):
    ss = 3
    w, h = int(x1 - x0) + 2 * width, int(y1 - y0) + 2 * width
    m = Image.new('L', (w * ss, h * ss), 0)
    ImageDraw.Draw(m).rounded_rectangle((width * ss // 2, width * ss // 2, w * ss - width * ss // 2, h * ss - width * ss // 2), r * ss, outline=255, width=width * ss)
    m = m.resize((w, h), Image.LANCZOS)
    img.paste(Image.new('RGB', (w, h), color), (int(x0 - width), int(y0 - width)), m)


def portrait(n, l1, l2, raw, top=0, bottom=0, marks=(), boxes=()):
    img = background()
    cy = caption(img, l1, l2)
    shot = crop_raw(raw, top, bottom)
    ptop = cy + 40
    ox, oy, sc = phone(img, shot, W / 2, ptop, H - ptop - 60)
    for (x, y, r) in marks:
        ring(img, ox + x * sc, oy + (y - top) * sc, r * sc)
    for (x0, y0, x1, y1) in boxes:
        box_outline(img, ox + x0 * sc, oy + (y0 - top) * sc, ox + x1 * sc, oy + (y1 - top) * sc)
    img.save(OUT + n, 'PNG')
    return img


def hero():
    img = background()
    cy = caption(img, 'Your 64-bit classics', 'all in one den', y=124)
    shot = crop_raw('r19_home.png', 92, 2400 - 1985)
    ptop = cy + 70
    ph = 1130
    phone(img, shot, 40 + 285, ptop, ph, maxw=570)
    feats = [
        ('s02_c.png', (1110, 470, 1290, 650), 'sq', 'HD up to 3x', 'Sharper 3D'),
        ('r18_after.png', (111, 1140, 420, 1371), 'rect', 'Save states', '11 slots + recovery'),
        ('r19_home.png', (579, 1296, 699, 1416), 'sq', 'ROM hacks', '.bps and .ips patches'),
        ('s07_a.png', (850, 899, 980, 1009), 'pill', 'Cheat codes', 'Toggle anytime'),
        ('s05_b.png', (1816, 631, 1976, 791), 'circle', 'Combo buttons', 'One touch, two buttons'),
        ('r19_home.png', (72, 1071, 192, 1191), 'sq', 'Up to 4 players', 'Controllers remembered'),
        ('s08_b.png', (930, 380, 1130, 580), 'sq', 'Retro filters', 'Scanlines or CRT'),
        ('r19_lib.png', (570, 1290, 1035, 1640), 'rect', 'Smart library', 'Covers, .zip and .7z'),
    ]
    x_icon, x_text = 636, 734
    rowh = ph / len(feats)
    d = ImageDraw.Draw(img)
    ft, fs = font('Bold', 36), font('Medium', 27)
    for i, (raw, box, kind, t, s) in enumerate(feats):
        yc = ptop + rowh * (i + 0.5)
        src = Image.open(RAW + raw).convert('RGB').crop(box)
        if kind == 'rect':
            ic = src.resize((80, 60), Image.LANCZOS); img.paste(ic, (x_icon, int(yc - 30)), rmask((80, 60), 10))
        elif kind == 'pill':
            ic = src.resize((80, 68), Image.LANCZOS); img.paste(ic, (x_icon, int(yc - 34)), rmask((80, 68), 18))
        elif kind == 'circle':
            ic = src.resize((80, 80), Image.LANCZOS)
            m = Image.new('L', (240, 240), 0); ImageDraw.Draw(m).ellipse((0, 0, 239, 239), fill=255)
            img.paste(ic, (x_icon, int(yc - 40)), m.resize((80, 80), Image.LANCZOS))
        else:
            ic = src.resize((80, 80), Image.LANCZOS); img.paste(ic, (x_icon, int(yc - 40)), rmask((80, 80), 20))
        room = W - x_text - 26
        f1, f2 = ft, fs
        while f1.getlength(t) > room: f1 = font('Bold', f1.size - 1)
        while f2.getlength(s) > room: f2 = font('Medium', f2.size - 1)
        d.text((x_text, yc - 4), t, font=f1, fill=WHITE, anchor='ls')
        d.text((x_text, yc + 6), s, font=f2, fill=DIM, anchor='lt')
    fc = font('Bold', 31)
    chips = [('No ads', GOLD, TOP), ('One-time purchase', TEAL, TOP), ('Your games, your files', (58, 66, 120), WHITE)]
    widths = [fc.getlength(c[0]) + 56 for c in chips]
    gap = 18
    x = (W - (sum(widths) + gap * 2)) / 2
    y = ptop + ph + 70
    for (t, bg, fg), w in zip(chips, widths):
        pill(img, x, y, t, fc, bg, fg, padx=28, h=72); x += w + gap
    fl = font('SemiBold', 34)
    d.text((W / 2, y + 72 + 90), 'Plays your .z64, .n64 & .v64 files  ·  .zip .7z', font=fl, fill=DIM, anchor='mm')
    img.save(OUT + '01_hero.png', 'PNG')


# ---------------------------------------------------------------- landscape (1920x1080)
LW, LH = 1920, 1080


def lbg():
    b = Image.new('RGB', (1, LH))
    for y in range(LH):
        t = y / (LH - 1)
        b.putpixel((0, y), tuple(int(TOP[i] + (BOT[i] - TOP[i]) * t) for i in range(3)))
    b = b.resize((LW, LH))
    glow = Image.new('L', (LW // 4, LH // 4), 0)
    ImageDraw.Draw(glow).ellipse((LW / 4 * 0.15, LH / 4 * 0.35, LW / 4 * 0.85, LH / 4 * 1.05), fill=70)
    glow = glow.filter(ImageFilter.GaussianBlur(36)).resize((LW, LH))
    return Image.composite(Image.new('RGB', (LW, LH), (44, 96, 120)), b, glow)


def lcaption(img, a, b_, y=58):
    d = ImageDraw.Draw(img)
    s = 84
    while True:
        f = font('ExtraBold', s)
        w = f.getlength(a + ' ') + f.getlength(b_)
        if w <= 1760 or s < 50: break
        s -= 2
    x = (LW - w) / 2
    d.text((x, y), a + ' ', font=f, fill=WHITE)
    d.text((x + f.getlength(a + ' '), y), b_, font=f, fill=GOLD)
    return y + s * 1.2


def landscape(name, l1, l2, raw, marks=(), loupe=None):
    img = lbg()
    cy = lcaption(img, l1, l2)
    s = Image.open(RAW + raw).convert('RGB')
    bez, rad = 16, 46
    top = int(cy + 34)
    maxh = LH - top - 46
    h = maxh - 2 * bez; w = round(s.width * h / s.height)
    if w + 2 * bez > LW - 80:
        w = LW - 80 - 2 * bez; h = round(s.height * w / s.width)
    fw, fh = w + 2 * bez, h + 2 * bez
    x0 = (LW - fw) // 2; y0 = top
    sh_l = Image.new('L', (LW // 4, LH // 4), 0)
    ImageDraw.Draw(sh_l).rounded_rectangle(((x0 + 6) / 4, (y0 + 26) / 4, (x0 + fw - 6) / 4, (y0 + fh + 20) / 4), rad / 4, fill=150)
    sh_l = sh_l.filter(ImageFilter.GaussianBlur(8)).resize((LW, LH))
    img.paste(Image.new('RGB', (LW, LH), (5, 7, 18)), (0, 0), sh_l)
    img.paste(Image.new('RGB', (fw, fh), (10, 12, 24)), (x0, y0), rmask((fw, fh), rad))
    img.paste(Image.new('RGB', (fw - 4, fh - 4), (58, 64, 100)), (x0 + 2, y0 + 2), rmask((fw - 4, fh - 4), rad - 2))
    img.paste(Image.new('RGB', (fw - 8, fh - 8), (10, 12, 24)), (x0 + 4, y0 + 4), rmask((fw - 8, fh - 8), rad - 4))
    sc = w / s.width
    img.paste(s.resize((w, h), Image.LANCZOS), (x0 + bez, y0 + bez), rmask((w, h), rad - bez + 4))
    for (x, y, r) in marks:
        ring_l(img, x0 + bez + x * sc, y0 + bez + y * sc, r * sc)
    if loupe:   # magnified detail at full resolution: (src box, centre on canvas, radius)
        (bx0, by0, bx1, by1), (cx, cyy), rr = loupe
        det = s.crop((bx0, by0, bx1, by1)).resize((2 * rr, 2 * rr), Image.NEAREST)
        m = Image.new('L', (6 * rr, 6 * rr), 0); ImageDraw.Draw(m).ellipse((0, 0, 6 * rr - 1, 6 * rr - 1), fill=255)
        m = m.resize((2 * rr, 2 * rr), Image.LANCZOS)
        sh = Image.new('L', (LW, LH), 0); ImageDraw.Draw(sh).ellipse((cx - rr + 4, cyy - rr + 14, cx + rr + 4, cyy + rr + 18), fill=170)
        img.paste(Image.new('RGB', (LW, LH), (5, 7, 18)), (0, 0), sh.filter(ImageFilter.GaussianBlur(10)))
        img.paste(det, (int(cx - rr), int(cyy - rr)), m)
        ring_l(img, cx, cyy, rr + 3, width=8)
    img.save(OUT + name, 'PNG')


def ring_l(img, cx, cy, r, color=GOLD, width=7):
    ss = 3
    r = int(r); pad = r + width + 4
    m = Image.new('L', (pad * 2 * ss, pad * 2 * ss), 0)
    ImageDraw.Draw(m).ellipse(((pad - r) * ss, (pad - r) * ss, (pad + r) * ss, (pad + r) * ss), outline=255, width=width * ss)
    m = m.resize((pad * 2, pad * 2), Image.LANCZOS)
    img.paste(Image.new('RGB', m.size, color), (int(cx - pad), int(cy - pad)), m)


hero()
landscape('02_hd_upscaling_landscape.png', 'Sharper 3D:', 'HD upscaling up to 3x', 's02_c.png')
portrait('03_play_your_way.png', 'Play your way', 'portrait or landscape', 's03_d.png')
portrait('04_save_states.png', 'Save anywhere', '11 slots + crash recovery', 'r18_after.png', boxes=[(70, 1010, 1010, 1520)])
landscape('05_controls_landscape.png', 'Controls your way:', 'move, resize, combo buttons', 's05_b.png')
portrait('06_rom_hacks.png', 'ROM hacks, no fuss', '.bps and .ips patches', 's06_a.png', top=150, bottom=160, boxes=[(40, 1466, 1040, 1650)])
portrait('07_cheats.png', 'Cheat codes built in', 'type once, toggle anytime', 's07_a.png', boxes=[(70, 880, 1010, 1180)])
landscape('08_crt_filters_landscape.png', 'Retro feel:', 'CRT and scanline filters', 's08_b.png',
          loupe=((1130, 440, 1310, 620), (1745, 845), 165))

files = sorted(f for f in os.listdir(OUT) if f[:2].isdigit())
print(files)
