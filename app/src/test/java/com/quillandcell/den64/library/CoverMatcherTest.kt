package com.quillandcell.den64.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoverMatcherTest {
    private val games = listOf(
        CoverMatcher.GameKey(1, "Super Space Game (USA).z64", "Super Space Game"),
        CoverMatcher.GameKey(2, "Kart Racer (Europe) (En,Fr,De).zip", "Kart Racer"),
        CoverMatcher.GameKey(3, "homebrew-demo.n64", "Homebrew Demo"),
        CoverMatcher.GameKey(4, "Nothing Matches.z64", "Nothing Matches"),
        CoverMatcher.GameKey(5, "Puzzle Thing (USA) [!].z64", "Puzzle Thing"),
    )

    @Test
    fun matchesExactThenLooseThenTitle() {
        val images = listOf(
            "Super Space Game (USA).png" to "u1",
            "Super Space Game (Japan).png" to "u-wrong",
            "kart racer.jpg" to "u2",
            "Homebrew Demo.webp" to "u3",
            "notes.txt" to "x",
            "Puzzle Thing.png" to "u5",
        )
        val m = CoverMatcher.match(games, images)
        assertEquals("u1", m[1])   // exact file name beats the (Japan) picture
        assertEquals("u2", m[2])   // tags and case ignored
        assertEquals("u3", m[3])   // by title
        assertNull(m[4])
        assertEquals("u5", m[5])   // "[!]" dump tag ignored
    }
}
