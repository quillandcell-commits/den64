"""Packs build/*.bin into bootable .z64 files: header + krom's public-domain IPL3 + program."""
import struct, sys, os
sys.path.insert(0, os.path.join(os.path.dirname(__file__), '..', 'testrom'))
from make_test_rom import crc_6102
here = os.path.dirname(os.path.abspath(__file__))
boot = open(os.path.join(here, '..', 'testrom', 'krom-ipl3-bootcode.bin'), 'rb').read()
ROMS = [  # file, title, game id (2 letters), output name
    ('hollowhop', 'HOLLOW HOP', b'HH', 'Hollow Hop.z64'),
    ('nighthop', 'NIGHT HOP', b'NH', 'Night Hop.z64'),
    ('dunedash', 'DUNE DASH', b'DD', 'Dune Dash.z64'),
    ('frosthop', 'FROST HOP', b'FH', 'Frost Hop.z64'),
    ('candyhack', 'HOLLOW HOP', b'HH', 'candyhack.z64'),   # becomes the .bps "ROM hack"
]
for name, title, gid, out in ROMS:
    code = open(os.path.join(here, 'build', name + '.bin'), 'rb').read()
    assert len(code) < 0xF0000, 'program too big'
    rom = bytearray(0x101000)
    struct.pack_into('>IIII', rom, 0, 0x80371240, 0x0000000F, 0x80000400, 0x00001444)
    rom[0x20:0x34] = title.encode().ljust(20)
    rom[0x3B:0x3F] = b'N' + gid + b'E'
    rom[0x40:0x1000] = boot
    rom[0x1000:0x1000 + len(code)] = code
    c1, c2 = crc_6102(rom)
    struct.pack_into('>II', rom, 0x10, c1, c2)
    open(os.path.join(here, out), 'wb').write(rom)
    print(out, len(code), 'bytes of code', hex(c1), hex(c2))
