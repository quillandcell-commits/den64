package com.quillandcell.den64.library

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import com.quillandcell.den64.data.AppDatabase
import com.quillandcell.den64.data.Game
import com.quillandcell.den64.data.LibraryFolder
import com.quillandcell.den64.data.markMissing
import com.quillandcell.den64.rom.GameTitles
import com.quillandcell.den64.rom.RomArchives
import com.quillandcell.den64.rom.RomPatcher
import com.quillandcell.den64.rom.RomPatches
import com.quillandcell.den64.rom.RomProbe
import java.io.File
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

data class ScanProgress(val folder: String, val filesChecked: Int, val gamesFound: Int)

data class ScanResult(val added: Int, val updated: Int, val missing: Int, val errors: Int)

/**
 * Walks a folder the player granted (OpenDocumentTree) and records every N64 ROM in Room
 * (plain files, and every game inside .zip / .7z archives), plus same-named .bps/.ips patches.
 * Uses DocumentsContract queries directly (much faster than DocumentFile for big folders)
 * and only reads 64 header bytes per ROM. Unchanged files (same size + timestamp) are
 * skipped entirely, so re-scans are near-instant.
 */
class LibraryScanner(
    private val resolver: ContentResolver,
    private val db: AppDatabase,
    private val cacheDir: File,
    private val filesDir: File,
) {

    private data class Doc(val uri: Uri, val docId: String, val name: String, val mime: String, val size: Long, val modified: Long)

    suspend fun scan(folder: LibraryFolder, onProgress: (ScanProgress) -> Unit): ScanResult {
        val tree = Uri.parse(folder.treeUri)
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        val seen = linkedSetOf<Long>()
        var checked = 0; var added = 0; var updated = 0; var errors = 0
        val games = db.games()

        val queue = ArrayDeque<Pair<String, Int>>().apply { add(rootId to 0) }
        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val (dirId, depth) = queue.removeFirst()
            val patchesHere = mutableListOf<Doc>()
            val romsHere = HashMap<String, MutableList<Long>>() // file base name -> game ids
            for (doc in children(tree, dirId)) {
                if (doc.mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    if (depth < MAX_DEPTH && !doc.name.startsWith(".")) queue.add(doc.docId to depth + 1)
                    continue
                }
                if (doc.name.substringAfterLast('.', "").lowercase() in RomPatcher.EXTENSIONS) {
                    patchesHere += doc
                    continue
                }
                if (!RomProbe.isCandidate(doc.name)) continue
                checked++
                val uri = doc.uri.toString()
                val known = games.allForDocument(uri)
                val baseName = doc.name.substringBeforeLast('.').lowercase()
                if (known.isNotEmpty() && known.all { it.fileSize == doc.size && it.fileLastModified == doc.modified }) {
                    for (existing in known) {
                        seen += existing.id
                        if (existing.missing || existing.folderId != folder.id) {
                            games.upsert(existing.copy(missing = false, folderId = folder.id))
                        }
                    }
                    romsHere.getOrPut(baseName) { mutableListOf() } += known.map { it.id }
                    onProgress(ScanProgress(folder.displayName, checked, seen.size))
                    continue
                }
                // A plain ROM is one game; a .zip / .7z can hold several (each becomes its own entry).
                val probes = runCatching { RomArchives.probeAll(resolver, doc.uri, doc.name, cacheDir) }
                    .getOrElse { errors++; emptyList() }
                if (probes.isEmpty()) continue
                val several = probes.size > 1
                for (probe in probes) {
                    val existing = known.firstOrNull { it.zipEntry == probe.zipEntry } ?: known.singleOrNull()?.takeIf { !several }
                    val h = probe.header
                    val titleSource = if (several) probe.zipEntry.substringAfterLast('/') else doc.name
                    val game = Game(
                        id = existing?.id ?: 0,
                        folderId = folder.id,
                        documentUri = uri,
                        zipEntry = probe.zipEntry,
                        fileName = doc.name,
                        fileSize = doc.size,
                        fileLastModified = doc.modified,
                        container = probe.container,
                        headerTitle = h.title,
                        gameCode = h.gameCode,
                        regionCode = h.region.code.toString(),
                        revision = h.revision,
                        crc1 = h.crc1,
                        crc2 = h.crc2,
                        // Keep everything the player set (title edits, favourites, art, play time).
                        displayTitle = existing?.displayTitle ?: GameTitles.fromFileName(titleSource, h.title),
                        customArtUri = existing?.customArtUri,
                        autoArtUri = existing?.autoArtUri,
                        isFavorite = existing?.isFavorite ?: false,
                        addedAt = existing?.addedAt ?: System.currentTimeMillis(),
                        lastPlayedAt = existing?.lastPlayedAt,
                        playTimeSeconds = existing?.playTimeSeconds ?: 0,
                        missing = false,
                    )
                    val id = games.upsert(game).let { if (existing != null) existing.id else it }
                    seen += id
                    romsHere.getOrPut(baseName) { mutableListOf() } += id
                    if (existing == null) added++ else updated++
                }
                onProgress(ScanProgress(folder.displayName, checked, seen.size))
            }
            // RetroArch-style soft patches: "Game.bps" next to "Game.z64" (or "Game.zip") is applied
            // to that game every time it starts. Copied in, so the folder can change later.
            for (patch in patchesHere) {
                val ids = romsHere[patch.name.substringBeforeLast('.').lowercase()] ?: continue
                for (gameId in ids) {
                    val stored = RomPatches.find(filesDir, gameId)
                    if (stored != null && stored.length() == patch.size && RomPatches.displayName(filesDir, gameId) == patch.name) continue
                    runCatching {
                        resolver.openInputStream(patch.uri)?.use { RomPatches.store(filesDir, gameId, patch.name, it) }
                    }
                }
            }
        }
        val before = games.inFolder(folder.id).count { !it.missing }
        games.markMissing(folder.id, seen)
        db.folders().markScanned(folder.id, System.currentTimeMillis())
        return ScanResult(added, updated, (before - seen.size).coerceAtLeast(0), errors)
    }

    private fun children(tree: Uri, parentId: String): List<Doc> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val out = mutableListOf<Doc>()
        runCatching {
            resolver.query(childrenUri, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    out += Doc(
                        uri = DocumentsContract.buildDocumentUriUsingTree(tree, id),
                        docId = id,
                        name = c.getString(1) ?: "",
                        mime = c.getString(2) ?: "",
                        size = if (c.isNull(3)) 0 else c.getLong(3),
                        modified = if (c.isNull(4)) 0 else c.getLong(4),
                    )
                }
            }
        }
        return out
    }

    companion object {
        const val MAX_DEPTH = 6
    }
}
