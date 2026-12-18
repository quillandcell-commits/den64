#!/usr/bin/env python3
"""
Builds test-files/Den64Test: a folder to copy to the phone for hands-on testing of
archives, multi-game archives, soft patches, covers, texture packs, Transfer Pak and cheats.
Everything is made from our own public-domain test ROM.  Needs: pip install py7zr pillow

    python tools/testrom/make_phone_test_files.py
"""
import io, os, shutil, struct, sys, zipfile, zlib
import py7zr
from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
sys.path.insert(0, HERE)
import make_test_rom as mtr  # noqa: E402

OUT = os.path.join(ROOT, "test-files", "Den64Test")
boot = open(os.path.join(HERE, "krom-ipl3-bootcode.bin"), "rb").read()

# ------------------------------------------------------------------ ROMs
orig = mtr.build(boot)
ref = open(os.path.join(ROOT, "homebrew-test-roms/n64-av-test.z64"), "rb").read()
assert orig == ref, "make_test_rom.py no longer reproduces homebrew-test-roms/n64-av-test.z64"

# The "ROM hack": bars in reverse order (near-black on the left) and a new internal name.
mtr.COLORS = list(reversed(mtr.COLORS))
hack = bytearray(mtr.build(boot))
hack[0x20:0x34] = b"DEN64 PATCH TEST".ljust(20)
c1, c2 = mtr.crc_6102(hack)
struct.pack_into(">II", hack, 0x10, c1, c2)
hack = bytes(hack)
assert hack != orig and len(hack) == len(orig)


def v64(b):
    s = bytearray(b); s[0::2], s[1::2] = b[1::2], b[0::2]; return bytes(s)


def n64(b):
    s = bytearray(b)
    for i in range(0, len(s), 4):
        s[i:i + 4] = b[i:i + 4][::-1]
    return bytes(s)


# ------------------------------------------------------------------ patches
def bps(src, dst):
    """Minimal valid BPS: SourceRead where bytes match, TargetRead elsewhere."""
    def num(n):
        o = bytearray()
        while True:
            x = n & 0x7F; n >>= 7
            if n == 0: o.append(0x80 | x); return bytes(o)
            o.append(x); n -= 1
    p = bytearray(b"BPS1") + num(len(src)) + num(len(dst)) + num(0)
    i = 0
    while i < len(dst):
        same = i < len(src) and src[i] == dst[i]
        j = i
        while j < len(dst) and (j < len(src) and src[j] == dst[j]) == same:
            j += 1
        p += num(((j - i - 1) << 2) | (0 if same else 1))
        if not same:
            p += dst[i:j]
        i = j
    p += struct.pack("<II", zlib.crc32(src), zlib.crc32(dst))
    p += struct.pack("<I", zlib.crc32(p))
    return bytes(p)


def ips(src, dst):
    p = bytearray(b"PATCH"); i = 0
    while i < len(dst):
        if src[i] == dst[i]: i += 1; continue
        j = i
        while j < len(dst) and src[j] != dst[j] and j - i < 0xFFFF: j += 1
        assert i != 0x454F46  # "EOF" offset
        p += i.to_bytes(3, "big") + (j - i).to_bytes(2, "big") + dst[i:j]
        i = j
    return bytes(p + b"EOF")


good_bps, good_ips = bps(orig, hack), ips(orig, hack)
other = bytearray(orig); other[0x5000] ^= 0xFF          # a "different revision" of the game
wrong_bps = bps(bytes(other), hack)
corrupt_bps = bytearray(good_bps); corrupt_bps[len(corrupt_bps) // 2] ^= 0x55

# ------------------------------------------------------------------ helpers
def put(rel, data):
    path = os.path.join(OUT, rel)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    open(path, "wb").write(data if isinstance(data, bytes) else data.encode())


def zip_bytes(entries, method=zipfile.ZIP_DEFLATED):
    b = io.BytesIO()
    with zipfile.ZipFile(b, "w", method) as z:
        for n, d in entries:
            z.writestr(n, d)
    return b.getvalue()


def sz_bytes(entries, filters=None):
    b = io.BytesIO()
    with py7zr.SevenZipFile(b, "w", filters=filters) as z:
        for n, d in entries:
            z.writestr(d, n)
    return b.getvalue()


def png(text, colour):
    im = Image.new("RGB", (300, 420), colour); d = ImageDraw.Draw(im)
    d.rectangle([12, 12, 287, 407], outline="white", width=6)
    y = 170
    for line in text.split("\n"):
        d.text((30, y), line, fill="white"); y += 24
    b = io.BytesIO(); im.save(b, "PNG"); return b.getvalue()


shutil.rmtree(OUT, ignore_errors=True)
README = "Den64 test file. Made from Den64's own public-domain test ROM.\n"

# 01 - plain files in all three byte orders
put("01-basic/AV Test.z64", orig)
put("01-basic/AV Test (byte-swapped).v64", v64(orig))
put("01-basic/AV Test (word-swapped).n64", n64(orig))

# 02 - archives
put("02-archives/AV Test (zip).zip", zip_bytes([("AV Test.z64", orig)]))
put("02-archives/AV Test (7z).7z", sz_bytes([("AV Test.z64", orig)]))
put("02-archives/AV Test (7z BCJ+LZMA).7z",
    sz_bytes([("AV Test.z64", orig)], [{"id": py7zr.FILTER_X86}, {"id": py7zr.FILTER_LZMA}]))
collection = [("readme.txt", README), ("Collection A.z64", orig),
              ("Collection B (byte-swapped).v64", v64(orig)), ("sub/Collection C (hack).z64", hack)]
put("02-archives/Collection - 3 games.zip", zip_bytes(collection))
put("02-archives/Collection - 3 games.7z", sz_bytes(collection))

# 03 - patches: sidecars are auto-applied by a library scan; manual/ is for the detail sheet
put("03-patches/Sidecar BPS.z64", orig)
put("03-patches/Sidecar BPS.bps", good_bps)
put("03-patches/Sidecar IPS.z64", orig)
put("03-patches/Sidecar IPS.ips", good_ips)
put("03-patches/Sidecar Zipped.zip", zip_bytes([("Sidecar Zipped.z64", orig)]))
put("03-patches/Sidecar Zipped.bps", good_bps)
put("03-patches/manual/1 - good hack.bps", good_bps)
put("03-patches/manual/2 - good hack.ips", good_ips)
put("03-patches/manual/3 - wrong version.bps", wrong_bps)
put("03-patches/manual/4 - damaged.bps", bytes(corrupt_bps))
put("03-patches/manual/5 - unsupported.xdelta", b"\xd6\xc3\xc4\x00" + b"\x00" * 60)

# 04 - files that must be rejected gracefully (no crash, a clear message)
sz = sz_bytes([("AV Test.z64", orig)])
put("04-bad-files/Damaged.7z", sz[:len(sz) // 2] + bytes(1000) + sz[len(sz) // 2 + 1000:])
put("04-bad-files/Truncated.7z", sz[:200])
put("04-bad-files/Not a game.z64", "This is a text file pretending to be a game.\n" * 50)
put("04-bad-files/Tiny.z64", orig[:2048])
put("04-bad-files/Empty.zip", zip_bytes([]))
put("04-bad-files/Only a readme.7z", sz_bytes([("readme.txt", README)]))

# 05 - covers: pick this as the cover folder in Settings (exact + loose name matching)
put("05-covers/AV Test.png", png("AV Test\n(exact name)", (30, 90, 160)))
put("05-covers/Sidecar BPS (USA) [!].png", png("Sidecar BPS\n(loose match)", (150, 40, 60)))
put("05-covers/Collection A.png", png("Collection A", (40, 120, 60)))
put("05-covers/unrelated picture.png", png("Should match\nnothing", (90, 90, 90)))

# 06 - texture pack zip: install it; only "N64 AV TEST/..." should land, junk is dropped
put("06-texture-pack/Test texture pack.zip", zip_bytes([
    ("N64 AV TEST/readme.txt", "Placeholder texture folder (no real textures).\n"),
    ("__MACOSX/N64 AV TEST/._readme.txt", "junk"),
    (".DS_Store", "junk"),
    ("../escape.txt", "must never be written outside the texture folder"),
]))

# 07 - Transfer Pak: a fake 32 KB Game Boy ROM (accepted) and one too small (rejected)
gb = bytearray(32768); gb[0x134:0x143] = b"DEN64 TEST CART"; gb[0x147] = 0x00; gb[0x148] = 0x00
put("07-transfer-pak/Test Cart.gb", bytes(gb))
put("07-transfer-pak/Too small.gb", bytes(16384))

# 08 - cheats: paste into the Cheats panel
fb = 0x00100000 + 1280 * 100 + 4 * 8          # row 100, x = 8 (inside the white bar)
lines = []
for row in range(4):                                # a 16 x 4 px black box in the white bar
    for px in range(16):
        a = fb + row * 1280 + px * 4
        lines += [f"81{a:06X} 0000", f"81{a + 2:06X} 0000"]
put("08-cheats/cheats.txt", "\n".join([
    "# 1) VALID - name it 'Black box'. Expect a small black box on the left (white) bar.",
    *lines, "",
    "# 2) INVALID - should be refused with a clear message:",
    "8010000G 0000", "",
    "# 3) INVALID - too short:", "8010 00", ""]))

put("README.txt", """Den64 phone test files (see the chat checklist for full steps)
01-basic        same game in .z64 / .v64 / .n64 byte orders
02-archives     zip + 7z (incl. BCJ) and 3-game archives (one game in a sub-folder)
03-patches      'Sidecar *' games get their patch applied automatically on a library scan;
                manual/ holds patches to pick by hand (good, wrong version, damaged, unsupported)
04-bad-files    must be skipped or refused cleanly - never a crash
05-covers       choose as the cover folder
06-texture-pack install via Settings > Texture packs
07-transfer-pak pick from a Transfer Pak game's detail sheet
08-cheats       cheats.txt
Patched game = colour bars in REVERSE order (near-black on the left).
""")
total = sum(os.path.getsize(os.path.join(d, f)) for d, _, fs in os.walk(OUT) for f in fs)
print(f"wrote {OUT} ({total / 1e6:.1f} MB)")
