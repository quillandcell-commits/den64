package com.quillandcell.den64.emu

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.quillandcell.den64.ui.Den64Theme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Restart to apply" trampoline. Runs in the main process: waits until the old ":emu"
 * process has really exited (otherwise the new game screen could be started inside the
 * process that is about to kill itself), then starts the game again, resuming from Auto.
 */
class RestartActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_GAME_ID = "game_id"
        private const val KEY_LAUNCHED = "launched"

        fun intent(context: Context, gameId: Long) =
            Intent(context, RestartActivity::class.java).putExtra(EXTRA_GAME_ID, gameId)
    }

    private var launched = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Recreated after the game was already started (e.g. process death while in the
        // background): nothing left to do. Otherwise, including a recreation mid-wait
        // (locale/font change), simply wait and launch again.
        if (savedInstanceState?.getBoolean(KEY_LAUNCHED) == true) {
            finish()
            return
        }
        setContent {
            Den64Theme {
                Column(
                    Modifier.fillMaxSize().background(Color.Black),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator()
                    Text("Applying graphics settings…", color = Color.White)
                }
            }
        }
        val gameId = intent.getLongExtra(EXTRA_GAME_ID, -1)
        lifecycleScope.launch {
            delay(150) // the old game screen needs a moment to reach onDestroy
            withContext(Dispatchers.IO) { EmuProcess.awaitExit(this@RestartActivity) }
            launched = true
            startActivity(EmulationActivity.intent(this@RestartActivity, gameId, resume = true))
            finish()
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_LAUNCHED, launched)
    }
}
