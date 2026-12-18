package com.quillandcell.den64.emu

import android.app.ActivityManager
import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.delay

/**
 * The game screen runs in its own ":emu" process that kills itself when the game closes.
 * Starting a game while that process is still shutting down would put the new game screen
 * into a process that is about to die, so launches wait for it first (normally 0-1 s).
 */
object EmuProcess {
    private const val MAX_WAIT_MS = 6_000L

    fun isAlive(context: Context): Boolean {
        val name = context.packageName + ":emu"
        return context.getSystemService(ActivityManager::class.java)
            ?.runningAppProcesses.orEmpty().any { it.processName == name }
    }

    /** Suspends until the old ":emu" process is gone (or [MAX_WAIT_MS] passed). Call off the main thread. */
    suspend fun awaitExit(context: Context) {
        val start = SystemClock.elapsedRealtime()
        while (isAlive(context) && SystemClock.elapsedRealtime() - start < MAX_WAIT_MS) delay(50)
    }
}
