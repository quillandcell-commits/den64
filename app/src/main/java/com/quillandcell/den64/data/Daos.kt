package com.quillandcell.den64.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryFolderDao {
    @Query("SELECT * FROM library_folders ORDER BY display_name")
    fun observeAll(): Flow<List<LibraryFolder>>

    @Query("SELECT * FROM library_folders ORDER BY display_name")
    suspend fun observeAllOnce(): List<LibraryFolder>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(folder: LibraryFolder): Long

    @Query("UPDATE library_folders SET last_scan_at = :time WHERE id = :id")
    suspend fun markScanned(id: Long, time: Long)

    @Delete
    suspend fun delete(folder: LibraryFolder)
}

/** Max bind parameters per query: SQLite on older Android allows 999. */
const val SQL_CHUNK = 500

/**
 * Marks every game in [folderId] that is not in [seenIds] as missing. The diff happens in
 * Kotlin and the update runs in chunks, so folders with thousands of ROMs are fine.
 */
suspend fun GameDao.markMissing(folderId: Long, seenIds: Collection<Long>) {
    val seen = seenIds.toHashSet()
    inFolder(folderId).filter { !it.missing && it.id !in seen }.map { it.id }
        .chunked(SQL_CHUNK).forEach { markMissingIds(it) }
}

@Dao
interface GameDao {
    @Transaction
    @Query("SELECT * FROM games WHERE missing = 0 ORDER BY is_favorite DESC, display_title COLLATE NOCASE")
    fun observeLibrary(): Flow<List<GameWithSettings>>

    @Transaction
    @Query("SELECT * FROM games WHERE missing = 0 AND last_played_at IS NOT NULL ORDER BY last_played_at DESC LIMIT :limit")
    fun observeRecent(limit: Int = 10): Flow<List<GameWithSettings>>

    @Query("SELECT * FROM games WHERE id = :id")
    suspend fun get(id: Long): Game?

    @Query("SELECT * FROM games")
    suspend fun observeLibraryOnce(): List<Game>

    @Query("SELECT * FROM games WHERE folder_id = :folderId")
    suspend fun inFolder(folderId: Long): List<Game>

    @Query("SELECT * FROM games WHERE document_uri = :uri AND zip_entry = :zipEntry")
    suspend fun byLocation(uri: String, zipEntry: String = ""): Game?

    @Query("SELECT * FROM games WHERE document_uri = :uri LIMIT 1")
    suspend fun byDocument(uri: String): Game?

    /** Every game in one file (a .zip / .7z can hold several). */
    @Query("SELECT * FROM games WHERE document_uri = :uri")
    suspend fun allForDocument(uri: String): List<Game>

    /** Same cartridge (header CRC pair), files that are still there first. */
    @Query("SELECT * FROM games WHERE crc1 = :crc1 AND crc2 = :crc2 AND missing = 0 ORDER BY folder_id IS NULL")
    suspend fun byCrc(crc1: Long, crc2: Long): List<Game>

    @Query("UPDATE games SET custom_art_uri = :artUri WHERE id = :id")
    suspend fun setCustomArt(id: Long, artUri: String?)

    @Query("UPDATE games SET auto_art_uri = :artUri WHERE id = :id")
    suspend fun setAutoArt(id: Long, artUri: String?)

    @Query("UPDATE games SET auto_art_uri = NULL")
    suspend fun clearAutoArt()

    @Query("UPDATE games SET display_title = :title WHERE id = :id")
    suspend fun rename(id: Long, title: String)

    @Query("DELETE FROM games WHERE id = :id AND folder_id IS NULL")
    suspend fun forgetSingleFile(id: Long)

    @Upsert
    suspend fun upsert(game: Game): Long

    /** Callers pass at most [SQL_CHUNK] ids (SQLite's 999-parameter limit on older Android). */
    @Query("UPDATE games SET missing = 1 WHERE id IN (:ids)")
    suspend fun markMissingIds(ids: List<Long>)

    @Query("UPDATE games SET last_played_at = :time, play_time_seconds = play_time_seconds + :addSeconds WHERE id = :id")
    suspend fun recordPlay(id: Long, time: Long, addSeconds: Long)

    @Query("UPDATE games SET is_favorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: Long, favorite: Boolean)
}

@Dao
interface GameSettingsDao {
    @Query("SELECT * FROM game_settings WHERE game_id = :gameId")
    suspend fun get(gameId: Long): GameSettings?

    @Upsert
    suspend fun upsert(settings: GameSettings)
}

@Dao
interface SaveStateDao {
    @Query("SELECT * FROM save_states WHERE game_id = :gameId ORDER BY slot")
    fun observeForGame(gameId: Long): Flow<List<SaveStateSlot>>

    @Query("SELECT COUNT(*) FROM save_states WHERE game_id = :gameId AND slot BETWEEN 1 AND 9")
    suspend fun manualSlotCount(gameId: Long): Int

    @Query("SELECT * FROM save_states WHERE game_id = :gameId AND slot = :slot")
    suspend fun get(gameId: Long, slot: Int): SaveStateSlot?

    @Query("DELETE FROM save_states WHERE game_id = :gameId AND slot = :slot")
    suspend fun delete(gameId: Long, slot: Int)

    @Upsert
    suspend fun upsert(slot: SaveStateSlot)

    @Delete
    suspend fun delete(slot: SaveStateSlot)
}

@Dao
interface ControllerProfileDao {
    @Query("SELECT * FROM controller_profiles ORDER BY is_builtin DESC, name")
    fun observeAll(): Flow<List<ControllerProfile>>

    @Query("SELECT * FROM controller_profiles WHERE device_descriptor = :descriptor LIMIT 1")
    suspend fun forDevice(descriptor: String): ControllerProfile?

    @Query("SELECT * FROM controller_profiles WHERE is_builtin = 1 AND layout = :layout LIMIT 1")
    suspend fun builtIn(layout: ControllerLayout): ControllerProfile?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(profiles: List<ControllerProfile>)

    @Upsert
    suspend fun upsert(profile: ControllerProfile): Long
}

@Dao
interface CheatDao {
    @Query("SELECT * FROM cheats WHERE game_id = :gameId ORDER BY created_at")
    suspend fun forGame(gameId: Long): List<Cheat>

    @Upsert
    suspend fun upsert(cheat: Cheat): Long

    @Query("UPDATE cheats SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("DELETE FROM cheats WHERE id = :id")
    suspend fun delete(id: Long)
}

