package com.quillandcell.den64.emu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GameDbTest {

    private val sample = GameDb.parse(
        """
        # comment
        2F70F10D-5C4187FF	NO	M	1
        EC7011B7-7616D72B	SR	R	1
        DDF460CC-3CA634C0	E16	MRT	4
        3E5055B6-2E92DA52	E4	M	4
        635A2BFF-8B022326	E4	-	1
        AAAAAAAA-BBBBBBBB	??	R	-
        broken line
        """.trimIndent().lineSequence(),
    )

    @Test
    fun smartPakRule() {
        // Memory-card-only (Turok): Memory Pak, or the player can't save.
        assertEquals(PakType.MEMORY, sample["2F70F10D-5C4187FF"]!!.recommendedPak)
        // Cartridge save + rumble (Ocarina of Time): Rumble Pak.
        assertEquals(PakType.RUMBLE, sample["EC7011B7-7616D72B"]!!.recommendedPak)
        // Cartridge save + rumble + optional pak extras (Perfect Dark): keep the Memory Pak so
        // profiles/ghosts aren't lost.
        assertEquals(PakType.MEMORY, sample["DDF460CC-3CA634C0"]!!.recommendedPak)
        // Cartridge save + pak extras, no rumble (Mario Kart 64 ghosts): Memory Pak.
        assertEquals(PakType.MEMORY, sample["3E5055B6-2E92DA52"]!!.recommendedPak)
        // Cartridge save, no pak use, no rumble (Super Mario 64): keep the default.
        assertNull(sample["635A2BFF-8B022326"]!!.recommendedPak)
        // Unknown save type but rumble: Rumble Pak.
        assertEquals(PakType.RUMBLE, sample["aaaaaaaa-bbbbbbbb"]!!.recommendedPak)
        assertEquals(6, sample.size)
    }

    @Test
    fun playerChoiceAlwaysWins() {
        assertEquals(PakType.NONE, sample.pakFor("EC7011B7-7616D72B", PakType.NONE))
        assertEquals(PakType.RUMBLE, sample.pakFor("EC7011B7-7616D72B", null))
        assertEquals(PakType.MEMORY, sample.pakFor("635A2BFF-8B022326", null))
        assertEquals(PakType.MEMORY, sample.pakFor("00000000-00000000", null)) // not in the list
    }

    @Test
    fun summaries() {
        assertEquals("Saves to a Controller Pak", sample["2F70F10D-5C4187FF"]!!.summary())
        assertEquals("Saves on the cartridge (SRAM) · Rumble Pak", sample["EC7011B7-7616D72B"]!!.summary())
        assertEquals(
            "Saves on the cartridge (EEPROM) · extras on a Controller Pak · Rumble Pak · 1–4 players",
            sample["DDF460CC-3CA634C0"]!!.summary(),
        )
    }

    /** The shipped asset parses and gives the expected answers for well-known games. */
    @Test
    fun shippedDatabase() {
        val file = listOf("src/main/assets/gamedb.tsv", "app/src/main/assets/gamedb.tsv", "n64/app/src/main/assets/gamedb.tsv")
            .map(::File).first { it.exists() }
        val db = file.bufferedReader().useLines { GameDb.parse(it) }
        assertTrue("expected ~1900 games, got ${db.size}", db.size > 1800)
        assertEquals(PakType.MEMORY, db.pakFor("2F70F10D-5C4187FF", null))  // Turok (U)
        assertEquals(PakType.RUMBLE, db.pakFor("EC7011B7-7616D72B", null))  // Ocarina of Time (U) 1.0
        assertEquals(PakType.RUMBLE, db.pakFor("DCBC50D1-09FD1AA3", null))  // GoldenEye 007 (U)
        assertEquals(PakType.MEMORY, db.pakFor("635A2BFF-8B022326", null))  // Super Mario 64 (U)
        assertEquals(GameDb.Save.EEPROM_4K, db["635A2BFF-8B022326"]!!.save)
    }
}
