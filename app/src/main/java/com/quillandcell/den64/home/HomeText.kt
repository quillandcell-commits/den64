package com.quillandcell.den64.home

import java.util.Calendar

/** Home-screen wording, word for word the same as Cartridge Den. */
fun greeting(hour: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)): String = when (hour) {
    in 5..11 -> "Good morning! Ready to play?"
    in 12..16 -> "Good afternoon! Ready to play?"
    in 17..21 -> "Good evening! Ready to play?"
    else -> "Up late? One more level."
}

fun ago(t: Long, now: Long = System.currentTimeMillis()): String {
    val min = (now - t) / 60_000
    return when {
        min < 2 -> "just now"
        min < 60 -> "$min min ago"
        min < 60 * 24 -> "${min / 60} hr ago"
        min < 60 * 24 * 2 -> "yesterday"
        else -> "${min / (60 * 24)} days ago"
    }
}
