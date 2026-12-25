package com.quillandcell.den64.data

import com.quillandcell.den64.emu.GraphicsPreset
import com.quillandcell.den64.emu.PakType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PerGameTest {
    @Test
    fun countsOnlyGameSettingsRows() {
        assertEquals(0, (null as GameSettings?).ownCount())
        // Paks and button layout are per game but fall back to Auto, not to Settings.
        assertEquals(0, GameSettings(1, pakType = PakType.RUMBLE, expansionPak = false, buttonMap = "x").ownCount())
        val gs = GameSettings(1, orientation = ScreenOrientation.PORTRAIT, widescreen = false, fastForwardSpeed = 3)
        assertEquals(3, gs.ownCount())
    }

    @Test
    fun clearOwnKeepsPaks() {
        val gs = GameSettings(
            1, graphicsPreset = GraphicsPreset.ACCURATE, upscaleFactor = 2, widescreen = true,
            orientation = ScreenOrientation.AUTO, screenFilter = ScreenFilter.CRT, hiResTextures = false,
            fastForwardSpeed = 4, autoResume = false, pakType = PakType.MEMORY, expansionPak = true, buttonMap = "m",
        ).clearOwn()
        assertEquals(0, gs.ownCount())
        assertEquals(PakType.MEMORY, gs.pakType)
        assertEquals(true, gs.expansionPak)
        assertEquals("m", gs.buttonMap)
        assertNull(gs.orientation)
    }

    @Test
    fun countText() {
        assertNull(ownCountText(0))
        assertEquals("1 setting just for this game", ownCountText(1))
        assertEquals("4 settings just for this game", ownCountText(4))
    }
}
