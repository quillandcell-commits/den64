package com.quillandcell.den64.emu

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.quillandcell.den64.data.Cheat

/**
 * Cheats for the running game: GameShark-style codes the player types or pastes, each with an
 * on/off switch. Saved per game and re-applied every time the game starts.
 */
@Composable
fun CheatPanel(cheats: List<Cheat>, supported: Boolean, actions: PauseMenuActions) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    var name by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Cheats", style = MaterialTheme.typography.titleLarge)
        Text(
            "Cheats change the game's memory while it runs and can crash a game or spoil a save: " +
                "make a save state first. Some cheats only switch off fully after Reset.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!supported) {
            Text("This version of the emulation core can't apply cheats.", color = MaterialTheme.colorScheme.error)
        }
        Button(onClick = actions::closeCheats, modifier = Modifier.focusRequester(first)) { Text("Done") }
        HorizontalDivider()
        if (cheats.isEmpty()) Text("No cheats for this game yet.", style = MaterialTheme.typography.bodyMedium)
        cheats.forEach { c ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(c.name, style = MaterialTheme.typography.titleSmall)
                    Text(
                        c.code.lines().let { l -> l.first() + if (l.size > 1) "  (+${l.size - 1} lines)" else "" },
                        style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace,
                    )
                }
                TextButton(onClick = { actions.deleteCheat(c.id) }) { Text("Delete") }
                Switch(checked = c.enabled, onCheckedChange = { actions.toggleCheat(c.id, it) })
            }
        }
        HorizontalDivider()
        Text("Add a cheat", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = name, onValueChange = { name = it.take(60) }, singleLine = true,
            label = { Text("Name (e.g. Infinite lives)") }, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = code, onValueChange = { code = it; error = null },
            label = { Text("Code: one “8033B177 0020” per line") },
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            isError = error != null,
            supportingText = error?.let { e -> { Text(e) } },
            modifier = Modifier.fillMaxWidth().heightIn(min = 112.dp),
        )
        Button(
            onClick = {
                val e = actions.addCheat(name, code)
                if (e == null) { name = ""; code = "" } else error = e
            },
            enabled = code.isNotBlank(),
        ) { Text("Add and turn on") }
    }
}
