package com.quillandcell.den64.emu

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.format.DateUtils
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.quillandcell.den64.data.Cheat
import com.quillandcell.den64.data.ScreenFilter
import com.quillandcell.den64.data.ScreenOrientation
import com.quillandcell.den64.data.TouchVisibility
import com.quillandcell.den64.input.GamepadProfile
import com.quillandcell.den64.saves.SaveSlots
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A connected controller and the player (0-3) it plays as. */
data class ControllerInfo(val deviceId: Int, val name: String, val port: Int)

/** What the pause menu shows and changes. Owned by EmulationActivity. */
data class PauseMenuModel(
    val title: String,
    val preset: GraphicsPreset,
    val pak: PakType,
    val touchVisibility: TouchVisibility,
    /** Last controller used (null = touch only). */
    val padName: String?,
    val padProfile: GamepadProfile?,
    val fastForward: Int,
    val fastForwardSpeed: Int,
    val slots: List<SaveSlots.Info>,
    val hasQuickSave: Boolean,
    /** Pak follows the game's smart default ([autoPak]) rather than a player choice. */
    val pakIsAuto: Boolean = true,
    val autoPak: PakType = PakType.MEMORY,
    /** Player's resolution choice (null = the preset's own, [presetFactor]). */
    val upscale: Int? = null,
    val presetFactor: Int = 2,
    val widescreen: Boolean = false,
    /** Resolution/aspect differ from what the game was started with. */
    val needsRestart: Boolean = false,
    val softwareRenderer: Boolean = false,
    /** Remap screen open for the last-used controller; [capturing] = waiting for a press. */
    val remapping: Boolean = false,
    val capturing: N64Button? = null,
    /** What the remap screen edits: this game's own layout or the controller's. */
    val remapProfile: GamepadProfile? = null,
    val remapForGame: Boolean = false,
    val hasGameLayout: Boolean = false,
    val orientation: ScreenOrientation = ScreenOrientation.LANDSCAPE,
    val screenFilter: ScreenFilter = ScreenFilter.NONE,
    val cheatsOpen: Boolean = false,
    val cheats: List<Cheat> = emptyList(),
    val cheatsSupported: Boolean = true,
    val expansionPak: Boolean = true,
    val expansionIsAuto: Boolean = true,
    /** A Game Boy game is set up for this game (game sheet → Transfer Pak). */
    val transferReady: Boolean = false,
    val undoAvailable: Boolean = false,
    val controllers: List<ControllerInfo> = emptyList(),
    val gameVolume: Int = 100,
    val recoveryMinutes: Int = 5,
    /** How many settings this game has its own value for (Game settings). */
    val ownSettings: Int = 0,
)

interface PauseMenuActions {
    fun resume()
    fun reset()
    fun exit()
    fun quickSave()
    fun quickLoad()
    fun saveSlot(slot: Int)
    fun loadSlot(slot: Int)
    fun deleteSlot(slot: Int)
    fun setFastForward(speed: Int)
    fun setPreset(p: GraphicsPreset)
    /** null = smart default for this game. */
    fun setPak(p: PakType?)
    fun setUpscale(factor: Int?)
    fun setWidescreen(on: Boolean)
    fun restartToApply()
    fun openRemap()
    fun closeRemap()
    fun startCapture(button: N64Button)
    fun cancelCapture()
    fun clearBinding(button: N64Button)
    fun resetBindings()
    fun setRemapForGame(forGame: Boolean)
    fun clearGameLayout()
    fun setExpansionPak(on: Boolean?)
    fun setOrientation(o: ScreenOrientation)
    fun setScreenFilter(f: ScreenFilter)
    fun openCheats()
    fun closeCheats()
    /** @return an error message, or null if added. */
    fun addCheat(name: String, code: String): String?
    fun toggleCheat(id: Long, enabled: Boolean)
    fun deleteCheat(id: Long)
    fun undoLoad()
    fun setTouchVisibility(v: TouchVisibility)
    fun editTouchLayout()
    fun setPadProfile(p: GamepadProfile)
    fun setControllerPort(deviceId: Int, port: Int)
    fun setGameVolume(percent: Int)
    fun setRecoveryMinutes(minutes: Int)
    /** Opens this game's Game settings (the game stays paused). */
    fun openGameSettings()
}

/** Works with touch and with a controller (D-pad to move, A to select, B to resume). */
@Composable
fun PauseMenu(model: PauseMenuModel, actions: PauseMenuActions) {
    val resumeFocus = remember { FocusRequester() }
    var slotDialog by remember { mutableStateOf<Int?>(null) }
    // Back from the remap screen too: put controller focus on Resume again.
    LaunchedEffect(model.remapping) { if (!model.remapping) runCatching { resumeFocus.requestFocus() } }
    Box(
        Modifier.fillMaxSize().background(Color(0xB3000000))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { actions.resume() },
        contentAlignment = Alignment.Center,
    ) {
        Card(
            Modifier.safeDrawingPadding().padding(16.dp).widthIn(max = 640.dp)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { /* swallow */ },
        ) {
            val pad = model.padProfile
            if (model.remapping && pad != null) {
                RemapPanel(model.padName, model.remapProfile ?: pad, model.capturing, model.remapForGame, model.hasGameLayout, actions)
            } else if (model.cheatsOpen) {
                CheatPanel(model.cheats, model.cheatsSupported, actions)
            } else Column(
                Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Paused", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(model.title, style = MaterialTheme.typography.titleLarge)
                ChipRow {
                    Button(onClick = actions::resume, modifier = Modifier.focusRequester(resumeFocus)) { Text("Resume") }
                    FilledTonalButton(onClick = actions::quickSave) { Text("Quick save") }
                    FilledTonalButton(onClick = actions::quickLoad, enabled = model.hasQuickSave) { Text("Quick load") }
                    OutlinedButton(onClick = actions::reset) { Text("Reset") }
                    TextButton(onClick = actions::exit) { Text("Exit game") }
                }
                if (model.undoAvailable) {
                    OutlinedButton(onClick = actions::undoLoad) { Text("Undo last state load") }
                }
                Text(
                    "Controller shortcuts: Select + RB quick save · Select + LB quick load · Select + Y fast-forward",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Text("Fast-forward", style = MaterialTheme.typography.titleMedium)
                ChipRow {
                    listOf(1 to "Off", 2 to "2×", 3 to "3×", 4 to "4×").forEach { (s, l) ->
                        FilterChip(selected = model.fastForward == s, onClick = { actions.setFastForward(s) }, label = { Text(l) })
                    }
                }

                Text("Game volume ${model.gameVolume}%", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = model.gameVolume.toFloat(), onValueChange = { actions.setGameVolume(it.toInt()) },
                    valueRange = 0f..100f, steps = 19, modifier = Modifier.fillMaxWidth(),
                )

                HorizontalDivider()
                Text("Save states", style = MaterialTheme.typography.titleMedium)
                val byIndex = model.slots.associateBy { it.slot }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val recovery = if (byIndex.containsKey(SaveSlots.RECOVERY)) listOf(SaveSlots.RECOVERY) else emptyList()
                    items((listOf(SaveSlots.AUTO) + recovery + listOf(SaveSlots.QUICK) + SaveSlots.MANUAL).toList()) { slot ->
                        SlotTile(slot, byIndex[slot]) { slotDialog = slot }
                    }
                }

                Text("Crash recovery", style = MaterialTheme.typography.bodyMedium)
                ChipRow {
                    listOf(0 to "Off", 2 to "Every 2 min", 5 to "Every 5 min", 10 to "Every 10 min").forEach { (m, l) ->
                        FilterChip(selected = model.recoveryMinutes == m, onClick = { actions.setRecoveryMinutes(m) }, label = { Text(l) })
                    }
                }
                Text("Keeps a spare state while you play. If a game freezes or the app closes, load it from the Recovery slot.",
                    style = MaterialTheme.typography.bodySmall)

                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilledTonalButton(onClick = actions::openGameSettings) { Text("Game settings") }
                    Text(
                        com.quillandcell.den64.data.ownCountText(model.ownSettings) ?: "Same as all games",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text("Graphics", style = MaterialTheme.typography.titleMedium)
                if (model.softwareRenderer) {
                    Text("The software renderer is on (Settings), so these don't apply.",
                        style = MaterialTheme.typography.bodySmall)
                }
                ChipRow {
                    GraphicsPreset.entries.forEach { p ->
                        FilterChip(selected = model.preset == p, onClick = { actions.setPreset(p) }, label = { Text(p.label) })
                    }
                }
                Text("Resolution", style = MaterialTheme.typography.bodyMedium)
                ChipRow {
                    val presetLabel = if (model.presetFactor == 0) "Preset (fast)" else "Preset (${model.presetFactor}×)"
                    FilterChip(selected = model.upscale == null, onClick = { actions.setUpscale(null) }, label = { Text(presetLabel) })
                    listOf(1 to "1× native", 2 to "2×", 3 to "3×").forEach { (f, l) ->
                        FilterChip(selected = model.upscale == f, onClick = { actions.setUpscale(f) }, label = { Text(l) })
                    }
                }
                if (model.upscale == 3) {
                    Text("3× needs a recent high-end phone. Drop to 2× if the game slows down.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Widescreen 16:9")
                        Text("Shows more of the 3D world at the sides. Some games pop objects in at the edges or stretch menus.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = model.widescreen, onCheckedChange = actions::setWidescreen)
                }
                Text("Screen filter", style = MaterialTheme.typography.bodyMedium)
                ChipRow {
                    ScreenFilter.entries.forEach { f ->
                        FilterChip(selected = model.screenFilter == f, onClick = { actions.setScreenFilter(f) }, label = { Text(f.label) })
                    }
                }
                Text("Scanlines and CRT show when the picture is at least twice the console's height.",
                    style = MaterialTheme.typography.bodySmall)
                Text("Orientation", style = MaterialTheme.typography.bodyMedium)
                ChipRow {
                    ScreenOrientation.entries.forEach { o ->
                        FilterChip(selected = model.orientation == o, onClick = { actions.setOrientation(o) }, label = { Text(o.label) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Expansion Pak (8 MB)")
                        Text(
                            if (model.expansionIsAuto) "Automatic: on, except the few games that need it off."
                            else "Set for this game.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (!model.expansionIsAuto) TextButton(onClick = { actions.setExpansionPak(null) }) { Text("Auto") }
                    Switch(checked = model.expansionPak, onCheckedChange = { actions.setExpansionPak(it) })
                }
                if (model.needsRestart) {
                    FilledTonalButton(onClick = actions::restartToApply) { Text("Restart game to apply") }
                    Text("Your progress is kept: Den64 saves to the Auto slot and picks up right there.",
                        style = MaterialTheme.typography.bodySmall)
                } else {
                    Text("Preset, resolution and widescreen are saved for this game.", style = MaterialTheme.typography.bodySmall)
                }

                Text("Controller Pak (all players)", style = MaterialTheme.typography.titleMedium)
                ChipRow {
                    FilterChip(
                        selected = model.pakIsAuto, onClick = { actions.setPak(null) },
                        label = { Text("Auto (${model.autoPak.shortLabel})") },
                    )
                    (listOf(PakType.MEMORY, PakType.RUMBLE, PakType.NONE) + if (model.transferReady) listOf(PakType.TRANSFER) else emptyList()).forEach { p ->
                        FilterChip(selected = !model.pakIsAuto && model.pak == p, onClick = { actions.setPak(p) }, label = { Text(p.shortLabel) })
                    }
                }
                Text("Games check for a pak when they boot: choose “Reset” after switching.",
                    style = MaterialTheme.typography.bodySmall)

                HorizontalDivider()
                Text("Cheats", style = MaterialTheme.typography.titleMedium)
                val on = model.cheats.count { it.enabled }
                OutlinedButton(onClick = actions::openCheats) {
                    Text(if (model.cheats.isEmpty()) "Add cheat codes…" else "Cheats ($on of ${model.cheats.size} on)…")
                }

                HorizontalDivider()
                Text("On-screen controls", style = MaterialTheme.typography.titleMedium)
                ChipRow {
                    TouchVisibility.entries.forEach { v ->
                        FilterChip(
                            selected = model.touchVisibility == v, onClick = { actions.setTouchVisibility(v) },
                            label = { Text(v.label.substringBefore(" (")) },
                        )
                    }
                }
                OutlinedButton(onClick = actions::editTouchLayout) { Text("Edit on-screen buttons…") }
                Text("Move, resize or hide buttons, tune the stick, and turn on combo buttons (one touch = two buttons, e.g. Z+A).",
                    style = MaterialTheme.typography.bodySmall)

                if (model.controllers.isNotEmpty()) {
                    HorizontalDivider()
                    Text("Players", style = MaterialTheme.typography.titleMedium)
                    Text("Pick who each controller plays as. Den64 remembers it, even after a controller reconnects. " +
                        "The on-screen buttons always play as Player 1.",
                        style = MaterialTheme.typography.bodySmall)
                    for (c in model.controllers) {
                        Text(c.name, style = MaterialTheme.typography.bodyMedium)
                        ChipRow {
                            for (port in 0..3) {
                                FilterChip(
                                    selected = c.port == port, onClick = { actions.setControllerPort(c.deviceId, port) },
                                    label = { Text("Player ${port + 1}") },
                                )
                            }
                        }
                    }
                }

                if (pad != null) {
                    HorizontalDivider()
                    Text("Controller: ${model.padName ?: "gamepad"}", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = actions::openRemap) { Text("Remap buttons…") }
                    Text("Stick deadzone ${(pad.stickDeadzone * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
                    Slider(
                        value = pad.stickDeadzone, onValueChange = { actions.setPadProfile(pad.copy(stickDeadzone = it)) },
                        valueRange = 0f..0.4f, modifier = Modifier.fillMaxWidth(),
                    )
                    Text("Stick range ${(pad.stickRange * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
                    Text("Lower it if full tilt feels too twitchy; 85–95% is close to an original controller.",
                        style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = pad.stickRange, onValueChange = { actions.setPadProfile(pad.copy(stickRange = it)) },
                        valueRange = GamepadProfile.MIN_RANGE..1f, modifier = Modifier.fillMaxWidth(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Hold RB for C-buttons")
                            Text("RB + A/B/X/Y = C-down/right/left/up. R moves to RT.", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = pad.cButtonModifier, onCheckedChange = { actions.setPadProfile(pad.copy(cButtonModifier = it)) })
                    }
                }
            }
        }
    }

    slotDialog?.let { slot ->
        val info = model.slots.firstOrNull { it.slot == slot }
        AlertDialog(
            onDismissRequest = { slotDialog = null },
            title = { Text(SaveSlots.label(slot)) },
            text = {
                Text(
                    if (info == null) "Empty. Save the current moment here?"
                    else "Saved ${ago(info.savedAt)}." + when (slot) {
                        SaveSlots.AUTO -> " Written automatically when you leave the game."
                        SaveSlots.RECOVERY -> " Written automatically while you play, in case the game or app stops."
                        else -> ""
                    },
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (info != null) TextButton(onClick = { slotDialog = null; actions.loadSlot(slot) }) { Text("Load") }
                    if (slot != SaveSlots.AUTO && slot != SaveSlots.RECOVERY) {
                        TextButton(onClick = { slotDialog = null; actions.saveSlot(slot) }) { Text(if (info == null) "Save" else "Overwrite") }
                    }
                }
            },
            dismissButton = {
                Row {
                    if (info != null) TextButton(onClick = { slotDialog = null; actions.deleteSlot(slot) }) { Text("Delete") }
                    TextButton(onClick = { slotDialog = null }) { Text("Cancel") }
                }
            },
        )
    }
}

@Composable
private fun SlotTile(slot: Int, info: SaveSlots.Info?, onClick: () -> Unit) {
    val thumb by produceState<Bitmap?>(null, info?.thumb?.path, info?.savedAt) {
        value = info?.thumb?.let { f -> withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(f.path) }.getOrNull() } }
    }
    Column(
        Modifier.width(132.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)
            .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), RoundedCornerShape(10.dp))
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = thumb
            if (bmp != null) Image(bmp.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Text(if (info == null) "Empty" else "Saved", style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }
        Text(SaveSlots.label(slot), style = MaterialTheme.typography.labelLarge)
        Text(info?.let { ago(it.savedAt) } ?: "—", style = MaterialTheme.typography.bodySmall)
    }
}

private fun ago(time: Long): String =
    DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        content()
    }
}
