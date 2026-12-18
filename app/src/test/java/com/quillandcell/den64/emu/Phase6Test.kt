package com.quillandcell.den64.emu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** v1.1 logic: cheats, texture-pack paths, Transfer Pak, Expansion Pak defaults. */
class Phase6Test {

    @Test
    fun cheatCodesAreCleanedUp() {
        val r = CheatCodes.parse("  8033b177 0020\n\n# infinite lives\n80339E00-0004  # note\n8033B21E:0008")
        assertTrue(r is CheatCodes.Result.Ok)
        r as CheatCodes.Result.Ok
        assertEquals("8033B177 0020\n80339E00 0004\n8033B21E 0008", r.code)
        assertEquals(3, r.lines)
        assertEquals("80339E000004".let { CheatCodes.parse(it) }, CheatCodes.Result.Ok("80339E00 0004", 1))
    }

    @Test
    fun badCheatCodesAreRejected() {
        assertTrue(CheatCodes.parse("") is CheatCodes.Result.Error)
        assertTrue(CheatCodes.parse("8033B177 002") is CheatCodes.Result.Error)       // value too short
        assertTrue(CheatCodes.parse("8033B177 0020 FFFF") is CheatCodes.Result.Error) // extra part
        assertTrue(CheatCodes.parse("hello world") is CheatCodes.Result.Error)
        val tooMany = (1..CheatCodes.MAX_LINES + 1).joinToString("\n") { "80000000 0000" }
        assertTrue(CheatCodes.parse(tooMany) is CheatCodes.Result.Error)
        val err = CheatCodes.parse("8033B177 0020\nnope") as CheatCodes.Result.Error
        assertTrue(err.message, err.message.startsWith("Line 2"))
    }

    @Test
    fun texturePackPathsStayInside() {
        val files = Files.createTempDirectory("tx").toFile()
        val root = TexturePacks.root(files).apply { mkdirs() }
        assertNotNull(TexturePacks.targetFor(root, "THE LEGEND OF ZELDA/abc#0#1_all.png"))
        assertNotNull(TexturePacks.targetFor(root, "GAME_HIRESTEXTURES.hts"))
        assertNotNull(TexturePacks.targetFor(root, "\\Pack\\x.png")) // Windows-made zip
        assertNull(TexturePacks.targetFor(root, "../escape.png"))
        assertNull(TexturePacks.targetFor(root, "Pack/../../escape.png"))
        assertNull(TexturePacks.targetFor(root, "__MACOSX/Pack/._x.png"))
        assertNull(TexturePacks.targetFor(root, "Pack/.DS_Store"))
        assertNull(TexturePacks.targetFor(root, "Pack/Thumbs.db"))
        assertNull(TexturePacks.targetFor(root, "Pack/"))
        // listing + delete
        File(root, "PackA").mkdirs(); File(root, "PackA/a.png").writeBytes(ByteArray(10))
        assertEquals(listOf(TexturePacks.Pack("PackA", 10, 1)), TexturePacks.list(files))
        assertTrue(TexturePacks.hasAny(files))
        assertFalse(TexturePacks.delete(files, "../x"))
        assertTrue(TexturePacks.delete(files, "PackA"))
        assertFalse(TexturePacks.hasAny(files))
    }

    @Test
    fun transferPakFiles() {
        val files = Files.createTempDirectory("tp").toFile()
        val key = "AAAAAAAA-BBBBBBBB"
        assertFalse(TransferPak.isSetUp(files, key))
        TransferPak.dir(files, key).mkdirs()
        TransferPak.gbRom(files, key).writeBytes(ByteArray(32_768))
        assertTrue(TransferPak.isSetUp(files, key))
        // The core looks for "<virtual path>.gb" and ".sav" next to the path it's given.
        assertEquals(TransferPak.virtualPath(files, key) + ".gb", TransferPak.gbRom(files, key).path)
        assertEquals(TransferPak.virtualPath(files, key) + ".sav", TransferPak.gbSave(files, key).path)
        assertTrue(TransferPak.looksLikeGbRom(1_048_576, "Pocket Monsters.gbc"))
        assertFalse(TransferPak.looksLikeGbRom(1_048_576, "game.z64"))
        assertFalse(TransferPak.looksLikeGbRom(100, "tiny.gb"))
        // Only player 1 gets the Game Boy cartridge.
        val o = PakType.TRANSFER.coreOptions()
        assertEquals("transfer", o[CoreOptionKeys.PAK1])
        assertEquals("memory", o[CoreOptionKeys.PAK2])
    }

    @Test
    fun expansionPakDefaults() {
        val db = GameDb.parse(sequenceOf("E616B5BC-C9658B88\tNO\tMRX\t2", "EC7011B7-7616D72B\tSR\tR\t1"))
        assertFalse(db.expansionPakFor("E616B5BC-C9658B88", null))  // known to need it off
        assertTrue(db.expansionPakFor("EC7011B7-7616D72B", null))
        assertTrue(db.expansionPakFor("00000000-00000000", null))   // unknown: on
        assertTrue(db.expansionPakFor("E616B5BC-C9658B88", true))   // player's choice wins
        assertEquals("True", GraphicsPreset.HD_2X.coreOptions(true, expansionPak = false)[CoreOptionKeys.DISABLE_EXTRA_MEM])
        assertEquals("True", GraphicsPreset.HD_2X.coreOptions(true, hiResTextures = true)[CoreOptionKeys.HIRES_TEXTURES])
    }
}
