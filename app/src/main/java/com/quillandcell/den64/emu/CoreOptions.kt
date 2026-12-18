package com.quillandcell.den64.emu

/**
 * Everything the app ever tells the core, in one place. Players never see these keys:
 * they pick a [GraphicsPreset], a [PakType] and a few toggles, and this turns that into
 * Mupen64Plus-Next / GLideN64 options. Values are checked against the core's own option
 * list by a unit test (GraphicsPresetTest), so a typo can't silently do nothing.
 */
object CoreOptionKeys {
    private const val P = "mupen64plus-"
    const val RDP_PLUGIN = "${P}rdp-plugin"
    const val RSP_PLUGIN = "${P}rsp-plugin"
    const val CPU_CORE = "${P}cpucore"
    const val NATIVE_RES_FACTOR = "${P}EnableNativeResFactor"
    const val SCREEN_SIZE_43 = "${P}43screensize"
    const val SCREEN_SIZE_169 = "${P}169screensize"
    const val ASPECT = "${P}aspect"
    const val BILINEAR = "${P}BilinearMode"
    const val DITHER_PATTERN = "${P}DitheringPattern"
    const val MULTISAMPLING = "${P}MultiSampling"
    const val FXAA = "${P}FXAA"
    const val FB_EMULATION = "${P}EnableFBEmulation"
    const val COPY_COLOR_TO_RDRAM = "${P}EnableCopyColorToRDRAM"
    const val COPY_DEPTH_TO_RDRAM = "${P}EnableCopyDepthToRDRAM"
    const val LOD_EMULATION = "${P}EnableLODEmulation"
    const val SHADER_STORAGE = "${P}EnableShadersStorage"
    const val THREADED_RENDERER = "${P}ThreadedRenderer"
    const val FRAME_DUPING = "${P}FrameDuping"
    const val PAK1 = "${P}pak1"
    const val PAK2 = "${P}pak2"
    const val PAK3 = "${P}pak3"
    const val PAK4 = "${P}pak4"
    val PAKS = listOf(PAK1, PAK2, PAK3, PAK4)
    const val ALT_MAP = "${P}alt-map"
    const val ASTICK_DEADZONE = "${P}astick-deadzone"
    const val ASTICK_SENSITIVITY = "${P}astick-sensitivity"
    const val ANGRYLION_THREADS = "${P}angrylion-multithread"
    const val DISABLE_EXTRA_MEM = "${P}ForceDisableExtraMem"
    const val HIRES_TEXTURES = "${P}txHiresEnable"
    const val HIRES_FULL_ALPHA = "${P}txHiresFullAlphaChannel"
}

enum class PakType(val coreValue: String, val label: String) {
    MEMORY("memory", "Controller Pak (memory card)"),
    RUMBLE("rumble", "Rumble Pak"),
    NONE("none", "Nothing"),
    /** Game Boy cartridge in player 1's controller (only offered once a Game Boy game is set up). */
    TRANSFER("transfer", "Transfer Pak"),
    ;

    /** Chip label. */
    val shortLabel: String
        get() = when (this) {
            MEMORY -> "Memory Pak"
            RUMBLE -> "Rumble Pak"
            NONE -> "None"
            TRANSFER -> "Transfer Pak"
        }

    /**
     * Same accessory in all four controllers, so 2-4 player games behave like player 1.
     * Transfer Pak: one Game Boy cartridge, so only player 1 gets it (others a Memory Pak).
     */
    fun coreOptions(): Map<String, String> =
        if (this == TRANSFER) CoreOptionKeys.PAKS.associateWith { if (it == CoreOptionKeys.PAK1) coreValue else MEMORY.coreValue }
        else CoreOptionKeys.PAKS.associateWith { coreValue }
}

/** The three player-facing graphics choices. No plugin jargon. */
enum class GraphicsPreset(val label: String, val summary: String) {
    ACCURATE("Accurate / Original", "Native resolution and filtering, closest to a real console."),
    HD_2X("HD Upscaled 2x", "Sharper 3D at twice the resolution. Best on most phones."),
    PERFORMANCE("Performance / Fast", "Lowest cost settings for older or budget devices.");

    /**
     * Full option set for this preset. [upscaleFactor] (1-3) overrides the preset's
     * resolution, [widescreen] renders 16:9 with the core's widescreen hack.
     * Paid-upfront app: every option is available to every player, nothing is gated.
     */
    /**
     * Internal resolution multiplier this preset renders at: [upscaleFactor] (1-3) when the
     * player picked one, else the preset's own (0 = Performance's fixed 320x240).
     * Changing it (or widescreen) needs a restart of the game: GLideN64 sizes its buffers once.
     */
    fun renderFactor(upscaleFactor: Int?): Int = upscaleFactor?.coerceIn(1, 3) ?: when (this) {
        ACCURATE -> 1
        HD_2X -> 2
        PERFORMANCE -> 0
    }

    fun coreOptions(
        dynarecAvailable: Boolean,
        pak: PakType = PakType.MEMORY,
        widescreen: Boolean = false,
        upscaleFactor: Int? = null,
        expansionPak: Boolean = true,
        hiResTextures: Boolean = false,
    ): Map<String, String> {
        val o = linkedMapOf(
            CoreOptionKeys.RDP_PLUGIN to "gliden64",
            CoreOptionKeys.RSP_PLUGIN to "hle",
            CoreOptionKeys.CPU_CORE to if (dynarecAvailable) "dynamic_recompiler" else "cached_interpreter",
            CoreOptionKeys.FB_EMULATION to "True",
            CoreOptionKeys.LOD_EMULATION to "True",
            CoreOptionKeys.SHADER_STORAGE to "True",
            CoreOptionKeys.THREADED_RENDERER to "False",
            CoreOptionKeys.MULTISAMPLING to "0",
            CoreOptionKeys.FXAA to "0",
            // The app's own mapper produces unambiguous RetroPad bits (see N64Input).
            CoreOptionKeys.ALT_MAP to "True",
            CoreOptionKeys.ASTICK_DEADZONE to "0",
            CoreOptionKeys.ASTICK_SENSITIVITY to "100",
        )
        when (this) {
            ACCURATE -> o += mapOf(
                CoreOptionKeys.NATIVE_RES_FACTOR to "1",
                CoreOptionKeys.BILINEAR to "3point",
                CoreOptionKeys.DITHER_PATTERN to "True",
                CoreOptionKeys.COPY_COLOR_TO_RDRAM to "Async",
                CoreOptionKeys.COPY_DEPTH_TO_RDRAM to "Software",
                CoreOptionKeys.FRAME_DUPING to "False",
            )
            HD_2X -> o += mapOf(
                CoreOptionKeys.NATIVE_RES_FACTOR to "2",
                CoreOptionKeys.BILINEAR to "standard",
                CoreOptionKeys.DITHER_PATTERN to "False",
                CoreOptionKeys.COPY_COLOR_TO_RDRAM to "Async",
                CoreOptionKeys.COPY_DEPTH_TO_RDRAM to "Software",
                CoreOptionKeys.FRAME_DUPING to "False",
            )
            PERFORMANCE -> o += mapOf(
                CoreOptionKeys.NATIVE_RES_FACTOR to "0",
                CoreOptionKeys.SCREEN_SIZE_43 to "320x240",
                CoreOptionKeys.SCREEN_SIZE_169 to "640x360",
                CoreOptionKeys.BILINEAR to "standard",
                CoreOptionKeys.DITHER_PATTERN to "False",
                CoreOptionKeys.COPY_COLOR_TO_RDRAM to "Off",
                CoreOptionKeys.COPY_DEPTH_TO_RDRAM to "Off",
                CoreOptionKeys.FRAME_DUPING to "True",
            )
        }
        // The core outputs at the "screen size" option, whatever it renders at internally, so
        // the output size must grow with the factor or 3x would be scaled back down to 640x480.
        val factor = renderFactor(upscaleFactor)
        if (factor > 0) {
            o[CoreOptionKeys.NATIVE_RES_FACTOR] = factor.toString()
            o[CoreOptionKeys.SCREEN_SIZE_43] = SCREEN_43[factor - 1]
            o[CoreOptionKeys.SCREEN_SIZE_169] = SCREEN_169[factor - 1]
        }
        o[CoreOptionKeys.ASPECT] = if (widescreen) "16:9 adjusted" else "4:3"
        o += pak.coreOptions()
        o += extrasOptions(expansionPak, hiResTextures)
        return o
    }
}

/** Output sizes per factor 1..3 (values the core accepts; see core-options.txt). */
private val SCREEN_43 = listOf("640x480", "640x480", "960x720")
private val SCREEN_169 = listOf("640x360", "960x540", "1280x720")

/** What the running game was started with; if the wanted one differs, offer "Restart to apply". */
data class VideoSetup(val factor: Int, val widescreen: Boolean)

/**
 * Options shared by every renderer: the 8 MB Expansion Pak (a few games need it off) and
 * hi-res texture packs (GLideN64 reads them from system/Mupen64plus/hires_texture/).
 */
fun extrasOptions(expansionPak: Boolean, hiResTextures: Boolean): Map<String, String> = mapOf(
    CoreOptionKeys.DISABLE_EXTRA_MEM to if (expansionPak) "False" else "True",
    CoreOptionKeys.HIRES_TEXTURES to if (hiResTextures) "True" else "False",
    CoreOptionKeys.HIRES_FULL_ALPHA to if (hiResTextures) "True" else "False",
)

/** Software renderer (angrylion + cxd4 LLE RSP). Very slow; used for pixel-exact tests. */
fun softwareRendererOptions(dynarecAvailable: Boolean): Map<String, String> = mapOf(
    CoreOptionKeys.RDP_PLUGIN to "angrylion",
    CoreOptionKeys.RSP_PLUGIN to "cxd4",
    CoreOptionKeys.CPU_CORE to if (dynarecAvailable) "dynamic_recompiler" else "cached_interpreter",
    CoreOptionKeys.ANGRYLION_THREADS to "all threads",
)
