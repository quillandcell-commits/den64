package com.quillandcell.den64.input

import com.quillandcell.den64.emu.N64Button
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchEngineTest {
    // A 2400x1080 landscape phone at density 2.75.
    private fun engine() = TouchInputEngine(TouchLayout.DEFAULT, 2400f, 1080f, 2.75f)

    private fun TouchInputEngine.at(e: TouchElement) = centerOf(e)

    @Test
    fun tappingButtonsPressesThem() {
        val t = engine()
        val (ax, ay) = t.at(TouchElement.A)
        val (zx, zy) = t.at(TouchElement.Z)
        t.down(1, ax, ay); t.down(2, zx, zy)
        assertEquals(setOf(N64Button.A, N64Button.Z), t.state().buttons)
        t.up(1)
        assertEquals(setOf(N64Button.Z), t.state().buttons)
    }

    @Test
    fun slidingFromBToAMovesThePress() {
        val t = engine()
        val (bx, by) = t.at(TouchElement.B)
        val (ax, ay) = t.at(TouchElement.A)
        t.down(1, bx, by)
        assertEquals(setOf(N64Button.B), t.state().buttons)
        t.move(1, ax, ay)
        assertEquals(setOf(N64Button.A), t.state().buttons)
    }

    @Test
    fun floatingStickCentresUnderThumb() {
        val t = engine()
        t.down(7, 600f, 500f) // empty spot in the lower-left zone (not on the stick graphic)
        assertEquals(600f to 500f, t.activeStickOrigin())
        assertEquals(0, t.state().stickX)
        t.move(7, 600f + t.radiusOf(TouchElement.STICK), 500f) // past full tilt to the right
        assertEquals(StickMath.MAX, t.state().stickX)
        assertEquals(0, t.state().stickY)
    }

    @Test
    fun cButtonsAreEightWay() {
        val t = engine()
        val (cx, cy) = t.at(TouchElement.C_BUTTONS)
        val r = t.radiusOf(TouchElement.C_BUTTONS)
        t.down(3, cx, cy - r * 0.8f)
        assertEquals(setOf(N64Button.C_UP), t.state().buttons)
        t.move(3, cx + r * 0.6f, cy - r * 0.6f)
        assertEquals(setOf(N64Button.C_UP, N64Button.C_RIGHT), t.state().buttons)
        t.move(3, cx, cy) // centre deadzone
        assertEquals(emptySet<N64Button>(), t.state().buttons)
    }

    @Test
    fun menuFiresOnlyOnReleaseInside() {
        val t = engine()
        val (mx, my) = t.at(TouchElement.MENU)
        t.down(9, mx, my); t.move(9, mx + 500f, my); t.up(9)
        assertTrue(!t.menuRequested)
        t.down(9, mx, my); t.up(9)
        assertTrue(t.menuRequested)
    }

    @Test
    fun layoutRoundTripsAndClamps() {
        val l = TouchLayout.DEFAULT.with(TouchElement.A, Placement(1.5f, -1f, 9f)).copy(opacity = 0.3f)
        val back = TouchLayout.decode(l.encode())
        assertEquals(l, back)
        assertEquals(Placement(0.98f, 0.02f, 2f), back.placement(TouchElement.A))
        assertEquals(TouchLayout.DEFAULT, TouchLayout.decode("nonsense"))
    }

    @Test
    fun defaultLayoutElementsDontOverlap() {
        val t = engine()
        val els = TouchElement.entries
        for (i in els.indices) for (j in i + 1 until els.size) {
            val (ax, ay) = t.at(els[i]); val (bx, by) = t.at(els[j])
            val d = kotlin.math.hypot(ax - bx, ay - by)
            assertTrue("${els[i]} overlaps ${els[j]}", d > (t.radiusOf(els[i]) + t.radiusOf(els[j])) * 0.95f)
        }
    }

    @Test
    fun fastForwardButtonTaps() {
        val t = engine()
        val (fx, fy) = t.at(TouchElement.FAST_FORWARD)
        t.down(4, fx, fy); t.up(4)
        assertTrue(t.fastForwardRequested)
        assertTrue(!t.menuRequested)
    }
}
