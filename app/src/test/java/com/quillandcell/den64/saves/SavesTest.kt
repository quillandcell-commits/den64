package com.quillandcell.den64.saves

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SavesTest {
    private fun tempDir(): File = Files.createTempDirectory("den64").toFile()

    @Test
    fun slotNamingAndListing() {
        val root = tempDir()
        assertEquals(7, SaveSlots.parseSlot("slot7.state"))
        assertNull(SaveSlots.parseSlot("slot7.state.tmp"))
        assertNull(SaveSlots.parseSlot("slot42.state"))
        assertEquals("Quick save", SaveSlots.label(SaveSlots.QUICK))
        assertEquals("Slot 1", SaveSlots.label(2))
        SaveSlots.stateFile(root, "AAA-BBB", 3).apply { parentFile!!.mkdirs(); writeText("x") }
        SaveSlots.thumbFile(root, "AAA-BBB", 3).writeText("png")
        SaveSlots.stateFile(root, "AAA-BBB", SaveSlots.AUTO).writeText("x")
        val list = SaveSlots.list(root, "AAA-BBB")
        assertEquals(listOf(0, 3), list.map { it.slot })
        assertTrue(list[1].thumb != null)
        assertNull(list[0].thumb)
    }

    @Test
    fun backupRoundTrip() {
        val src = tempDir()
        File(src, "saves").mkdirs(); File(src, "saves/AAA-BBB.srm").writeBytes(ByteArray(1000) { it.toByte() })
        SaveSlots.stateFile(src, "AAA-BBB", 1).apply { parentFile!!.mkdirs(); writeBytes(ByteArray(5000) { 7 }) }
        File(src, "saves/ignored.srm.tmp").writeText("temp")
        File(src, "system").mkdirs(); File(src, "system/core.cfg").writeText("not backed up")
        // GLideN64 writes shader caches into the core's save dir: never back those up.
        File(src, "saves/GLideN64.ABCD.shaders").writeBytes(ByteArray(2000))
        File(src, "saves/GLideN64.ABCD.textures.htc").writeBytes(ByteArray(2000))

        val out = ByteArrayOutputStream()
        val written = BackupArchive.write(src, out, mapOf("AAA-BBB" to "Test Game"))
        assertEquals(2, written.files)

        val dst = tempDir()
        val restored = BackupArchive.restore(ByteArrayInputStream(out.toByteArray()), dst)
        assertEquals(2, restored.files)
        assertTrue(File(dst, "saves/AAA-BBB.srm").readBytes().contentEquals(ByteArray(1000) { it.toByte() }))
        assertEquals(5000L, SaveSlots.stateFile(dst, "AAA-BBB", 1).length())
        assertFalse(File(dst, "system").exists())
    }

    @Test
    fun restoreRejectsForeignZipsAndPathTraversal() {
        val notOurs = ByteArrayOutputStream().also { bos ->
            ZipOutputStream(bos).use { it.putNextEntry(ZipEntry("saves/x.srm")); it.write(1); it.closeEntry() }
        }
        val dst = tempDir()
        val err = runCatching { BackupArchive.restore(ByteArrayInputStream(notOurs.toByteArray()), dst) }.exceptionOrNull()
        assertTrue(err is IllegalArgumentException)
        assertFalse(File(dst, "saves/x.srm").exists())

        val evil = ByteArrayOutputStream().also { bos ->
            ZipOutputStream(bos).use { z ->
                z.putNextEntry(ZipEntry(BackupArchive.MANIFEST)); z.write("Den64 backup v1".toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry("saves/../../escape.txt")); z.write(1); z.closeEntry()
                z.putNextEntry(ZipEntry("saves/../system/foo.srm")); z.write(3); z.closeEntry()
                z.putNextEntry(ZipEntry("states/../saves/../system/bar.state")); z.write(4); z.closeEntry()
                z.putNextEntry(ZipEntry("saves/evil.so")); z.write(5); z.closeEntry()
                z.putNextEntry(ZipEntry("saves/ok.srm")); z.write(2); z.closeEntry()
            }
        }
        val r = BackupArchive.restore(ByteArrayInputStream(evil.toByteArray()), dst)
        assertEquals(1, r.files)
        assertFalse(File(dst.parentFile, "escape.txt").exists())
        assertFalse(File(dst, "system").exists())
        assertFalse(File(dst, "saves/evil.so").exists())
        assertTrue(File(dst, "saves/ok.srm").exists())
    }
}
