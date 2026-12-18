package com.quillandcell.den64.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PortraitLayoutTest {
    @Test
    fun portraitLayoutRoundTripsAndKeepsItsOwnDefaults() {
        val edited = TouchLayout.PORTRAIT_DEFAULT.with(TouchElement.A, Placement(0.8f, 0.8f, 1.2f))
        val back = TouchLayout.decode(edited.encode(), TouchLayout.PORTRAIT_DEFAULT)
        assertEquals(Placement(0.8f, 0.8f, 1.2f), back.placement(TouchElement.A))
        // A blank/damaged portrait entry falls back to the portrait layout, not the landscape one.
        assertEquals(TouchLayout.PORTRAIT_DEFAULT, TouchLayout.decode(null, TouchLayout.PORTRAIT_DEFAULT))
        assertEquals(
            TouchLayout.PORTRAIT_DEFAULT.placement(TouchElement.STICK),
            TouchLayout.decode("v1;op=0.5", TouchLayout.PORTRAIT_DEFAULT).placement(TouchElement.STICK),
        )
    }

    @Test
    fun floatingStickWorksInThePortraitControlArea() {
        // Control area under the picture: 1080 x 1590 px, portrait-shaped.
        val e = TouchInputEngine(TouchLayout.PORTRAIT_DEFAULT, 1080f, 1590f, 2.75f)
        e.down(1, 200f, 1590f * 0.70f)   // empty spot in the lower-left
        e.move(1, 400f, 1590f * 0.70f)
        assertTrue("stick pushed right", e.state().stickX > 0)
    }
}
