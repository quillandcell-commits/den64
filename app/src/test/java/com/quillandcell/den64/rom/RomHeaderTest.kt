package com.quillandcell.den64.rom

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RomHeaderTest {

    /** Our own public test ROM (tools/testrom/make_test_rom.py), big-endian. */
    private fun testRom(): ByteArray =
        requireNotNull(javaClass.classLoader!!.getResourceAsStream("n64-av-test.z64")).use { it.readBytes() }

    @Test
    fun parsesHeaderOfBigEndianRom() {
        val h = requireNotNull(RomHeaderParser.parse(testRom()))
        assertEquals(RomByteOrder.BIG_ENDIAN, h.byteOrder)
        assertEquals("N64 AV TEST", h.title)
        assertEquals("NAVE", h.gameCode)
        assertEquals(RomRegion.USA, h.region)
        assertEquals(0, h.revision)
        assertEquals(0x80001000L, h.entryPoint)
    }

    @Test
    fun headerCrcMatchesComputedCic6102Checksum() {
        val rom = testRom()
        val h = requireNotNull(RomHeaderParser.parse(rom))
        assertEquals(h.crc1 to h.crc2, RomChecksum.cic6102(rom))
    }

    @Test
    fun detectsAndNormalisesByteSwappedAndLittleEndianDumps() {
        val original = testRom()
        for (order in listOf(RomByteOrder.BYTE_SWAPPED, RomByteOrder.LITTLE_ENDIAN)) {
            val dump = original.copyOf()
            RomByteOrderConverter.fromBigEndianInPlace(dump, order)
            assertEquals(order, RomByteOrder.detect(dump))

            val h = requireNotNull(RomHeaderParser.parse(dump))
            assertEquals(order, h.byteOrder)
            assertEquals("N64 AV TEST", h.title)
            assertEquals(RomChecksum.cic6102(original)!!.first, h.crc1)

            RomByteOrderConverter.toBigEndianInPlace(dump, order)
            assertArrayEquals("round trip from .${order.extension}", original, dump)
        }
    }

    @Test
    fun rejectsNonRomData() {
        assertNull(RomHeaderParser.parse(ByteArray(0x40)))
        assertNull(RomHeaderParser.parse(ByteArray(3)))
        assertNull(RomHeaderParser.parse("PK\u0003\u0004 definitely a zip header....................................".toByteArray()))
    }

    @Test
    fun palRegionsAreFlagged() {
        val rom = testRom().copyOf(0x40)
        rom[0x3E] = 'P'.code.toByte()
        val h = requireNotNull(RomHeaderParser.parse(rom))
        assertEquals(RomRegion.EUROPE, h.region)
        assertTrue(h.region.isPal)
    }

    @Test
    fun decodesShiftJisTitles() {
        val rom = testRom().copyOf(0x40)
        val title = "テスト".toByteArray(charset("Shift_JIS"))
        for (i in 0x20 until 0x34) rom[i] = 0x20
        title.copyInto(rom, 0x20)
        assertEquals("テスト", RomHeaderParser.parse(rom)!!.title)
    }

    @Test
    fun crcKeyIsStableUppercaseHex() {
        val h = requireNotNull(RomHeaderParser.parse(testRom()))
        assertTrue(Regex("[0-9A-F]{8}-[0-9A-F]{8}").matches(h.crcKey))
    }
}
