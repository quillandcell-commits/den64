package com.quillandcell.den64.rom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class RomProbeTest {
    private fun testRom(): ByteArray =
        requireNotNull(javaClass.classLoader!!.getResourceAsStream("n64-av-test.z64")).use { it.readBytes() }

    private fun zipOf(vararg entries: Pair<String, ByteArray>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            for ((name, data) in entries) { z.putNextEntry(ZipEntry(name)); z.write(data); z.closeEntry() }
        }
        return bos.toByteArray()
    }

    @Test
    fun probesPlainRomsInEveryByteOrder() {
        val rom = testRom()
        assertEquals(RomContainer.Z64, RomProbe.probe(ByteArrayInputStream(rom), "a.z64")!!.container)
        val v64 = rom.copyOf().also { RomByteOrderConverter.fromBigEndianInPlace(it, RomByteOrder.BYTE_SWAPPED) }
        val r = RomProbe.probe(ByteArrayInputStream(v64), "game.n64")!! // extension lies; bytes decide
        assertEquals(RomContainer.V64, r.container)
        assertEquals("N64 AV TEST", r.header.title)
    }

    @Test
    fun probesFirstRomInsideZipSkippingOtherFiles() {
        val zip = zipOf("readme.txt" to "hi".toByteArray(), "roms/test.z64" to testRom())
        val r = RomProbe.probe(ByteArrayInputStream(zip), "Pack.zip")!!
        assertEquals(RomContainer.ZIP, r.container)
        assertEquals("roms/test.z64", r.zipEntry)
        assertEquals("NAVE", r.header.gameCode)
    }

    @Test
    fun findsEveryGameInAMultiGameZip() {
        val v64 = testRom().also { RomByteOrderConverter.fromBigEndianInPlace(it, RomByteOrder.BYTE_SWAPPED) }
        val zip = zipOf("Game (USA).z64" to testRom(), "notes.txt" to "x".toByteArray(), "Game (Europe).v64" to v64)
        val all = RomProbe.probeAll(ByteArrayInputStream(zip), "Game collection.zip")
        assertEquals(listOf("Game (USA).z64", "Game (Europe).v64"), all.map { it.zipEntry })
        assertEquals(1, RomProbe.probeAll(ByteArrayInputStream(testRom()), "a.z64").size)
        assertTrue(RomProbe.probeAll(ByteArrayInputStream(zipOf("a.txt" to ByteArray(9))), "x.zip").isEmpty())
    }

    @Test
    fun rejectsNonRoms() {
        assertNull(RomProbe.probe(ByteArrayInputStream(ByteArray(4096)), "x.z64"))
        assertNull(RomProbe.probe(ByteArrayInputStream(zipOf("a.txt" to ByteArray(10))), "x.zip"))
        assertNull(RomProbe.probe(ByteArrayInputStream(ByteArray(10)), "tiny.z64"))
    }

    @Test
    fun candidateFilter() {
        assertTrue(RomProbe.isCandidate("Game (USA).Z64"))
        assertTrue(RomProbe.isCandidate("pack.zip"))
        assertTrue(RomProbe.isCandidate("pack.7Z"))
        assertTrue(RomProbe.isCandidate("dump.bin"))
        assertFalse(RomProbe.isCandidate("cover.png"))
        assertFalse(RomProbe.isCandidate(".hidden.z64"))
    }

    @Test
    fun cleansTitles() {
        assertEquals("Some Game", GameTitles.fromFileName("Some Game (USA) (Rev 1) [!].z64", "SOME GAME"))
        assertEquals("Racer 64", GameTitles.fromFileName("Racer_64.v64", ""))
        assertEquals("Super Game 64", GameTitles.fromFileName("(U).z64", "SUPER GAME 64"))
        assertEquals("Mixed Case", GameTitles.titleCase("Mixed Case"))
    }
}
