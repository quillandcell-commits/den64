package com.quillandcell.den64.rom

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.quillandcell.den64.bridge.SevenZip
import java.io.File
import java.nio.ByteBuffer

/**
 * Game files that need more than a stream: .7z archives (native 7-Zip decoder, random access)
 * plus one entry point that probes any supported file. Zip and plain ROMs go through RomProbe.
 */
object RomArchives {

    fun isSevenZipName(name: String) = name.substringAfterLast('.', "").lowercase() == "7z"

    /** Every game in [uri] (plain ROM, .zip or .7z). Empty if none. */
    fun probeAll(resolver: ContentResolver, uri: Uri, name: String, cacheDir: File?): List<RomProbe.Result> =
        if (isSevenZipName(name)) {
            probeSevenZip(resolver, uri, cacheDir)
        } else {
            resolver.openInputStream(uri)?.use { RomProbe.probeAll(it, name) }.orEmpty()
        }

    private fun romEntries(fd: Int): List<SevenZip.Entry> =
        SevenZip.list(fd).filter {
            !it.isDir && it.size in 4096..RomLoader.MAX_ROM_BYTES.toLong() &&
                it.name.substringAfterLast('.', "").lowercase() in RomProbe.ROM_EXTENSIONS
        }.take(RomProbe.MAX_GAMES_PER_ARCHIVE)

    fun probeSevenZip(resolver: ContentResolver, uri: Uri, cacheDir: File?): List<RomProbe.Result> =
        withSeekableFd(resolver, uri, cacheDir) { fd ->
            romEntries(fd).mapNotNull { e ->
                val header = RomHeaderParser.parse(SevenZip.head(fd, e.index, RomHeaderParser.HEADER_SIZE))
                header?.let { RomProbe.Result(it, RomContainer.SEVEN_Z, e.name) }
            }
        }

    /** Decodes one game from a .7z straight into native memory. @return buffer (flipped) + entry file name. */
    fun extractSevenZip(resolver: ContentResolver, uri: Uri, entryName: String, cacheDir: File?): Pair<ByteBuffer, String> =
        withSeekableFd(resolver, uri, cacheDir) { fd ->
            val entries = romEntries(fd)
            val e = (if (entryName.isNotEmpty()) entries.firstOrNull { it.name == entryName } else null)
                ?: entries.firstOrNull()
                ?: throw RomLoadException("No game file found inside this .7z")
            val buf = ByteBuffer.allocateDirect(e.size.toInt())
            val got = SevenZip.extract(fd, e.index, buf)
            buf.limit(got)
            buf.position(0)
            buf to e.name.substringAfterLast('/')
        }

    /**
     * Runs [block] with a file descriptor that supports random access. Most providers give one
     * directly; for those that hand out a pipe (some cloud apps) the file is copied to the cache
     * first and the copy deleted afterwards.
     */
    private fun <T> withSeekableFd(resolver: ContentResolver, uri: Uri, cacheDir: File?, block: (Int) -> T): T {
        try {
            val pfd = resolver.openFileDescriptor(uri, "r") ?: throw RomLoadException("Can't open the archive")
            return pfd.use { block(it.fd) }
        } catch (e: SevenZip.SevenZipException) {
            if (e.code != SevenZip.ERR_NOT_SEEKABLE || cacheDir == null) throw translate(e)
        }
        val tmp = File.createTempFile("den64-", ".7z", cacheDir)
        try {
            resolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                ?: throw RomLoadException("Can't open the archive")
            return ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY).use { block(it.fd) }
        } catch (e: SevenZip.SevenZipException) {
            throw translate(e)
        } finally {
            tmp.delete()
        }
    }

    private fun translate(e: SevenZip.SevenZipException) = RomLoadException(
        when (e.code) {
            SevenZip.ERR_OPEN -> "This .7z file is damaged or not a 7-Zip archive"
            SevenZip.ERR_DECODE -> "This .7z uses compression Den64 can't read (or is damaged). Re-pack it with standard 7-Zip settings or as .zip"
            else -> "Couldn't read this .7z (error ${e.code})"
        },
    )
}
