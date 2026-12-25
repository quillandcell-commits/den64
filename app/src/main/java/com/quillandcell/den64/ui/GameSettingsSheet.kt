package com.quillandcell.den64.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.quillandcell.den64.data.AppSettings
import com.quillandcell.den64.data.GameSettings
import com.quillandcell.den64.data.ScreenFilter
import com.quillandcell.den64.data.ScreenOrientation
import com.quillandcell.den64.data.clearOwn
import com.quillandcell.den64.data.ownCount
import com.quillandcell.den64.data.presetFor
import com.quillandcell.den64.emu.GraphicsPreset

private class Choice(val label: String, val value: Any)

/** One row: [own] is this game's value (null = same as all games, shown as [globalLabel]). */
private class Item(
    val title: String,
    val own: Any?,
    val globalLabel: String,
    val choices: List<Choice>,
    val set: (GameSettings, Any?) -> GameSettings,
) {
    val ownLabel: String? get() = own?.let { v -> choices.firstOrNull { it.value == v }?.label }
}

private fun onOff(v: Boolean) = if (v) "On" else "Off"
private fun factorLabel(f: Int) = if (f == 0) "Performance" else "$f×"

/**
 * "Game settings": one game's own screen, graphics and play choices. Each starts as
 * "Same as all games" and only the ones the player changes override Settings.
 * [onChange] gets the whole updated row; the caller saves it (and applies it, in a running game).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameSettingsSheet(
    gameTitle: String,
    own: GameSettings,
    all: AppSettings,
    onChange: (GameSettings) -> Unit,
    onDismiss: () -> Unit,
    /** Shown under the title, e.g. that resolution changes restart the game. */
    note: String? = null,
) {
    var picking by remember { mutableStateOf<String?>(null) }
    val effectivePreset = all.presetFor(own)

    val sections: List<Pair<String, List<Item>>> = listOf(
        "Screen" to listOf(
            Item("Screen orientation", own.orientation, all.orientation.label,
                ScreenOrientation.entries.map { Choice(it.label, it) }) { g, v -> g.copy(orientation = v as ScreenOrientation?) },
            Item("Screen filter", own.screenFilter, all.screenFilter.label,
                ScreenFilter.entries.map { Choice(it.label, it) }) { g, v -> g.copy(screenFilter = v as ScreenFilter?) },
            Item("Aspect ratio", own.widescreen, "Standard 4:3",
                listOf(Choice("Standard 4:3", false), Choice("Widescreen 16:9", true))) { g, v -> g.copy(widescreen = v as Boolean?) },
        ),
        "Graphics" to listOf(
            Item("Graphics preset", own.graphicsPreset, all.defaultPreset.label,
                GraphicsPreset.entries.map { Choice(it.label, it) }) { g, v -> g.copy(graphicsPreset = v as GraphicsPreset?) },
            Item("Resolution", own.upscaleFactor, "From preset (${factorLabel(effectivePreset.renderFactor(null))})",
                listOf(Choice("1× native", 1), Choice("2×", 2), Choice("3×", 3))) { g, v -> g.copy(upscaleFactor = v as Int?) },
            Item("Hi-res texture packs", own.hiResTextures, onOff(all.hiResTextures),
                listOf(Choice("On", true), Choice("Off", false))) { g, v -> g.copy(hiResTextures = v as Boolean?) },
        ),
        "Play" to listOf(
            Item("Fast-forward speed", own.fastForwardSpeed, "${all.fastForwardSpeed}×",
                listOf(2, 3, 4).map { Choice("$it×", it) }) { g, v -> g.copy(fastForwardSpeed = v as Int?) },
            Item("Resume where you left off", own.autoResume, onOff(all.autoResume),
                listOf(Choice("On", true), Choice("Off", false))) { g, v -> g.copy(autoResume = v as Boolean?) },
        ),
    )

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Game settings", style = MaterialTheme.typography.titleLarge)
                Text("$gameTitle · changes here apply to this game only",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                note?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            sections.forEach { (name, items) ->
                Text(name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 2.dp))
                items.forEach { item ->
                    val mine = item.ownLabel
                    ListItem(
                        headlineContent = { Text(item.title) },
                        supportingContent = {
                            Text(
                                if (mine != null) "This game: $mine" else "Same as all games: ${item.globalLabel}",
                                color = if (mine != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { picking = item.title },
                    )
                }
            }
            val count = own.ownCount()
            if (count > 0) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                ListItem(
                    headlineContent = { Text("Use all-games settings") },
                    supportingContent = { Text("Clears this game's $count own setting${if (count == 1) "" else "s"}") },
                    colors = ListItemDefaults.colors(
                        containerColor = Color.Transparent,
                        headlineColor = MaterialTheme.colorScheme.error,
                        supportingColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier.clickable { onChange(own.clearOwn()) },
                )
            }
        }
    }

    val item = sections.flatMap { it.second }.firstOrNull { it.title == picking }
    if (item != null) {
        AlertDialog(
            onDismissRequest = { picking = null },
            title = { Text(item.title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ChoiceRow("Same as all games (${item.globalLabel})", item.own == null) {
                        onChange(item.set(own, null)); picking = null
                    }
                    item.choices.forEach { c ->
                        ChoiceRow(c.label, item.own == c.value) { onChange(item.set(own, c.value)); picking = null }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picking = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick, role = Role.RadioButton).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
    }
}
