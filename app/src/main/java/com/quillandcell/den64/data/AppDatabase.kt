package com.quillandcell.den64.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        LibraryFolder::class, Game::class, GameSettings::class, SaveStateSlot::class, ControllerProfile::class,
        Cheat::class,
    ],
    version = 3,
    exportSchema = true,
    // v2 (1.1): cheats table, games.auto_art_uri, game_settings.expansion_pak / button_map.
    // Only additions, so Room generates the migration; MigrationTest checks it on a device.
    // v3 (1.2): game_settings.orientation / screen_filter / hires_textures / fast_forward_speed /
    // auto_resume for per-game settings. Additions only again.
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun folders(): LibraryFolderDao
    abstract fun games(): GameDao
    abstract fun gameSettings(): GameSettingsDao
    abstract fun saveStates(): SaveStateDao
    abstract fun controllerProfiles(): ControllerProfileDao
    abstract fun cheats(): CheatDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "den64.db")
                // The library UI and the :emu process both open the database.
                .enableMultiInstanceInvalidation()
                .build()
    }
}
