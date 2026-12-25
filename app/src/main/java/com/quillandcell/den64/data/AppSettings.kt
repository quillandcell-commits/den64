package com.quillandcell.den64.data

import android.content.Context
import androidx.core.content.edit
import com.quillandcell.den64.emu.GraphicsPreset
import com.quillandcell.den64.input.PortAssigner

enum class TouchVisibility(val label: String) {
    AUTO("Auto (hide while a controller is used)"),
    ALWAYS("Always show"),
    NEVER("Never show"),
}

/** How the game screen may rotate. */
enum class ScreenOrientation(val label: String) {
    LANDSCAPE("Landscape"),
    PORTRAIT("Portrait"),
    AUTO("Auto-rotate"),
}

/** Display filter drawn over the picture (never in save-state thumbnails). */
enum class ScreenFilter(val label: String, val nativeId: Int) {
    NONE("Off", 0),
    SCANLINES("Scanlines", 1),
    CRT("CRT", 2),
}

/**
 * App-wide preferences. Small and read at screen start, so plain SharedPreferences are
 * fine (the :emu process reads them fresh each launch).
 */
class AppSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("den64_settings", Context.MODE_PRIVATE)

    var defaultPreset: GraphicsPreset
        get() = enumOr(prefs.getString(KEY_PRESET, null), GraphicsPreset.HD_2X)
        set(v) = prefs.edit { putString(KEY_PRESET, v.name) }

    var touchVisibility: TouchVisibility
        get() = enumOr(prefs.getString(KEY_TOUCH, null), TouchVisibility.AUTO)
        set(v) = prefs.edit { putString(KEY_TOUCH, v.name) }

    var haptics: Boolean
        get() = prefs.getBoolean(KEY_HAPTICS, true)
        set(v) = prefs.edit { putBoolean(KEY_HAPTICS, v) }

    /** Vibrate the phone (or the controller, if it can) when a game drives the Rumble Pak. */
    var rumble: Boolean
        get() = prefs.getBoolean(KEY_RUMBLE, true)
        set(v) = prefs.edit { putBoolean(KEY_RUMBLE, v) }

    var showFps: Boolean
        get() = prefs.getBoolean(KEY_FPS, false)
        set(v) = prefs.edit { putBoolean(KEY_FPS, v) }

    /** Write the Auto slot when leaving a game (and when the app goes to the background). */
    var autoSaveOnExit: Boolean
        get() = prefs.getBoolean(KEY_AUTOSAVE, true)
        set(v) = prefs.edit { putBoolean(KEY_AUTOSAVE, v) }

    /** Continue from the Auto slot when a game starts (with a "Start fresh" escape hatch). */
    var autoResume: Boolean
        get() = prefs.getBoolean(KEY_AUTORESUME, true)
        set(v) = prefs.edit { putBoolean(KEY_AUTORESUME, v) }

    /** Speed used by the fast-forward toggle (2-4x). */
    var fastForwardSpeed: Int
        get() = prefs.getInt(KEY_FF, 2).coerceIn(2, 4)
        set(v) = prefs.edit { putInt(KEY_FF, v.coerceIn(2, 4)) }

    /** Diagnostics: reference software renderer (very slow). */
    var softwareRenderer: Boolean
        get() = prefs.getBoolean(KEY_SOFTWARE, false)
        set(v) = prefs.edit { putBoolean(KEY_SOFTWARE, v) }

    var orientation: ScreenOrientation
        get() = enumOr(prefs.getString(KEY_ORIENTATION, null), ScreenOrientation.LANDSCAPE)
        set(v) = prefs.edit { putString(KEY_ORIENTATION, v.name) }

    var screenFilter: ScreenFilter
        get() = enumOr(prefs.getString(KEY_FILTER, null), ScreenFilter.NONE)
        set(v) = prefs.edit { putString(KEY_FILTER, v.name) }

    /** Use imported hi-res texture packs (only matters for games that have one). */
    var hiResTextures: Boolean
        get() = prefs.getBoolean(KEY_HIRES, true)
        set(v) = prefs.edit { putBoolean(KEY_HIRES, v) }

    /** Folder of the player's own cover pictures (persisted tree URI), or null. */
    /** Download missing covers from libretro-thumbnails (only game names are sent). */
    var downloadCovers: Boolean
        get() = prefs.getBoolean(KEY_DOWNLOAD_COVERS, true)
        set(v) = prefs.edit { putBoolean(KEY_DOWNLOAD_COVERS, v) }

    /** The one-time "Download cover art?" question has been answered. */
    var coverPromptAnswered: Boolean
        get() = prefs.getBoolean(KEY_COVER_PROMPT, false)
        set(v) = prefs.edit { putBoolean(KEY_COVER_PROMPT, v) }

    /** Library shown as a list (true) or a grid of cover tiles (false). */
    var libraryListView: Boolean
        get() = prefs.getBoolean(KEY_LIST_VIEW, false)
        set(v) = prefs.edit { putBoolean(KEY_LIST_VIEW, v) }

    /** Library sort order (SortOrder name). */
    var librarySort: String?
        get() = prefs.getString(KEY_SORT, null)
        set(v) = prefs.edit { putString(KEY_SORT, v) }

    /** The "Enjoying Den64?" rating card was answered (rated or "No thanks"): never shown again. */
    var rateCardDone: Boolean
        get() = prefs.getBoolean(KEY_RATE_DONE, false)
        set(v) = prefs.edit { putBoolean(KEY_RATE_DONE, v) }

    /** "Later" on the rating card: total play time (seconds) before it may show again. */
    var rateCardAfterSeconds: Long
        get() = prefs.getLong(KEY_RATE_AFTER, RATE_FIRST_AFTER_SECONDS)
        set(v) = prefs.edit { putLong(KEY_RATE_AFTER, v) }

    var coverFolderUri: String?
        get() = prefs.getString(KEY_COVER_FOLDER, null)
        set(v) = prefs.edit { putString(KEY_COVER_FOLDER, v) }

    /** File the automatic backup is written to (persisted document URI), or null = off. */
    var autoBackupUri: String?
        get() = prefs.getString(KEY_AUTO_BACKUP, null)
        set(v) = prefs.edit { putString(KEY_AUTO_BACKUP, v) }

    var lastAutoBackupAt: Long
        get() = prefs.getLong(KEY_AUTO_BACKUP_AT, 0L)
        set(v) = prefs.edit { putLong(KEY_AUTO_BACKUP_AT, v) }

    /** Game volume, 0-100 %, on top of the phone's media volume. */
    var gameVolume: Int
        get() = prefs.getInt(KEY_VOLUME, 100).coerceIn(0, 100)
        set(v) = prefs.edit { putInt(KEY_VOLUME, v.coerceIn(0, 100)) }

    /** Which player each controller is ("descriptor=port|..."), so the order survives reconnects. */
    var controllerPorts: Map<String, Int>
        get() = PortAssigner.decode(prefs.getString(KEY_PORTS, null))
        set(v) = prefs.edit { putString(KEY_PORTS, PortAssigner.encode(v)) }

    /** Crash insurance: write a rolling recovery state every N minutes while playing (0 = off). */
    var recoveryMinutes: Int
        get() = prefs.getInt(KEY_RECOVERY, 5).let { if (it in RECOVERY_CHOICES) it else 5 }
        set(v) = prefs.edit { putInt(KEY_RECOVERY, if (v in RECOVERY_CHOICES) v else 5) }

    /**
     * Settings that mean the same thing on another phone, for Den64's backup .zip. Folder and
     * file choices are left out: their access permission can't move between devices.
     */
    fun exportPortable(): Map<String, String> =
        prefs.all.filterKeys { it in PORTABLE_KEYS }.mapValues { (_, v) -> "${typeTag(v)}:$v" }

    /** Applies [exportPortable] output; unknown keys and malformed values are ignored. */
    fun importPortable(values: Map<String, String>) = prefs.edit {
        for ((k, tagged) in values) {
            if (k !in PORTABLE_KEYS) continue
            val (tag, raw) = tagged.split(':', limit = 2).takeIf { it.size == 2 } ?: continue
            when (tag) {
                "b" -> raw.toBooleanStrictOrNull()?.let { putBoolean(k, it) }
                "i" -> raw.toIntOrNull()?.let { putInt(k, it) }
                "l" -> raw.toLongOrNull()?.let { putLong(k, it) }
                "f" -> raw.toFloatOrNull()?.let { putFloat(k, it) }
                "s" -> putString(k, raw)
            }
        }
    }

    /**
     * After Android restores this app's settings on a new phone, the saved folder/file choices
     * arrive without their access grant. Forget those so the player is simply asked again.
     */
    fun dropUrisWithoutPermission(resolver: android.content.ContentResolver) {
        val granted = resolver.persistedUriPermissions.map { it.uri.toString() }.toSet()
        if (coverFolderUri?.let { it !in granted } == true) coverFolderUri = null
        if (autoBackupUri?.let { it !in granted } == true) autoBackupUri = null
    }

    private fun typeTag(v: Any?) = when (v) {
        is Boolean -> "b"; is Int -> "i"; is Long -> "l"; is Float -> "f"; else -> "s"
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        name?.let { n -> enumValues<T>().firstOrNull { it.name == n } } ?: default

    companion object {
        private const val KEY_PRESET = "default_preset"
        private const val KEY_TOUCH = "touch_visibility"
        private const val KEY_HAPTICS = "haptics"
        private const val KEY_RUMBLE = "rumble"
        private const val KEY_FPS = "show_fps"
        private const val KEY_SOFTWARE = "software_renderer"
        private const val KEY_AUTOSAVE = "auto_save_on_exit"
        private const val KEY_AUTORESUME = "auto_resume"
        private const val KEY_FF = "fast_forward_speed"
        private const val KEY_ORIENTATION = "orientation"
        private const val KEY_FILTER = "screen_filter"
        private const val KEY_HIRES = "hires_textures"
        private const val KEY_COVER_FOLDER = "cover_folder_uri"
        private const val KEY_DOWNLOAD_COVERS = "download_covers"
        private const val KEY_COVER_PROMPT = "cover_prompt_answered"
        private const val KEY_LIST_VIEW = "library_list_view"
        private const val KEY_SORT = "library_sort"
        private const val KEY_AUTO_BACKUP = "auto_backup_uri"
        private const val KEY_AUTO_BACKUP_AT = "auto_backup_at"
        private const val KEY_VOLUME = "game_volume"
        private const val KEY_PORTS = "controller_ports"
        private const val KEY_RECOVERY = "recovery_minutes"
        private const val KEY_RATE_DONE = "rate_card_done"
        private const val KEY_RATE_AFTER = "rate_card_after_seconds"

        /** The rating card first shows after 30 minutes of play in total; "Later" waits 3 more hours. */
        const val RATE_FIRST_AFTER_SECONDS = 30L * 60
        const val RATE_LATER_SECONDS = 3L * 60 * 60

        val RECOVERY_CHOICES = listOf(0, 2, 5, 10)

        /** Everything except device-bound folder/file permissions and backup bookkeeping. */
        private val PORTABLE_KEYS = setOf(
            KEY_PRESET, KEY_TOUCH, KEY_HAPTICS, KEY_RUMBLE, KEY_FPS, KEY_SOFTWARE, KEY_AUTOSAVE,
            KEY_AUTORESUME, KEY_FF, KEY_ORIENTATION, KEY_FILTER, KEY_HIRES, KEY_VOLUME, KEY_RECOVERY,
        )
    }
}
