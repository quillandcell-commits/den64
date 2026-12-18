package com.quillandcell.den64.bridge

import android.view.Surface

/**
 * Thin Kotlin face of libn64bridge.so. One emulation session per process (libretro cores
 * are process-global), so the emulator screen runs in its own `:emu` process and simply
 * exits when the player leaves. All calls are thread-safe; the heavy work happens on the
 * native emulation thread.
 */
object NativeBridge {
    /** Shared-object name of the core built by :n64core. */
    const val CORE_LIBRARY = "libmupen64plus_next_gles3.so"

    @Volatile private var loaded = false

    fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            System.loadLibrary("c++_shared")
            System.loadLibrary("mupen64plus_next_gles3") // core first, so dlopen() finds it
            System.loadLibrary("n64bridge")
            loaded = true
        }
    }

    /** @return null on success, otherwise an error message. */
    fun start(systemDir: String, saveDir: String): String? {
        ensureLoaded()
        return nativeStart(CORE_LIBRARY, systemDir, saveDir)
    }

    fun stop() {
        if (loaded) nativeStop()
    }

    /** @return null on success, otherwise an error message. ROM must already be big-endian (.z64). */
    fun loadGame(rom: ByteArray, virtualPath: String, saveRamPath: String): String? =
        nativeLoadGame(rom, virtualPath, saveRamPath)

    /**
     * Zero-copy load: [rom] must be a direct ByteBuffer holding a big-endian ROM of [size]
     * bytes. The core copies it during this call, so the buffer can be dropped afterwards.
     */
    fun loadGameDirect(rom: java.nio.ByteBuffer, size: Int, virtualPath: String, saveRamPath: String): String? {
        require(rom.isDirect) { "ROM buffer must be direct" }
        return nativeLoadGameDirect(rom, size, virtualPath, saveRamPath)
    }

    fun setOption(key: String, value: String) = nativeSetOption(key, value)
    fun setOptions(options: Map<String, String>) = options.forEach { (k, v) -> nativeSetOption(k, v) }
    fun setSurface(surface: Surface?) = nativeSetSurface(surface)
    fun setPaused(paused: Boolean) = nativeSetPaused(paused)
    fun reset() = nativeReset()

    /** 1 = normal speed; 2-4 = fast-forward (audio is muted while fast-forwarding). */
    fun setFastForward(speed: Int) = nativeSetFastForward(speed)

    /** [buttons] uses RetroPad bit positions (see [RetroPad]); axes are -32768..32767. */
    fun setInput(port: Int, buttons: Int, lx: Int, ly: Int, rx: Int, ry: Int) =
        nativeSetInput(port, buttons, lx, ly, rx, ry)

    fun saveState(path: String): Boolean = nativeSaveState(path)
    fun loadState(path: String): Boolean = nativeLoadState(path)
    fun flushSaveRam(): Boolean = nativeFlushSaveRam()
    fun rumble(port: Int): Int = nativeGetRumble(port)
    fun coreName(): String = nativeCoreName()

    /** 0 = none, 1 = scanlines, 2 = CRT. Display only: thumbnails and screenshots stay clean. */
    fun setScreenFilter(filter: Int) = nativeSetScreenFilter(filter)

    /** Game volume, 0..1 (on top of the phone's media volume). Kept across games. */
    fun setVolume(volume: Float) { if (loaded) nativeSetVolume(volume) }

    /** Replaces the active cheats: one entry per enabled cheat (GameShark lines). Empty = none. */
    fun setCheats(codes: List<String>): Boolean = nativeSetCheats(codes.toTypedArray())

    fun stats(): EmuStats = EmuStats.from(nativeGetStats())

    /** Latest frame as ARGB pixels (top row first), or null before the first frame. */
    fun captureFrame(): CapturedFrame? {
        val raw = nativeCaptureFrame() ?: return null
        val w = raw[0]
        val h = raw[1]
        return CapturedFrame(w, h, raw.copyOfRange(2, 2 + w * h))
    }

    @JvmStatic private external fun nativeStart(coreLib: String, systemDir: String, saveDir: String): String?
    @JvmStatic private external fun nativeStop()
    @JvmStatic private external fun nativeLoadGame(rom: ByteArray, virtualPath: String, saveRamPath: String): String?
    @JvmStatic private external fun nativeLoadGameDirect(
        rom: java.nio.ByteBuffer, size: Int, virtualPath: String, saveRamPath: String,
    ): String?
    @JvmStatic private external fun nativeSetOption(key: String, value: String)
    @JvmStatic private external fun nativeSetSurface(surface: Surface?)
    @JvmStatic private external fun nativeSetPaused(paused: Boolean)
    @JvmStatic private external fun nativeReset()
    @JvmStatic private external fun nativeSetFastForward(speed: Int)
    @JvmStatic private external fun nativeSetInput(port: Int, buttons: Int, lx: Int, ly: Int, rx: Int, ry: Int)
    @JvmStatic private external fun nativeSaveState(path: String): Boolean
    @JvmStatic private external fun nativeLoadState(path: String): Boolean
    @JvmStatic private external fun nativeFlushSaveRam(): Boolean
    @JvmStatic private external fun nativeCaptureFrame(): IntArray?
    @JvmStatic private external fun nativeGetStats(): LongArray
    @JvmStatic private external fun nativeGetRumble(port: Int): Int
    @JvmStatic private external fun nativeCoreName(): String
    @JvmStatic private external fun nativeSetScreenFilter(filter: Int)
    @JvmStatic private external fun nativeSetVolume(volume: Float)
    @JvmStatic private external fun nativeSetCheats(codes: Array<String>): Boolean
}

data class CapturedFrame(val width: Int, val height: Int, val argb: IntArray) {
    fun pixel(x: Int, y: Int): Int = argb[y * width + x]
    override fun equals(other: Any?) = this === other
    override fun hashCode() = System.identityHashCode(this)
}

data class EmuStats(
    val framesRun: Long,
    val videoFrames: Long,
    val hardwareFrames: Long,
    val softwareFrames: Long,
    val dupeFrames: Long,
    val audioFrames: Long,
    val audioNonSilentFrames: Long,
    val width: Int,
    val height: Int,
) {
    companion object {
        fun from(a: LongArray) = EmuStats(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7].toInt(), a[8].toInt())
    }
}
