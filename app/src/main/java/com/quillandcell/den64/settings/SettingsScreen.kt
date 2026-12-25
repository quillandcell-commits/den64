package com.quillandcell.den64.settings

import com.quillandcell.den64.R
import com.quillandcell.den64.den.DenFamily
import com.quillandcell.den64.ui.DenFamilyStyle
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import com.quillandcell.den64.ui.launchSafely
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quillandcell.den64.data.AppSettings
import com.quillandcell.den64.data.ScreenFilter
import com.quillandcell.den64.data.ScreenOrientation
import com.quillandcell.den64.data.TouchVisibility
import com.quillandcell.den64.emu.GraphicsPreset
import com.quillandcell.den64.library.LibraryViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: LibraryViewModel, onLicenses: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { AppSettings(context) }
    val state by vm.state.collectAsStateWithLifecycle()
    var preset by remember { mutableStateOf(settings.defaultPreset) }
    var touch by remember { mutableStateOf(settings.touchVisibility) }
    var haptics by remember { mutableStateOf(settings.haptics) }
    var rumble by remember { mutableStateOf(settings.rumble) }
    var fps by remember { mutableStateOf(settings.showFps) }
    var software by remember { mutableStateOf(settings.softwareRenderer) }
    var autoSave by remember { mutableStateOf(settings.autoSaveOnExit) }
    var autoResume by remember { mutableStateOf(settings.autoResume) }
    var ffSpeed by remember { mutableStateOf(settings.fastForwardSpeed) }
    var orientation by remember { mutableStateOf(settings.orientation) }
    var filter by remember { mutableStateOf(settings.screenFilter) }
    var hiRes by remember { mutableStateOf(settings.hiResTextures) }
    var coverFolder by remember { mutableStateOf(settings.coverFolderUri) }
    var autoBackup by remember { mutableStateOf(settings.autoBackupUri) }
    val textures by vm.textures.collectAsStateWithLifecycle()
    val downloadCovers by vm.downloadCovers.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refreshTextures() }
    val coverFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { coverFolder = it.toString(); vm.setCoverFolder(it) }
    }
    val autoBackupPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri?.let { autoBackup = it.toString(); vm.setAutoBackupFile(it) }
    }
    val textureFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { vm.importTextureFolder(it) }
    }
    val textureFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.importTextureFile(it) }
    }
    val backupWriter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri?.let { vm.exportBackup(it) }
    }
    val backupReader = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.importBackup(it) }
    }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.status.message) {
        state.status.message?.let { snackbar.showSnackbar(it); vm.consumeMessage() }
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { vm.addFolder(it) }
    }
    BackHandler(onBack = onBack)

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }, topBar = {
        TopAppBar(title = { Text("Settings") }, navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back") } })
    }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Header("Graphics")
                Text("Default for every game. Any game can have its own graphics, filter, orientation and more: long-press it → Game settings.",
                    style = MaterialTheme.typography.bodySmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GraphicsPreset.entries.forEach { p ->
                        FilterChip(selected = preset == p, onClick = { preset = p; settings.defaultPreset = p }, label = { Text(p.label) })
                    }
                }
                Text(preset.summary, style = MaterialTheme.typography.bodySmall)
                Text("Screen filter", style = MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScreenFilter.entries.forEach { f ->
                        FilterChip(selected = filter == f, onClick = { filter = f; settings.screenFilter = f }, label = { Text(f.label) })
                    }
                }
                Text("Game screen orientation", style = MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScreenOrientation.entries.forEach { o ->
                        FilterChip(selected = orientation == o, onClick = { orientation = o; settings.orientation = o }, label = { Text(o.label) })
                    }
                }
                Text("Portrait puts the picture at the top and the controls underneath, so your thumbs never cover the game.",
                    style = MaterialTheme.typography.bodySmall)
                Toggle("Show FPS counter", fps) { fps = it; settings.showFps = it }

                HorizontalDivider()
                Header("Texture packs")
                Text("High-resolution texture packs you already have (folders of PNGs, a .zip, or .hts/.htc files). " +
                    "They're copied into Den64 and used automatically by the matching game.",
                    style = MaterialTheme.typography.bodySmall)
                Toggle("Use texture packs", hiRes) { hiRes = it; settings.hiResTextures = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { textureFolderPicker.launchSafely(null, context) }, enabled = textures.importing == null) {
                        Text("Import folder…")
                    }
                    TextButton(onClick = { textureFilePicker.launchSafely(arrayOf("*/*"), context) }, enabled = textures.importing == null) {
                        Text("Import .zip / .hts…")
                    }
                }
                textures.importing?.let { Text("Importing $it…", style = MaterialTheme.typography.bodySmall) }
                textures.packs.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name)
                            Text("%.1f MB · %d files".format(p.bytes / 1_048_576.0, p.files), style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = { vm.deleteTexturePack(p.name) }) { Text("Delete") }
                    }
                }

                HorizontalDivider()
                Header("Cover pictures")
                Toggle("Download cover art", downloadCovers) { vm.setDownloadCovers(it) }
                Text("Fetches box art for games that don't have a picture yet, from the open libretro-thumbnails " +
                    "collection on GitHub. Only game names are sent, to fetch images. No accounts or tracking. " +
                    "Each cover downloads once and stays on your device.",
                    style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { vm.fetchCovers(force = true, report = true) }, enabled = downloadCovers) {
                        Text("Refresh covers")
                    }
                    TextButton(onClick = { vm.clearCoverCache() }) { Text("Clear cover cache") }
                }
                Text("Your own pictures always win. Pick a folder of cover pictures (for example ES-DE's downloaded_media/n64/covers): " +
                    "pictures named like a game file are used automatically; pictures next to your ROMs work too.",
                    style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { coverFolderPicker.launchSafely(null, context) }) {
                        Text(if (coverFolder == null) "Choose cover folder…" else "Change folder…")
                    }
                    if (coverFolder != null) TextButton(onClick = { coverFolder = null; vm.setCoverFolder(null) }) { Text("Remove") }
                }

                HorizontalDivider()
                Header("Controls")
                Text("On-screen controls", style = MaterialTheme.typography.titleSmall)
                TouchVisibility.entries.forEach { v ->
                    Row(Modifier.fillMaxWidth().selectable(
                            selected = touch == v, role = Role.RadioButton,
                            onClick = { touch = v; settings.touchVisibility = v },
                        ),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = touch == v, onClick = null)
                        Text(v.label)
                    }
                }
                Text("Tip: open the pause menu in a game (Back, the ≡ button, or Start + Select) to move " +
                    "and resize the on-screen buttons or tune a controller.", style = MaterialTheme.typography.bodySmall)
                Toggle("Vibrate on button press", haptics) { haptics = it; settings.haptics = it }
                Toggle("Rumble Pak vibration", rumble) { rumble = it; settings.rumble = it }

                HorizontalDivider()
                Header("Saves")
                Toggle("Auto-save when leaving a game", autoSave) { autoSave = it; settings.autoSaveOnExit = it }
                Toggle("Resume where I left off", autoResume) { autoResume = it; settings.autoResume = it }
                Text("When a game resumes you get a “Start fresh” button for a few seconds, and Reset is " +
                    "always in the pause menu, so a bad moment can never trap you.", style = MaterialTheme.typography.bodySmall)
                Text("Fast-forward speed", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2, 3, 4).forEach { s ->
                        FilterChip(selected = ffSpeed == s, onClick = { ffSpeed = s; settings.fastForwardSpeed = s }, label = { Text("$s×") })
                    }
                }
                Text("Backup", style = MaterialTheme.typography.titleSmall)
                Text("One .zip with every game save and save state (never your ROMs). Keep it on an SD card, " +
                    "Google Drive or your PC, and restore it on a new phone.", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        val date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
                        backupWriter.launchSafely("Den64-saves-$date.zip", context)
                    }) { Text("Back up saves…") }
                    TextButton(onClick = { backupReader.launchSafely(arrayOf("application/zip", "application/octet-stream"), context) }) {
                        Text("Restore…")
                    }
                }
                Text("Automatic backup", style = MaterialTheme.typography.titleSmall)
                Text("Den64 rewrites one backup file after each play session. Put it in a Google Drive (or other " +
                    "cloud) folder and that app keeps it synced: Den64 itself never goes online.",
                    style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { autoBackupPicker.launchSafely("Den64-auto-backup.zip", context) }) {
                        Text(if (autoBackup == null) "Turn on…" else "Change file…")
                    }
                    if (autoBackup != null) TextButton(onClick = { autoBackup = null; vm.setAutoBackupFile(null) }) { Text("Turn off") }
                }

                HorizontalDivider()
                Header("ROM folders")
                if (state.folders.isEmpty()) Text("No folders yet.", style = MaterialTheme.typography.bodySmall)
                state.folders.forEach { f ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(f.displayName, Modifier.weight(1f))
                        TextButton(onClick = { vm.removeFolder(f) }) { Text("Remove") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { folderPicker.launchSafely(null, context) }) { Text("Add folder…") }
                    TextButton(onClick = { vm.rescanAll() }) { Text("Rescan now") }
                }

                HorizontalDivider()
                Header("Diagnostics")
                Toggle("Software renderer (reference, very slow)", software) { software = it; settings.softwareRenderer = it }

                // "More from the Den": the other Den apps, just above About. Hidden in release builds
                // until one of them is on Google Play; debug builds show them all as previews.
                val denRows = remember(context) { DenFamily.settingsRows(context, DenFamilyStyle) }
                if (denRows.isNotEmpty()) {
                    HorizontalDivider()
                    Header("More from the Den")
                    AndroidView(
                        factory = { ctx ->
                            android.widget.LinearLayout(ctx).apply {
                                this.orientation = android.widget.LinearLayout.VERTICAL // "this.": Settings has its own `orientation`
                                denRows.forEach { addView(it) } // each row carries its own spacing
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                HorizontalDivider()
                Header("About")
                Text("Den64 · zero ads · no tracking · no accounts · plays offline", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = onLicenses) { Text("Open source licenses") }
            }
        }
    }
}

@Composable
private fun Header(text: String) = Text(text, style = MaterialTheme.typography.titleMedium)

@Composable
private fun Toggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    // One TalkBack element ("label, switch, on"), and the whole row is the touch target.
    Row(
        Modifier.fillMaxWidth().toggleable(value = value, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f))
        Switch(checked = value, onCheckedChange = null)
    }
}
