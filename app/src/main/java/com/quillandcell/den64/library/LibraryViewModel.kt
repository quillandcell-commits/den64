package com.quillandcell.den64.library

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.quillandcell.den64.Den64App
import com.quillandcell.den64.data.Game
import com.quillandcell.den64.data.GameSettings
import com.quillandcell.den64.data.GameWithSettings
import com.quillandcell.den64.data.LibraryFolder
import com.quillandcell.den64.emu.GraphicsPreset
import com.quillandcell.den64.data.AppSettings
import com.quillandcell.den64.data.ProfileRepository
import com.quillandcell.den64.input.TouchLayout
import com.quillandcell.den64.emu.PakType
import com.quillandcell.den64.emu.TexturePacks
import com.quillandcell.den64.emu.TransferPak
import java.io.File
import java.util.zip.ZipInputStream
import com.quillandcell.den64.rom.RomLoader
import com.quillandcell.den64.rom.RomPatches
import com.quillandcell.den64.saves.BackupArchive
import com.quillandcell.den64.data.crcKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class SortOrder(val label: String) {
    TITLE("A–Z"), RECENT("Recently played"), MOST_PLAYED("Most played"), ADDED("Recently added")
}

data class LibraryFilters(val query: String = "", val sort: SortOrder = SortOrder.TITLE, val favoritesOnly: Boolean = false)

data class LibraryStatus(val scanning: ScanProgress? = null, val message: String? = null)

/** Settings → Texture packs. [importing] = "name · n files" while a copy runs. */
data class TextureState(val packs: List<TexturePacks.Pack> = emptyList(), val importing: String? = null)

data class LibraryUiState(
    val games: List<GameWithSettings> = emptyList(),
    val recent: List<GameWithSettings> = emptyList(),
    val folders: List<LibraryFolder> = emptyList(),
    val totalGames: Int = 0,
    val filters: LibraryFilters = LibraryFilters(),
    val status: LibraryStatus = LibraryStatus(),
    val loaded: Boolean = false,
)

/** Library screen state: Room is the single source of truth; scans write to it. */
class LibraryViewModel(app: Application) : AndroidViewModel(app) {
    private val db = (app as Den64App).database
    private val resolver = app.contentResolver
    private val scanner = LibraryScanner(resolver, db, app.cacheDir, app.filesDir)
    private val scanLock = Mutex()

    private val files: File = app.filesDir
    private val settings = AppSettings(app)
    private val profiles = ProfileRepository(db)

    /** Settings → Texture packs. */
    val textures = MutableStateFlow(TextureState())
    /** Bumped whenever a Transfer Pak file changes, so the game sheet re-reads them. */
    val transferVersion = MutableStateFlow(0)

    private val filters = MutableStateFlow(
        LibraryFilters(sort = SortOrder.entries.firstOrNull { it.name == settings.librarySort } ?: SortOrder.TITLE)
    )

    /** Grid of cover tiles (false) or list (true); remembered. */
    val listView = MutableStateFlow(settings.libraryListView)
    /** The one-time "Download cover art?" question should be shown. */
    val askAboutCovers = MutableStateFlow(!settings.coverPromptAnswered)
    /** Settings → Cover art: download covers on/off. */
    val downloadCovers = MutableStateFlow(settings.downloadCovers)
    private val coverLock = Mutex()
    private var coverJob: Job? = null
    private val status = MutableStateFlow(LibraryStatus())

    val state: StateFlow<LibraryUiState> = combine(
        db.games().observeLibrary(),
        db.games().observeRecent(12),
        db.folders().observeAll(),
        filters,
        status,
    ) { all, recent, folders, f, st ->
        val q = f.query.trim()
        val filtered = all.asSequence()
            .filter { !f.favoritesOnly || it.game.isFavorite }
            .filter {
                q.isEmpty() || it.game.displayTitle.contains(q, true) || it.game.headerTitle.contains(q, true) ||
                    it.game.fileName.contains(q, true)
            }
            .let { seq ->
                when (f.sort) {
                    SortOrder.TITLE -> seq.sortedBy { it.game.displayTitle.lowercase() }
                    SortOrder.RECENT -> seq.sortedByDescending { it.game.lastPlayedAt ?: 0L }
                    SortOrder.MOST_PLAYED -> seq.sortedWith(compareByDescending<GameWithSettings> { it.game.playTimeSeconds }
                        .thenBy { it.game.displayTitle.lowercase() })
                    SortOrder.ADDED -> seq.sortedByDescending { it.game.addedAt }
                }
            }.toList()
        LibraryUiState(filtered, recent, folders, all.size, f, st, loaded = true)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    init {
        viewModelScope.launch(Dispatchers.IO) { settings.dropUrisWithoutPermission(resolver) }
        // Pick up new/removed files every time the library opens (unchanged files are skipped).
        rescanAll(quiet = true)
    }

    fun setQuery(q: String) = filters.update { it.copy(query = q) }
    fun setSort(s: SortOrder) { settings.librarySort = s.name; filters.update { it.copy(sort = s) } }
    fun setListView(list: Boolean) { settings.libraryListView = list; listView.value = list }

    // ------------------------------------------------------------ online covers
    /** Answer to the one-time question. */
    fun answerCoverPrompt(download: Boolean) {
        settings.coverPromptAnswered = true
        askAboutCovers.value = false
        setDownloadCovers(download)
    }

    fun setDownloadCovers(on: Boolean) {
        settings.coverPromptAnswered = true
        askAboutCovers.value = false
        settings.downloadCovers = on
        downloadCovers.value = on
        if (on) fetchCovers() else coverJob?.cancel()
    }

    /** Downloads covers for games without one, in the background. [force] retries earlier misses. */
    fun fetchCovers(force: Boolean = false, report: Boolean = false) {
        if (!settings.downloadCovers || !settings.coverPromptAnswered) return
        if (coverJob?.isActive == true && !force) return
        if (force) coverJob?.cancel()
        coverJob = viewModelScope.launch(Dispatchers.IO) {
            coverLock.withLock {
                if (!settings.downloadCovers) return@withLock
                val app = getApplication<Application>()
                if (report && !OnlineCovers.networkOk(app)) {
                    status.update { it.copy(message = "No connection right now. Covers will download next time you're online.") }
                    return@withLock
                }
                val n = OnlineCovers.downloadMissing(app, db.games().observeLibraryOnce(), force) { isActive && settings.downloadCovers }
                if (report && isActive) status.update {
                    it.copy(message = if (n == 0) "Covers are up to date" else "Downloaded $n cover${if (n == 1) "" else "s"}")
                }
            }
        }
    }

    fun clearCoverCache() = viewModelScope.launch(Dispatchers.IO) {
        coverJob?.cancel()
        val n = coverLock.withLock { OnlineCovers.clear(getApplication()) }
        status.update { it.copy(message = "Removed $n downloaded cover${if (n == 1) "" else "s"}") }
    }
    fun toggleFavoritesOnly() = filters.update { it.copy(favoritesOnly = !it.favoritesOnly) }
    fun consumeMessage() = status.update { it.copy(message = null) }
    fun showMessage(msg: String) = status.update { it.copy(message = msg) }

    fun addFolder(treeUri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        runCatching {
            resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val name = treeUri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')?.ifBlank { null } ?: "ROMs"
        val id = db.folders().insert(LibraryFolder(treeUri = treeUri.toString(), displayName = name, addedAt = System.currentTimeMillis()))
        val folder = if (id > 0) LibraryFolder(id, treeUri.toString(), name, System.currentTimeMillis())
        else db.folders().observeAllOnce().firstOrNull { it.treeUri == treeUri.toString() }
        folder?.let { scanFolders(listOf(it), quiet = false) }
    }

    fun rescanAll(quiet: Boolean = false) = viewModelScope.launch(Dispatchers.IO) {
        scanFolders(db.folders().observeAllOnce(), quiet)
    }

    private suspend fun scanFolders(folders: List<LibraryFolder>, quiet: Boolean) = scanLock.withLock {
        var added = 0; var missing = 0; var failed = 0
        for (folder in folders) {
            val result = runCatching {
                scanner.scan(folder) { p -> status.update { it.copy(scanning = p) } }
            }.getOrNull()
            if (result == null) failed++ else { added += result.added; missing += result.missing }
        }
        val msg = when {
            failed > 0 -> "Couldn't read $failed folder(s). Remove and add them again to re-grant access."
            quiet && added == 0 && missing == 0 -> null
            else -> buildString {
                append(if (added == 0) "No new games" else "Added $added game${if (added == 1) "" else "s"}")
                if (missing > 0) append(" · $missing no longer found")
            }
        }
        status.update { LibraryStatus(scanning = null, message = msg ?: it.message) }
        matchCovers()
        fetchCovers()
    }

    // ------------------------------------------------------------------ covers
    /** Player's cover folder: matched to games by file name (custom covers still win). */
    fun setCoverFolder(treeUri: Uri?) = viewModelScope.launch(Dispatchers.IO) {
        settings.coverFolderUri?.let { old ->
            runCatching { resolver.releasePersistableUriPermission(Uri.parse(old), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        if (treeUri != null) runCatching { resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        settings.coverFolderUri = treeUri?.toString()
        val n = matchCovers()
        status.update { it.copy(message = if (treeUri == null) "Cover folder removed" else "Found covers for $n game${if (n == 1) "" else "s"}") }
    }

    /**
     * Looks for pictures named like each game in the cover folder and next to the ROMs
     * (works with ES-DE's downloaded_media/n64/covers). @return games with a cover.
     */
    private suspend fun matchCovers(): Int {
        val trees = listOfNotNull(settings.coverFolderUri) + db.folders().observeAllOnce().map { it.treeUri }
        val images = trees.flatMap { t ->
            runCatching { SafTree.files(resolver, Uri.parse(t)).filter { CoverMatcher.isImage(it.name) }.toList() }.getOrDefault(emptyList())
        }.map { it.name to it.uri.toString() }
        val games = db.games().observeLibraryOnce()
        val matches = CoverMatcher.match(games.map { CoverMatcher.GameKey(it.id, it.fileName, it.displayTitle) }, images)
        for (g in games) {
            val want = matches[g.id]
            if (g.autoArtUri != want) db.games().setAutoArt(g.id, want)
        }
        return matches.size
    }

    // ------------------------------------------------------------------ automatic backup
    /** The file the automatic backup goes to (e.g. in a Google Drive folder), or null = off. */
    fun setAutoBackupFile(uri: Uri?) = viewModelScope.launch(Dispatchers.IO) {
        settings.autoBackupUri?.let { old ->
            runCatching {
                resolver.releasePersistableUriPermission(Uri.parse(old),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
        }
        if (uri != null) {
            runCatching {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
        }
        settings.autoBackupUri = uri?.toString()
        settings.lastAutoBackupAt = 0L
        if (uri != null) autoBackupIfDue(force = true) else status.update { it.copy(message = "Automatic backup is off") }
    }

    /** Called when the library comes back after a game: writes the backup if saves changed. */
    fun autoBackupIfDue(force: Boolean = false) = viewModelScope.launch(Dispatchers.IO) {
        val target = settings.autoBackupUri ?: return@launch
        val newest = listOf("saves", "states").flatMap { File(files, it).walkTopDown().filter { f -> f.isFile }.toList() }
            .maxOfOrNull { it.lastModified() } ?: 0L
        if (!force && newest <= settings.lastAutoBackupAt) return@launch
        val ok = runCatching {
            val titles = db.games().observeLibraryOnce().associate { it.crcKey to it.displayTitle }
            val config = backupConfig()
            resolver.openOutputStream(Uri.parse(target), "wt")?.use { BackupArchive.write(files, it, titles, config) }
                ?: error("can't open")
        }.isSuccess
        if (ok) settings.lastAutoBackupAt = System.currentTimeMillis()
        else status.update { it.copy(message = "Automatic backup failed: choose the backup file again in Settings.") }
        if (ok && force) status.update { it.copy(message = "Automatic backup is on") }
    }

    // ------------------------------------------------------------------ texture packs
    fun refreshTextures() = viewModelScope.launch(Dispatchers.IO) {
        textures.update { it.copy(packs = TexturePacks.list(files)) }
    }

    /** Copies a pack folder (e.g. "THE LEGEND OF ZELDA" with PNGs inside) into Den64. */
    fun importTextureFolder(treeUri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val root = TexturePacks.root(files).apply { mkdirs() }
        val packName = SafTree.displayName(resolver, treeUri)
        var count = 0
        val ok = runCatching {
            SafTree.files(resolver, treeUri, maxDepth = 8).forEach { e ->
                val target = TexturePacks.targetFor(root, "$packName/${e.relativePath}") ?: return@forEach
                target.parentFile?.mkdirs()
                resolver.openInputStream(e.uri)?.use { input -> target.outputStream().use { input.copyTo(it) } }
                if (++count % 25 == 0) textures.update { it.copy(importing = "$packName · $count files") }
            }
        }.isSuccess
        finishImport(packName, count, ok)
    }

    /** A pack as one .zip (folders inside are kept) or a single .hts / .htc file. */
    fun importTextureFile(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val root = TexturePacks.root(files).apply { mkdirs() }
        val name = RomLoader.displayName(resolver, uri) ?: "pack"
        var count = 0
        val ok = runCatching {
            when (name.substringAfterLast('.', "").lowercase()) {
                "zip" -> resolver.openInputStream(uri)?.use { raw ->
                    ZipInputStream(raw.buffered()).use { zip ->
                        while (true) {
                            val e = zip.nextEntry ?: break
                            if (e.isDirectory) continue
                            val target = TexturePacks.targetFor(root, e.name) ?: continue
                            target.parentFile?.mkdirs()
                            target.outputStream().use { zip.copyTo(it) }
                            if (++count % 25 == 0) textures.update { it.copy(importing = "$name · $count files") }
                        }
                    }
                }
                "hts", "htc" -> {
                    val target = TexturePacks.targetFor(root, name) ?: error("bad name")
                    resolver.openInputStream(uri)?.use { input -> target.outputStream().use { input.copyTo(it) } }
                    count = 1
                }
                else -> error("unsupported")
            }
        }.isSuccess && count > 0
        finishImport(name, count, ok)
    }

    private fun finishImport(name: String, count: Int, ok: Boolean) {
        textures.update { TextureState(packs = TexturePacks.list(files), importing = null) }
        status.update {
            it.copy(message = if (ok) "Imported $name ($count file${if (count == 1) "" else "s"}). Restart a game to use it."
            else "Couldn't import $name. Use a folder, a .zip, or an .hts/.htc file (extract .7z/.rar first).")
        }
    }

    fun deleteTexturePack(name: String) = viewModelScope.launch(Dispatchers.IO) {
        TexturePacks.delete(files, name)
        textures.update { it.copy(packs = TexturePacks.list(files)) }
    }

    // ------------------------------------------------------------------ ROM-hack patches
    fun setPatch(game: Game, uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val name = RomLoader.displayName(resolver, uri) ?: "patch"
        val ok = runCatching {
            resolver.openInputStream(uri)?.use { RomPatches.store(files, game.id, name, it) } ?: false
        }.getOrDefault(false)
        status.update {
            it.copy(message = if (ok) "Patch set: $name. It's applied every time the game starts."
            else "$name isn't a .bps or .ips patch. (.xdelta patches must be applied on a PC first.)")
        }
        transferVersion.update { it + 1 }
    }

    fun removePatch(game: Game) = viewModelScope.launch(Dispatchers.IO) {
        RomPatches.remove(files, game.id)
        transferVersion.update { it + 1 }
    }

    // ------------------------------------------------------------------ Transfer Pak
    fun setTransferRom(game: Game, uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val name = RomLoader.displayName(resolver, uri) ?: "game.gb"
        val size = runCatching {
            resolver.openFileDescriptor(uri, "r")?.use { it.statSize }
        }.getOrNull() ?: -1L
        if (!TransferPak.looksLikeGbRom(if (size < 0) 32_768 else size, name)) {
            status.update { it.copy(message = "$name doesn't look like a Game Boy game (.gb / .gbc).") }
            return@launch
        }
        val key = game.crcKey
        val ok = runCatching {
            TransferPak.dir(files, key).mkdirs()
            val tmp = File(TransferPak.gbRom(files, key).path + ".tmp")
            resolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } } ?: error("can't read")
            val dest = TransferPak.gbRom(files, key)
            if (!tmp.renameTo(dest)) { dest.delete(); check(tmp.renameTo(dest)) }
            TransferPak.gbName(files, key).writeText(name)
        }.isSuccess
        status.update { it.copy(message = if (ok) "Game Boy game set. Choose “Transfer Pak” for this game." else "Couldn't copy $name.") }
        if (ok) updateSettings(game.id) { it.copy(pakType = PakType.TRANSFER) }
        transferVersion.update { it + 1 }
    }

    fun setTransferSave(game: Game, uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val ok = runCatching {
            TransferPak.dir(files, game.crcKey).mkdirs()
            resolver.openInputStream(uri)?.use { input ->
                TransferPak.gbSave(files, game.crcKey).outputStream().use { input.copyTo(it) }
            } ?: error("can't read")
        }.isSuccess
        status.update { it.copy(message = if (ok) "Game Boy save imported" else "Couldn't read that save file") }
        transferVersion.update { it + 1 }
    }

    fun exportTransferSave(game: Game, uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val ok = runCatching {
            resolver.openOutputStream(uri, "wt")?.use { out ->
                TransferPak.gbSave(files, game.crcKey).inputStream().use { it.copyTo(out) }
            } ?: error("can't write")
        }.isSuccess
        status.update { it.copy(message = if (ok) "Game Boy save exported" else "Couldn't export the Game Boy save") }
    }

    fun removeTransfer(game: Game) = viewModelScope.launch(Dispatchers.IO) {
        TransferPak.gbRom(files, game.crcKey).delete()
        TransferPak.gbName(files, game.crcKey).delete()
        // The Game Boy save stays (in case the game is added again); export it first if needed.
        updateSettings(game.id) { if (it.pakType == PakType.TRANSFER) it.copy(pakType = null) else it }
        transferVersion.update { it + 1 }
    }

    fun removeFolder(folder: LibraryFolder) = viewModelScope.launch(Dispatchers.IO) {
        runCatching {
            resolver.releasePersistableUriPermission(Uri.parse(folder.treeUri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        db.folders().delete(folder) // cascades to its games, settings and save-state rows
    }

    /** "Open a single file": record it (no folder) and hand back its id for launching. */
    fun openSingleFile(uri: Uri, onReady: (Long) -> Unit) = viewModelScope.launch(Dispatchers.IO) {
        when (val r = GameImporter(resolver, db, getApplication<Application>().cacheDir).import(uri, preferLibraryCopy = false)) {
            is GameImporter.Result.Ok -> withContext(Dispatchers.Main) { onReady(r.gameId) }
            is GameImporter.Result.NotAGame ->
                status.update { it.copy(message = "${r.name} isn't a supported game file (.z64 / .v64 / .n64 / .zip / .7z)") }
            is GameImporter.Result.Unreadable ->
                status.update { it.copy(message = "Den64 isn't allowed to read ${r.name}. Pick it again.") }
        }
    }

    fun toggleFavorite(game: Game) = viewModelScope.launch(Dispatchers.IO) {
        db.games().setFavorite(game.id, !game.isFavorite)
    }

    fun rename(game: Game, title: String) = viewModelScope.launch(Dispatchers.IO) {
        title.trim().takeIf { it.isNotEmpty() }?.let { db.games().rename(game.id, it) }
    }

    /** Settings and on-screen layouts that travel in a backup (see BackupArchive.CONFIG_FILES). */
    private suspend fun backupConfig(): Map<String, String> = mapOf(
        "settings.txt" to BackupArchive.encodeSettings(settings.exportPortable()),
        "touch-landscape.txt" to profiles.touchLayout(portrait = false).encode(),
        "touch-portrait.txt" to profiles.touchLayout(portrait = true).encode(),
    )

    /** @return true if the backup carried any config (backups made before v1.1 don't). */
    private suspend fun applyBackupConfig(config: Map<String, String>): Boolean {
        config["settings.txt"]?.let { settings.importPortable(BackupArchive.decodeSettings(it)) }
        config["touch-landscape.txt"]?.let { profiles.saveTouchLayout(TouchLayout.decode(it), portrait = false) }
        config["touch-portrait.txt"]?.let {
            profiles.saveTouchLayout(TouchLayout.decode(it, TouchLayout.PORTRAIT_DEFAULT), portrait = true)
        }
        return config.isNotEmpty()
    }

    fun setCover(game: Game, uri: Uri?) = viewModelScope.launch(Dispatchers.IO) {
        if (uri != null) runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        db.games().setCustomArt(game.id, uri?.toString())
    }

    /** Writes all battery saves + save states into one .zip the player chose (SAF). */
    fun exportBackup(target: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val msg = runCatching {
            val titles = db.games().observeLibraryOnce().associate { it.crcKey to it.displayTitle }
            val config = backupConfig()
            val out = resolver.openOutputStream(target, "wt") ?: error("Can't write there")
            val summary = out.use { BackupArchive.write(getApplication<Application>().filesDir, it, titles, config) }
            "Backed up ${summary.files} file${if (summary.files == 1) "" else "s"} " +
                "(%.1f MB) plus your settings and button layouts".format(summary.bytes / 1_048_576.0)
        }.getOrElse { "Backup failed: ${it.message}" }
        status.update { it.copy(message = msg) }
    }

    /** Restores a backup made by [exportBackup]. Same-named saves are replaced. */
    fun importBackup(source: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val msg = runCatching {
            val input = resolver.openInputStream(source) ?: error("Can't open that file")
            val summary = input.use { BackupArchive.restore(it, getApplication<Application>().filesDir) }
            val withConfig = applyBackupConfig(summary.config)
            "Restored ${summary.files} save file${if (summary.files == 1) "" else "s"}" +
                if (withConfig) " plus settings and button layouts" else ""
        }.getOrElse { "Restore failed: ${it.message}" }
        status.update { it.copy(message = msg) }
    }

    fun setPreset(gameId: Long, preset: GraphicsPreset?) = updateSettings(gameId) { it.copy(graphicsPreset = preset) }
    fun setPak(gameId: Long, pak: PakType?) = updateSettings(gameId) { it.copy(pakType = pak) }
    fun setUpscale(gameId: Long, factor: Int?) = updateSettings(gameId) { it.copy(upscaleFactor = factor) }
    fun setWidescreen(gameId: Long, on: Boolean) = updateSettings(gameId) { it.copy(widescreen = on) }
    fun setExpansionPak(gameId: Long, on: Boolean?) = updateSettings(gameId) { it.copy(expansionPak = on) }

    /** Game settings sheet: saves this game's whole settings row. */
    fun saveGameSettings(settings: GameSettings) = viewModelScope.launch(Dispatchers.IO) {
        db.gameSettings().upsert(settings)
    }

    private fun updateSettings(gameId: Long, change: (GameSettings) -> GameSettings) =
        viewModelScope.launch(Dispatchers.IO) {
            val dao = db.gameSettings()
            dao.upsert(change(dao.get(gameId) ?: GameSettings(gameId)))
        }
}
