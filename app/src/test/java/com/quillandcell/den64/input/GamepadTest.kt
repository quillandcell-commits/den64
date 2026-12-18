package com.quillandcell.den64.input

import com.quillandcell.den64.emu.N64Button
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class GamepadTest {

    @Test
    fun modernPresetMapsFaceTriggersAndStick() {
        val pad = GamepadInput(GamepadProfile())
        pad.onKey(Keys.BUTTON_A, true)
        pad.onKey(Keys.BUTTON_X, true)
        pad.onAxes(1f, 0f, 0f, -1f, 0.9f, 0f, 0f, 0f)
        val s = pad.state()
        assertEquals(setOf(N64Button.A, N64Button.B, N64Button.Z), s.buttons)
        assertEquals(StickMath.MAX, s.stickX)
        assertTrue("right stick up -> C-up via core", s.cY < -30000)
    }

    @Test
    fun releaseClearsButtons() {
        val pad = GamepadInput(GamepadProfile())
        pad.onKey(Keys.BUTTON_A, true); pad.onKey(Keys.BUTTON_A, false)
        assertEquals(emptySet<N64Button>(), pad.state().buttons)
    }

    @Test
    fun r1ModifierTurnsFaceButtonsIntoCButtons() {
        val pad = GamepadInput(GamepadProfile(cButtonModifier = true))
        pad.onKey(Keys.BUTTON_R1, true)
        pad.onKey(Keys.BUTTON_A, true)
        pad.onKey(Keys.BUTTON_Y, true)
        assertEquals(setOf(N64Button.C_DOWN, N64Button.C_UP), pad.state().buttons) // RB itself is not R
        pad.onKey(Keys.BUTTON_R1, false)
        assertEquals(setOf(N64Button.A, N64Button.C_LEFT), pad.state().buttons)
        pad.onAxes(0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f) // R lives on RT
        assertTrue(N64Button.R in pad.state().buttons)
    }

    @Test
    fun withoutModifierRbIsR() {
        val pad = GamepadInput(GamepadProfile())
        pad.onKey(Keys.BUTTON_R1, true)
        assertEquals(setOf(N64Button.R), pad.state().buttons)
    }

    @Test
    fun menuHotkeys() {
        val pad = GamepadInput(GamepadProfile())
        assertEquals(KeyResult.OPEN_MENU, pad.onKey(Keys.BUTTON_MODE, true))
        pad.onKey(Keys.BUTTON_MODE, false)
        assertEquals(KeyResult.CONSUMED, pad.onKey(Keys.BUTTON_SELECT, true))
        assertEquals(KeyResult.OPEN_MENU, pad.onKey(Keys.BUTTON_START, true))
        assertEquals("start must not leak into the game", emptySet<N64Button>(), pad.state().buttons)
        assertEquals(KeyResult.IGNORED, pad.onKey(4 /* BACK */, true))
    }

    @Test
    fun radialDeadzoneKeepsDiagonalsAndRim() {
        assertEquals(0 to 0, StickMath.radial(0.1f, 0.1f, 0.15f))
        val (x, y) = StickMath.radial(0.7071f, 0.7071f, 0.15f)
        assertEquals(x, y)
        assertEquals(StickMath.MAX.toDouble(), hypot(x.toDouble(), y.toDouble()), 50.0)
        val (hx, _) = StickMath.radial(0.575f, 0f, 0.15f)
        assertEquals(StickMath.MAX / 2.0, hx.toDouble(), 50.0)
    }

    @Test
    fun profileRoundTripsAndToleratesJunk() {
        val p = GamepadProfile(stickDeadzone = 0.25f, cButtonModifier = true, leftTrigger = null)
        assertEquals(p, GamepadProfile.decode(p.encode()))
        assertEquals(GamepadProfile(), GamepadProfile.decode("garbage"))
        assertEquals(GamepadProfile(), GamepadProfile.decode(null))
    }

    @Test
    fun portsAreAssignedInOrderAndReused() {
        val ports = PortAssigner()
        assertEquals(0, ports.portFor(11))
        assertEquals(1, ports.portFor(22))
        assertEquals(0, ports.portFor(11))
        ports.release(11)
        assertEquals(0, ports.portFor(33))
        ports.portFor(44); ports.portFor(55)
        assertEquals(null, ports.portFor(66)) // only 4 N64 ports
    }

    @Test
    fun padStatesMerge() {
        val touch = PadState(setOf(N64Button.A), 100, 0)
        val pad = PadState(setOf(N64Button.Z), 20000, -5000)
        val m = touch.merge(pad)
        assertEquals(setOf(N64Button.A, N64Button.Z), m.buttons)
        assertEquals(20000, m.stickX)
        assertEquals(-5000, m.stickY)
    }

    @Test
    fun selectHotkeysDontLeakIntoTheGame() {
        val pad = GamepadInput(GamepadProfile())
        pad.onKey(Keys.BUTTON_SELECT, true)
        assertEquals(KeyResult.QUICK_SAVE, pad.onKey(Keys.BUTTON_R1, true))
        assertEquals(KeyResult.QUICK_LOAD, pad.onKey(Keys.BUTTON_L1, true))
        assertEquals(KeyResult.FAST_FORWARD, pad.onKey(Keys.BUTTON_Y, true))
        assertEquals(emptySet<N64Button>(), pad.state().buttons)
        pad.onKey(Keys.BUTTON_SELECT, false)
        pad.onKey(Keys.BUTTON_R1, false)
        assertEquals(KeyResult.CONSUMED, pad.onKey(Keys.BUTTON_R1, true)) // without Select: plain R
        assertEquals(setOf(N64Button.R), pad.state().buttons)
    }

    @Test
    fun stickRangeScalesFullTilt() {
        val pad = GamepadInput(GamepadProfile(stickRange = 0.85f))
        pad.onAxes(1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
        assertEquals((StickMath.MAX * 0.85f).toInt().toDouble(), pad.state().stickX.toDouble(), 2.0)
        val p = GamepadProfile(stickRange = 0.9f)
        assertEquals(p, GamepadProfile.decode(p.encode()))
        assertEquals(GamepadProfile.MIN_RANGE, GamepadProfile.decode("v1;rng=0.1").stickRange)
    }

    // ------------------------------------------------------------------ remapping

    @Test
    fun defaultsListInputsPerButton() {
        val p = GamepadProfile()
        assertEquals(listOf(Keys.BUTTON_L2), p.inputsFor(N64Button.Z))
        assertEquals(listOf(Keys.BUTTON_R1, Keys.BUTTON_R2), p.inputsFor(N64Button.R))
        // C-up/C-right live on the right stick (not a key binding), so they read as unbound keys.
        assertEquals(setOf(N64Button.C_UP, N64Button.C_RIGHT), p.unboundButtons().toSet())
    }

    @Test
    fun rebindReplacesBothSides() {
        // A goes to Y: A's old key (BUTTON_A) is cleared, Y's old button (C-left) loses Y.
        val p = GamepadProfile().rebind(N64Button.A, Keys.BUTTON_Y)
        assertEquals(listOf(Keys.BUTTON_Y), p.inputsFor(N64Button.A))
        assertTrue(N64Button.C_LEFT in p.unboundButtons())
        val pad = GamepadInput(p)
        pad.onKey(Keys.BUTTON_Y, true)
        assertEquals(setOf(N64Button.A), pad.state().buttons)
        pad.onKey(Keys.BUTTON_Y, false)
        pad.onKey(Keys.BUTTON_A, true)
        assertEquals(emptySet<N64Button>(), pad.state().buttons)
    }

    @Test
    fun triggerKeyAndAxisMoveTogether() {
        // Z on RT: both the R2 key and the analog right trigger press Z; LT presses nothing now.
        val p = GamepadProfile().rebind(N64Button.Z, Keys.BUTTON_R2)
        assertEquals(N64Button.Z, p.rightTrigger)
        assertEquals(null, p.leftTrigger)
        assertEquals(listOf(Keys.BUTTON_R2), p.inputsFor(N64Button.Z))
        val pad = GamepadInput(p)
        pad.onAxes(0f, 0f, 0f, 0f, 0.9f, 0f, 0f, 0f)
        assertEquals(emptySet<N64Button>(), pad.state().buttons)
        pad.onAxes(0f, 0f, 0f, 0f, 0f, 0.9f, 0f, 0f)
        assertEquals(setOf(N64Button.Z), pad.state().buttons)
        // Survives a save/load.
        assertEquals(p, GamepadProfile.decode(p.encode()))
    }

    @Test
    fun hatFollowsDpadBindings() {
        val p = GamepadProfile().rebind(N64Button.C_UP, Keys.DPAD_UP)
        val pad = GamepadInput(p)
        pad.onAxes(0f, 0f, 0f, 0f, 0f, 0f, 0f, -1f)
        assertEquals(setOf(N64Button.C_UP), pad.state().buttons)
    }

    @Test
    fun unbindResetAndReservedKeys() {
        val p = GamepadProfile().unbind(N64Button.R)
        assertEquals(emptyList<Int>(), p.inputsFor(N64Button.R))
        assertEquals(null, p.rightTrigger)
        assertEquals(GamepadProfile().bindings, p.withDefaultButtons().bindings)
        assertEquals(N64Button.R, p.withDefaultButtons().rightTrigger)
        assertTrue(!GamepadProfile.isBindable(Keys.BUTTON_SELECT))
        assertTrue(!GamepadProfile.isBindable(Keys.BUTTON_MODE))
        assertTrue(!GamepadProfile.isBindable(4)) // KEYCODE_BACK
        assertTrue(GamepadProfile.isBindable(Keys.BUTTON_THUMBL))
        assertTrue(GamepadProfile.isBindable(190)) // BUTTON_3 on generic pads
        assertEquals("Button 3", GamepadProfile.keyLabel(190))
        assertTrue(runCatching { GamepadProfile().rebind(N64Button.A, Keys.BUTTON_SELECT) }.isFailure)
        // A remapped, custom-key profile survives encode/decode.
        val custom = GamepadProfile().rebind(N64Button.START, Keys.BUTTON_THUMBR)
        assertEquals(custom, GamepadProfile.decode(custom.encode()))
    }

    @Test
    fun captureFromAxes() {
        assertEquals(Keys.BUTTON_L2, GamepadInput.captureFromAxes(0.9f, 0f, 0f, 0f))
        assertEquals(Keys.BUTTON_R2, GamepadInput.captureFromAxes(0f, 0.9f, 0f, 0f))
        assertEquals(Keys.DPAD_LEFT, GamepadInput.captureFromAxes(0f, 0f, -1f, 0f))
        assertEquals(Keys.DPAD_DOWN, GamepadInput.captureFromAxes(0f, 0f, 0f, 1f))
        assertEquals(null, GamepadInput.captureFromAxes(0.3f, 0.3f, 0.2f, 0f))
    }

    @Test
    fun perGameLayoutKeepsThisPadsStickSettings() {
        val pad = GamepadProfile(stickDeadzone = 0.3f, stickRange = 0.85f)
        val gameLayout = GamepadProfile().rebind(N64Button.Z, Keys.BUTTON_R2).copy(cButtonModifier = true, stickDeadzone = 0.05f)
        val stored = GamepadProfile.decode(gameLayout.encode())
        val effective = pad.withButtonsFrom(stored)
        assertEquals(0.3f, effective.stickDeadzone)
        assertEquals(0.85f, effective.stickRange)
        assertEquals(N64Button.Z, effective.rightTrigger)
        assertTrue(effective.cButtonModifier)
    }
}
