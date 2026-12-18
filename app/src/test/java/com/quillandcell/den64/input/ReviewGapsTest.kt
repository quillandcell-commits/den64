package com.quillandcell.den64.input

import com.quillandcell.den64.emu.N64Button
import com.quillandcell.den64.saves.BackupArchive
import com.quillandcell.den64.saves.SaveSlots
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

/** v1.1 batch from the competitor-review audit: combos, players, touch stick, backups, recovery. */
class ReviewGapsTest {
    private val w = 2000f
    private val h = 1000f
    private val density = 2f

    private fun engine(layout: TouchLayout) = TouchInputEngine(layout, w, h, density)
    private fun TouchInputEngine.tap(e: TouchElement, id: Long = 1) = centerOf(e).let { (x, y) -> down(id, x, y) }

    // ---------------------------------------------------------------- combo buttons
    @Test
    fun combosAreHiddenByDefaultAndCannotBeTouched() {
        val l = TouchLayout.DEFAULT
        assertFalse(l.isShown(TouchElement.COMBO1))
        assertFalse(l.isShown(TouchElement.COMBO2))
        val e = engine(l)
        assertNull(e.hit(e.centerOf(TouchElement.COMBO1).first, e.centerOf(TouchElement.COMBO1).second, listOf(TouchElement.COMBO1)))
        // ...but the editor can still pick them, to turn them on.
        val (x, y) = e.centerOf(TouchElement.COMBO1)
        assertEquals(TouchElement.COMBO1, e.hit(x, y, includeHidden = true))
    }

    @Test
    fun oneTouchOnAComboPressesAllItsButtons() {
        val l = TouchLayout.DEFAULT.withShown(TouchElement.COMBO1, true)
        val e = engine(l)
        e.tap(TouchElement.COMBO1)
        assertEquals(setOf(N64Button.Z, N64Button.A), e.state().buttons) // Mario 64 long jump
        e.up(1)
        assertTrue(e.state().buttons.isEmpty())
    }

    @Test
    fun comboWorksTogetherWithTheStick() {
        val l = TouchLayout.DEFAULT.withShown(TouchElement.COMBO2, true)
        val e = engine(l)
        val (sx, sy) = e.centerOf(TouchElement.STICK)
        e.down(1, sx, sy); e.move(1, sx + 200f, sy)
        e.tap(TouchElement.COMBO2, id = 2)
        val s = e.state()
        assertTrue(s.stickX > 0)
        assertEquals(setOf(N64Button.Z, N64Button.B), s.buttons)
    }

    @Test
    fun comboButtonsAreEditableWithinTwoToThree() {
        val l = TouchLayout.DEFAULT
        val rb = l.withCombo(TouchElement.COMBO2, setOf(N64Button.R, N64Button.B))
        assertEquals(setOf(N64Button.R, N64Button.B), rb.buttonsOf(TouchElement.COMBO2))
        assertEquals("B+R", rb.labelOf(TouchElement.COMBO2))
        assertEquals(rb, rb.withCombo(TouchElement.COMBO2, setOf(N64Button.A)))               // 1 button: refused
        assertEquals(rb, rb.withCombo(TouchElement.COMBO2, COMBO_CHOICES.take(4).toSet()))     // 4 buttons: refused
        assertEquals(rb, rb.withCombo(TouchElement.A, setOf(N64Button.Z, N64Button.A)))        // not a combo
    }

    @Test
    fun layoutRoundTripsHiddenCombosAndStickFeel() {
        val l = TouchLayout.DEFAULT
            .withShown(TouchElement.COMBO1, true)
            .withShown(TouchElement.FAST_FORWARD, false)
            .withCombo(TouchElement.COMBO1, setOf(N64Button.Z, N64Button.A, N64Button.B))
            .copy(stickDeadzone = 0.2f, stickReach = 0.6f)
        val back = TouchLayout.decode(l.encode())
        assertEquals(l.hidden, back.hidden)
        assertEquals(l.combos, back.combos)
        assertEquals(0.2f, back.stickDeadzone, 1e-6f)
        assertEquals(0.6f, back.stickReach, 1e-6f)
        assertFalse(back.isShown(TouchElement.FAST_FORWARD))
    }

    @Test
    fun oldSavedLayoutsKeepWorkingAndGetCombosHidden() {
        // A layout string saved by v1.0 (no combos, no hide=, no stick fields).
        val v10 = "v1;op=0.6;STICK=0.2,0.7,1.0;A=0.8,0.8,1.2"
        val l = TouchLayout.decode(v10)
        assertEquals(0.6f, l.opacity, 1e-6f)
        assertFalse(l.isShown(TouchElement.COMBO1))
        assertEquals(TouchLayout.STICK_DEADZONE_DEFAULT, l.stickDeadzone, 1e-6f)
        assertEquals(TouchLayout.DEFAULT.placement(TouchElement.COMBO1), l.placement(TouchElement.COMBO1))
        // Portrait base has its own combo spots.
        val p = TouchLayout.decode(v10, TouchLayout.PORTRAIT_DEFAULT)
        assertEquals(TouchLayout.PORTRAIT_DEFAULT.placement(TouchElement.COMBO1), p.placement(TouchElement.COMBO1))
    }

    @Test
    fun menuButtonCanNeverBeHidden() {
        val l = TouchLayout.DEFAULT.withShown(TouchElement.MENU, false)
        assertTrue(l.isShown(TouchElement.MENU))
        assertTrue(TouchLayout.decode("v1;hide=MENU,COMBO1").isShown(TouchElement.MENU))
    }

    @Test
    fun hiddenButtonsArentPressedBySliding() {
        val l = TouchLayout.DEFAULT.withShown(TouchElement.B, false)
        val e = engine(l)
        e.tap(TouchElement.A)
        val (bx, by) = e.centerOf(TouchElement.B)
        e.move(1, bx, by)
        assertFalse(N64Button.B in e.state().buttons)
    }

    // ---------------------------------------------------------------- touch stick feel
    @Test
    fun shorterReachGivesFullTiltWithLessThumbTravel() {
        val far = engine(TouchLayout.DEFAULT)
        val near = engine(TouchLayout.DEFAULT.copy(stickReach = 0.5f))
        for (e in listOf(far, near)) {
            val (sx, sy) = e.centerOf(TouchElement.STICK)
            e.down(1, sx, sy); e.move(1, sx + 80f, sy)
        }
        assertTrue(near.state().stickX > far.state().stickX)
    }

    @Test
    fun biggerDeadzoneIgnoresSmallDrift() {
        val e = engine(TouchLayout.DEFAULT.copy(stickDeadzone = 0.3f))
        val (sx, sy) = e.centerOf(TouchElement.STICK)
        e.down(1, sx, sy); e.move(1, sx + 20f, sy)
        assertEquals(0, e.state().stickX)
    }

    // ---------------------------------------------------------------- players
    @Test
    fun controllerGetsItsPortBackAfterReconnecting() {
        val ports = PortAssigner()
        assertEquals(0, ports.portFor(11, "padA"))
        assertEquals(1, ports.portFor(22, "padB"))
        ports.assign(22, 0) // swap: B becomes player 1
        assertEquals(mapOf(22 to 0, 11 to 1), ports.assigned())
        // B disconnects and reconnects with a new Android id: still player 1 once it's back.
        ports.release(22)
        val saved = ports.preferences()
        val fresh = PortAssigner(preferred = saved)
        assertEquals(1, fresh.portFor(11, "padA"))
        assertEquals(0, fresh.portFor(99, "padB"))
    }

    @Test
    fun takenPreferredPortFallsBackToFirstFree() {
        val ports = PortAssigner(preferred = mapOf("padA" to 2, "padB" to 2))
        assertEquals(2, ports.portFor(1, "padA"))
        assertEquals(0, ports.portFor(2, "padB"))
    }

    @Test
    fun portPreferencesSurviveEncoding() {
        val m = mapOf("abc123" to 0, "def456" to 3)
        assertEquals(m, PortAssigner.decode(PortAssigner.encode(m)))
        assertEquals(emptyMap<String, Int>(), PortAssigner.decode("garbage|x=9|=1|y=z"))
        assertEquals(emptyMap<String, Int>(), PortAssigner.decode(null))
        // Placeholder keys for controllers without a descriptor are never saved.
        val p = PortAssigner(); p.portFor(5); p.portFor(6); p.assign(6, 0)
        assertTrue(p.preferences().isEmpty())
    }

    // ---------------------------------------------------------------- backups
    private fun tempDir(): File = Files.createTempDirectory("den64").toFile()

    @Test
    fun backupCarriesSettingsAndLayouts() {
        val src = tempDir()
        File(src, "saves").mkdirs(); File(src, "saves/AAA-BBB.srm").writeBytes(ByteArray(10))
        val settings = BackupArchive.encodeSettings(mapOf("game_volume" to "i:40", "haptics" to "b:false"))
        val layout = TouchLayout.DEFAULT.withShown(TouchElement.COMBO1, true).encode()
        val out = ByteArrayOutputStream()
        BackupArchive.write(src, out, config = mapOf("settings.txt" to settings, "touch-landscape.txt" to layout, "evil.txt" to "x"))
        val r = BackupArchive.restore(ByteArrayInputStream(out.toByteArray()), tempDir())
        assertEquals(1, r.files)
        assertEquals(setOf("settings.txt", "touch-landscape.txt"), r.config.keys)
        assertEquals(mapOf("game_volume" to "i:40", "haptics" to "b:false"), BackupArchive.decodeSettings(r.config.getValue("settings.txt")))
        assertTrue(TouchLayout.decode(r.config["touch-landscape.txt"]).isShown(TouchElement.COMBO1))
    }

    @Test
    fun restoreIgnoresUnknownAndOversizedConfig() {
        val evil = ByteArrayOutputStream().also { bos ->
            ZipOutputStream(bos).use { z ->
                z.putNextEntry(ZipEntry(BackupArchive.MANIFEST)); z.write("Den64 backup v1".toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry("config/../saves/x.srm")); z.write(1); z.closeEntry()
                z.putNextEntry(ZipEntry("config/other.txt")); z.write(1); z.closeEntry()
                z.putNextEntry(ZipEntry("config/settings.txt")); z.write(ByteArray(70_000) { 'a'.code.toByte() }); z.closeEntry()
            }
        }
        val dst = tempDir()
        val r = BackupArchive.restore(ByteArrayInputStream(evil.toByteArray()), dst)
        assertTrue(r.config.isEmpty())
        assertEquals(0, r.files)
        assertFalse(File(dst, "config").exists())
        assertFalse(File(dst, "saves/x.srm").exists())
    }

    @Test
    fun oldBackupsWithoutConfigStillRestore() {
        val src = tempDir()
        File(src, "saves").mkdirs(); File(src, "saves/A.srm").writeBytes(ByteArray(3))
        val out = ByteArrayOutputStream()
        BackupArchive.write(src, out)
        val r = BackupArchive.restore(ByteArrayInputStream(out.toByteArray()), tempDir())
        assertEquals(1, r.files)
        assertTrue(r.config.isEmpty())
    }

    // ---------------------------------------------------------------- recovery slot
    @Test
    fun recoverySlotIsItsOwnFileAndIsBackedUp() {
        assertEquals(10, SaveSlots.RECOVERY)
        assertEquals("Recovery", SaveSlots.label(SaveSlots.RECOVERY))
        assertEquals(SaveSlots.RECOVERY, SaveSlots.parseSlot("slot10.state"))
        assertNull(SaveSlots.parseSlot("slot10.state.tmp")) // a half-written file is never listed
        assertFalse(SaveSlots.RECOVERY in SaveSlots.MANUAL)
        val dir = tempDir()
        SaveSlots.stateFile(dir, "AAA-BBB", SaveSlots.RECOVERY).apply { parentFile?.mkdirs(); writeBytes(ByteArray(4)) }
        assertEquals(listOf(SaveSlots.RECOVERY), SaveSlots.list(dir, "AAA-BBB").map { it.slot })
        val out = ByteArrayOutputStream()
        assertEquals(1, BackupArchive.write(dir, out).files)
    }
}
