package com.quillandcell.den64.data

import com.quillandcell.den64.input.GamepadProfile
import com.quillandcell.den64.input.TouchLayout

/**
 * Controller layouts. Two built-in rows are created on first use:
 *  * "Modern Gamepad": the template every new physical controller starts from
 *  * "Smart Touch": the on-screen layout (the player can drag/resize it)
 * Each physical controller gets its own row (keyed by InputDevice.descriptor), so a
 * Retroid and an Xbox pad can keep different deadzones/modifier settings.
 */
class ProfileRepository(private val db: AppDatabase) {
    private val dao get() = db.controllerProfiles()

    suspend fun ensureBuiltIns() {
        dao.insertAll(
            listOf(
                ControllerProfile(name = MODERN, layout = ControllerLayout.MODERN_GAMEPAD, isBuiltIn = true,
                    mappingJson = GamepadProfile().encode()),
                ControllerProfile(name = TOUCH, layout = ControllerLayout.SMART_TOUCH, isBuiltIn = true,
                    touchLayoutJson = TouchLayout.DEFAULT.encode()),
                ControllerProfile(name = TOUCH_PORTRAIT, layout = ControllerLayout.SMART_TOUCH_PORTRAIT, isBuiltIn = true,
                    touchLayoutJson = TouchLayout.PORTRAIT_DEFAULT.encode()),
            ),
        )
    }

    /** The on-screen layout for landscape or (separately editable) portrait. */
    suspend fun touchLayout(portrait: Boolean = false): TouchLayout {
        ensureBuiltIns()
        return if (portrait) {
            TouchLayout.decode(dao.builtIn(ControllerLayout.SMART_TOUCH_PORTRAIT)?.touchLayoutJson, TouchLayout.PORTRAIT_DEFAULT)
        } else {
            TouchLayout.decode(dao.builtIn(ControllerLayout.SMART_TOUCH)?.touchLayoutJson)
        }
    }

    suspend fun saveTouchLayout(layout: TouchLayout, portrait: Boolean = false) {
        ensureBuiltIns()
        val kind = if (portrait) ControllerLayout.SMART_TOUCH_PORTRAIT else ControllerLayout.SMART_TOUCH
        dao.builtIn(kind)?.let { dao.upsert(it.copy(touchLayoutJson = layout.encode())) }
    }

    /** Profile for a physical controller; created from the Modern Gamepad template the first time. */
    suspend fun gamepadProfile(descriptor: String, deviceName: String): GamepadProfile {
        dao.forDevice(descriptor)?.let { return GamepadProfile.decode(it.mappingJson) }
        ensureBuiltIns()
        val template = GamepadProfile.decode(dao.builtIn(ControllerLayout.MODERN_GAMEPAD)?.mappingJson)
        dao.upsert(
            ControllerProfile(
                name = "$deviceName · ${descriptor.take(6)}",
                layout = ControllerLayout.MODERN_GAMEPAD,
                isBuiltIn = false,
                deviceDescriptor = descriptor,
                mappingJson = template.encode(),
                stickDeadzone = template.stickDeadzone,
                cButtonModifier = template.cButtonModifier,
            ),
        )
        return template
    }

    suspend fun saveGamepadProfile(descriptor: String, profile: GamepadProfile) {
        val row = dao.forDevice(descriptor) ?: return
        dao.upsert(row.copy(mappingJson = profile.encode(), stickDeadzone = profile.stickDeadzone,
            cButtonModifier = profile.cButtonModifier))
    }

    companion object {
        const val MODERN = "Modern Gamepad"
        const val TOUCH = "Smart Touch"
        const val TOUCH_PORTRAIT = "Smart Touch Portrait"
    }
}
