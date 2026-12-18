package com.quillandcell.den64.saves

import java.io.File

/**
 * Where save states live: files/states/<CRC1-CRC2>/slot<N>.state (+ .png thumbnail).
 * Keyed by the ROM's CRC (not the library row), so states survive a rescan, a moved
 * file or a reinstall + restore.
 *   slot 0 = Auto (written on exit, loaded by Auto-Resume)
 *   slot 1 = Quick (1-tap Quick Save / Quick Load)
 *   slots 2..9 = the 8 manual slots shown as "Slot 1".."Slot 8"
 *   slot 10 = Recovery (rolling crash-insurance state written every few minutes of play)
 */
object SaveSlots {
    const val AUTO = 0
    const val QUICK = 1
    val MANUAL = 2..9
    const val RECOVERY = 10
    val ALL = AUTO..RECOVERY

    fun label(slot: Int): String = when (slot) {
        AUTO -> "Auto-save"
        QUICK -> "Quick save"
        RECOVERY -> "Recovery"
        else -> "Slot ${slot - 1}"
    }

    fun gameDir(filesDir: File, crcKey: String) = File(File(filesDir, "states"), crcKey)
    fun stateFile(filesDir: File, crcKey: String, slot: Int) = File(gameDir(filesDir, crcKey), "slot$slot.state")
    fun thumbFile(filesDir: File, crcKey: String, slot: Int) = File(gameDir(filesDir, crcKey), "slot$slot.png")

    /** "slot7.state" -> 7, anything else -> null. */
    fun parseSlot(fileName: String): Int? =
        Regex("""slot(\d+)\.state""").matchEntire(fileName)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in ALL }

    data class Info(val slot: Int, val state: File, val thumb: File?, val savedAt: Long)

    /** Slots that exist on disk for a game (the filesystem is the source of truth). */
    fun list(filesDir: File, crcKey: String): List<Info> =
        gameDir(filesDir, crcKey).listFiles().orEmpty().mapNotNull { f ->
            val slot = parseSlot(f.name) ?: return@mapNotNull null
            val thumb = thumbFile(filesDir, crcKey, slot).takeIf { it.exists() }
            Info(slot, f, thumb, f.lastModified())
        }.sortedBy { it.slot }
}
