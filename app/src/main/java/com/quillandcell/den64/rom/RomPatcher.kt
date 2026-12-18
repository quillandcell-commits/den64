package com.quillandcell.den64.rom

import java.io.File
import java.io.InputStream
import java.util.zip.CRC32

/**
 * Soft-patching: applies a ROM-hack / translation patch in memory every time the game starts,
 * so the player's original file is never changed. Formats: BPS (checks it's the right game
 * version) and IPS. Patches are applied to the big-endian (.z64) bytes, which is what nearly
 * every N64 patch is made against.
 */
object RomPatcher {
    class PatchException(message: String) : Exception(message)

    val EXTENSIONS = setOf("bps", "ips")

    fun apply(source: ByteArray, patch: ByteArray, maxSize: Int = RomProbe.MAX_ROM_BYTES): ByteArray = when {
        patch.startsWith("BPS1") -> bps(source, patch, maxSize)
        patch.startsWith("PATCH") -> ips(source, patch, maxSize)
        else -> throw PatchException("That isn't a .bps or .ips patch.")
    }

    private fun ByteArray.startsWith(magic: String) =
        size >= magic.length && magic.indices.all { this[it] == magic[it].code.toByte() }

    // ------------------------------------------------------------------ IPS
    private fun ips(source: ByteArray, p: ByteArray, maxSize: Int): ByteArray {
        var out = source.copyOf()
        var pos = 5
        fun u8(): Int { if (pos >= p.size) throw PatchException("The patch file is cut short."); return p[pos++].toInt() and 0xFF }
        fun grow(to: Int) {
            if (to > maxSize) throw PatchException("The patched game would be larger than any cartridge.")
            if (to > out.size) out = out.copyOf(to)
        }
        while (true) {
            if (pos + 3 <= p.size && p[pos] == 'E'.code.toByte() && p[pos + 1] == 'O'.code.toByte() && p[pos + 2] == 'F'.code.toByte()) {
                pos += 3
                if (pos + 3 <= p.size) { // optional truncation size
                    val cut = (u8() shl 16) or (u8() shl 8) or u8()
                    if (cut in 1 until out.size) out = out.copyOf(cut)
                }
                return out
            }
            val offset = (u8() shl 16) or (u8() shl 8) or u8()
            val len = (u8() shl 8) or u8()
            if (len == 0) { // run-length record
                val count = (u8() shl 8) or u8()
                val value = u8().toByte()
                grow(offset + count)
                out.fill(value, offset, offset + count)
            } else {
                if (pos + len > p.size) throw PatchException("The patch file is cut short.")
                grow(offset + len)
                System.arraycopy(p, pos, out, offset, len)
                pos += len
            }
        }
    }

    // ------------------------------------------------------------------ BPS
    private fun bps(source: ByteArray, p: ByteArray, maxSize: Int): ByteArray {
        if (p.size < 4 + 12) throw PatchException("The patch file is cut short.")
        val footer = p.size - 12
        val srcCrc = le32(p, footer)
        val dstCrc = le32(p, footer + 4)
        val patchCrc = le32(p, footer + 8)
        if (crc(p, 0, footer + 8) != patchCrc) throw PatchException("The patch file is damaged (checksum mismatch).")
        if (crc(source, 0, source.size) != srcCrc) {
            throw PatchException("This patch is for a different version of the game (check the region and revision it needs).")
        }
        var pos = 4
        fun varint(): Long {
            var data = 0L
            var shift = 1L
            while (true) {
                if (pos >= footer) throw PatchException("The patch file is cut short.")
                val x = p[pos++].toInt() and 0xFF
                data += (x and 0x7F) * shift
                if (x and 0x80 != 0) break
                shift = shift shl 7
                data += shift
                if (shift > (1L shl 56)) throw PatchException("The patch file is damaged.")
            }
            return data
        }
        val sourceSize = varint()
        val targetSize = varint()
        val metaSize = varint()
        if (sourceSize != source.size.toLong()) {
            throw PatchException("This patch is for a different version of the game (size doesn't match).")
        }
        if (targetSize > maxSize) throw PatchException("The patched game would be larger than any cartridge.")
        pos += metaSize.toInt()
        val out = ByteArray(targetSize.toInt())
        var outPos = 0
        var srcRel = 0L
        var dstRel = 0L
        fun room(n: Int) { if (outPos + n > out.size) throw PatchException("The patch file is damaged.") }
        while (pos < footer) {
            val data = varint()
            val len = ((data shr 2) + 1).toInt()
            room(len)
            when ((data and 3).toInt()) {
                0 -> { // SourceRead
                    if (outPos + len > source.size) throw PatchException("The patch file is damaged.")
                    System.arraycopy(source, outPos, out, outPos, len); outPos += len
                }
                1 -> { // TargetRead
                    if (pos + len > footer) throw PatchException("The patch file is cut short.")
                    System.arraycopy(p, pos, out, outPos, len); pos += len; outPos += len
                }
                2 -> { // SourceCopy
                    val d = varint()
                    srcRel += (if (d and 1L != 0L) -1 else 1) * (d shr 1)
                    if (srcRel < 0 || srcRel + len > source.size) throw PatchException("The patch file is damaged.")
                    System.arraycopy(source, srcRel.toInt(), out, outPos, len); srcRel += len; outPos += len
                }
                else -> { // TargetCopy (may overlap: byte by byte)
                    val d = varint()
                    dstRel += (if (d and 1L != 0L) -1 else 1) * (d shr 1)
                    if (dstRel < 0 || dstRel >= outPos) throw PatchException("The patch file is damaged.")
                    repeat(len) { out[outPos++] = out[(dstRel++).toInt()] }
                }
            }
        }
        if (outPos != out.size || crc(out, 0, out.size) != dstCrc) throw PatchException("Patching didn't produce the expected game (checksum mismatch).")
        return out
    }

    private fun le32(b: ByteArray, o: Int): Long =
        (b[o].toLong() and 0xFF) or ((b[o + 1].toLong() and 0xFF) shl 8) or
            ((b[o + 2].toLong() and 0xFF) shl 16) or ((b[o + 3].toLong() and 0xFF) shl 24)

    private fun crc(b: ByteArray, off: Int, len: Int): Long = CRC32().apply { update(b, off, len) }.value
}

/**
 * Where a game's patch is kept: files/patches/<gameId>.bps|.ips (+ .name with the original
 * file name for display). Copied in from the player's storage: from the game sheet, or found
 * next to the ROM with the same name during a library scan (RetroArch-style).
 */
object RomPatches {
    fun dir(filesDir: File) = File(filesDir, "patches")

    fun find(filesDir: File, gameId: Long): File? =
        RomPatcher.EXTENSIONS.map { File(dir(filesDir), "$gameId.$it") }.firstOrNull { it.isFile }

    fun displayName(filesDir: File, gameId: Long): String? =
        find(filesDir, gameId)?.let { File(dir(filesDir), "$gameId.name").takeIf { n -> n.isFile }?.readText() ?: it.name }

    /** Stores [input] as the game's patch. @return false for an unsupported file name. */
    fun store(filesDir: File, gameId: Long, fileName: String, input: InputStream): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext !in RomPatcher.EXTENSIONS) return false
        val d = dir(filesDir).apply { mkdirs() }
        remove(filesDir, gameId)
        val tmp = File(d, "$gameId.$ext.tmp")
        tmp.outputStream().use { input.copyTo(it) }
        if (!tmp.renameTo(File(d, "$gameId.$ext"))) { tmp.delete(); return false }
        File(d, "$gameId.name").writeText(fileName)
        return true
    }

    fun remove(filesDir: File, gameId: Long) {
        RomPatcher.EXTENSIONS.forEach { File(dir(filesDir), "$gameId.$it").delete() }
        File(dir(filesDir), "$gameId.name").delete()
    }
}
