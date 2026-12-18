"""Writes a BPS patch (source -> target). Simple encoder: SourceRead for matching bytes, TargetRead otherwise."""
import sys, zlib
def vint(n):
    out = bytearray()
    while True:
        x = n & 0x7f; n >>= 7
        if n == 0: out.append(0x80 | x); return out
        out.append(x); n -= 1
src, dst = open(sys.argv[1], 'rb').read(), open(sys.argv[2], 'rb').read()
p = bytearray(b'BPS1') + vint(len(src)) + vint(len(dst)) + vint(0)
i = 0
while i < len(dst):
    same = i < len(src) and src[i] == dst[i]
    j = i
    while j < len(dst) and (j < len(src) and src[j] == dst[j]) == same: j += 1
    n = j - i
    if same: p += vint(((n - 1) << 2) | 0)
    else: p += vint(((n - 1) << 2) | 1) + dst[i:j]
    i = j
p += zlib.crc32(src).to_bytes(4, 'little') + zlib.crc32(dst).to_bytes(4, 'little')
p += zlib.crc32(p).to_bytes(4, 'little')
open(sys.argv[3], 'wb').write(p)
print(len(p), 'bytes')
