package com.quillandcell.den64.emu

import android.view.KeyEvent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import com.quillandcell.den64.input.GamepadProfile

/**
 * Full button remapping for the controller in hand. Tap (or press A on) an N64 button, then
 * press the controller button you want for it. Saved per physical controller.
 * Select and Home stay reserved for the menu and shortcuts so nobody can lock themselves out.
 */
@Composable
fun RemapPanel(
    padName: String?,
    profile: GamepadProfile,
    capturing: N64Button?,
    forGame: Boolean,
    hasGameLayout: Boolean,
    actions: PauseMenuActions,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    val unbound = profile.unboundButtons()
    // Not an AlertDialog: a dialog is its own window and would take the key press we need to
    // see in EmulationActivity.dispatchKeyEvent. An inline banner stays in the game window.
    capturing?.let { button ->
        Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Press a button for ${button.label}", style = MaterialTheme.typography.titleMedium)
                    Text("Triggers and the D-pad work too. Select cancels.", style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = actions::cancelCapture) { Text("Cancel") }
            }
        }
    }
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Remap buttons", style = MaterialTheme.typography.titleLarge)
        Text(
            "${padName ?: "Controller"} · pick a console button, then press the button you want for it. " +
                "Right stick = C-buttons. Select and Home are kept for shortcuts.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = actions::closeRemap, modifier = Modifier.focusRequester(first)) { Text("Done") }
            OutlinedButton(onClick = actions::resetBindings) { Text("Reset to Modern Gamepad") }
        }
        Text("Changes apply to", style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !forGame, onClick = { actions.setRemapForGame(false) }, label = { Text("This controller, all games") })
            FilterChip(selected = forGame, onClick = { actions.setRemapForGame(true) }, label = { Text("This game only") })
        }
        if (hasGameLayout) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (forGame) "This game has its own layout (every controller uses it here)."
                    else "This game has its own layout, so changes here show in your other games.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
                )
                TextButton(onClick = actions::clearGameLayout) { Text("Remove") }
            }
        }
        if (unbound.isNotEmpty()) {
            Text(
                "Not set: " + unbound.joinToString { it.label },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            )
        }
        HorizontalDivider()
        N64Button.entries.forEach { button ->
            val inputs = profile.inputsFor(button)
            Row(
                Modifier.fillMaxWidth().clickable { actions.startCapture(button) }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val active = capturing == button
                Text(button.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.width(96.dp))
                Text(
                    when {
                        active -> "Press a button…"
                        inputs.isEmpty() -> "—"
                        else -> inputs.joinToString(" / ") { keyName(it) }
                    },
                    modifier = Modifier.weight(1f),
                    color = if (inputs.isEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
                if (inputs.isNotEmpty()) TextButton(onClick = { actions.clearBinding(button) }) { Text("Clear") }
            }
        }
        if (profile.cButtonModifier) {
            Text(
                "“Hold RB for C-buttons” is on: RB + A/B/X/Y still give C-buttons while held.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }

}

private fun keyName(code: Int): String =
    GamepadProfile.keyLabel(code) ?: KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_").replace('_', ' ')
