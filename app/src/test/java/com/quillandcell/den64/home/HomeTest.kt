package com.quillandcell.den64.home

import com.quillandcell.den64.saves.PlayTime
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

class HomeTest {
    @Test
    fun greetingFollowsTheClock() {
        assertEquals("Good morning! Ready to play?", greeting(8))
        assertEquals("Good afternoon! Ready to play?", greeting(13))
        assertEquals("Good evening! Ready to play?", greeting(19))
        assertEquals("Up late? One more level.", greeting(2))
    }

    @Test
    fun agoReadsNaturally() {
        val now = 10_000_000_000L
        assertEquals("just now", ago(now - 30_000, now))
        assertEquals("15 min ago", ago(now - 15 * 60_000, now))
        assertEquals("3 hr ago", ago(now - 3 * 3_600_000, now))
        assertEquals("yesterday", ago(now - 30 * 3_600_000L, now))
        assertEquals("6 days ago", ago(now - 6 * 86_400_000L, now))
    }

    @Test
    fun playTimeAddsUpAndLabels() {
        val dir = Files.createTempDirectory("pt").toFile()
        assertEquals(0L, PlayTime.get(dir, "AAA-BBB"))
        PlayTime.add(dir, "AAA-BBB", 15)
        PlayTime.add(dir, "AAA-BBB", 45)
        PlayTime.add(dir, "AAA-BBB", 0)
        assertEquals(60L, PlayTime.get(dir, "AAA-BBB"))
        assertEquals("", PlayTime.label(59))
        assertEquals("1m played", PlayTime.label(60))
        assertEquals("1h 05m played", PlayTime.label(3900))
    }
}
