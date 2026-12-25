package com.quillandcell.den64.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.quillandcell.den64.emu.GraphicsPreset
import com.quillandcell.den64.emu.PakType
import com.quillandcell.den64.rom.RomContainer

/** A folder the player granted with OpenDocumentTree (persisted URI permission). */
@Entity(tableName = "library_folders", indices = [Index(value = ["tree_uri"], unique = true)])
data class LibraryFolder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "tree_uri") val treeUri: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "added_at") val addedAt: Long,
    @ColumnInfo(name = "last_scan_at") val lastScanAt: Long? = null,
)

/**
 * One ROM file in the player's own storage. We store where it is and what its header
 * says, never the ROM itself. Box art is a picture the player chooses, or one downloaded on request.
 */
@Entity(
    tableName = "games",
    foreignKeys = [ForeignKey(
        entity = LibraryFolder::class, parentColumns = ["id"], childColumns = ["folder_id"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [
        Index(value = ["document_uri", "zip_entry"], unique = true),
        Index(value = ["folder_id"]),
        Index(value = ["crc1", "crc2"]),
        Index(value = ["game_code"]),
    ],
)
data class Game(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "folder_id") val folderId: Long?,             // null = opened as a single file
    @ColumnInfo(name = "document_uri") val documentUri: String,
    @ColumnInfo(name = "zip_entry") val zipEntry: String = "",          // "" when not zipped
    @ColumnInfo(name = "file_name") val fileName: String,
    @ColumnInfo(name = "file_size") val fileSize: Long,
    @ColumnInfo(name = "file_last_modified") val fileLastModified: Long,
    val container: RomContainer,
    // --- header (parsed by RomHeaderParser) ---
    @ColumnInfo(name = "header_title") val headerTitle: String,
    @ColumnInfo(name = "game_code") val gameCode: String,
    @ColumnInfo(name = "region_code") val regionCode: String,
    val revision: Int,
    val crc1: Long,
    val crc2: Long,
    // --- player-facing ---
    @ColumnInfo(name = "display_title") val displayTitle: String,
    @ColumnInfo(name = "custom_art_uri") val customArtUri: String? = null,
    /** Cover found automatically in the player's own cover folder (custom art still wins). v2. */
    @ColumnInfo(name = "auto_art_uri") val autoArtUri: String? = null,
    @ColumnInfo(name = "is_favorite") val isFavorite: Boolean = false,
    @ColumnInfo(name = "added_at") val addedAt: Long,
    @ColumnInfo(name = "last_played_at") val lastPlayedAt: Long? = null,
    @ColumnInfo(name = "play_time_seconds") val playTimeSeconds: Long = 0,
    @ColumnInfo(name = "missing") val missing: Boolean = false,          // file vanished on last scan
)

/** Same key the emulator uses for battery saves and save-state folders. */
val Game.crcKey: String get() = "%08X-%08X".format(crc1, crc2)

/**
 * Per-game overrides. A row exists only when the player (or the built-in per-game
 * defaults table, Phase 4) changed something; otherwise app-wide defaults apply.
 */
@Entity(
    tableName = "game_settings",
    foreignKeys = [
        ForeignKey(entity = Game::class, parentColumns = ["id"], childColumns = ["game_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = ControllerProfile::class, parentColumns = ["id"], childColumns = ["controller_profile_id"],
            onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("controller_profile_id")],
)
data class GameSettings(
    @PrimaryKey @ColumnInfo(name = "game_id") val gameId: Long,
    @ColumnInfo(name = "graphics_preset") val graphicsPreset: GraphicsPreset? = null,
    @ColumnInfo(name = "pak_type") val pakType: PakType? = null,
    @ColumnInfo(name = "upscale_factor") val upscaleFactor: Int? = null,        // 1..3
    @ColumnInfo(name = "widescreen") val widescreen: Boolean? = null,           
    @ColumnInfo(name = "controller_profile_id") val controllerProfileId: Long? = null,
    @ColumnInfo(name = "last_used_slot") val lastUsedSlot: Int? = null,
    /** 8 MB Expansion Pak: null = automatic (on, except games known to need it off). v2. */
    @ColumnInfo(name = "expansion_pak") val expansionPak: Boolean? = null,
    /** Button layout for this game only (GamepadProfile.encodeButtons), else per controller. v2. */
    @ColumnInfo(name = "button_map") val buttonMap: String? = null,
    // v3 (1.2), "Game settings": this game's own value, or null = same as all games (Settings).
    @ColumnInfo(name = "orientation") val orientation: ScreenOrientation? = null,
    @ColumnInfo(name = "screen_filter") val screenFilter: ScreenFilter? = null,
    @ColumnInfo(name = "hires_textures") val hiResTextures: Boolean? = null,
    @ColumnInfo(name = "fast_forward_speed") val fastForwardSpeed: Int? = null,
    @ColumnInfo(name = "auto_resume") val autoResume: Boolean? = null,
)

/** A cheat code for one game (GameShark format, one "XXXXXXXX YYYY" per line). v2. */
@Entity(
    tableName = "cheats",
    foreignKeys = [ForeignKey(entity = Game::class, parentColumns = ["id"], childColumns = ["game_id"],
        onDelete = ForeignKey.CASCADE)],
    indices = [Index("game_id")],
)
data class Cheat(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "game_id") val gameId: Long,
    val name: String,
    val code: String,
    val enabled: Boolean = false,
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
)

/** Save-state slot. slot 0 = auto-save on exit; 1..n = manual slots (unlimited). */
@Entity(
    tableName = "save_states",
    foreignKeys = [ForeignKey(entity = Game::class, parentColumns = ["id"], childColumns = ["game_id"],
        onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["game_id", "slot"], unique = true)],
)
data class SaveStateSlot(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "game_id") val gameId: Long,
    val slot: Int,
    @ColumnInfo(name = "state_path") val statePath: String,          // app-private files/states/...
    @ColumnInfo(name = "thumbnail_path") val thumbnailPath: String?, // PNG captured from the frame
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "core_version") val coreVersion: String,      // states are core-version specific
)

enum class ControllerLayout { MODERN_GAMEPAD, SMART_TOUCH, CUSTOM, SMART_TOUCH_PORTRAIT }

/**
 * A controller layout. Built-in rows (Modern Gamepad, Smart Touch) are seeded on first run;
 * custom profiles store their button map as JSON so the schema stays stable.
 */
@Entity(tableName = "controller_profiles", indices = [Index(value = ["name"], unique = true)])
data class ControllerProfile(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val layout: ControllerLayout,
    @ColumnInfo(name = "is_builtin") val isBuiltIn: Boolean,
    @ColumnInfo(name = "device_descriptor") val deviceDescriptor: String? = null, // InputDevice.descriptor
    @ColumnInfo(name = "mapping_json") val mappingJson: String = "{}",
    @ColumnInfo(name = "stick_deadzone") val stickDeadzone: Float = 0.15f,
    @ColumnInfo(name = "c_button_modifier") val cButtonModifier: Boolean = false, // R1 + face = C-buttons
    @ColumnInfo(name = "touch_layout_json") val touchLayoutJson: String? = null,  // positions/scales
)

data class GameWithSettings(
    @Embedded val game: Game,
    @Relation(parentColumn = "id", entityColumn = "game_id") val settings: GameSettings?,
)
