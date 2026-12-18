package com.quillandcell.den64.emu

import android.content.Context

/**
 * Loaded once per process from assets/gamedb.tsv (~2k rows, a few ms).
 * Never throws: a missing or broken asset just means no smart defaults.
 * (Kept apart from [GameDb] so the parser stays plain Kotlin for unit tests.)
 */
fun GameDb.Companion.load(context: Context): GameDb = instance ?: synchronized(this) {
    instance ?: runCatching {
        context.assets.open(ASSET).bufferedReader().useLines { parse(it) }
    }.getOrElse { GameDb(emptyMap()) }.also { instance = it }
}
