package com.quillandcell.den64.rom

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.CRC32

class RomPatcherTest {
    private val source = ByteArray(4096) { (it * 7).toByte() }

    // ---- IPS
    private fun ips(vararg records: ByteArray, truncate: Int? = null): ByteArray = ByteArrayOutputStream().apply {
        write("PATCH".toByteArray()); records.forEach { write(it) }; write("EOF".toByteArray())
        truncate?.let { write(byteArrayOf((it shr 16).toByte(), (it shr 8).toByte(), it.toByte())) }
    }.toByteArray()

    private fun rec(offset: Int, data: ByteArray) =
        byteArrayOf((offset shr 16).toByte(), (offset shr 8).toByte(), offset.toByte(), (data.size shr 8).toByte(), data.size.toByte()) + data

    private fun rle(offset: Int, count: Int, value: Int) =
        byteArrayOf((offset shr 16).toByte(), (offset shr 8).toByte(), offset.toByte(), 0, 0, (count shr 8).toByte(), count.toByte(), value.toByte())

    @Test
    fun ipsRecordsRunsGrowthAndTruncation() {
        val out = RomPatcher.apply(source, ips(rec(10, byteArrayOf(1, 2, 3)), rle(100, 5, 0xAA), rec(5000, byteArrayOf(9))))
        assertEquals(5001, out.size)
        assertArrayEquals(byteArrayOf(1, 2, 3), out.copyOfRange(10, 13))
        assertTrue(out.copyOfRange(100, 105).all { it == 0xAA.toByte() })
        assertEquals(source[13], out[13])
        assertEquals(9.toByte(), out[5000])
        assertEquals(2048, RomPatcher.apply(source, ips(rec(0, byteArrayOf(1)), truncate = 2048)).size)
        assertTrue(runCatching { RomPatcher.apply(source, "PATCH".toByteArray() + byteArrayOf(0, 0, 1, 0, 10, 1)) }.isFailure)
    }

    // ---- BPS (tiny encoder covering all four commands)
    private class Bps {
        val body = ByteArrayOutputStream()
        fun num(v: Long) {
            var data = v
            while (true) {
                val x = (data and 0x7F).toInt()
                data = data shr 7
                if (data == 0L) { body.write(0x80 or x); break }
                body.write(x)
                data--
            }
        }
        fun signed(v: Long) = num((kotlin.math.abs(v) shl 1) or (if (v < 0) 1 else 0))
    }

    private fun crc(b: ByteArray) = CRC32().apply { update(b) }.value

    private fun le32(v: Long) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())

    /** target = source[0..99] + "HACK" + source[200..299] (SourceCopy) + "HACK" again (TargetCopy) */
    private fun makeBps(src: ByteArray, srcCrcOverride: Long? = null): Pair<ByteArray, ByteArray> {
        val target = src.copyOfRange(0, 100) + "HACK".toByteArray() + src.copyOfRange(200, 300) + "HACK".toByteArray()
        val b = Bps()
        b.body.write("BPS1".toByteArray())
        b.num(src.size.toLong()); b.num(target.size.toLong()); b.num(0)
        b.num(((100 - 1).toLong() shl 2) or 0)                     // SourceRead 100
        b.num(((4 - 1).toLong() shl 2) or 1); b.body.write("HACK".toByteArray()) // TargetRead 4
        b.num(((100 - 1).toLong() shl 2) or 2); b.signed(200)     // SourceCopy 100 from 200
        b.num(((4 - 1).toLong() shl 2) or 3); b.signed(100)       // TargetCopy 4 from 100
        val head = b.body.toByteArray() + le32(srcCrcOverride ?: crc(src)) + le32(crc(target))
        return head + le32(crc(head)) to target
    }

    @Test
    fun bpsAppliesAllCommandsAndChecksTheGame() {
        val (patch, target) = makeBps(source)
        assertArrayEquals(target, RomPatcher.apply(source, patch))
        val wrongGame = source.copyOf().also { it[0] = 99 }
        val e = runCatching { RomPatcher.apply(wrongGame, patch) }.exceptionOrNull()
        assertTrue(e?.message, e?.message?.contains("different version") == true)
        val damaged = patch.copyOf().also { it[10] = (it[10] + 1).toByte() }
        assertTrue(runCatching { RomPatcher.apply(source, damaged) }.exceptionOrNull()?.message?.contains("damaged") == true)
        assertTrue(runCatching { RomPatcher.apply(source, "nope".toByteArray()) }.isFailure)
    }

    @Test
    fun patchStorage() {
        val files = Files.createTempDirectory("p").toFile()
        assertNull(RomPatches.find(files, 7))
        assertFalse(RomPatches.store(files, 7, "readme.txt", "x".byteInputStream()))
        assertTrue(RomPatches.store(files, 7, "Cool Hack v1.2.bps", "BPS1".byteInputStream()))
        assertEquals("7.bps", RomPatches.find(files, 7)?.name)
        assertEquals("Cool Hack v1.2.bps", RomPatches.displayName(files, 7))
        assertTrue(RomPatches.store(files, 7, "Other.IPS", "PATCH".byteInputStream())) // replaces
        assertEquals("7.ips", RomPatches.find(files, 7)?.name)
        RomPatches.remove(files, 7)
        assertNull(RomPatches.find(files, 7))
    }
}
