package com.quillandcell.den64

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.quillandcell.den64.data.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A 1.0 install upgraded to the current version keeps its library: database v1 -> v2 -> v3 (AutoMigrations).
 *
 * Builds a real v1 database with plain SQLite (the exact v1 schema from
 * app/schemas/.../1.json, embedded below), then opens it with the current AppDatabase. Room runs
 * the migration and validates the result against the v2 schema, so a broken migration fails here.
 * (Doesn't use room-testing's MigrationTestHelper, whose schema reader clashed with the
 * kotlinx-serialization version on the test classpath.)
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dbName = "migration-test.db"

    @Before
    fun clean() { context.deleteDatabase(dbName) }

    @After
    fun tearDown() { context.deleteDatabase(dbName) }

    @Test
    fun v1ToV2KeepsGamesAndSettings() = runBlocking {
        val file = context.getDatabasePath(dbName).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            V1_SCHEMA.forEach { db.execSQL(it) }
            db.execSQL("INSERT INTO library_folders (id, tree_uri, display_name, added_at) VALUES (1, 'content://t', 'ROMs', 0)")
            db.execSQL(
                "INSERT INTO games (id, folder_id, document_uri, zip_entry, file_name, file_size, file_last_modified, " +
                    "container, header_title, game_code, region_code, revision, crc1, crc2, display_title, " +
                    "is_favorite, added_at, play_time_seconds, missing) VALUES (7, 1, 'content://g', '', 'g.z64', 1, 1, " +
                    "'Z64', 'T', 'NXXE', 'E', 0, 1, 2, 'My Game', 1, 0, 3600, 0)",
            )
            db.execSQL("INSERT INTO game_settings (game_id, pak_type, widescreen) VALUES (7, 'RUMBLE', 1)")
            db.version = 1
        }

        val room = androidx.room.Room.databaseBuilder(context, AppDatabase::class.java, dbName).build()
        try {
            val game = room.games().get(7)
            assertNotNull("game survived the upgrade", game)
            assertEquals("My Game", game!!.displayTitle)
            assertEquals(3600L, game.playTimeSeconds)
            assertNull(game.autoArtUri)
            val settings = room.gameSettings().get(7)
            assertEquals("RUMBLE", settings?.pakType?.name)
            assertEquals(true, settings?.widescreen)
            assertNull(settings?.expansionPak)
            assertNull(settings?.buttonMap)
            assertEquals(0, room.cheats().forGame(7).size)
            assertNull(settings?.orientation)
            assertNull(settings?.screenFilter)
            assertNull(settings?.fastForwardSpeed)
            assertNull(settings?.autoResume)
            assertNull(settings?.hiResTextures)
            assertEquals(3, room.openHelper.readableDatabase.version)
        } finally {
            room.close()
        }
    }

    private companion object {
        /** Exact v1 schema (app/schemas/com.quillandcell.den64.data.AppDatabase/1.json). */
        val V1_SCHEMA = listOf(
        "CREATE TABLE IF NOT EXISTS `library_folders` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `tree_uri` TEXT NOT NULL, `display_name` TEXT NOT NULL, `added_at` INTEGER NOT NULL, `last_scan_at` INTEGER)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_library_folders_tree_uri` ON `library_folders` (`tree_uri`)",
        "CREATE TABLE IF NOT EXISTS `games` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `folder_id` INTEGER, `document_uri` TEXT NOT NULL, `zip_entry` TEXT NOT NULL, `file_name` TEXT NOT NULL, `file_size` INTEGER NOT NULL, `file_last_modified` INTEGER NOT NULL, `container` TEXT NOT NULL, `header_title` TEXT NOT NULL, `game_code` TEXT NOT NULL, `region_code` TEXT NOT NULL, `revision` INTEGER NOT NULL, `crc1` INTEGER NOT NULL, `crc2` INTEGER NOT NULL, `display_title` TEXT NOT NULL, `custom_art_uri` TEXT, `is_favorite` INTEGER NOT NULL, `added_at` INTEGER NOT NULL, `last_played_at` INTEGER, `play_time_seconds` INTEGER NOT NULL, `missing` INTEGER NOT NULL, FOREIGN KEY(`folder_id`) REFERENCES `library_folders`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_games_document_uri_zip_entry` ON `games` (`document_uri`, `zip_entry`)",
        "CREATE INDEX IF NOT EXISTS `index_games_folder_id` ON `games` (`folder_id`)",
        "CREATE INDEX IF NOT EXISTS `index_games_crc1_crc2` ON `games` (`crc1`, `crc2`)",
        "CREATE INDEX IF NOT EXISTS `index_games_game_code` ON `games` (`game_code`)",
        "CREATE TABLE IF NOT EXISTS `game_settings` (`game_id` INTEGER NOT NULL, `graphics_preset` TEXT, `pak_type` TEXT, `upscale_factor` INTEGER, `widescreen` INTEGER, `controller_profile_id` INTEGER, `last_used_slot` INTEGER, PRIMARY KEY(`game_id`), FOREIGN KEY(`game_id`) REFERENCES `games`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`controller_profile_id`) REFERENCES `controller_profiles`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
        "CREATE INDEX IF NOT EXISTS `index_game_settings_controller_profile_id` ON `game_settings` (`controller_profile_id`)",
        "CREATE TABLE IF NOT EXISTS `save_states` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `game_id` INTEGER NOT NULL, `slot` INTEGER NOT NULL, `state_path` TEXT NOT NULL, `thumbnail_path` TEXT, `created_at` INTEGER NOT NULL, `core_version` TEXT NOT NULL, FOREIGN KEY(`game_id`) REFERENCES `games`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_save_states_game_id_slot` ON `save_states` (`game_id`, `slot`)",
        "CREATE TABLE IF NOT EXISTS `controller_profiles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `layout` TEXT NOT NULL, `is_builtin` INTEGER NOT NULL, `device_descriptor` TEXT, `mapping_json` TEXT NOT NULL, `stick_deadzone` REAL NOT NULL, `c_button_modifier` INTEGER NOT NULL, `touch_layout_json` TEXT)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_controller_profiles_name` ON `controller_profiles` (`name`)",
        "CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)",
        "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'd13004a4405183441d778e2fefe21488')",
        )
    }
}
