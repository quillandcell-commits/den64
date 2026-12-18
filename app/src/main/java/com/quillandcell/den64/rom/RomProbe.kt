package com.quillandcell.den64.rom

import java.io.InputStream
import java.util.zip.ZipInputStream

/** How a ROM is stored on disk. Persisted by name in Room. */
enum class RomContainer { Z64, V64, N64, ZIP, SEVEN_Z }

/**
 * Fast library-scan probe: reads only the 64-byte header (of each ROM inside a .zip) so a
 * folder of hundreds of games scans in seconds. .7z archives are probed by RomArchives
 * (native decoder); everything here is plain Kotlin for unit tests.
 */
object RomProbe {
    /** ".bin"/".u1" are dump names some tools use; the 64-byte header check keeps out non-games. */
    val ROM_EXTENSIONS = setOf("z64", "v64", "n64", "bin", "u1")
    val ARCHIVE_EXTENSIONS = setOf("zip", "7z")
    val SCANNED_EXTENSIONS = ROM_EXTENSIONS + ARCHIVE_EXTENSIONS

    data class Result(val header: RomHeader, val container: RomContainer, val zipEntry: String)

    fun isCandidate(fileName: String): Boolean =
        fileName.substringAfterLast('.', "").lowercase() in SCANNED_EXTENSIONS && !fileName.startsWith(".")

    /**
     * Every game in the file: one for a plain ROM, one per ROM inside a .zip (collections often
     * hold several versions of a game). Empty when there's none. Does not close [input].
     */
    fun probeAll(input: InputStream, fileName: String): List<Result> {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext != "zip") return listOfNotNull(probe(input, fileName))
        val out = mutableListOf<Result>()
        val zip = ZipInputStream(input)
        while (out.size < MAX_GAMES_PER_ARCHIVE) {
            val entry = zip.nextEntry ?: break
            if (entry.isDirectory) continue
            if (entry.name.substringAfterLast('.', "").lowercase() !in ROM_EXTENSIONS) continue
            val header = RomHeaderParser.parse(readUpTo(zip, RomHeaderParser.HEADER_SIZE)) ?: continue
            out += Result(header, RomContainer.ZIP, entry.name)
        }
        return out
    }

    /** Largest retail cartridge (64 MB). */
    const val MAX_ROM_BYTES = 64 * 1024 * 1024

    /** Archives with more ROMs than this are probably not a game collection we should explode. */
    const val MAX_GAMES_PER_ARCHIVE = 64

    /** Returns null when the stream isn't an N64 ROM (or a zip without one). Does not close [input]. */
    fun probe(input: InputStream, fileName: String): Result? {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext == "zip") {
            val zip = ZipInputStream(input)
            while (true) {
                val entry = zip.nextEntry ?: return null
                if (entry.isDirectory) continue
                val entryExt = entry.name.substringAfterLast('.', "").lowercase()
                if (entryExt !in ROM_EXTENSIONS) continue
                val header = RomHeaderParser.parse(readUpTo(zip, RomHeaderParser.HEADER_SIZE)) ?: continue
                return Result(header, RomContainer.ZIP, entry.name)
            }
        }
        val header = RomHeaderParser.parse(readUpTo(input, RomHeaderParser.HEADER_SIZE)) ?: return null
        val container = when (header.byteOrder) {
            RomByteOrder.BIG_ENDIAN -> RomContainer.Z64
            RomByteOrder.BYTE_SWAPPED -> RomContainer.V64
            RomByteOrder.LITTLE_ENDIAN -> RomContainer.N64
        }
        return Result(header, container, "")
    }

    private fun readUpTo(input: InputStream, n: Int): ByteArray {
        val buf = ByteArray(n)
        var off = 0
        while (off < n) {
            val r = input.read(buf, off, n - off)
            if (r < 0) break
            off += r
        }
        return if (off == n) buf else buf.copyOf(off)
    }
}

/** Turns "Some Game (USA) (Rev 1) [!].z64" into "Some Game". Falls back to the header title. */
object GameTitles {
    private val tags = Regex("""\s*[\(\[][^\)\]]*[\)\]]""")

    fun fromFileName(fileName: String, headerTitle: String): String {
        val base = fileName.substringAfterLast('/').substringBeforeLast('.')
        val cleaned = base.replace(tags, "").replace('_', ' ').replace(Regex("\\s+"), " ").trim()
        return when {
            cleaned.length >= 2 -> cleaned
            headerTitle.isNotBlank() -> titleCase(headerTitle)
            else -> base
        }
    }

    /** Header titles are usually SHOUTY: "SUPER GAME 64" -> "Super Game 64". */
    fun titleCase(s: String): String =
        if (s.any { it.isLowerCase() }) s
        else s.lowercase().split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
}
