package com.quillandcell.den64.data

/*
 * "Game settings": the settings a game can have its own value for. A null field means the game
 * uses the all-games value from Settings; only the ones the player changes are stored.
 * Controller Pak, Expansion Pak and the game's own button layout are per game too, but they
 * fall back to an automatic choice for that game rather than to Settings, so they aren't counted here.
 */

/** Number of settings this game has its own value for. */
fun GameSettings?.ownCount(): Int = if (this == null) 0 else listOf<Any?>(
    graphicsPreset, upscaleFactor, widescreen, orientation, screenFilter, hiResTextures, fastForwardSpeed, autoResume,
).count { it != null }

/** Back to the all-games settings (keeps paks, button layout and save-slot memory). */
fun GameSettings.clearOwn(): GameSettings = copy(
    graphicsPreset = null, upscaleFactor = null, widescreen = null, orientation = null,
    screenFilter = null, hiResTextures = null, fastForwardSpeed = null, autoResume = null,
)

/** "1 setting just for this game", or null when the game uses the all-games settings. */
fun ownCountText(n: Int): String? = if (n == 0) null else "$n setting${if (n == 1) "" else "s"} just for this game"

// Effective values: the game's own, else the all-games setting.
fun AppSettings.orientationFor(gs: GameSettings?) = gs?.orientation ?: orientation
fun AppSettings.screenFilterFor(gs: GameSettings?) = gs?.screenFilter ?: screenFilter
fun AppSettings.hiResTexturesFor(gs: GameSettings?) = gs?.hiResTextures ?: hiResTextures
fun AppSettings.fastForwardSpeedFor(gs: GameSettings?) = (gs?.fastForwardSpeed ?: fastForwardSpeed).coerceIn(2, 4)
fun AppSettings.autoResumeFor(gs: GameSettings?) = gs?.autoResume ?: autoResume
fun AppSettings.presetFor(gs: GameSettings?) = gs?.graphicsPreset ?: defaultPreset
