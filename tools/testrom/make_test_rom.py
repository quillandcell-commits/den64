#!/usr/bin/env python3
"""
Builds n64-av-test.z64: a tiny, original N64 test program for the emulator's Phase 1 gate.

  * Video: 320x240 32bpp, eight vertical colour bars, drawn by the CPU.
  * Audio: a continuous 441 Hz square wave (44.1 kHz, 16-bit stereo) fed to the AI
           (audio interface) by re-queuing one DMA buffer whenever the AI FIFO has room.

Everything in the ROM is written by this script (a ~150-instruction MIPS program assembled
below), except the 4032-byte IPL3 boot code, which is krom's (Peter Lemon) re-implementation
released into the PUBLIC DOMAIN (Unlicense): https://github.com/PeterLemon/N64 (BOOTCODE/).
No Nintendo code or data is included.

Usage:  python3 make_test_rom.py <krom BOOTCODE.BIN> <out.z64>
"""
import struct
import sys

M = 0xFFFFFFFF

# ---------------------------------------------------------------- tiny MIPS assembler
REG = {n: i for i, n in enumerate(
    "r0 at v0 v1 a0 a1 a2 a3 t0 t1 t2 t3 t4 t5 t6 t7 s0 s1 s2 s3 s4 s5 s6 s7 t8 t9 k0 k1 gp sp fp ra".split())}


class Asm:
    def __init__(self, base):
        self.base, self.items, self.labels = base, [], {}

    def label(self, name):
        self.labels[name] = self.base + 4 * len(self.items)

    def _i(self, op, rs, rt, imm):
        self.items.append(lambda pc, op=op, rs=rs, rt=rt, imm=imm:
                          (op << 26) | (REG[rs] << 21) | (REG[rt] << 16) | (self._imm(imm, pc) & 0xFFFF))

    def _imm(self, imm, pc):
        if isinstance(imm, str):  # branch target label
            return ((self.labels[imm] - (pc + 4)) >> 2) & 0xFFFF
        return imm

    def lui(self, rt, imm): self._i(0x0F, "r0", rt, imm)
    def ori(self, rt, rs, imm): self._i(0x0D, rs, rt, imm)
    def andi(self, rt, rs, imm): self._i(0x0C, rs, rt, imm)
    def addiu(self, rt, rs, imm): self._i(0x09, rs, rt, imm & 0xFFFF)
    def sw(self, rt, off, rs): self._i(0x2B, rs, rt, off)
    def lw(self, rt, off, rs): self._i(0x23, rs, rt, off)
    def beq(self, rs, rt, lbl): self._i(0x04, rs, rt, lbl)
    def bne(self, rs, rt, lbl): self._i(0x05, rs, rt, lbl)
    def nop(self): self.items.append(lambda pc: 0)

    def j(self, lbl):
        self.items.append(lambda pc, lbl=lbl: (0x02 << 26) | ((self.labels[lbl] >> 2) & 0x3FFFFFF))

    def and_(self, rd, rs, rt):  # R-type AND (funct 0x24)
        self.items.append(lambda pc: (REG[rs] << 21) | (REG[rt] << 16) | (REG[rd] << 11) | 0x24)

    def li(self, rt, value):  # always 2 instructions; value may be a label (resolved late)
        val = (lambda: self.labels[value]) if isinstance(value, str) else (lambda: value)
        self.items.append(lambda pc: (0x0F << 26) | (REG[rt] << 16) | ((val() >> 16) & 0xFFFF))
        self.items.append(lambda pc: (0x0D << 26) | (REG[rt] << 21) | (REG[rt] << 16) | (val() & 0xFFFF))

    def word(self, value):
        self.items.append(lambda pc, v=value: v & M)

    def assemble(self):
        return b"".join(struct.pack(">I", f(self.base + 4 * i)) for i, f in enumerate(self.items))


# ---------------------------------------------------------------- the test program
ENTRY = 0x80001000
FB_PHYS = 0x00100000          # framebuffer (physical); CPU writes via uncached KSEG1
AUDIO_PHYS = 0x00200000       # audio buffer (physical)
AUDIO_FRAMES = 8800           # 88 periods of a 100-frame square wave = 441 Hz @ 44.1 kHz
AUDIO_BYTES = AUDIO_FRAMES * 4
VI_NTSC_CLOCK = 48681812
COLORS = [0xFFFFFFFF, 0xFFFF00FF, 0x00FFFFFF, 0x00FF00FF,   # RGBA8888: white yellow cyan green
          0xFF00FFFF, 0xFF0000FF, 0x0000FFFF, 0x202020FF]   # magenta red blue near-black


def program():
    a = Asm(ENTRY)
    # PIF: stop the console from locking up after 5 s (as every N64 program must).
    a.lui("a0", 0xBFC0); a.ori("t0", "r0", 8); a.sw("t0", 0x7FC, "a0")

    # --- colour bars: 240 rows x 8 bars x 40 px
    a.lui("a0", 0xA000 | (FB_PHYS >> 16))            # a0 = framebuffer (uncached)
    a.ori("t1", "r0", 240)
    a.label("row")
    a.li("a1", "colours")
    a.ori("t3", "r0", 8)
    a.label("bar")
    a.lw("t4", 0, "a1"); a.ori("t5", "r0", 40)
    a.label("px")
    a.sw("t4", 0, "a0"); a.addiu("a0", "a0", 4); a.addiu("t5", "t5", -1)
    a.bne("t5", "r0", "px"); a.nop()
    a.addiu("a1", "a1", 4); a.addiu("t3", "t3", -1)
    a.bne("t3", "r0", "bar"); a.nop()
    a.addiu("t1", "t1", -1)
    a.bne("t1", "r0", "row"); a.nop()

    # --- square wave into the audio buffer: 88 x (50 x +8000, 50 x -8000), both channels
    a.lui("a0", 0xA000 | (AUDIO_PHYS >> 16))
    a.ori("t1", "r0", AUDIO_FRAMES // 100)
    a.label("period")
    a.li("t4", 0x1F401F40); a.ori("t5", "r0", 50)
    a.label("hi")
    a.sw("t4", 0, "a0"); a.addiu("a0", "a0", 4); a.addiu("t5", "t5", -1)
    a.bne("t5", "r0", "hi"); a.nop()
    a.li("t4", 0xE0C0E0C0); a.ori("t5", "r0", 50)
    a.label("lo")
    a.sw("t4", 0, "a0"); a.addiu("a0", "a0", 4); a.addiu("t5", "t5", -1)
    a.bne("t5", "r0", "lo"); a.nop()
    a.addiu("t1", "t1", -1)
    a.bne("t1", "r0", "period"); a.nop()

    # --- VI: NTSC 320x240 32bpp (same timing values as krom's ScreenNTSC macro)
    a.lui("a0", 0xA440)
    for off, val in [(0x00, 0x00003 | 0x00200),   # STATUS: 32bpp, AA mode 2 (resample only)
                     (0x04, FB_PHYS),             # ORIGIN
                     (0x08, 320),                 # WIDTH
                     (0x0C, 0x200),               # V_INTR
                     (0x10, 0),                   # V_CURRENT
                     (0x14, 0x03E52239),          # BURST
                     (0x18, 0x20D),               # V_SYNC (525 half-lines)
                     (0x1C, 0xC15),               # H_SYNC
                     (0x20, 0x0C150C15),          # LEAP
                     (0x24, 0x006C02EC),          # H_VIDEO
                     (0x28, 0x002501FF),          # V_VIDEO
                     (0x2C, 0x000E0204),          # V_BURST
                     (0x30, (0x100 * 320) // 160),  # X_SCALE
                     (0x34, (0x100 * 240) // 60)]:  # Y_SCALE
        a.li("t0", val); a.sw("t0", off, "a0")

    # --- AI: 44.1 kHz, 16-bit; keep the 2-entry FIFO topped up forever
    a.lui("a0", 0xA450)
    a.ori("t0", "r0", 1); a.sw("t0", 0x08, "a0")                     # CONTROL: DMA enable
    a.li("t0", VI_NTSC_CLOCK // 44100 - 1); a.sw("t0", 0x10, "a0")   # DACRATE
    a.ori("t0", "r0", 15); a.sw("t0", 0x14, "a0")                    # BITRATE
    a.label("loop")
    a.lw("t1", 0x0C, "a0")                                           # STATUS
    a.lui("t2", 0x8000)                                              # bit 31 = FIFO full
    a.and_("t1", "t1", "t2")
    a.bne("t1", "r0", "loop"); a.nop()
    a.li("t0", AUDIO_PHYS); a.sw("t0", 0x00, "a0")                   # DRAM_ADDR
    a.li("t0", AUDIO_BYTES); a.sw("t0", 0x04, "a0")                  # LEN -> queue buffer
    a.j("loop"); a.nop()

    a.label("colours")
    for c in COLORS:
        a.word(c)
    return a.assemble()


# ---------------------------------------------------------------- header + checksum
def crc_6102(rom):
    """Standard CIC-6102 cartridge checksum over 1 MiB starting at 0x1000."""
    seed = 0xF8CA4DDC
    t1 = t2 = t3 = t4 = t5 = t6 = seed
    for i in range(0x1000, 0x101000, 4):
        d = struct.unpack_from(">I", rom, i)[0]
        if ((t6 + d) & M) < t6:
            t4 = (t4 + 1) & M
        t6 = (t6 + d) & M
        t3 ^= d
        r = ((d << (d & 0x1F)) | (d >> (32 - (d & 0x1F)))) & M if d & 0x1F else d
        t5 = (t5 + r) & M
        t2 = (t2 ^ r) if t2 > d else (t2 ^ t6 ^ d)
        t1 = (t1 + (t5 ^ d)) & M
    return (t6 ^ t4 ^ t3) & M, (t5 ^ t2 ^ t1) & M


def build(bootcode):
    assert len(bootcode) == 4032, "boot code must be 4032 bytes"
    rom = bytearray(0x101000)
    struct.pack_into(">IIII", rom, 0, 0x80371240, 0x0000000F, ENTRY, 0x00001444)
    rom[0x20:0x34] = b"N64 AV TEST".ljust(20)
    rom[0x3B:0x3F] = b"NAVE"   # media 'N', id 'AV', region 'E' (USA)
    rom[0x3F] = 0
    rom[0x40:0x1000] = bootcode
    code = program()
    rom[0x1000:0x1000 + len(code)] = code
    crc1, crc2 = crc_6102(rom)
    struct.pack_into(">II", rom, 0x10, crc1, crc2)
    return bytes(rom)


if __name__ == "__main__":
    if len(sys.argv) == 3:
        boot = open(sys.argv[1], "rb").read()
        open(sys.argv[2], "wb").write(build(boot))
        print("wrote", sys.argv[2])
    elif len(sys.argv) == 2:  # self-check against a krom ROM with a known-good header
        rom = open(sys.argv[1], "rb").read()
        print("header", struct.unpack_from(">II", rom, 0x10), "computed", crc_6102(rom))
    else:
        sys.exit(__doc__)
