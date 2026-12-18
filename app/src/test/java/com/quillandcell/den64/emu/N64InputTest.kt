package com.quillandcell.den64.emu

import com.quillandcell.den64.bridge.RetroPad
import org.junit.Assert.assertEquals
import org.junit.Test

class N64InputTest {

    @Test
    fun everyButtonHasItsOwnBit() {
        val bits = N64Button.entries.map { N64Input.retroPadBit(it) }
        assertEquals(bits.size, bits.toSet().size)
    }

    @Test
    fun matchesCoreAltMapLayout() {
        // From Mupen64Plus-Next emulate_game_controller_via_libretro.c (alternate_mapping).
        assertEquals(RetroPad.B, N64Input.retroPadBit(N64Button.A))
        assertEquals(RetroPad.Y, N64Input.retroPadBit(N64Button.B))
        assertEquals(RetroPad.L2, N64Input.retroPadBit(N64Button.Z))
        assertEquals(RetroPad.R2, N64Input.retroPadBit(N64Button.R))
        assertEquals(RetroPad.SELECT, N64Input.retroPadBit(N64Button.L))
        assertEquals(RetroPad.R, N64Input.retroPadBit(N64Button.C_RIGHT))
        assertEquals(RetroPad.L, N64Input.retroPadBit(N64Button.C_LEFT))
        assertEquals(RetroPad.A, N64Input.retroPadBit(N64Button.C_DOWN))
        assertEquals(RetroPad.X, N64Input.retroPadBit(N64Button.C_UP))
    }

    @Test
    fun maskCombinesButtons() {
        val mask = N64Input.toRetroPadMask(listOf(N64Button.A, N64Button.START, N64Button.Z))
        assertEquals((1 shl RetroPad.B) or (1 shl RetroPad.START) or (1 shl RetroPad.L2), mask)
        assertEquals(0, N64Input.toRetroPadMask(emptyList()))
    }

    @Test
    fun axisAppliesDeadzoneAndKeepsFullRange() {
        assertEquals(0, N64Input.axis(0.1f, 0.15f))
        assertEquals(0, N64Input.axis(-0.15f, 0.15f))
        assertEquals(32767, N64Input.axis(1f, 0.15f))
        assertEquals(-32767, N64Input.axis(-1f, 0.15f))
        val half = N64Input.axis(0.575f, 0.15f) // halfway between deadzone edge and full tilt
        assertEquals(16383.0, half.toDouble(), 2.0)
    }
}
