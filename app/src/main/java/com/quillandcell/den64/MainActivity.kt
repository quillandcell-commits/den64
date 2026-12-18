package com.quillandcell.den64

import android.annotation.SuppressLint
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.quillandcell.den64.emu.EmuProcess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.quillandcell.den64.emu.EmulationActivity
import com.quillandcell.den64.home.HomeScreen
import com.quillandcell.den64.library.LibraryScreen
import com.quillandcell.den64.library.LibraryViewModel
import com.quillandcell.den64.licenses.LicensesScreen
import com.quillandcell.den64.settings.SettingsScreen
import com.quillandcell.den64.ui.Den64Theme

private enum class Screen { HOME, LIBRARY, SETTINGS, LICENSES }

class MainActivity : ComponentActivity() {
    /**
     * Controller navigation (Retroid, Odin, AYN, any Bluetooth pad): A = select, B = back.
     * Android does this through fallback keys on most devices; doing it explicitly makes it
     * reliable everywhere. The D-pad moves focus through the library as usual.
     */
    @SuppressLint("RestrictedApi") // lint false positive: Activity.dispatchKeyEvent is public API
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val fromPad = event.source and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD
        if (fromPad) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_BUTTON_A ->
                    return super.dispatchKeyEvent(KeyEvent(event.downTime, event.eventTime, event.action,
                        KeyEvent.KEYCODE_DPAD_CENTER, event.repeatCount, event.metaState, event.deviceId, 0,
                        event.flags, InputDevice.SOURCE_DPAD))
                KeyEvent.KEYCODE_BUTTON_B -> {
                    if (event.action == KeyEvent.ACTION_UP) onBackPressedDispatcher.onBackPressed()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private var launching = false

    /**
     * Starts a game, first waiting (usually 0-1 s) if the previous game's ":emu" process is
     * still shutting down: otherwise the new game screen could land in a dying process.
     */
    private fun play(gameId: Long) {
        if (launching) return
        launching = true
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { EmuProcess.awaitExit(this@MainActivity) }
                startActivity(EmulationActivity.intent(this@MainActivity, gameId))
            } finally {
                launching = false
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Back from a game (or the app): refresh the automatic backup if any save changed.
        ViewModelProvider(this)[LibraryViewModel::class.java].autoBackupIfDue()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            Den64Theme {
                val vm: LibraryViewModel = viewModel()
                var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
                // Settings opens from Home or the Library; Back returns to whichever it came from.
                var settingsReturn by rememberSaveable { mutableStateOf(Screen.HOME) }
                fun openSettings(from: Screen) { settingsReturn = from; screen = Screen.SETTINGS }
                when (screen) {
                    Screen.HOME -> HomeScreen(
                        vm,
                        onPlay = { id -> play(id) },
                        onLibrary = { screen = Screen.LIBRARY },
                        onSettings = { openSettings(Screen.HOME) },
                        onRomHacks = {
                            screen = Screen.LIBRARY
                            vm.showMessage("Long-press a game (or tap ⋮) and choose “ROM hack / translation patch”.")
                        },
                    )
                    Screen.LIBRARY -> LibraryScreen(
                        vm,
                        onPlay = { id -> play(id) },
                        onSettings = { openSettings(Screen.LIBRARY) },
                        onBack = { screen = Screen.HOME },
                    )
                    Screen.SETTINGS -> SettingsScreen(vm, onLicenses = { screen = Screen.LICENSES }, onBack = { screen = settingsReturn })
                    Screen.LICENSES -> LicensesScreen(onBack = { screen = Screen.SETTINGS })
                }
            }
        }
    }
}
