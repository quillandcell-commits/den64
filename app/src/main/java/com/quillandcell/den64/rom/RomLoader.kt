package com.quillandcell.den64.rom

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.util.zip.ZipInputStream

/** A ROM read from the user's own storage, normalised to big-endian (.z64) for the core. */
class LoadedRom(val bytes: ByteArray, val header: RomHeader, val displayName: String)

/**
 * Same, but in a direct (native-memory) buffer: the bytes never touch the Java heap and the
 * bridge hands the buffer's address straight to the core. Peak memory for a 64 MB cartridge:
 * this buffer + the core's own copy, instead of 4-5 copies.
 */
class DirectRom(val buffer: ByteBuffer, val size: Int, val header: RomHeader, val displayName: String)

class RomLoadException(message: String) : IOException(message)

/**
 * Reads a ROM through the Storage Access Framework (no broad storage permission).
 * Accepts .z64 / .v64 / .n64 (and .bin / .u1) directly, and a ROM inside a .zip or .7z
 * ([zipEntry] = the entry's name in the archive, or blank for the first game).
 */
object RomLoader {
    const val MAX_ROM_BYTES = RomProbe.MAX_ROM_BYTES

    // ------------------------------------------------------------------ direct (used by the emulator)
    fun loadDirect(resolver: ContentResolver, uri: Uri, zipEntry: String = "", cacheDir: File? = null): DirectRom {
        val name = displayName(resolver, uri) ?: uri.lastPathSegment ?: "rom"
        if (RomArchives.isSevenZipName(name)) {
            val (buf, entryName) = RomArchives.extractSevenZip(resolver, uri, zipEntry, cacheDir)
            return finishDirect(buf, entryName)
        }
        val stream = resolver.openInputStream(uri) ?: throw RomLoadException("Can't open $name")
        BufferedInputStream(stream, 1 shl 16).use { input ->
            return if (isZip(input)) {
                ZipInputStream(input).use { zip ->
                    val entry = seekEntry(zip, zipEntry) ?: throw RomLoadException("No game file found inside $name")
                    readDirect(zip, entry.size.takeIf { it > 0 }, entry.name.substringAfterLast('/'))
                }
            } else {
                readDirect(input, fileSize(resolver, uri), name)
            }
        }
    }

    private fun readDirect(input: InputStream, knownSize: Long?, name: String): DirectRom {
        val buf: ByteBuffer
        if (knownSize != null && knownSize in 1..MAX_ROM_BYTES.toLong()) {
            buf = ByteBuffer.allocateDirect(knownSize.toInt())
            val ch = Channels.newChannel(input)
            while (buf.hasRemaining()) if (ch.read(buf) < 0) break
            if (buf.hasRemaining()) throw RomLoadException("$name ended early")
        } else {
            // Unknown size (rare: some zips). Read once, then move into native memory.
            val bytes = readAllLimited(input, null)
            buf = ByteBuffer.allocateDirect(bytes.size).put(bytes)
        }
        buf.flip()
        return finishDirect(buf, name)
    }

    /** A ROM already in memory (e.g. just patched) into native memory, big-endian. */
    fun directFromBytes(bytes: ByteArray, name: String): DirectRom {
        val buf = ByteBuffer.allocateDirect(bytes.size).put(bytes)
        buf.flip()
        return finishDirect(buf, name)
    }

    /** Header check + byte-order fix on a filled, flipped direct buffer. */
    private fun finishDirect(buf: ByteBuffer, name: String): DirectRom {
        val size = buf.limit()
        // (absolute bulk get() needs API 35, so copy the 64 header bytes one by one)
        val head = ByteArray(minOf(size, RomHeaderParser.HEADER_SIZE)) { i -> buf.get(i) }
        val header = RomHeaderParser.parse(head) ?: throw RomLoadException("$name is not a supported game file")
        if (size % 4 != 0) throw RomLoadException("$name looks truncated")
        swapToBigEndian(buf, size, header.byteOrder)
        return DirectRom(buf, size, header, name)
    }

    /** In-place byte-order fix on the direct buffer (absolute get/put: no extra copies). */
    private fun swapToBigEndian(b: ByteBuffer, size: Int, order: RomByteOrder) {
        when (order) {
            RomByteOrder.BIG_ENDIAN -> Unit
            RomByteOrder.BYTE_SWAPPED -> {
                var i = 0
                while (i + 1 < size) {
                    val t = b.get(i); b.put(i, b.get(i + 1)); b.put(i + 1, t); i += 2
                }
            }
            RomByteOrder.LITTLE_ENDIAN -> {
                var i = 0
                while (i + 3 < size) {
                    val w = b.getInt(i) // reads big-endian by default
                    b.putInt(i, Integer.reverseBytes(w)); i += 4
                }
            }
        }
    }

    // ------------------------------------------------------------------ heap (tests, small tools)
    fun load(resolver: ContentResolver, uri: Uri, zipEntry: String = ""): LoadedRom {
        val name = displayName(resolver, uri) ?: uri.lastPathSegment ?: "rom"
        val stream = resolver.openInputStream(uri) ?: throw RomLoadException("Can't open $name")
        BufferedInputStream(stream, 1 shl 16).use { input ->
            return if (isZip(input)) {
                ZipInputStream(input).use { zip ->
                    val entry = seekEntry(zip, zipEntry) ?: throw RomLoadException("No game file found inside $name")
                    fromBytes(readAllLimited(zip, entry.size.takeIf { it > 0 }), entry.name.substringAfterLast('/'))
                }
            } else {
                fromBytes(readAllLimited(input, fileSize(resolver, uri)), name)
            }
        }
    }

    fun fromBytes(raw: ByteArray, name: String): LoadedRom {
        val header = RomHeaderParser.parse(raw) ?: throw RomLoadException("$name is not a supported game file")
        if (raw.size % 4 != 0) throw RomLoadException("$name looks truncated")
        RomByteOrderConverter.toBigEndianInPlace(raw, header.byteOrder)
        return LoadedRom(raw, header, name)
    }

    // ------------------------------------------------------------------ helpers
    private fun isZip(input: BufferedInputStream): Boolean {
        input.mark(4)
        val magic = ByteArray(4)
        val n = input.readNBytesCompat(magic)
        input.reset()
        return n == 4 && magic[0] == 'P'.code.toByte() && magic[1] == 'K'.code.toByte() &&
            magic[2].toInt() == 3 && magic[3].toInt() == 4
    }

    /** Positions the zip at [wanted] (or the first ROM-looking entry when blank). */
    private fun seekEntry(zip: ZipInputStream, wanted: String): java.util.zip.ZipEntry? {
        while (true) {
            val e = zip.nextEntry ?: return null
            if (e.isDirectory) continue
            if (wanted.isNotEmpty()) { if (e.name == wanted) return e else continue }
            if (e.name.substringAfterLast('.', "").lowercase() in RomProbe.ROM_EXTENSIONS) return e
        }
    }

    /**
     * Reads the whole stream. When the size is known up front the bytes go straight into one
     * exactly-sized array (no growing buffer + final copy).
     */
    private fun readAllLimited(input: InputStream, knownSize: Long?): ByteArray {
        if (knownSize != null && knownSize in 1..MAX_ROM_BYTES.toLong()) {
            val out = ByteArray(knownSize.toInt())
            if (input.readNBytesCompat(out) != out.size) throw RomLoadException("File ended early")
            return out
        }
        val out = ByteArrayOutputStream(1 shl 20)
        val buf = ByteArray(1 shl 16)
        var total = 0
        while (true) {
            val r = input.read(buf)
            if (r < 0) break
            total += r
            if (total > MAX_ROM_BYTES) throw RomLoadException("File is larger than any cartridge")
            out.write(buf, 0, r)
        }
        return out.toByteArray()
    }

    private fun InputStream.readNBytesCompat(dst: ByteArray): Int {
        var off = 0
        while (off < dst.size) {
            val r = read(dst, off, dst.size - off)
            if (r < 0) break
            off += r
        }
        return off
    }

    private fun fileSize(resolver: ContentResolver, uri: Uri): Long? =
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
            }
        }.getOrNull()

    fun displayName(resolver: ContentResolver, uri: Uri): String? =
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
}
