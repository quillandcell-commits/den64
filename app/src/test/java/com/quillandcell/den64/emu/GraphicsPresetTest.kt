package com.quillandcell.den64.emu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every option we send must exist in the core with an allowed value. core-options.txt is
 * dumped from the pinned core's libretro_core_options.h (key | default | allowed values).
 */
class GraphicsPresetTest {

    private val allowed: Map<String, List<String>> by lazy {
        requireNotNull(javaClass.classLoader!!.getResourceAsStream("core-options.txt"))
            .bufferedReader().readLines().filter { it.contains('|') }.associate { line ->
                val parts = line.split(" | ")
                parts[0].trim() to parts[2].trim().split(',')
            }
    }

    private fun assertValid(options: Map<String, String>, context: String) {
        for ((k, v) in options) {
            val values = allowed[k]
            assertTrue("$context: unknown core option '$k'", values != null)
            assertTrue("$context: '$v' is not a valid value for $k (allowed: $values)", v in values!!)
        }
    }

    @Test
    fun everyPresetCombinationIsValid() {
        for (preset in GraphicsPreset.entries)
            for (dynarec in listOf(true, false))
                for (pak in PakType.entries)
                    for (wide in listOf(true, false))
                        for (scale in listOf(null, 1, 2, 3))
                            assertValid(
                                preset.coreOptions(dynarec, pak, wide, scale),
                                "$preset dynarec=$dynarec pak=$pak wide=$wide scale=$scale",
                            )
    }

    @Test
    fun softwareRendererOptionsAreValid() {
        assertValid(softwareRendererOptions(true), "software")
        assertValid(softwareRendererOptions(false), "software/no-dynarec")
    }

    @Test
    fun presetsDifferWhereTheyShould() {
        assertEquals("1", GraphicsPreset.ACCURATE.coreOptions(true)[CoreOptionKeys.NATIVE_RES_FACTOR])
        assertEquals("2", GraphicsPreset.HD_2X.coreOptions(true)[CoreOptionKeys.NATIVE_RES_FACTOR])
        assertEquals("Off", GraphicsPreset.PERFORMANCE.coreOptions(true)[CoreOptionKeys.COPY_COLOR_TO_RDRAM])
        assertEquals("3", GraphicsPreset.PERFORMANCE.coreOptions(true, upscaleFactor = 7)[CoreOptionKeys.NATIVE_RES_FACTOR])
        assertEquals("16:9 adjusted", GraphicsPreset.HD_2X.coreOptions(true, widescreen = true)[CoreOptionKeys.ASPECT])
        val rumble = GraphicsPreset.HD_2X.coreOptions(true, PakType.RUMBLE)
        CoreOptionKeys.PAKS.forEach { assertEquals("all 4 ports: $it", "rumble", rumble[it]) }
        assertEquals("cached_interpreter", GraphicsPreset.HD_2X.coreOptions(false)[CoreOptionKeys.CPU_CORE])
    }

    @Test
    fun outputSizeGrowsWithUpscale() {
        // The core outputs at the screen-size option, so 3x must also raise it or it's wasted.
        val x3 = GraphicsPreset.HD_2X.coreOptions(true, upscaleFactor = 3)
        assertEquals("3", x3[CoreOptionKeys.NATIVE_RES_FACTOR])
        assertEquals("960x720", x3[CoreOptionKeys.SCREEN_SIZE_43])
        assertEquals("1280x720", x3[CoreOptionKeys.SCREEN_SIZE_169])
        val wide2 = GraphicsPreset.HD_2X.coreOptions(true, widescreen = true)
        assertEquals("960x540", wide2[CoreOptionKeys.SCREEN_SIZE_169])
        // Performance without an override keeps its fixed low resolution.
        val perf = GraphicsPreset.PERFORMANCE.coreOptions(true)
        assertEquals("0", perf[CoreOptionKeys.NATIVE_RES_FACTOR])
        assertEquals("320x240", perf[CoreOptionKeys.SCREEN_SIZE_43])
        assertEquals(0, GraphicsPreset.PERFORMANCE.renderFactor(null))
        assertEquals(2, GraphicsPreset.PERFORMANCE.renderFactor(2))
        assertEquals(1, GraphicsPreset.ACCURATE.renderFactor(null))
        assertEquals(VideoSetup(3, true), VideoSetup(GraphicsPreset.ACCURATE.renderFactor(3), true))
    }
}
