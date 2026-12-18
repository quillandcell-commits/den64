package com.quillandcell.den64.saves

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * One-file backup of everything a player would hate to lose: battery saves
 * (the .srm files in files/saves) and save states + thumbnails (files/states/<crc>/...). Written to a
 * place the player picks with the Storage Access Framework (Drive, SD card, PC over USB).
 * Never contains ROMs.
 *
 * Format: a plain .zip with "den64-backup.txt" (manifest), "saves/...", "states/..." and
 * "config/..." (app settings and on-screen layouts as small text files, see [CONFIG_FILES]).
 */
object BackupArchive {
    const val MANIFEST = "den64-backup.txt"
    private val ROOTS = listOf("saves", "states")

    /**
     * What belongs in a backup: battery saves (.srm) from files/saves, which is also the core's
     * save directory (anything else a core version might drop there is left out), and states plus
     * thumbnails from files/states. GLideN64's shader cache lives under system/, never backed up.
     */
    internal fun belongs(root: String, fileName: String): Boolean = when (root) {
        "saves" -> fileName.endsWith(".srm", ignoreCase = true)
        "states" -> fileName.endsWith(".state", ignoreCase = true) || fileName.endsWith(".png", ignoreCase = true)
        else -> false
    }

    /** The only config entries written or accepted back (never files on disk: the caller applies them). */
    val CONFIG_FILES = setOf("settings.txt", "touch-landscape.txt", "touch-portrait.txt")
    private const val CONFIG_MAX_BYTES = 64 * 1024

    /** [config]: config file name -> text, from a restore (empty for backups made before v1.1). */
    data class Summary(val files: Int, val bytes: Long, val config: Map<String, String> = emptyMap())

    /** "key=value" lines; keys and values may not contain line breaks (those pairs are skipped). */
    fun encodeSettings(values: Map<String, String>): String = values.toSortedMap()
        .filter { (k, v) -> '\n' !in k && '\n' !in v && '=' !in k }
        .entries.joinToString("\n") { "${it.key}=${it.value}" }

    fun decodeSettings(text: String): Map<String, String> = text.lines().mapNotNull { line ->
        val i = line.indexOf('=')
        if (i <= 0) null else line.substring(0, i) to line.substring(i + 1)
    }.toMap()

    /** Reads the current entry, or null if it is larger than [max] (InputStream.readNBytes is API 33+). */
    private fun readCapped(input: InputStream, max: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) return out.toByteArray()
            out.write(buf, 0, n)
            if (out.size() > max) return null
        }
    }

    fun write(
        filesDir: File,
        out: OutputStream,
        titles: Map<String, String> = emptyMap(),
        config: Map<String, String> = emptyMap(),
    ): Summary {
        var count = 0
        var bytes = 0L
        ZipOutputStream(out.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST))
            val manifest = buildString {
                appendLine("Den64 backup v1")
                appendLine("created=${System.currentTimeMillis()}")
                titles.toSortedMap().forEach { (crc, title) -> appendLine("game=$crc|$title") }
            }
            zip.write(manifest.toByteArray())
            zip.closeEntry()
            for ((name, text) in config.toSortedMap()) {
                if (name !in CONFIG_FILES) continue
                zip.putNextEntry(ZipEntry("config/$name"))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
            for (root in ROOTS) {
                val base = File(filesDir, root)
                base.walkTopDown().filter { it.isFile && belongs(root, it.name) }.forEach { f ->
                    val rel = root + "/" + f.relativeTo(base).invariantSeparatorsPath
                    zip.putNextEntry(ZipEntry(rel).apply { time = f.lastModified() })
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                    count++
                    bytes += f.length()
                }
            }
        }
        return Summary(count, bytes)
    }

    /**
     * Restores a backup into [filesDir]. Only "saves/" and "states/" entries are accepted and
     * path traversal ("../") is rejected, so a crafted zip can't write anywhere else.
     * Existing files with the same name are replaced; everything else is left alone.
     */
    fun restore(input: InputStream, filesDir: File): Summary {
        var count = 0
        var bytes = 0L
        val canonicalRoot = filesDir.canonicalFile
        val config = mutableMapOf<String, String>()
        ZipInputStream(input.buffered()).use { zip ->
            // Our backups always start with the manifest: check before touching any file.
            require(zip.nextEntry?.name == MANIFEST) { "This file isn't a Den64 backup." }
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.isDirectory) continue
                // Config is handed back as text, never written to disk; exact names only.
                if (e.name.startsWith("config/")) {
                    val name = e.name.removePrefix("config/")
                    if (name in CONFIG_FILES) {
                        readCapped(zip, CONFIG_MAX_BYTES)?.let { config[name] = String(it) }
                    }
                    continue
                }
                val target = File(filesDir, e.name).canonicalFile
                // Resolve first, then check: the real location must be inside saves/ or states/
                // ("saves/../system/x" resolves to system/ and is skipped), and be a file type we'd
                // have written ourselves.
                val root = ROOTS.firstOrNull {
                    target.path.startsWith(File(canonicalRoot, it).path + File.separator)
                } ?: continue
                if (!belongs(root, target.name)) continue
                target.parentFile?.mkdirs()
                val tmp = File(target.path + ".tmp")
                tmp.outputStream().use { bytes += zip.copyTo(it) }
                if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
                if (e.time > 0) target.setLastModified(e.time)
                count++
            }
        }
        return Summary(count, bytes, config)
    }
}
