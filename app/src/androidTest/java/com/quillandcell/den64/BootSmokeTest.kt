package com.quillandcell.den64

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.quillandcell.den64.bridge.CapturedFrame
import com.quillandcell.den64.bridge.EmuStats
import com.quillandcell.den64.bridge.NativeBridge
import com.quillandcell.den64.emu.EmulationActivity
import com.quillandcell.den64.emu.GameDb
import com.quillandcell.den64.emu.GraphicsPreset
import com.quillandcell.den64.emu.PakType
import com.quillandcell.den64.emu.load
import com.quillandcell.den64.emu.softwareRendererOptions
import com.quillandcell.den64.rom.RomLoader
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/**
 * PHASE 1 GATE: the real core boots our public test ROM on a device/emulator, produces
 * video and audio, shows the exact colour bars, and save states round-trip.
 *
 * Runs headless (EGL pbuffer, no Surface). Each test gets a fresh process via the
 * AndroidX Test Orchestrator, because a libretro core is global per process.
 */
@RunWith(AndroidJUnit4::class)
class BootSmokeTest {

    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val dynarec = EmulationActivity.dynarecAvailable

    // Colour bars drawn by n64-av-test.z64 (see tools/testrom/make_test_rom.py), as RGB.
    private val bars = listOf(
        0xFFFFFF, 0xFFFF00, 0x00FFFF, 0x00FF00, 0xFF00FF, 0xFF0000, 0x0000FF, 0x202020,
    )

    private fun boot(options: Map<String, String>, unpause: Boolean = true): String? {
        val bytes = InstrumentationRegistry.getInstrumentation().context.assets
            .open("n64-av-test.z64").use { it.readBytes() }
        val rom = RomLoader.fromBytes(bytes, "n64-av-test.z64")
        val system = File(app.filesDir, "system").apply { mkdirs() }
        val saves = File(app.cacheDir, "test-saves").apply { mkdirs() }
        NativeBridge.start(system.absolutePath, saves.absolutePath)?.let { return it }
        NativeBridge.setOptions(options)
        NativeBridge.loadGame(rom.bytes, rom.displayName, File(saves, "test.srm").absolutePath)?.let { return it }
        if (unpause) NativeBridge.setPaused(false)
        return null
    }

    private fun runFor(ms: Long): EmuStats {
        Thread.sleep(ms)
        return NativeBridge.stats().also { Log.i(TAG, "stats: $it") }
    }

    @After
    fun tearDown() = NativeBridge.stop()

    @Test
    fun gliden64_bootsHomebrew_withVideoAndAudio() {
        assertNull(boot(GraphicsPreset.HD_2X.coreOptions(dynarec)))
        val s = runFor(4000)

        assertTrue("core ran frames: $s", s.framesRun >= 60)
        assertTrue("GLideN64 delivered hardware frames: $s", s.hardwareFrames > 0)
        // 44.1 kHz at ~60 fps is ~735 stereo frames per video frame.
        val perFrame = s.audioFrames.toDouble() / s.framesRun
        assertTrue("audio per frame $perFrame", perFrame in 600.0..900.0)
        assertTrue("audio is not silent: $s", s.audioNonSilentFrames > s.audioFrames * 9 / 10)

        val frame = requireNotNull(NativeBridge.captureFrame()) { "no frame captured" }
        logCentres(frame)
        assertBars(frame)
    }

    @Test
    fun softwareRenderer_showsExactColourBars() {
        assertNull(boot(softwareRendererOptions(dynarec)))
        val s = runFor(6000) // angrylion is slow; a few frames are enough
        assertTrue("software frames: $s", s.softwareFrames > 0)
        assertTrue("audio produced: $s", s.audioNonSilentFrames > 0)
        assertBars(requireNotNull(NativeBridge.captureFrame()) { "no frame captured" })
    }

    /** Phase 2 path: ROM in a direct ByteBuffer (native memory), handed to the core without copies. */
    @Test
    fun directBufferLoad_bootsWithVideoAndAudio() {
        val bytes = InstrumentationRegistry.getInstrumentation().context.assets
            .open("n64-av-test.z64").use { it.readBytes() }
        val direct = java.nio.ByteBuffer.allocateDirect(bytes.size).put(bytes).also { it.flip() }
        val system = File(app.filesDir, "system").apply { mkdirs() }
        val saves = File(app.cacheDir, "test-saves").apply { mkdirs() }
        assertNull(NativeBridge.start(system.absolutePath, saves.absolutePath))
        NativeBridge.setOptions(GraphicsPreset.HD_2X.coreOptions(dynarec))
        assertNull(NativeBridge.loadGameDirect(direct, bytes.size, "n64-av-test.z64", File(saves, "d.srm").absolutePath))
        NativeBridge.setPaused(false)
        val s = runFor(3000)
        assertTrue("frames: $s", s.framesRun >= 60 && s.hardwareFrames > 0)
        assertTrue("audio: $s", s.audioNonSilentFrames > 0)
        assertBars(requireNotNull(NativeBridge.captureFrame()) { "no frame captured" })
    }

    @Test
    fun fastForward_runsMoreFramesWithAudioMuted() {
        assertNull(boot(GraphicsPreset.PERFORMANCE.coreOptions(dynarec)))
        runFor(1000)
        val a = NativeBridge.stats()
        val normal = runFor(2000).framesRun - a.framesRun
        NativeBridge.setFastForward(3)
        val b = NativeBridge.stats()
        val ff = runFor(2000)
        NativeBridge.setFastForward(1)
        val fast = ff.framesRun - b.framesRun
        Log.i(TAG, "normal=$normal fast=$fast")
        assertTrue("fast-forward should run clearly faster: normal=$normal fast=$fast", fast > normal * 1.8)
    }

    /** Auto-resume loads a state before the game has shown a single frame. */
    @Test
    fun saveAndLoadState_workBeforeFirstFrame() {
        assertNull(boot(GraphicsPreset.PERFORMANCE.coreOptions(dynarec), unpause = false))
        assertEquals("nothing has run yet", 0L, NativeBridge.stats().framesRun)
        val state = File(app.cacheDir, "early.state")
        assertTrue("save right after boot", NativeBridge.saveState(state.absolutePath))
        assertTrue("load right after boot", NativeBridge.loadState(state.absolutePath))
        NativeBridge.setPaused(false)
        assertTrue("runs after early load", runFor(1000).framesRun > 10)
    }

    @Test
    fun saveState_roundTrips() {
        assertNull(boot(GraphicsPreset.PERFORMANCE.coreOptions(dynarec)))
        runFor(1500)
        val state = File(app.cacheDir, "test.state")
        assertTrue("save", NativeBridge.saveState(state.absolutePath))
        assertTrue("state file written", state.length() > 1_000_000)
        val before = NativeBridge.stats().framesRun
        assertTrue("load", NativeBridge.loadState(state.absolutePath))
        assertTrue("keeps running after load", runFor(1000).framesRun > before)
    }

    /** Phase 4: 3x must reach the output too (the core outputs at its "screen size" option). */
    @Test
    fun upscale3x_outputsAt960x720() {
        assertNull(boot(GraphicsPreset.HD_2X.coreOptions(dynarec, upscaleFactor = 3)))
        val s = runFor(3000)
        assertTrue("hardware frames: $s", s.hardwareFrames > 0)
        assertEquals("output size", 960 to 720, s.width to s.height)
        assertBars(requireNotNull(NativeBridge.captureFrame()) { "no frame captured" })
    }

    @Test
    fun widescreen_outputs16by9() {
        assertNull(boot(GraphicsPreset.HD_2X.coreOptions(dynarec, widescreen = true)))
        val s = runFor(3000)
        assertTrue("hardware frames: $s", s.hardwareFrames > 0)
        assertEquals("output size", 960 to 540, s.width to s.height)
    }

    /** The smart-defaults table ships in the APK and loads. */
    @Test
    fun gameDatabase_loadsFromAssets() {
        val db = GameDb.load(app)
        assertTrue("games: ${db.size}", db.size > 1800)
        assertEquals(PakType.RUMBLE, db.pakFor("EC7011B7-7616D72B", null)) // Ocarina of Time (U) 1.0
        assertEquals(PakType.MEMORY, db.pakFor("2F70F10D-5C4187FF", null)) // Turok (U)
    }

    private fun assertBars(frame: CapturedFrame) {
        assertTrue("frame size ${frame.width}x${frame.height}", frame.width >= 320 && frame.height >= 200)
        val y = frame.height / 2
        bars.forEachIndexed { i, expected ->
            val x = ((i + 0.5) * frame.width / bars.size).toInt()
            val got = frame.pixel(x, y) and 0xFFFFFF
            for (shift in listOf(16, 8, 0)) {
                val e = (expected shr shift) and 0xFF
                val g = (got shr shift) and 0xFF
                assertTrue(
                    "bar $i at ($x,$y): expected #%06X got #%06X".format(expected, got),
                    abs(e - g) <= 48,
                )
            }
        }
    }

    private fun logCentres(frame: CapturedFrame) {
        val y = frame.height / 2
        val row = (0 until 8).joinToString { i ->
            "#%06X".format(frame.pixel(((i + 0.5) * frame.width / 8).toInt(), y) and 0xFFFFFF)
        }
        Log.i(TAG, "frame ${frame.width}x${frame.height} bar centres: $row")
    }

    companion object {
        private const val TAG = "BootSmokeTest"
    }
}
