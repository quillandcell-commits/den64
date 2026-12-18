package com.quillandcell.den64.emu

import java.io.File

/**
 * Transfer Pak: a Game Boy cartridge plugged into player 1's controller. The core finds the
 * Game Boy game and its save next to the "virtual path" it is given for the N64 game:
 *   <virtual>.gb   the Game Boy ROM   (copied in from the player's storage)
 *   <virtual>.sav  the Game Boy save  (read and written by the core)
 * Den64 keeps these per game in files/transfer/<CRC>/.
 */
object TransferPak {
    fun dir(filesDir: File, crcKey: String) = File(filesDir, "transfer/$crcKey")

    /** What to pass as the game's path when loading it, so the core finds the files below. */
    fun virtualPath(filesDir: File, crcKey: String) = File(dir(filesDir, crcKey), "game.z64").path

    fun gbRom(filesDir: File, crcKey: String) = File(dir(filesDir, crcKey), "game.z64.gb")
    fun gbSave(filesDir: File, crcKey: String) = File(dir(filesDir, crcKey), "game.z64.sav")
    /** Original file name of the Game Boy game, for display. */
    fun gbName(filesDir: File, crcKey: String) = File(dir(filesDir, crcKey), "name.txt")

    fun isSetUp(filesDir: File, crcKey: String) = gbRom(filesDir, crcKey).isFile

    /** Game Boy / Game Boy Color ROMs: ".gb"/".gbc", Nintendo logo check skipped, size sanity only. */
    fun looksLikeGbRom(size: Long, name: String): Boolean =
        size in 32_768L..8_388_608L && name.substringAfterLast('.', "").lowercase() in setOf("gb", "gbc")
}
