package com.quillandcell.den64.emu

import java.io.File

/**
 * Hi-res texture packs live where GLideN64 looks for them:
 * files/system/Mupen64plus/hires_texture/<pack folder>/... (folder packs, PNGs) and
 * files/system/Mupen64plus/hires_texture/<NAME>_HIRESTEXTURES.hts (packed .hts/.htc files).
 * Packs are the player's own files, imported from their storage; nothing is downloaded.
 */
object TexturePacks {
    fun root(filesDir: File) = File(filesDir, "system/Mupen64plus/hires_texture")

    /**
     * Where one entry of an imported pack goes, or null if it must be skipped: absolute paths,
     * "..", hidden/system junk (__MACOSX, .DS_Store, Thumbs.db) and anything that would land
     * outside the texture folder.
     */
    fun targetFor(root: File, relativePath: String): File? {
        val clean = relativePath.replace('\\', '/').trimStart('/')
        if (clean.isEmpty() || clean.endsWith("/")) return null
        val parts = clean.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." || it == "__MACOSX" || it.startsWith(".") }) return null
        if (parts.last().equals("Thumbs.db", ignoreCase = true)) return null
        val target = File(root, clean).canonicalFile
        val base = root.canonicalFile.path + File.separator
        return target.takeIf { it.path.startsWith(base) }
    }

    data class Pack(val name: String, val bytes: Long, val files: Int)

    /** Installed packs: each top-level folder or .hts/.htc file. */
    fun list(filesDir: File): List<Pack> =
        root(filesDir).listFiles().orEmpty().filter { !it.name.startsWith(".") }.map { f ->
            if (f.isDirectory) {
                val all = f.walkTopDown().filter { it.isFile }.toList()
                Pack(f.name, all.sumOf { it.length() }, all.size)
            } else {
                Pack(f.name, f.length(), 1)
            }
        }.sortedBy { it.name.lowercase() }

    fun delete(filesDir: File, name: String): Boolean {
        val f = targetFor(root(filesDir), name) ?: return false
        return f.deleteRecursively()
    }

    fun hasAny(filesDir: File): Boolean = root(filesDir).listFiles().orEmpty().any { !it.name.startsWith(".") }
}
