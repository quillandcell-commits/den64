package com.quillandcell.den64.library

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import com.quillandcell.den64.data.AppDatabase
import com.quillandcell.den64.data.Game
import com.quillandcell.den64.rom.GameTitles
import com.quillandcell.den64.rom.RomLoader
import com.quillandcell.den64.rom.RomArchives
import java.io.File

/**
 * Turns a single game file (a SAF document URI) into a library entry. Used by "Open a single
 * file" and by launches from other apps (ES-DE, Daijisho, Beacon).
 */
class GameImporter(private val resolver: ContentResolver, private val db: AppDatabase, private val cacheDir: File) {

    sealed interface Result {
        /** [fromLibrary]: the same game was already in a library folder, so that entry is used. */
        data class Ok(val gameId: Long, val fromLibrary: Boolean) : Result
        data class NotAGame(val name: String) : Result
        data class Unreadable(val name: String) : Result
    }

    /**
     * @param preferLibraryCopy if the same cartridge (same CRC) is already in one of the player's
     *   library folders, use that entry (its settings, title, cover) instead of adding a second one.
     * An archive with several games adds them all and returns the first.
     */
    suspend fun import(uri: Uri, preferLibraryCopy: Boolean): Result {
        // Works only if the sender allowed it; otherwise access lasts while the game screen is open.
        runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val name = RomLoader.displayName(resolver, uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "game"
        val probes = try {
            RomArchives.probeAll(resolver, uri, name, cacheDir)
        } catch (e: SecurityException) {
            return Result.Unreadable(name)
        } catch (e: Exception) {
            emptyList()
        }
        if (probes.isEmpty()) return Result.NotAGame(name)

        val first = probes.first().header
        if (preferLibraryCopy) {
            db.games().byCrc(first.crc1, first.crc2).firstOrNull { it.folderId != null }?.let { return Result.Ok(it.id, true) }
        }
        val known = db.games().allForDocument(uri.toString())
        var firstId = -1L
        for (probe in probes) {
            val h = probe.header
            val id = known.firstOrNull { it.zipEntry == probe.zipEntry }?.id ?: db.games().upsert(
                Game(
                    folderId = null, documentUri = uri.toString(), zipEntry = probe.zipEntry, fileName = name,
                    fileSize = 0, fileLastModified = 0, container = probe.container, headerTitle = h.title,
                    gameCode = h.gameCode, regionCode = h.region.code.toString(), revision = h.revision,
                    crc1 = h.crc1, crc2 = h.crc2,
                    displayTitle = GameTitles.fromFileName(if (probes.size > 1) probe.zipEntry.substringAfterLast('/') else name, h.title),
                    addedAt = System.currentTimeMillis(),
                ),
            )
            if (firstId < 0) firstId = id
        }
        return Result.Ok(firstId, false)
    }
}
