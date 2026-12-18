package com.quillandcell.den64.bridge

import java.nio.ByteBuffer

/**
 * .7z reading for the game library (libden7z: Igor Pavlov's public-domain 7-Zip decoder).
 * A separate small library, so the library screen never loads the emulation core.
 * Every call takes a file descriptor opened by the caller (it is not closed or moved).
 */
object SevenZip {
    const val ERR_OPEN = -1
    const val ERR_INDEX = -2
    const val ERR_DECODE = -3
    const val ERR_TOO_SMALL = -4
    const val ERR_NOT_SEEKABLE = -5

    data class Entry(val index: Int, val name: String, val size: Long, val isDir: Boolean)

    /** Thrown with one of the ERR_ codes above. */
    class SevenZipException(val code: Int) : java.io.IOException("7z error $code")

    @Volatile private var loaded = false

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (!loaded) { System.loadLibrary("den7z"); loaded = true }
        }
    }

    /** True for the 7z signature (37 7A BC AF 27 1C). */
    fun isSevenZip(head: ByteArray): Boolean = head.size >= 6 &&
        head[0] == 0x37.toByte() && head[1] == 0x7A.toByte() && head[2] == 0xBC.toByte() &&
        head[3] == 0xAF.toByte() && head[4] == 0x27.toByte() && head[5] == 0x1C.toByte()

    fun list(fd: Int): List<Entry> {
        ensureLoaded()
        val err = IntArray(1)
        val lines = nativeList(fd, err) ?: throw SevenZipException(err[0])
        return lines.mapIndexed { i, line ->
            val parts = line.split('\t', limit = 3)
            Entry(i, parts.getOrElse(2) { "" }, parts[0].toLongOrNull() ?: 0, parts.getOrNull(1) == "1")
        }
    }

    /** First [n] bytes of entry [index] (decodes only as far as needed for common archives). */
    fun head(fd: Int, index: Int, n: Int): ByteArray {
        ensureLoaded()
        val out = ByteArray(n)
        val got = nativeHead(fd, index, out)
        if (got < 0) throw SevenZipException(got)
        return if (got == n) out else out.copyOf(got)
    }

    /** Whole entry into a direct buffer of at least its size. @return bytes written. */
    fun extract(fd: Int, index: Int, into: ByteBuffer): Int {
        ensureLoaded()
        require(into.isDirect) { "direct buffer required" }
        val got = nativeExtract(fd, index, into)
        if (got < 0) throw SevenZipException(got)
        return got
    }

    @JvmStatic private external fun nativeList(fd: Int, errOut: IntArray): Array<String>?
    @JvmStatic private external fun nativeHead(fd: Int, index: Int, out: ByteArray): Int
    @JvmStatic private external fun nativeExtract(fd: Int, index: Int, buffer: ByteBuffer): Int
}
