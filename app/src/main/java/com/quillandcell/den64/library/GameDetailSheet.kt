package com.quillandcell.den64.library

import android.net.Uri
import android.text.format.DateUtils
import com.quillandcell.den64.ui.launchSafely
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.quillandcell.den64.R
import com.quillandcell.den64.data.AppSettings
import com.quillandcell.den64.data.GameWithSettings
import com.quillandcell.den64.data.crcKey
import com.quillandcell.den64.emu.GameDb
import com.quillandcell.den64.emu.load
import com.quillandcell.den64.emu.GraphicsPreset
import com.quillandcell.den64.emu.PakType
import com.quillandcell.den64.emu.TransferPak
import com.quillandcell.den64.rom.RomPatches
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.quillandcell.den64.rom.RomRegion

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameDetailSheet(item: GameWithSettings, vm: LibraryViewModel, onPlay: () -> Unit, onDismiss: () -> Unit) {
    val game = item.game
    val settings = item.settings
    val context = LocalContext.current
    val appDefault = remember { AppSettings(context).defaultPreset }
    val info = remember(game.crc1, game.crc2) { GameDb.load(context)[game.crcKey] }
    val autoPak = info?.recommendedPak ?: PakType.MEMORY
    val transferVersion by vm.transferVersion.collectAsState()
    // Transfer Pak files for this game: (Game Boy game name or null, has a Game Boy save).
    val transfer by produceState<Pair<String?, Boolean>>(null to false, transferVersion, game.crcKey) {
        value = withContext(Dispatchers.IO) {
            val files = context.filesDir
            val name = if (TransferPak.isSetUp(files, game.crcKey)) {
                runCatching { TransferPak.gbName(files, game.crcKey).readText() }.getOrNull() ?: "Game Boy game"
            } else null
            name to TransferPak.gbSave(files, game.crcKey).isFile
        }
    }
    val patchName by produceState<String?>(null, transferVersion, game.id) {
        value = withContext(Dispatchers.IO) { RomPatches.displayName(context.filesDir, game.id) }
    }
    val patchPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { vm.setPatch(game, it) }
    }
    val gbRomPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { vm.setTransferRom(game, it) }
    }
    val gbSavePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { vm.setTransferSave(game, it) }
    }
    val gbSaveExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        uri?.let { vm.exportTransferSave(game, it) }
    }
    var renaming by remember { mutableStateOf(false) }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { vm.setCover(game, it) }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                GameCover(game, titleSize = 12, modifier = Modifier.width(132.dp).aspectRatio(4f / 3f))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(game.displayTitle, style = MaterialTheme.typography.titleLarge)
                    val region = RomRegion.fromCode(game.regionCode.firstOrNull() ?: '?')
                    Text(
                        listOfNotNull(
                            region.label.takeIf { region != RomRegion.UNKNOWN },
                            game.gameCode.ifBlank { null },
                            "rev ${game.revision}",
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(playedLine(game.lastPlayedAt, game.playTimeSeconds), style = MaterialTheme.typography.bodySmall)
                    info?.summary()?.takeIf { it.isNotEmpty() }?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onPlay, modifier = Modifier.weight(1f)) {
                    Icon(painterResource(R.drawable.ic_play), contentDescription = null)
                    Text("  Play")
                }
                TextButton(onClick = { vm.toggleFavorite(game) }) {
                    Icon(painterResource(if (game.isFavorite) R.drawable.ic_star else R.drawable.ic_star_border), contentDescription = null)
                    Text(if (game.isFavorite) " Favourite" else " Add to favourites")
                }
            }

            Section("Graphics", "Applies to this game only. “Default” follows Settings.") {
                Chips {
                    FilterChip(
                        selected = settings?.graphicsPreset == null,
                        onClick = { vm.setPreset(game.id, null) },
                        label = { Text("Default (${appDefault.label})") },
                    )
                    GraphicsPreset.entries.forEach { p ->
                        FilterChip(selected = settings?.graphicsPreset == p, onClick = { vm.setPreset(game.id, p) }, label = { Text(p.label) })
                    }
                }
                Text("Resolution", style = MaterialTheme.typography.bodyMedium)
                Chips {
                    val upscale = settings?.upscaleFactor
                    FilterChip(selected = upscale == null, onClick = { vm.setUpscale(game.id, null) }, label = { Text("From preset") })
                    listOf(1 to "1× native", 2 to "2×", 3 to "3×").forEach { (f, l) ->
                        FilterChip(selected = upscale == f, onClick = { vm.setUpscale(game.id, f) }, label = { Text(l) })
                    }
                }
                if (settings?.upscaleFactor == 3) {
                    Text("3× needs a recent high-end phone. Drop to 2× if the game slows down.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Widescreen 16:9")
                        Text("Shows more of the 3D world at the sides. Some games pop objects in at the edges or stretch menus.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = settings?.widescreen == true, onCheckedChange = { vm.setWidescreen(game.id, it) })
                }
            }

            Section(
                "Controller Pak",
                "The original controller holds one accessory. Memory Pak: some games save to it " +
                    "(they'll say “Controller Pak”). Rumble Pak: your phone or controller vibrates.",
            ) {
                Chips {
                    val chosen = settings?.pakType
                    FilterChip(selected = chosen == null, onClick = { vm.setPak(game.id, null) }, label = { Text("Auto (${autoPak.shortLabel})") })
                    PakType.entries.filter { it != PakType.TRANSFER || transfer.first != null }.forEach { p ->
                        FilterChip(selected = chosen == p, onClick = { vm.setPak(game.id, p) }, label = { Text(p.shortLabel) })
                    }
                }
                Text(
                    when {
                        info == null -> "Auto: this game isn't in Den64's list, so it gets a Memory Pak."
                        info.usesMemoryPak && !info.save.onCartridge ->
                            "Auto: this game saves to a Controller Pak, so it gets a Memory Pak."
                        info.usesMemoryPak ->
                            "Auto: Memory Pak, so the game's Controller Pak extras (ghosts, profiles) are kept. Pick Rumble Pak if you'd rather feel it."
                        autoPak == PakType.RUMBLE -> "Auto: this game saves on the cartridge and supports rumble, so it gets a Rumble Pak."
                        else -> "Auto: a Memory Pak (harmless if the game doesn't use it)."
                    },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Section("Expansion Pak (8 MB)", "Extra memory a few games need and many use for higher detail. Automatic turns it off only for the handful of games known to break with it.") {
                Chips {
                    val chosen = settings?.expansionPak
                    FilterChip(selected = chosen == null, onClick = { vm.setExpansionPak(game.id, null) },
                        label = { Text(if (info?.disableExtraMem == true) "Auto (off for this game)" else "Auto (on)") })
                    FilterChip(selected = chosen == true, onClick = { vm.setExpansionPak(game.id, true) }, label = { Text("On") })
                    FilterChip(selected = chosen == false, onClick = { vm.setExpansionPak(game.id, false) }, label = { Text("Off") })
                }
            }

            Section(
                "ROM hack / translation patch",
                "A .bps or .ips patch is applied each time the game starts; your file is never changed. " +
                    "A patch named like the game file and kept next to it is picked up automatically. " +
                    "Save states made without the patch won't load with it.",
            ) {
                Text(patchName?.let { "Patch: $it" } ?: "No patch", style = MaterialTheme.typography.bodyMedium)
                Chips {
                    TextButton(onClick = { patchPicker.launchSafely(arrayOf("*/*"), context) }) {
                        Text(if (patchName == null) "Choose patch…" else "Change…")
                    }
                    if (patchName != null) TextButton(onClick = { vm.removePatch(game) }) { Text("Remove") }
                }
            }

            if (info?.transferPak == true || transfer.first != null) {
                Section(
                    "Transfer Pak",
                    "Plug one of your own Game Boy games into player 1's controller (some games can read " +
                        "Game Boy saves). Den64 keeps a copy of the Game Boy game and its save for this game.",
                ) {
                    Text(transfer.first?.let { "Game Boy game: $it" } ?: "No Game Boy game set",
                        style = MaterialTheme.typography.bodyMedium)
                    Chips {
                        TextButton(onClick = { gbRomPicker.launchSafely(arrayOf("*/*"), context) }) {
                            Text(if (transfer.first == null) "Choose Game Boy game…" else "Change…")
                        }
                        if (transfer.first != null) TextButton(onClick = { vm.removeTransfer(game) }) { Text("Remove") }
                    }
                    Text(if (transfer.second) "Game Boy save: present" else "Game Boy save: none yet",
                        style = MaterialTheme.typography.bodyMedium)
                    Chips {
                        TextButton(onClick = { gbSavePicker.launchSafely(arrayOf("*/*"), context) }) { Text("Import save…") }
                        if (transfer.second) {
                            TextButton(onClick = {
                                gbSaveExporter.launchSafely("${transfer.first?.substringBeforeLast('.') ?: "gameboy"}.sav", context)
                            }) { Text("Export save…") }
                        }
                    }
                }
            }

            Section("Cover", "Use any picture from your device, e.g. a photo of your own cartridge. Settings → Cover pictures can also match a whole folder or download cover art automatically.") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { coverPicker.launchSafely(arrayOf("image/*"), context) }) { Text("Set cover…") }
                    if (game.customArtUri != null) TextButton(onClick = { vm.setCover(game, null) }) { Text("Reset cover") }
                    TextButton(onClick = { renaming = true }) { Text("Rename") }
                }
            }

            Section("File", null) {
                Text(
                    buildString {
                        append(game.fileName)
                        if (game.zipEntry.isNotEmpty()) append(" → ").append(game.zipEntry.substringAfterLast('/'))
                        append("\nHeader: ").append(game.headerTitle.ifBlank { "(none)" })
                        append("\nCRC: %08X-%08X".format(game.crc1, game.crc2))
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text("")
        }
    }

    if (renaming) {
        var text by remember { mutableStateOf(game.displayTitle) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename") },
            text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.rename(game, text); renaming = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Section(title: String, help: String?, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        help?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        content()
    }
}

@Composable
private fun Chips(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        content()
    }
}

private fun playedLine(lastPlayed: Long?, seconds: Long): String {
    if (lastPlayed == null) return "Not played yet"
    val ago = DateUtils.getRelativeTimeSpanString(lastPlayed, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val time = if (h > 0) "${h}h ${m}m" else "${m}m"
    return "Played $ago · $time total"
}
