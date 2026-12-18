package com.quillandcell.den64.rom

import java.nio.charset.Charset

/** The three byte orders N64 dumps circulate in, identified by the first word. */
enum class RomByteOrder(val extension: String) {
    BIG_ENDIAN("z64"),      // native: 80 37 12 40
    BYTE_SWAPPED("v64"),    // 16-bit swapped: 37 80 40 12
    LITTLE_ENDIAN("n64");   // 32-bit swapped: 40 12 37 80

    companion object {
        fun detect(b: ByteArray): RomByteOrder? {
            if (b.size < 4) return null
            val w = ((b[0].toInt() and 0xFF) shl 24) or ((b[1].toInt() and 0xFF) shl 16) or
                ((b[2].toInt() and 0xFF) shl 8) or (b[3].toInt() and 0xFF)
            return when (w) {
                0x80371240.toInt() -> BIG_ENDIAN
                0x37804012 -> BYTE_SWAPPED
                0x40123780 -> LITTLE_ENDIAN
                else -> null
            }
        }
    }
}

/** Region from the last character of the game code (header byte 0x3E). */
enum class RomRegion(val code: Char, val label: String, val isPal: Boolean) {
    ALL('A', "All regions", false),
    BRAZIL('B', "Brazil", false),
    CHINA('C', "China", false),
    GERMANY('D', "Germany", true),
    USA('E', "USA", false),
    FRANCE('F', "France", true),
    GATEWAY_NTSC('G', "Gateway (NTSC)", false),
    NETHERLANDS('H', "Netherlands", true),
    ITALY('I', "Italy", true),
    JAPAN('J', "Japan", false),
    KOREA('K', "Korea", false),
    GATEWAY_PAL('L', "Gateway (PAL)", true),
    CANADA('N', "Canada", false),
    EUROPE('P', "Europe", true),
    SPAIN('S', "Spain", true),
    AUSTRALIA('U', "Australia", true),
    SCANDINAVIA('W', "Scandinavia", true),
    EUROPE_X('X', "Europe", true),
    EUROPE_Y('Y', "Europe", true),
    EUROPE_Z('Z', "Europe", true),
    UNKNOWN('?', "Unknown", false);

    companion object {
        fun fromCode(c: Char): RomRegion = entries.firstOrNull { it.code == c } ?: UNKNOWN
    }
}

/** Parsed cartridge header (first 0x40 bytes). Strings are trimmed; codes may be blank on homebrew. */
data class RomHeader(
    val byteOrder: RomByteOrder,
    val title: String,
    val gameCode: String,      // e.g. "NSME": media 'N', id "SM", region 'E'
    val region: RomRegion,
    val revision: Int,
    val crc1: Long,
    val crc2: Long,
    val entryPoint: Long,
) {
    /** Stable identity for per-game settings (same as Mupen64Plus' ini key). */
    val crcKey: String get() = "%08X-%08X".format(crc1, crc2)
}

object RomHeaderParser {
    const val HEADER_SIZE = 0x40

    /** Parses the header from the start of a ROM in any byte order. Returns null if not an N64 ROM. */
    fun parse(start: ByteArray): RomHeader? {
        if (start.size < HEADER_SIZE) return null
        val order = RomByteOrder.detect(start) ?: return null
        val h = start.copyOf(HEADER_SIZE)
        RomByteOrderConverter.toBigEndianInPlace(h, order)
        return RomHeader(
            byteOrder = order,
            title = decodeTitle(h.copyOfRange(0x20, 0x34)),
            gameCode = ascii(h.copyOfRange(0x3B, 0x3F)),
            region = RomRegion.fromCode((h[0x3E].toInt() and 0xFF).toChar()),
            revision = h[0x3F].toInt() and 0xFF,
            crc1 = u32(h, 0x10),
            crc2 = u32(h, 0x14),
            entryPoint = u32(h, 0x08),
        )
    }

    private fun u32(b: ByteArray, o: Int): Long =
        ((b[o].toLong() and 0xFF) shl 24) or ((b[o + 1].toLong() and 0xFF) shl 16) or
            ((b[o + 2].toLong() and 0xFF) shl 8) or (b[o + 3].toLong() and 0xFF)

    private fun ascii(b: ByteArray) =
        b.map { val c = it.toInt() and 0xFF; if (c in 0x20..0x7E) c.toChar() else ' ' }.joinToString("").trim()

    // Japanese titles use Shift-JIS; everything else is plain ASCII (a subset of it).
    private fun decodeTitle(b: ByteArray): String {
        val end = b.indexOfFirst { it.toInt() == 0 }.let { if (it < 0) b.size else it }
        val raw = b.copyOf(end)
        val text = runCatching { String(raw, Charset.forName("Shift_JIS")) }.getOrElse { String(raw, Charsets.ISO_8859_1) }
        return text.trim { it <= ' ' || it == '　' }
    }
}

object RomByteOrderConverter {
    /** Converts [data] (whole ROM or a prefix of a multiple of 4 bytes) to big-endian (.z64). */
    fun toBigEndianInPlace(data: ByteArray, from: RomByteOrder) {
        when (from) {
            RomByteOrder.BIG_ENDIAN -> Unit
            RomByteOrder.BYTE_SWAPPED -> {
                var i = 0
                while (i + 1 < data.size) {
                    val t = data[i]; data[i] = data[i + 1]; data[i + 1] = t
                    i += 2
                }
            }
            RomByteOrder.LITTLE_ENDIAN -> {
                var i = 0
                while (i + 3 < data.size) {
                    val a = data[i]; val b = data[i + 1]
                    data[i] = data[i + 3]; data[i + 1] = data[i + 2]
                    data[i + 2] = b; data[i + 3] = a
                    i += 4
                }
            }
        }
    }

    /** Inverse of [toBigEndianInPlace] (used by tests and by "export as" later). */
    fun fromBigEndianInPlace(data: ByteArray, to: RomByteOrder) = toBigEndianInPlace(data, to) // both swaps are involutions
}

/** CIC-6102 cartridge checksum (the common case), for verifying dumps. */
object RomChecksum {
    fun cic6102(rom: ByteArray): Pair<Long, Long>? {
        if (rom.size < 0x101000) return null
        val m = 0xFFFFFFFFL
        val seed = 0xF8CA4DDCL
        var t1 = seed; var t2 = seed; var t3 = seed; var t4 = seed; var t5 = seed; var t6 = seed
        var i = 0x1000
        while (i < 0x101000) {
            val d = ((rom[i].toLong() and 0xFF) shl 24) or ((rom[i + 1].toLong() and 0xFF) shl 16) or
                ((rom[i + 2].toLong() and 0xFF) shl 8) or (rom[i + 3].toLong() and 0xFF)
            if (((t6 + d) and m) < t6) t4 = (t4 + 1) and m
            t6 = (t6 + d) and m
            t3 = t3 xor d
            val s = (d and 0x1F).toInt()
            val r = if (s == 0) d else ((d shl s) or (d ushr (32 - s))) and m
            t5 = (t5 + r) and m
            t2 = if (t2 > d) t2 xor r else t2 xor t6 xor d
            t1 = (t1 + (t5 xor d)) and m
            i += 4
        }
        return ((t6 xor t4 xor t3) and m) to ((t5 xor t2 xor t1) and m)
    }
}
