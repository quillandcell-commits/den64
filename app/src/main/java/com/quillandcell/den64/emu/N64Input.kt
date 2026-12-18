package com.quillandcell.den64.emu

import com.quillandcell.den64.bridge.RetroPad

/** The N64 controller's inputs, independent of how they are triggered (touch, pad, remap). */
enum class N64Button {
    A, B, Z, L, R, START,
    C_UP, C_DOWN, C_LEFT, C_RIGHT,
    DPAD_UP, DPAD_DOWN, DPAD_LEFT, DPAD_RIGHT,
    ;

    /** Name players know from the controller, e.g. "C ↓", "D-pad ←". */
    val label: String
        get() = when (this) {
            START -> "Start"
            C_UP -> "C ↑"
            C_DOWN -> "C ↓"
            C_LEFT -> "C ←"
            C_RIGHT -> "C →"
            DPAD_UP -> "D-pad ↑"
            DPAD_DOWN -> "D-pad ↓"
            DPAD_LEFT -> "D-pad ←"
            DPAD_RIGHT -> "D-pad →"
            else -> name
        }
}

/**
 * Converts N64 inputs into the RetroPad state Mupen64Plus-Next expects when its
 * "alt-map" option is on (we always turn it on, see [GraphicsPreset.coreOptions]):
 *   A=B  B=Y  Z=L2  R=R2  L=SELECT  START=START  C-right=R  C-left=L  C-down=A  C-up=X
 * Keeping the mapping here (and unit-tested) means touch, gamepad and remap profiles all
 * just produce sets of N64Button.
 */
object N64Input {
    private val bit = mapOf(
        N64Button.A to RetroPad.B,
        N64Button.B to RetroPad.Y,
        N64Button.Z to RetroPad.L2,
        N64Button.R to RetroPad.R2,
        N64Button.L to RetroPad.SELECT,
        N64Button.START to RetroPad.START,
        N64Button.C_RIGHT to RetroPad.R,
        N64Button.C_LEFT to RetroPad.L,
        N64Button.C_DOWN to RetroPad.A,
        N64Button.C_UP to RetroPad.X,
        N64Button.DPAD_UP to RetroPad.UP,
        N64Button.DPAD_DOWN to RetroPad.DOWN,
        N64Button.DPAD_LEFT to RetroPad.LEFT,
        N64Button.DPAD_RIGHT to RetroPad.RIGHT,
    )

    fun retroPadBit(button: N64Button): Int = bit.getValue(button)

    fun toRetroPadMask(pressed: Collection<N64Button>): Int =
        pressed.fold(0) { acc, b -> acc or (1 shl bit.getValue(b)) }

    /**
     * Scales a stick axis (-1..1) to libretro's range with a radial-friendly deadzone.
     * Values inside [deadzone] read as 0; the rest is rescaled so full tilt still hits max.
     */
    fun axis(value: Float, deadzone: Float): Int {
        val dz = deadzone.coerceIn(0f, 0.9f)
        val mag = kotlin.math.abs(value)
        if (mag <= dz) return 0
        val scaled = ((mag - dz) / (1f - dz)).coerceAtMost(1f)
        return (kotlin.math.sign(value) * scaled * 32767f).toInt()
    }
}
