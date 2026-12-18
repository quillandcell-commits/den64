package com.quillandcell.den64.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher

/**
 * Opens a system picker (folder, file, "save as") without crashing on devices that have no
 * Files / DocumentsUI app (some TV boxes and stripped-down handheld firmwares).
 */
fun <I> ActivityResultLauncher<I>.launchSafely(input: I, context: Context) {
    try {
        launch(input)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(
            context,
            "This device has no folder picker. You can still open games from a file manager or a " +
                "frontend like ES-DE: Den64 opens game files sent to it directly.",
            Toast.LENGTH_LONG,
        ).show()
    }
}
