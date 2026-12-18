package com.quillandcell.den64.saves

import java.io.File

/**
 * Seconds played per game, for "12m played" on the home screen. One small text file per game
 * (files/playtime/<crcKey>): the game runs in its own ":emu" process, where SharedPreferences
 * would not be seen by the library process.
 */
object PlayTime {
    private fun file(filesDir: File, crcKey: String) = File(File(filesDir, "playtime"), crcKey)

    fun get(filesDir: File, crcKey: String): Long =
        runCatching { file(filesDir, crcKey).readText().trim().toLong() }.getOrDefault(0L).coerceAtLeast(0L)

    fun add(filesDir: File, crcKey: String, seconds: Long) {
        if (seconds <= 0) return
        val f = file(filesDir, crcKey)
        f.parentFile?.mkdirs()
        val tmp = File(f.path + ".tmp")
        tmp.writeText((get(filesDir, crcKey) + seconds).toString())
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    /** "" under a minute, "12m played", "3h 05m played". */
    fun label(seconds: Long): String {
        val m = seconds / 60
        return when {
            m < 1 -> ""
            m < 60 -> "${m}m played"
            else -> "${m / 60}h ${"%02d".format(m % 60)}m played"
        }
    }
}
