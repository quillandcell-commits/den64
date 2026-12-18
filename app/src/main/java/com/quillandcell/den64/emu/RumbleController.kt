package com.quillandcell.den64.emu

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.InputDevice

/**
 * Turns the core's Rumble Pak state into real vibration: on the controller playing that
 * port if it has a motor (Xbox/PlayStation pads, many handhelds), otherwise the phone.
 * Driven by a ~30 Hz poll from EmulationActivity; short re-triggered pulses feel like a
 * continuous rumble and stop by themselves if the app stalls.
 */
class RumbleController(context: Context) {
    private val phone: Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    private val active = BooleanArray(4)

    /** [strength] 0..65535 from the core; [device] = controller on that port, or null for the phone. */
    fun update(port: Int, strength: Int, device: InputDevice?) {
        if (port !in 0..3) return
        val target = vibratorFor(device) ?: return
        if (strength > 0) {
            val amp = (strength / 257).coerceIn(1, 255)
            target.vibrate(VibrationEffect.createOneShot(PULSE_MS, if (target.hasAmplitudeControl()) amp else VibrationEffect.DEFAULT_AMPLITUDE))
            active[port] = true
        } else if (active[port]) {
            target.cancel()
            active[port] = false
        }
    }

    fun stopAll(devices: List<InputDevice?>) {
        devices.forEach { vibratorFor(it)?.cancel() }
        phone?.cancel()
        active.fill(false)
    }

    private fun vibratorFor(device: InputDevice?): Vibrator? {
        if (device != null) {
            val v = if (Build.VERSION.SDK_INT >= 31) device.vibratorManager.defaultVibrator
            else @Suppress("DEPRECATION") device.vibrator
            if (v.hasVibrator()) return v
        }
        return phone?.takeIf { it.hasVibrator() }
    }

    companion object {
        const val PULSE_MS = 60L
        const val POLL_MS = 33L
    }
}
