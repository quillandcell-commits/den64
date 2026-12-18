package com.quillandcell.den64.input

import com.quillandcell.den64.emu.N64Button
import com.quillandcell.den64.emu.N64Input
import kotlin.math.abs
import kotlin.math.hypot

/** Android KeyEvent key codes we care about (same values as android.view.KeyEvent). */
object Keys {
    const val DPAD_UP = 19
    const val DPAD_DOWN = 20
    const val DPAD_LEFT = 21
    const val DPAD_RIGHT = 22
    const val BUTTON_A = 96
    const val BUTTON_B = 97
    const val BUTTON_C = 98
    const val BUTTON_X = 99
    const val BUTTON_Y = 100
    const val BUTTON_Z = 101
    const val BUTTON_L1 = 102
    const val BUTTON_R1 = 103
    const val BUTTON_L2 = 104
    const val BUTTON_R2 = 105
    const val BUTTON_THUMBL = 106
    const val BUTTON_THUMBR = 107
    const val BUTTON_START = 108
    const val BUTTON_SELECT = 109
    const val BUTTON_MODE = 110
    const val BUTTON_1 = 188
    const val BUTTON_16 = 203
}

/**
 * One controller's settings. The default is the "Modern Gamepad" preset for Xbox /
 * PlayStation / Switch-style pads and Android handhelds (Retroid, Odin, AYN):
 *   bottom face = A, left face = B, right face = C-down, top face = C-left,
 *   left trigger = Z, LB = L, RB/RT = R, right stick = C-buttons, Start = Start.
 * With [cButtonModifier] on, holding RB turns the four face buttons into C-buttons
 * (R stays on RT) — handy in games that use C-buttons constantly.
 */
data class GamepadProfile(
    val bindings: Map<Int, N64Button> = MODERN_BINDINGS,
    val leftTrigger: N64Button? = N64Button.Z,
    val rightTrigger: N64Button? = N64Button.R,
    val stickDeadzone: Float = 0.15f,
    val cButtonModifier: Boolean = false,
    /**
     * Full stick tilt maps to this fraction of the N64's range. Modern sticks reach their rim
     * far more easily than the original, so 85-95 % can feel closer to the real thing.
     */
    val stickRange: Float = 1.0f,
) {
    fun encode(): String = buildString {
        append("v1;dz=").append(stickDeadzone)
        append(";mod=").append(if (cButtonModifier) 1 else 0)
        append(";rng=").append(stickRange)
        append(";lt=").append(leftTrigger?.name ?: "-")
        append(";rt=").append(rightTrigger?.name ?: "-")
        append(";b=").append(bindings.entries.sortedBy { it.key }.joinToString(",") { "${it.key}:${it.value.name}" })
    }

    // ------------------------------------------------------------------ remapping
    // A physical trigger is one input even though Android reports it twice (a BUTTON_L2/R2 key
    // and an analog LTRIGGER/RTRIGGER axis, depending on the pad), so the key binding and the
    // trigger field always move together. The D-pad hat follows the DPAD_* key bindings.

    /** Physical inputs (key codes) that press [button], in display order. */
    fun inputsFor(button: N64Button): List<Int> = buildList {
        bindings.entries.filter { it.value == button }.sortedBy { it.key }.forEach { add(it.key) }
        if (leftTrigger == button && Keys.BUTTON_L2 !in this) add(Keys.BUTTON_L2)
        if (rightTrigger == button && Keys.BUTTON_R2 !in this) add(Keys.BUTTON_R2)
    }

    /**
     * [keyCode] now presses [button], and only it: whatever [button] was on before is cleared and
     * whatever [keyCode] did before is replaced (so that N64 button may end up unset).
     */
    fun rebind(button: N64Button, keyCode: Int): GamepadProfile {
        require(isBindable(keyCode)) { "Key $keyCode can't be bound" }
        val cleared = unbind(button)
        return cleared.copy(
            bindings = cleared.bindings + (keyCode to button),
            leftTrigger = if (keyCode == Keys.BUTTON_L2) button else cleared.leftTrigger,
            rightTrigger = if (keyCode == Keys.BUTTON_R2) button else cleared.rightTrigger,
        )
    }

    /** No input presses [button] any more. */
    fun unbind(button: N64Button): GamepadProfile = copy(
        bindings = bindings.filterValues { it != button },
        leftTrigger = leftTrigger.takeIf { it != button },
        rightTrigger = rightTrigger.takeIf { it != button },
    )

    /** N64 buttons nothing presses (shown as a warning in the remap screen). */
    fun unboundButtons(): List<N64Button> = N64Button.entries.filter { inputsFor(it).isEmpty() }

    /**
     * This controller's stick settings (deadzone, range: they depend on the hardware) with the
     * buttons of [layout] (a per-game layout: bindings, triggers, C-button modifier).
     */
    fun withButtonsFrom(layout: GamepadProfile): GamepadProfile = copy(
        bindings = layout.bindings, leftTrigger = layout.leftTrigger, rightTrigger = layout.rightTrigger,
        cButtonModifier = layout.cButtonModifier,
    )

    /** Same stick/modifier settings, Modern Gamepad buttons. */
    fun withDefaultButtons(): GamepadProfile = copy(
        bindings = MODERN_BINDINGS, leftTrigger = N64Button.Z, rightTrigger = N64Button.R,
    )

    companion object {
        /** Select and Home are kept for the menu and shortcuts so a remap can't lock you out. */
        val RESERVED = setOf(Keys.BUTTON_SELECT, Keys.BUTTON_MODE)

        /** Gamepad buttons (A..Mode, BUTTON_1..16) and the D-pad; not Back/Home/volume. */
        fun isBindable(keyCode: Int): Boolean = keyCode !in RESERVED && (
            keyCode in Keys.DPAD_UP..Keys.DPAD_RIGHT ||
                keyCode in Keys.BUTTON_A..Keys.BUTTON_MODE ||
                keyCode in Keys.BUTTON_1..Keys.BUTTON_16
            )

        /** Short name for a key, e.g. "A", "LB", "D-pad ↑"; null for codes we don't name. */
        fun keyLabel(keyCode: Int): String? = when (keyCode) {
            Keys.BUTTON_A -> "A"
            Keys.BUTTON_B -> "B"
            Keys.BUTTON_C -> "C"
            Keys.BUTTON_X -> "X"
            Keys.BUTTON_Y -> "Y"
            Keys.BUTTON_Z -> "Z"
            Keys.BUTTON_L1 -> "LB"
            Keys.BUTTON_R1 -> "RB"
            Keys.BUTTON_L2 -> "LT"
            Keys.BUTTON_R2 -> "RT"
            Keys.BUTTON_THUMBL -> "L3"
            Keys.BUTTON_THUMBR -> "R3"
            Keys.BUTTON_START -> "Start"
            Keys.BUTTON_SELECT -> "Select"
            Keys.BUTTON_MODE -> "Home"
            Keys.DPAD_UP -> "D-pad ↑"
            Keys.DPAD_DOWN -> "D-pad ↓"
            Keys.DPAD_LEFT -> "D-pad ←"
            Keys.DPAD_RIGHT -> "D-pad →"
            in Keys.BUTTON_1..Keys.BUTTON_16 -> "Button ${keyCode - Keys.BUTTON_1 + 1}"
            else -> null
        }

        val MODERN_BINDINGS: Map<Int, N64Button> = mapOf(
            Keys.BUTTON_A to N64Button.A,
            Keys.BUTTON_X to N64Button.B,
            Keys.BUTTON_B to N64Button.C_DOWN,
            Keys.BUTTON_Y to N64Button.C_LEFT,
            Keys.BUTTON_L2 to N64Button.Z,
            Keys.BUTTON_L1 to N64Button.L,
            Keys.BUTTON_R1 to N64Button.R,
            Keys.BUTTON_R2 to N64Button.R,
            Keys.BUTTON_START to N64Button.START,
            Keys.DPAD_UP to N64Button.DPAD_UP,
            Keys.DPAD_DOWN to N64Button.DPAD_DOWN,
            Keys.DPAD_LEFT to N64Button.DPAD_LEFT,
            Keys.DPAD_RIGHT to N64Button.DPAD_RIGHT,
        )

        const val MIN_RANGE = 0.7f

        /** Select + one of these = emulator shortcut instead of a game button. */
        val HOTKEYS: Map<Int, KeyResult> = mapOf(
            Keys.BUTTON_R1 to KeyResult.QUICK_SAVE,
            Keys.BUTTON_L1 to KeyResult.QUICK_LOAD,
            Keys.BUTTON_Y to KeyResult.FAST_FORWARD,
        )

        /** Face buttons while the modifier (RB) is held. */
        val MODIFIER_FACE: Map<Int, N64Button> = mapOf(
            Keys.BUTTON_A to N64Button.C_DOWN,
            Keys.BUTTON_B to N64Button.C_RIGHT,
            Keys.BUTTON_X to N64Button.C_LEFT,
            Keys.BUTTON_Y to N64Button.C_UP,
        )

        /** Lenient: unknown or damaged fields fall back to defaults. */
        fun decode(text: String?): GamepadProfile {
            if (text.isNullOrBlank()) return GamepadProfile()
            val f = text.split(';').mapNotNull { part -> part.split('=', limit = 2).takeIf { it.size == 2 } }
                .associate { it[0] to it[1] }
            fun button(s: String?) = if (s == null || s == "-") null else runCatching { N64Button.valueOf(s) }.getOrNull()
            val bindings = f["b"]?.split(',')?.mapNotNull { pair ->
                val (k, v) = pair.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
                val key = k.toIntOrNull() ?: return@mapNotNull null
                val b = button(v) ?: return@mapNotNull null
                key to b
            }?.toMap()?.takeIf { it.isNotEmpty() } ?: MODERN_BINDINGS
            return GamepadProfile(
                bindings = bindings,
                leftTrigger = if (f["lt"] == "-") null else button(f["lt"]) ?: N64Button.Z,
                rightTrigger = if (f["rt"] == "-") null else button(f["rt"]) ?: N64Button.R,
                stickDeadzone = f["dz"]?.toFloatOrNull()?.coerceIn(0f, 0.6f) ?: 0.15f,
                cButtonModifier = f["mod"] == "1",
                stickRange = f["rng"]?.toFloatOrNull()?.coerceIn(MIN_RANGE, 1f) ?: 1f,
            )
        }
    }
}

/** The state of one N64 controller port, ready for NativeBridge.setInput. */
data class PadState(
    val buttons: Set<N64Button> = emptySet(),
    val stickX: Int = 0,
    val stickY: Int = 0,
    val cX: Int = 0,
    val cY: Int = 0,
) {
    val mask: Int get() = N64Input.toRetroPadMask(buttons)

    /** Combine two sources on the same port (e.g. touch + a pad): OR buttons, larger stick wins. */
    fun merge(o: PadState): PadState = PadState(
        buttons + o.buttons,
        if (hypot(stickX.toDouble(), stickY.toDouble()) >= hypot(o.stickX.toDouble(), o.stickY.toDouble())) stickX else o.stickX,
        if (hypot(stickX.toDouble(), stickY.toDouble()) >= hypot(o.stickX.toDouble(), o.stickY.toDouble())) stickY else o.stickY,
        if (abs(cX) >= abs(o.cX)) cX else o.cX,
        if (abs(cY) >= abs(o.cY)) cY else o.cY,
    )

    companion object {
        val NEUTRAL = PadState()
    }
}

object StickMath {
    const val MAX = 32767

    /**
     * Radial deadzone: ignores small movement in any direction, then rescales so the rim is
     * still full tilt and diagonals aren't distorted (a per-axis deadzone makes them "snap").
     */
    fun radial(x: Float, y: Float, deadzone: Float): Pair<Int, Int> {
        val mag = hypot(x, y)
        val dz = deadzone.coerceIn(0f, 0.9f)
        if (mag <= dz || mag == 0f) return 0 to 0
        val scaled = ((mag - dz) / (1f - dz)).coerceAtMost(1f)
        return ((x / mag) * scaled * MAX).toInt() to ((y / mag) * scaled * MAX).toInt()
    }
}

/** Result of feeding a key to [GamepadInput]. */
enum class KeyResult { IGNORED, CONSUMED, OPEN_MENU, QUICK_SAVE, QUICK_LOAD, FAST_FORWARD }

/** Live state of one physical controller. Not thread-safe: use from the UI thread. */
class GamepadInput(var profile: GamepadProfile) {
    private val held = linkedSetOf<Int>()
    private var lx = 0f; private var ly = 0f; private var rx = 0f; private var ry = 0f
    private var lt = 0f; private var rt = 0f; private var hatX = 0f; private var hatY = 0f

    fun onKey(keyCode: Int, down: Boolean): KeyResult {
        val known = keyCode in profile.bindings || keyCode in HANDLED_EXTRA
        if (!known) return KeyResult.IGNORED
        if (down) {
            val firstPress = held.add(keyCode)
            if (firstPress && keyCode == Keys.BUTTON_MODE) return KeyResult.OPEN_MENU
            if (firstPress && Keys.BUTTON_START in held && Keys.BUTTON_SELECT in held) {
                held.clear() // don't leak Start into the game when opening the menu
                return KeyResult.OPEN_MENU
            }
            if (firstPress && keyCode != Keys.BUTTON_SELECT && Keys.BUTTON_SELECT in held) {
                GamepadProfile.HOTKEYS[keyCode]?.let { hotkey ->
                    held.remove(keyCode) // the shortcut key must not also press its game button
                    return hotkey
                }
            }
        } else {
            held.remove(keyCode)
        }
        return KeyResult.CONSUMED
    }

    fun onAxes(lx: Float, ly: Float, rx: Float, ry: Float, lt: Float, rt: Float, hatX: Float, hatY: Float) {
        this.lx = lx; this.ly = ly; this.rx = rx; this.ry = ry
        this.lt = lt; this.rt = rt; this.hatX = hatX; this.hatY = hatY
    }

    fun reset() {
        held.clear()
        onAxes(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
    }

    fun state(): PadState {
        val p = profile
        val pressed = mutableSetOf<N64Button>()
        val modifierActive = p.cButtonModifier && Keys.BUTTON_R1 in held
        for (key in held) {
            if (p.cButtonModifier && key == Keys.BUTTON_R1) continue // RB is the modifier itself
            val b = if (modifierActive) GamepadProfile.MODIFIER_FACE[key] ?: p.bindings[key] else p.bindings[key]
            if (b != null) pressed += b
        }
        if (lt > TRIGGER_THRESHOLD) p.leftTrigger?.let { pressed += it }
        if (rt > TRIGGER_THRESHOLD) p.rightTrigger?.let { pressed += it }
        // Many pads report the D-pad as a hat axis: it follows the D-pad key bindings.
        if (hatX < -0.5f) p.bindings[Keys.DPAD_LEFT]?.let { pressed += it }
        if (hatX > 0.5f) p.bindings[Keys.DPAD_RIGHT]?.let { pressed += it }
        if (hatY < -0.5f) p.bindings[Keys.DPAD_UP]?.let { pressed += it }
        if (hatY > 0.5f) p.bindings[Keys.DPAD_DOWN]?.let { pressed += it }
        val (rawX, rawY) = StickMath.radial(lx, ly, p.stickDeadzone)
        val sx = (rawX * p.stickRange).toInt()
        val sy = (rawY * p.stickRange).toInt()
        // Right stick -> C-buttons: the core treats it as 4 digital directions at half tilt.
        val (cx, cy) = StickMath.radial(rx, ry, 0.25f)
        return PadState(pressed, sx, sy, cx, cy)
    }

    companion object {
        const val TRIGGER_THRESHOLD = 0.4f

        /**
         * For "press a button" capture: which bindable input a motion event means, if any.
         * Triggers count as their L2/R2 key, the hat as the matching D-pad key.
         */
        fun captureFromAxes(lt: Float, rt: Float, hatX: Float, hatY: Float): Int? = when {
            lt > 0.6f -> Keys.BUTTON_L2
            rt > 0.6f -> Keys.BUTTON_R2
            hatX < -0.5f -> Keys.DPAD_LEFT
            hatX > 0.5f -> Keys.DPAD_RIGHT
            hatY < -0.5f -> Keys.DPAD_UP
            hatY > 0.5f -> Keys.DPAD_DOWN
            else -> null
        }
        private val HANDLED_EXTRA = setOf(
            Keys.BUTTON_SELECT, Keys.BUTTON_MODE, Keys.BUTTON_R1,
            Keys.BUTTON_A, Keys.BUTTON_B, Keys.BUTTON_X, Keys.BUTTON_Y,
        )
    }
}

/**
 * Gives each controller an N64 port (player 1-4). A controller the player has placed before
 * ([preferred], keyed by its stable descriptor) gets its port back when it reconnects; a new one
 * takes the first free port. Android's device ids change on every reconnect, so they are only
 * used for the live mapping.
 */
class PortAssigner(private val maxPorts: Int = 4, preferred: Map<String, Int> = emptyMap()) {
    private val ports = linkedMapOf<Int, Int>() // deviceId -> port
    private val keys = mutableMapOf<Int, String>() // deviceId -> descriptor
    private val preferred = preferred.filterValues { it in 0 until maxPorts }.toMutableMap()

    fun portFor(deviceId: Int, key: String = "id:$deviceId"): Int? {
        ports[deviceId]?.let { return it }
        keys[deviceId] = key
        val wanted = preferred[key]?.takeIf { it !in ports.values }
        val port = wanted ?: (0 until maxPorts).firstOrNull { it !in ports.values } ?: return null
        ports[deviceId] = port
        return port
    }

    /** Puts a connected controller on [port]; whoever had it swaps to the old port. */
    fun assign(deviceId: Int, port: Int) {
        if (port !in 0 until maxPorts) return
        val old = ports[deviceId] ?: return
        if (old == port) return
        val other = ports.entries.firstOrNull { it.value == port }?.key
        ports[deviceId] = port
        keys[deviceId]?.let { preferred[it] = port }
        if (other != null) {
            ports[other] = old
            keys[other]?.let { preferred[it] = old }
        }
    }

    fun release(deviceId: Int) {
        ports.remove(deviceId)
        keys.remove(deviceId)
    }

    fun assigned(): Map<Int, Int> = ports.toMap()

    /** What to save: descriptor -> port for every controller the player has placed. */
    fun preferences(): Map<String, Int> = preferred.filterKeys { !it.startsWith("id:") }

    companion object {
        /** "descriptor=port|..." (descriptors are hex hashes, so the separators never clash). */
        fun encode(m: Map<String, Int>): String =
            m.entries.filter { it.value in 0..3 && '|' !in it.key && '=' !in it.key }
                .joinToString("|") { "${it.key}=${it.value}" }

        fun decode(s: String?): Map<String, Int> =
            s.orEmpty().split('|').mapNotNull { e ->
                val kv = e.split('=')
                val port = kv.getOrNull(1)?.toIntOrNull()
                if (kv.size == 2 && kv[0].isNotEmpty() && port != null && port in 0..3) kv[0] to port else null
            }.toMap()
    }
}
