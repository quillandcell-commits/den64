package com.quillandcell.den64.emu

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.hardware.input.InputManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.view.Gravity
import android.view.InputDevice
import android.view.View
import android.view.ViewGroup
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.quillandcell.den64.Den64App
import com.quillandcell.den64.bridge.NativeBridge
import com.quillandcell.den64.data.AppSettings
import com.quillandcell.den64.data.Cheat
import com.quillandcell.den64.data.ScreenFilter
import com.quillandcell.den64.data.ScreenOrientation
import com.quillandcell.den64.data.Game
import com.quillandcell.den64.data.GameSettings
import com.quillandcell.den64.data.ProfileRepository
import com.quillandcell.den64.data.TouchVisibility
import com.quillandcell.den64.data.autoResumeFor
import com.quillandcell.den64.data.crcKey
import com.quillandcell.den64.data.fastForwardSpeedFor
import com.quillandcell.den64.data.hiResTexturesFor
import com.quillandcell.den64.data.orientationFor
import com.quillandcell.den64.data.ownCount
import com.quillandcell.den64.data.presetFor
import com.quillandcell.den64.data.screenFilterFor
import com.quillandcell.den64.ui.GameSettingsSheet
import com.quillandcell.den64.input.GamepadInput
import com.quillandcell.den64.input.GamepadProfile
import com.quillandcell.den64.input.KeyResult
import com.quillandcell.den64.input.Keys
import com.quillandcell.den64.input.PadState
import com.quillandcell.den64.input.PortAssigner
import com.quillandcell.den64.input.TouchLayout
import com.quillandcell.den64.input.TouchState
import com.quillandcell.den64.rom.RomLoader
import com.quillandcell.den64.rom.RomPatcher
import com.quillandcell.den64.rom.RomPatches
import com.quillandcell.den64.saves.PlayTime
import com.quillandcell.den64.saves.SaveSlots
import com.quillandcell.den64.saves.SaveStateRepository
import com.quillandcell.den64.ui.Den64Theme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * The game screen. A SurfaceView (the native renderer draws into it) with a Compose
 * overlay on top: Smart Touch controls, pause menu, FPS. Gamepads are routed to N64 ports
 * 1-4 in the order they're used; touch always drives port 1 (and mixes with a pad there).
 *
 * Runs in the ":emu" process; leaving the game ends that process (clean core state).
 */
class EmulationActivity : ComponentActivity(), SurfaceHolder.Callback, PauseMenuActions {

    companion object {
        private const val EXTRA_GAME_ID = "game_id"
        private const val EXTRA_RESUME = "resume_auto"
        private const val RECOVERY_TICK_MS = 15_000L
        /** Total time the exit may take on the main thread (Android's ANR limit is 5 s). */
        private const val EXIT_BUDGET_MS = 3_500L

        /** [resume]: continue from the Auto slot even if auto-resume is off (used by "Restart to apply"). */
        fun intent(context: Context, gameId: Long, resume: Boolean = false) =
            Intent(context, EmulationActivity::class.java).putExtra(EXTRA_GAME_ID, gameId).putExtra(EXTRA_RESUME, resume)

        val dynarecAvailable: Boolean
            get() = Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a"
    }

    private sealed interface Phase {
        data object Loading : Phase
        data object Running : Phase
        data class Failed(val message: String) : Phase
    }

    // ---- Compose-observed state
    private var phase by mutableStateOf<Phase>(Phase.Loading)
    private var menuOpen by mutableStateOf(false)
    private var editingLayout by mutableStateOf(false)
    private var touchVisible by mutableStateOf(true)
    private var layout by mutableStateOf(TouchLayout.DEFAULT)
    private var fpsText by mutableStateOf<String?>(null)
    private var menuModel by mutableStateOf<PauseMenuModel?>(null)
    private var toast by mutableStateOf<String?>(null)
    private var resumedBanner by mutableStateOf(false)
    private var ffSpeed by mutableIntStateOf(1)
    private var remapping by mutableStateOf(false)
    private var capturing by mutableStateOf<N64Button?>(null)
    /** Remap edits this game's own layout (true) or the controller's layout for all games. */
    private var remapForGame = false
    private var cheatsOpen = false
    /** Portrait: the picture sits at the top; controls use the space below it. */
    private var portrait by mutableStateOf(false)
    private var controlsTopPx by mutableIntStateOf(0)
    private var undoBanner by mutableStateOf(false)

    // ---- session
    private lateinit var settings: AppSettings
    private lateinit var profiles: ProfileRepository
    private lateinit var rumble: RumbleController
    private lateinit var saveStates: SaveStateRepository
    private var resumedFromAuto = false
    private var toastJob: Job? = null
    private var game: Game? = null
    /** This game's own settings row (Compose-observed: the Game settings sheet shows it). */
    private var gameSettings by mutableStateOf<GameSettings?>(null)
    /** Game settings sheet open from the pause menu (the game stays paused). */
    private var gameSettingsOpen by mutableStateOf(false)
    /** Orientation picked in the pause menu, waiting for "This game only" / "All games". */
    private var orientationScope by mutableStateOf<ScreenOrientation?>(null)
    private var runningHiRes = false
    private var preset = GraphicsPreset.HD_2X
    private var pak = PakType.MEMORY
    private var pakIsAuto = true
    private var gameInfo: GameDb.Entry? = null
    /** What the core was started with; resolution/widescreen changes need a restart. */
    private var runningVideo = VideoSetup(2, false)
    private var restarting = false
    private var expansionPak = true
    private var runningExpansion = true
    private var cheats: List<Cheat> = emptyList()
    private var cheatsSupported = true
    /** Button layout for this game only (applied to every controller), or null. */
    private var gameButtons: GamepadProfile? = null
    private var transferReady = false
    private var layoutLandscape = TouchLayout.DEFAULT
    private var layoutPortrait = TouchLayout.PORTRAIT_DEFAULT
    private lateinit var surfaceView: SurfaceView
    /** Snapshot taken just before a state is loaded, so an accidental load can be undone. */
    private val undoFile by lazy { File(cacheDir, "undo-load.state") }
    private var undoAvailable = false
    private var undoJob: Job? = null
    private var forcedResume = false
    private var captureJob: Job? = null
    /** Key whose release must not reach the menu (it was just captured for a remap). */
    private var swallowKeyUp: Int? = null
    private var touchVisibility = TouchVisibility.AUTO
    private var gameLoaded = false
    private var surfaceReady = false
    private var resumed = false
    private var holder: SurfaceHolder? = null
    private var playStartedAt = 0L
    private var playedMs = 0L
    private val jobs = mutableListOf<Job>()

    // ---- input
    /** [deviceProfile]: this controller's own settings; the live profile may add [gameButtons]. */
    private class Pad(val device: InputDevice, val input: GamepadInput, var deviceProfile: GamepadProfile)
    private val pads = mutableMapOf<Int, Pad>()  // deviceId -> pad
    // Lazy: needs [settings], which is created in onCreate.
    private val ports by lazy { PortAssigner(preferred = settings.controllerPorts) }
    private var touchState = TouchState()
    private val lastSent = arrayOfNulls<PadState>(4)
    private var lastPadDeviceId: Int? = null

    private val inputListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = Unit
        override fun onInputDeviceChanged(deviceId: Int) = Unit
        override fun onInputDeviceRemoved(deviceId: Int) {
            pads.remove(deviceId)
            ports.release(deviceId)
            if (lastPadDeviceId == deviceId) lastPadDeviceId = null
            if (touchVisibility == TouchVisibility.AUTO && pads.isEmpty()) touchVisible = true
            pushInput()
        }
    }

    // ================================================================ lifecycle
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        settings = AppSettings(this)
        val db = (application as Den64App).database
        profiles = ProfileRepository(db)
        rumble = RumbleController(this)
        saveStates = SaveStateRepository(this, db)
        touchVisibility = settings.touchVisibility
        touchVisible = touchVisibility != TouchVisibility.NEVER
        requestedOrientation = settings.orientation.activityInfo()

        surfaceView = SurfaceView(this).also { it.holder.addCallback(this) }
        val overlay = ComposeView(this).apply { setContent { Den64Theme { Overlay() } } }
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(surfaceView, FrameLayout.LayoutParams(-1, -1))
            addView(overlay, FrameLayout.LayoutParams(-1, -1))
        }
        setContentView(root)
        // Portrait or landscape follows the actual window shape (also right for split screen).
        root.addOnLayoutChangeListener { v, l, t, r, b, ol, ot, or_, ob ->
            if (r - l != or_ - ol || b - t != ob - ot) v.post { applyViewport() }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = when {
                gameSettingsOpen -> closeGameSettings()
                editingLayout -> finishEditing()
                capturing != null -> cancelCapture()
                remapping -> closeRemap()
                cheatsOpen -> closeCheats()
                menuOpen -> resume()
                phase is Phase.Failed -> finish()
                else -> openMenu()
            }
        })
        getSystemService(InputManager::class.java).registerInputDeviceListener(inputListener, null)

        val gameId = intent.getLongExtra(EXTRA_GAME_ID, -1)
        forcedResume = intent.getBooleanExtra(EXTRA_RESUME, false)
        lifecycleScope.launch {
            val error = withContext(Dispatchers.IO) { boot(gameId) }
            if (error != null) {
                phase = Phase.Failed(error)
                return@launch
            }
            gameLoaded = true
            phase = Phase.Running
            if (resumedFromAuto && forcedResume) {
                showToast("Applied · ${videoLabel(runningVideo)}")
            } else if (resumedFromAuto) {
                resumedBanner = true
                lifecycleScope.launch { delay(8000); resumedBanner = false }
            }
            holder?.let { NativeBridge.setSurface(it.surface) } // surface may have arrived during boot
            applyViewport()
            updateRunning()
            startLoops()
        }
    }

    /** @return null on success, else a message for the player. Runs on Dispatchers.IO. */
    private suspend fun boot(gameId: Long): String? {
        val db = (application as Den64App).database
        val g = db.games().get(gameId) ?: return "This game is no longer in your library."
        val gs = db.gameSettings().get(gameId)
        game = g
        gameSettings = gs
        // This game's own orientation (Game settings) wins over the all-games one.
        settings.orientationFor(gs).activityInfo().let { o -> runOnUiThread { requestedOrientation = o } }
        preset = settings.presetFor(gs)
        // Smart default: memory-card-only games get a Memory Pak, cartridge-save games with
        // rumble get a Rumble Pak (GameDb). The player's own choice always wins.
        val db64 = GameDb.load(this)
        gameInfo = db64[g.crcKey]
        transferReady = TransferPak.isSetUp(filesDir, g.crcKey)
        pak = db64.pakFor(g.crcKey, gs?.pakType).let { if (it == PakType.TRANSFER && !transferReady) PakType.MEMORY else it }
        pakIsAuto = gs?.pakType == null
        expansionPak = db64.expansionPakFor(g.crcKey, gs?.expansionPak)
        runningExpansion = expansionPak
        runningVideo = wantedVideo()
        runningHiRes = hiResActive()
        gameButtons = gs?.buttonMap?.let { GamepadProfile.decode(it) }
        layoutLandscape = profiles.touchLayout(portrait = false)
        layoutPortrait = profiles.touchLayout(portrait = true)
        layout = if (portrait) layoutPortrait else layoutLandscape

        var rom = try {
            RomLoader.loadDirect(contentResolver, Uri.parse(g.documentUri), g.zipEntry, cacheDir)
        } catch (e: SecurityException) {
            return "Den64 lost access to this file. Open Settings → ROM folders and add the folder again."
        } catch (e: Exception) {
            return "Couldn't read ${g.fileName}: ${e.message ?: "file missing or moved"}. Try “Rescan folders”."
        }
        // ROM-hack / translation patch for this game: applied in memory, the file is untouched.
        var saveKey = rom.header.crcKey
        RomPatches.find(filesDir, g.id)?.let { patchFile ->
            val patchName = RomPatches.displayName(filesDir, g.id) ?: patchFile.name
            try {
                val patch = patchFile.readBytes()
                val source = ByteArray(rom.size).also { rom.buffer.duplicate().apply { position(0); limit(rom.size) }.get(it) }
                rom = RomLoader.directFromBytes(RomPatcher.apply(source, patch), rom.displayName)
                // A hack often keeps the original's header: give it its own battery save.
                saveKey = "${rom.header.crcKey}-P%08X".format(java.util.zip.CRC32().apply { update(patch) }.value)
            } catch (e: RomPatcher.PatchException) {
                return "Couldn't apply $patchName: ${e.message} Remove or change it in the game's details."
            } catch (e: OutOfMemoryError) {
                return "Not enough memory to apply $patchName on this device."
            }
        }
        val system = File(filesDir, "system").apply { mkdirs() }
        val saves = File(filesDir, "saves").apply { mkdirs() }
        NativeBridge.start(system.absolutePath, saves.absolutePath)?.let { return it }
        NativeBridge.setOptions(currentCoreOptions())
        val sram = File(saves, "$saveKey.srm").absolutePath
        // With a Game Boy game set up, the core finds it (and its save) next to this path.
        val virtualPath = if (transferReady) TransferPak.virtualPath(filesDir, g.crcKey) else rom.displayName
        NativeBridge.loadGameDirect(rom.buffer, rom.size, virtualPath, sram)?.let { return it }
        NativeBridge.setScreenFilter(settings.screenFilterFor(gs).nativeId)
        NativeBridge.setVolume(settings.gameVolume / 100f)
        cheats = db.cheats().forGame(g.id)
        applyCheats()
        // Lemuroid-style pick-up-and-play: continue from the Auto slot (with "Start fresh").
        if ((forcedResume || settings.autoResumeFor(gs)) && saveStates.has(g, SaveSlots.AUTO)) {
            resumedFromAuto = saveStates.load(g, SaveSlots.AUTO)
        }
        return null
    }

    private fun wantedVideo() = VideoSetup(
        preset.renderFactor(gameSettings?.upscaleFactor), gameSettings?.widescreen == true,
    )

    private fun videoLabel(v: VideoSetup) =
        (if (v.factor == 0) "Performance" else "${v.factor}×") + if (v.widescreen) " · 16:9" else " · 4:3"

    private fun currentCoreOptions(): Map<String, String> {
        val hiRes = hiResActive()
        return if (settings.softwareRenderer) {
            softwareRendererOptions(dynarecAvailable) + pak.coreOptions() + extrasOptions(expansionPak, false)
        } else {
            preset.coreOptions(
                dynarecAvailable, pak,
                widescreen = gameSettings?.widescreen == true,
                upscaleFactor = gameSettings?.upscaleFactor,
                expansionPak = expansionPak,
                hiResTextures = hiRes,
            )
        }
    }

    private fun hiResActive() = settings.hiResTexturesFor(gameSettings) && TexturePacks.hasAny(filesDir)

    /** Resolution, aspect, Expansion Pak or texture packs differ from what the game was started with. */
    private fun needsRestart() =
        (!settings.softwareRenderer && (wantedVideo() != runningVideo || hiResActive() != runningHiRes)) ||
            expansionPak != runningExpansion

    /** Sends the enabled cheats to the core (call off the main thread). */
    private fun applyCheats() {
        cheatsSupported = NativeBridge.setCheats(cheats.filter { it.enabled }.map { it.code })
    }

    // ---- portrait / landscape
    private fun ScreenOrientation.activityInfo() = when (this) {
        ScreenOrientation.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        ScreenOrientation.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        ScreenOrientation.AUTO -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        surfaceView.post { applyViewport() }
    }

    /**
     * Landscape: the picture fills the screen (letterboxed by the renderer). Portrait: the
     * picture takes the top, below any camera cutout, and touch controls get the rest.
     */
    private fun applyViewport() {
        val root = surfaceView.parent as? View ?: return
        val w = root.width
        val h = root.height
        if (w == 0 || h == 0) return
        val nowPortrait = h > w
        val lp = surfaceView.layoutParams as FrameLayout.LayoutParams
        if (nowPortrait) {
            val aspect = if (runningVideo.widescreen) 16f / 9f else 4f / 3f
            val top = if (Build.VERSION.SDK_INT >= 28) root.rootWindowInsets?.displayCutout?.safeInsetTop ?: 0 else 0
            val vh = (w / aspect).roundToInt().coerceAtMost(h / 2)
            if (lp.height != vh || lp.topMargin != top || lp.gravity != Gravity.TOP) {
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT
                lp.height = vh
                lp.topMargin = top
                lp.gravity = Gravity.TOP
                surfaceView.layoutParams = lp
            }
            controlsTopPx = top + vh
        } else {
            if (lp.height != ViewGroup.LayoutParams.MATCH_PARENT || lp.topMargin != 0) {
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT
                lp.height = ViewGroup.LayoutParams.MATCH_PARENT
                lp.topMargin = 0
                lp.gravity = Gravity.NO_GRAVITY
                surfaceView.layoutParams = lp
            }
            controlsTopPx = 0
        }
        if (nowPortrait != portrait || layout !== (if (nowPortrait) layoutPortrait else layoutLandscape)) {
            if (!editingLayout) {
                portrait = nowPortrait
                layout = if (nowPortrait) layoutPortrait else layoutLandscape
            }
        }
    }

    private fun startLoops() {
        jobs += lifecycleScope.launch { // Play time + crash recovery (rolling state every N minutes of actual play)
            var playedSince = 0L
            while (isActive) {
                delay(RECOVERY_TICK_MS)
                val minutes = settings.recoveryMinutes
                if (!isRunning()) continue
                game?.let { g -> withContext(Dispatchers.IO) { runCatching { PlayTime.add(filesDir, g.crcKey, RECOVERY_TICK_MS / 1000) } } }
                if (minutes == 0) continue
                playedSince += RECOVERY_TICK_MS
                if (playedSince < minutes * 60_000L) continue
                val g = game ?: continue
                playedSince = 0
                withContext(Dispatchers.IO) {
                    if (saveStates.saveRecovery(g)) saveStates.record(g, SaveSlots.RECOVERY)
                }
            }
        }
        jobs += lifecycleScope.launch { // FPS counter
            var lastFrames = NativeBridge.stats().framesRun
            var lastTime = System.nanoTime()
            while (isActive) {
                delay(500)
                if (!settings.showFps) { fpsText = null; continue }
                val s = NativeBridge.stats()
                val now = System.nanoTime()
                fpsText = "%.0f fps".format((s.framesRun - lastFrames) * 1e9 / (now - lastTime))
                lastFrames = s.framesRun; lastTime = now
            }
        }
        jobs += lifecycleScope.launch { // Rumble Pak -> vibration
            while (isActive) {
                delay(RumbleController.POLL_MS)
                if (!settings.rumble || pak != PakType.RUMBLE || !isRunning()) continue
                for (port in 0..3) {
                    val device = ports.assigned().entries.firstOrNull { it.value == port }?.key?.let { pads[it]?.device }
                    if (port > 0 && device == null) continue
                    rumble.update(port, NativeBridge.rumble(port), device)
                }
            }
        }
    }

    private fun isRunning() = gameLoaded && resumed && surfaceReady && !menuOpen && !editingLayout && !gameSettingsOpen

    private fun updateRunning() {
        if (!gameLoaded) return
        val run = isRunning()
        NativeBridge.setPaused(!run)
        val now = SystemClock.elapsedRealtime()
        if (run && playStartedAt == 0L) playStartedAt = now
        if (!run && playStartedAt != 0L) { playedMs += now - playStartedAt; playStartedAt = 0L }
        if (!run) rumble.stopAll(pads.values.map { it.device })
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        updateRunning()
    }

    override fun onPause() {
        resumed = false
        updateRunning()
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        // Backgrounded: Android may kill us without onDestroy, so write the Auto slot now.
        if (!isFinishing && !restarting && gameLoaded && settings.autoSaveOnExit) {
            val g = game ?: return
            lifecycleScope.launch(Dispatchers.IO) { if (saveStates.save(g, SaveSlots.AUTO)) saveStates.record(g, SaveSlots.AUTO) }
        }
    }

    override fun onDestroy() {
        jobs.forEach { it.cancel() }
        getSystemService(InputManager::class.java).unregisterInputDeviceListener(inputListener)
        super.onDestroy()
        if (isFinishing) {
            updateRunning()
            // Everything that must happen on the way out (Auto-save, play time, battery-save flush
            // and core shutdown) runs in order on one worker thread with ONE shared time budget,
            // well under Android's 5 s ANR limit. A wedged ROM (retro_run() never returns) or slow
            // storage can't freeze the exit: after the budget the process is killed regardless.
            // Every file write is atomic (temp file + rename), so a cut-off write leaves the old file.
            val g = game
            val autoSave = gameLoaded && settings.autoSaveOnExit && !restarting
            val seconds = playedMs / 1000
            val db = (application as Den64App).database
            val shutdown = Thread {
                if (g != null) {
                    if (autoSave) runCatching {
                        if (saveStates.save(g, SaveSlots.AUTO)) runBlocking { saveStates.record(g, SaveSlots.AUTO) }
                    }
                    runCatching { runBlocking { db.games().recordPlay(g.id, System.currentTimeMillis(), seconds) } }
                }
                NativeBridge.stop()
            }.apply { start() }
            shutdown.join(EXIT_BUDGET_MS)
            Process.killProcess(Process.myPid())
        }
    }

    // ================================================================ surface
    override fun surfaceCreated(holder: SurfaceHolder) {
        this.holder = holder
        surfaceReady = true
        if (gameLoaded) NativeBridge.setSurface(holder.surface)
        updateRunning()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        // The renderer reads the window size every frame; nothing to do.
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surfaceReady = false
        this.holder = null
        updateRunning()
        if (gameLoaded) NativeBridge.setSurface(null) // blocks until the render thread lets go
    }

    // ================================================================ overlay
    @androidx.compose.runtime.Composable
    private fun Overlay() {
        Box(Modifier.fillMaxSize()) {
            when (val p = phase) {
                Phase.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is Phase.Failed -> Column(
                    Modifier.align(Alignment.Center).padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(p.message, color = androidx.compose.ui.graphics.Color.White, textAlign = TextAlign.Center)
                    Button(onClick = { finish() }) { Text("Back to library") }
                }
                Phase.Running -> {
                    if ((touchVisible && !menuOpen) || editingLayout) {
                        val topDp = with(LocalDensity.current) { controlsTopPx.toDp() }
                        Box(Modifier.fillMaxSize().padding(top = topDp)) { TouchControls(
                            layout = layout,
                            editing = editingLayout,
                            haptics = settings.haptics,
                            onState = { s -> touchState = s; pushInput() },
                            onMenu = ::openMenu,
                            onLayoutChange = { layout = it },
                            onEditDone = ::finishEditing,
                            onEditReset = {
                                layout = if (portrait) TouchLayout.PORTRAIT_DEFAULT else TouchLayout.DEFAULT
                            },
                            fastForwardActive = ffSpeed > 1,
                            onFastForward = ::toggleFastForward,
                        ) }
                    } else if (!touchVisible && !menuOpen && touchVisibility == TouchVisibility.AUTO) {
                        // Hidden because a controller is in use: any tap brings the buttons back.
                        Box(Modifier.fillMaxSize().clickable(
                            interactionSource = remember { MutableInteractionSource() }, indication = null,
                        ) { touchVisible = true })
                    }
                    val status = listOfNotNull(fpsText, if (ffSpeed > 1) "▶▶ ${ffSpeed}×" else null)
                    if (status.isNotEmpty()) {
                        Text(status.joinToString("  ·  "), color = androidx.compose.ui.graphics.Color.White,
                            modifier = Modifier.align(Alignment.TopStart).padding(12.dp))
                    }
                    if (resumedBanner && !menuOpen) {
                        androidx.compose.foundation.layout.Row(
                            Modifier.align(Alignment.TopCenter).padding(top = 56.dp)
                                .androidxBackground(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Resumed where you left off", color = androidx.compose.ui.graphics.Color.White,
                                modifier = Modifier.padding(start = 16.dp))
                            androidx.compose.material3.TextButton(onClick = {
                                resumedBanner = false
                                NativeBridge.reset()
                                showToast("Started fresh (your Auto-save is kept until you exit)")
                            }) { Text("Start fresh") }
                        }
                    }
                    if (undoBanner && !menuOpen) {
                        Row(
                            Modifier.align(Alignment.TopCenter).padding(top = 56.dp).androidxBackground(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("State loaded", color = androidx.compose.ui.graphics.Color.White,
                                modifier = Modifier.padding(start = 16.dp))
                            TextButton(onClick = ::undoLoad) { Text("Undo") }
                        }
                    }
                    toast?.let {
                        Text(it, color = androidx.compose.ui.graphics.Color.White,
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp).androidxBackground()
                                .padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                    if (menuOpen) menuModel?.let { PauseMenu(it, this@EmulationActivity) }
                    if (gameSettingsOpen) game?.let { g ->
                        GameSettingsSheet(
                            gameTitle = g.displayTitle,
                            own = gameSettings ?: GameSettings(g.id),
                            all = settings,
                            onChange = ::applyGameSettings,
                            onDismiss = ::closeGameSettings,
                            note = "Changes apply straight away. Resolution, aspect ratio and texture packs restart the game where you left off when you close this.",
                        )
                    }
                    orientationScope?.let { o ->
                        AlertDialog(
                            onDismissRequest = { orientationScope = null },
                            title = { Text("${o.label} for…") },
                            text = { Text("Use ${o.label.lowercase()} just for this game, or for all games? You can change it later in Game settings.") },
                            confirmButton = {
                                TextButton(onClick = { orientationScope = null; applyOrientation(o, thisGameOnly = true) }) { Text("This game only") }
                            },
                            dismissButton = {
                                TextButton(onClick = { orientationScope = null; applyOrientation(o, thisGameOnly = false) }) { Text("All games") }
                            },
                        )
                    }
                }
            }
        }
    }

    // ================================================================ pause menu
    private fun openMenu() {
        if (phase !is Phase.Running || menuOpen) return
        refreshMenuModel()
        menuOpen = true
        touchState = TouchState()
        pushInput()
        updateRunning()
    }

    private fun refreshMenuModel() {
        val pad = lastPadDeviceId?.let { pads[it] }
        val slots = game?.let { saveStates.list(it) }.orEmpty()
        menuModel = PauseMenuModel(
            title = game?.displayTitle ?: "",
            preset = preset,
            pak = pak,
            touchVisibility = touchVisibility,
            padName = pad?.device?.name,
            padProfile = pad?.input?.profile,
            remapProfile = pad?.let { if (remapForGame) gameButtons?.let { gb -> it.deviceProfile.withButtonsFrom(gb) } ?: it.deviceProfile else it.deviceProfile },
            remapForGame = remapForGame,
            hasGameLayout = gameButtons != null,
            fastForward = ffSpeed,
            fastForwardSpeed = settings.fastForwardSpeedFor(gameSettings),
            slots = slots,
            hasQuickSave = slots.any { it.slot == SaveSlots.QUICK },
            pakIsAuto = pakIsAuto,
            autoPak = gameInfo?.recommendedPak ?: PakType.MEMORY,
            upscale = gameSettings?.upscaleFactor,
            presetFactor = preset.renderFactor(null),
            widescreen = gameSettings?.widescreen == true,
            needsRestart = needsRestart(),
            softwareRenderer = settings.softwareRenderer,
            remapping = remapping && pad != null,
            capturing = capturing,
            orientation = settings.orientationFor(gameSettings),
            screenFilter = settings.screenFilterFor(gameSettings),
            ownSettings = gameSettings.ownCount(),
            cheatsOpen = cheatsOpen,
            cheats = cheats,
            cheatsSupported = cheatsSupported,
            expansionPak = expansionPak,
            expansionIsAuto = gameSettings?.expansionPak == null,
            transferReady = transferReady,
            undoAvailable = undoAvailable,
            controllers = pads.entries.mapNotNull { (id, p) ->
                ports.portFor(id, p.device.descriptor)?.let { port -> ControllerInfo(id, p.device.name, port) }
            }.sortedBy { it.port },
            gameVolume = settings.gameVolume,
            recoveryMinutes = settings.recoveryMinutes,
        )
    }

    private fun showToast(text: String) {
        toast = text
        toastJob?.cancel()
        toastJob = lifecycleScope.launch { delay(2500); toast = null }
    }

    // ---- save states (all disk + native work off the main thread)
    override fun quickSave() = saveSlot(SaveSlots.QUICK)
    override fun quickLoad() = loadSlot(SaveSlots.QUICK)

    override fun saveSlot(slot: Int) {
        val g = game ?: return
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { saveStates.save(g, slot).also { if (it) saveStates.record(g, slot) } }
            showToast(if (ok) "Saved · ${SaveSlots.label(slot)}" else "Couldn't save")
            if (menuOpen) refreshMenuModel()
        }
    }

    override fun loadSlot(slot: Int) {
        val g = game ?: return
        lifecycleScope.launch {
            val ok: Boolean? = withContext(Dispatchers.IO) {
                if (!saveStates.has(g, slot)) {
                    null
                } else {
                    // Keep "right now" so a load pressed by mistake can be undone.
                    undoAvailable = NativeBridge.saveState(undoFile.absolutePath)
                    saveStates.load(g, slot)
                }
            }
            if (ok == null) { showToast("${SaveSlots.label(slot)} is empty"); return@launch }
            if (ok) {
                showToast("Loaded · ${SaveSlots.label(slot)}")
                if (undoAvailable) showUndoBanner()
            } else {
                showToast(loadFailureMessage(g, slot))
            }
            if (ok && menuOpen) resume()
        }
    }

    private fun showUndoBanner() {
        undoBanner = true
        undoJob?.cancel()
        undoJob = lifecycleScope.launch { delay(6000); undoBanner = false }
    }

    /** Goes back to the moment just before the last state load. */
    override fun undoLoad() {
        if (!undoAvailable) return
        undoBanner = false
        undoJob?.cancel()
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { NativeBridge.loadState(undoFile.absolutePath) }
            undoAvailable = false
            showToast(if (ok) "Undone: back to before the load" else "Couldn't undo")
            if (menuOpen) { refreshMenuModel(); if (ok) resume() }
        }
    }

    /** A state from an older Den64/core version can't always be read: say so plainly. */
    private suspend fun loadFailureMessage(g: Game, slot: Int): String {
        val saved = withContext(Dispatchers.IO) {
            runCatching { (application as Den64App).database.saveStates().get(g.id, slot)?.coreVersion }.getOrNull()
        }
        val now = runCatching { NativeBridge.coreName() }.getOrNull()
        return if (saved != null && now != null && saved != now) {
            "That state was made by an older version of Den64 and can't be loaded. Your in-game save is safe."
        } else {
            "Couldn't load that state"
        }
    }

    override fun deleteSlot(slot: Int) {
        val g = game ?: return
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { saveStates.delete(g, slot) }
            refreshMenuModel()
        }
    }

    // ---- fast-forward
    override fun setFastForward(speed: Int) {
        ffSpeed = speed.coerceIn(1, 4)
        if (ffSpeed > 1) {
            // Updates this game's own speed if it has one, else the all-games speed.
            if (gameSettings?.fastForwardSpeed != null) saveGameSettings { it.copy(fastForwardSpeed = ffSpeed) }
            else settings.fastForwardSpeed = ffSpeed
        }
        NativeBridge.setFastForward(ffSpeed)
        if (menuOpen) refreshMenuModel()
    }

    private fun toggleFastForward() = setFastForward(if (ffSpeed > 1) 1 else settings.fastForwardSpeedFor(gameSettings))

    override fun resume() {
        captureJob?.cancel()
        capturing = null
        remapping = false
        cheatsOpen = false
        menuOpen = false
        updateRunning()
    }

    override fun reset() {
        NativeBridge.reset()
        resume()
    }

    override fun exit() = finish()

    override fun setPreset(p: GraphicsPreset) {
        preset = p
        NativeBridge.setOptions(currentCoreOptions()) // filtering applies now, resolution on next start
        saveGameSettings { it.copy(graphicsPreset = p) }
        refreshMenuModel()
    }

    override fun setPak(p: PakType?) {
        val g = game ?: return
        if (p == PakType.TRANSFER && !transferReady) return
        pak = GameDb.load(this).pakFor(g.crcKey, p)
        pakIsAuto = p == null
        NativeBridge.setOptions(pak.coreOptions())
        saveGameSettings { it.copy(pakType = p) }
        refreshMenuModel()
    }

    override fun setExpansionPak(on: Boolean?) {
        val g = game ?: return
        expansionPak = GameDb.load(this).expansionPakFor(g.crcKey, on)
        saveGameSettings { it.copy(expansionPak = on) }
        refreshMenuModel()
    }

    /**
     * Pause-menu orientation: a game with its own orientation just gets it updated; otherwise
     * the player is asked whether the choice is for this game only or for all games.
     */
    override fun setOrientation(o: ScreenOrientation) {
        if (o == settings.orientationFor(gameSettings)) return
        if (gameSettings?.orientation != null) applyOrientation(o, thisGameOnly = true)
        else orientationScope = o
    }

    private fun applyOrientation(o: ScreenOrientation, thisGameOnly: Boolean) {
        if (thisGameOnly) saveGameSettings { it.copy(orientation = o) } else settings.orientation = o
        requestedOrientation = settings.orientationFor(gameSettings).activityInfo()
        refreshMenuModel()
    }

    /** Updates this game's own filter if it has one, else the all-games filter. */
    override fun setScreenFilter(f: ScreenFilter) {
        if (gameSettings?.screenFilter != null) saveGameSettings { it.copy(screenFilter = f) } else settings.screenFilter = f
        NativeBridge.setScreenFilter(settings.screenFilterFor(gameSettings).nativeId)
        refreshMenuModel()
    }

    // ---- Game settings (pause menu → Game settings): the game stays paused while it's open
    override fun openGameSettings() {
        menuOpen = false
        gameSettingsOpen = true
        updateRunning()
    }

    /** Saves the sheet's change and applies it straight away. */
    private fun applyGameSettings(updated: GameSettings) {
        saveGameSettings { updated }
        preset = settings.presetFor(updated)
        if (!settings.softwareRenderer) NativeBridge.setOptions(currentCoreOptions())
        requestedOrientation = settings.orientationFor(updated).activityInfo()
        NativeBridge.setScreenFilter(settings.screenFilterFor(updated).nativeId)
        if (ffSpeed > 1) {
            ffSpeed = settings.fastForwardSpeedFor(updated)
            NativeBridge.setFastForward(ffSpeed)
        }
    }

    /** Back to the game; resolution, aspect and texture-pack changes restart it where it was. */
    private fun closeGameSettings() {
        gameSettingsOpen = false
        if (needsRestart()) restartToApply() else updateRunning()
    }

    // ---- cheats
    override fun openCheats() { cheatsOpen = true; refreshMenuModel() }

    override fun closeCheats() { cheatsOpen = false; refreshMenuModel() }

    /** @return an error for the player, or null when the cheat was added. */
    override fun addCheat(name: String, code: String): String? {
        val g = game ?: return "No game"
        val parsed = CheatCodes.parse(code)
        if (parsed is CheatCodes.Result.Error) return parsed.message
        parsed as CheatCodes.Result.Ok
        val cheat = Cheat(gameId = g.id, name = name.trim().ifEmpty { "Cheat ${cheats.size + 1}" }.take(60),
            code = parsed.code, enabled = true)
        updateCheats { db ->
            val id = db.cheats().upsert(cheat)
            cheats + cheat.copy(id = id)
        }
        return null
    }

    override fun toggleCheat(id: Long, enabled: Boolean) = updateCheats { db ->
        db.cheats().setEnabled(id, enabled)
        cheats.map { if (it.id == id) it.copy(enabled = enabled) else it }
    }

    override fun deleteCheat(id: Long) = updateCheats { db ->
        db.cheats().delete(id)
        cheats.filter { it.id != id }
    }

    private fun updateCheats(change: suspend (com.quillandcell.den64.data.AppDatabase) -> List<Cheat>) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                cheats = change((application as Den64App).database)
                applyCheats()
            }
            refreshMenuModel()
        }
    }

    // ---- resolution / widescreen (need a restart: GLideN64 sizes its buffers at boot)
    override fun setUpscale(factor: Int?) {
        saveGameSettings { it.copy(upscaleFactor = factor) }
        refreshMenuModel()
    }

    override fun setWidescreen(on: Boolean) {
        saveGameSettings { it.copy(widescreen = on) }
        refreshMenuModel()
    }

    /**
     * Saves to the Auto slot, ends this :emu process and starts the game again (via
     * [RestartActivity] in the main process, which waits for this one to be gone) so the new
     * resolution/aspect take effect. The player lands back exactly where they were.
     */
    override fun restartToApply() {
        val g = game ?: return
        if (restarting) return
        restarting = true
        menuOpen = false
        updateRunning()
        phase = Phase.Loading
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                // Let the DB write from saveGameSettings land before the new process reads it.
                (application as Den64App).database.gameSettings().upsert(gameSettings ?: GameSettings(g.id))
                if (saveStates.save(g, SaveSlots.AUTO)) saveStates.record(g, SaveSlots.AUTO)
            }
            startActivity(RestartActivity.intent(this@EmulationActivity, g.id))
            finish()
        }
    }

    // ---- button remapping (pause menu → Controller → Remap buttons)
    override fun openRemap() { remapping = true; refreshMenuModel() }

    override fun closeRemap() { cancelCapture(); remapping = false; refreshMenuModel() }

    override fun startCapture(button: N64Button) {
        capturing = button
        captureJob?.cancel()
        captureJob = lifecycleScope.launch { delay(10_000); cancelCapture() }
        refreshMenuModel()
    }

    override fun cancelCapture() {
        captureJob?.cancel()
        capturing = null
        refreshMenuModel()
    }

    override fun clearBinding(button: N64Button) {
        remapBase()?.let { applyRemap(it.unbind(button)) }
    }

    override fun resetBindings() {
        remapBase()?.let { applyRemap(it.withDefaultButtons()) }
    }

    override fun setRemapForGame(forGame: Boolean) {
        remapForGame = forGame
        refreshMenuModel()
    }

    /** Drops this game's own layout: every controller goes back to its own buttons. */
    override fun clearGameLayout() {
        gameButtons = null
        saveGameSettings { it.copy(buttonMap = null) }
        refreshPadProfiles()
        refreshMenuModel()
    }

    /** The layout the remap screen is editing right now. */
    private fun remapBase(): GamepadProfile? {
        val pad = lastPadDeviceId?.let { pads[it] } ?: return null
        val gb = gameButtons
        return if (remapForGame && gb != null) pad.deviceProfile.withButtonsFrom(gb) else pad.deviceProfile
    }

    private fun applyRemap(updated: GamepadProfile) {
        val pad = lastPadDeviceId?.let { pads[it] } ?: return
        if (remapForGame) {
            gameButtons = updated
            saveGameSettings { it.copy(buttonMap = updated.encode()) }
        } else {
            pad.deviceProfile = pad.deviceProfile.withButtonsFrom(updated)
            val p = pad.deviceProfile
            lifecycleScope.launch(Dispatchers.IO) { profiles.saveGamepadProfile(pad.device.descriptor, p) }
        }
        refreshPadProfiles()
        refreshMenuModel()
    }

    /** Live profile of every controller = its own settings + this game's buttons, if any. */
    private fun refreshPadProfiles() {
        val gb = gameButtons
        pads.values.forEach { it.input.profile = if (gb != null) it.deviceProfile.withButtonsFrom(gb) else it.deviceProfile }
    }

    /** @return true if the event was used by an active capture. */
    private fun captureInput(deviceId: Int, keyCode: Int?): Boolean {
        val button = capturing ?: return false
        if (deviceId != lastPadDeviceId) return true // only the controller being remapped
        when {
            keyCode == null -> return true
            keyCode in GamepadProfile.RESERVED -> cancelCapture()
            GamepadProfile.isBindable(keyCode) -> {
                if (pads[deviceId] == null) return true
                captureJob?.cancel()
                capturing = null
                remapBase()?.let { applyRemap(it.rebind(button, keyCode)) }
                val name = GamepadProfile.keyLabel(keyCode) ?: KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_")
                showToast("${button.label} → $name")
            }
        }
        return true
    }

    override fun setControllerPort(deviceId: Int, port: Int) {
        ports.assign(deviceId, port)
        settings.controllerPorts = settings.controllerPorts + ports.preferences()
        pushInput()
        refreshMenuModel()
    }

    override fun setGameVolume(percent: Int) {
        settings.gameVolume = percent
        NativeBridge.setVolume(percent / 100f)
        refreshMenuModel()
    }

    override fun setRecoveryMinutes(minutes: Int) {
        settings.recoveryMinutes = minutes
        refreshMenuModel()
    }

    override fun setTouchVisibility(v: TouchVisibility) {
        touchVisibility = v
        settings.touchVisibility = v
        touchVisible = v != TouchVisibility.NEVER
        refreshMenuModel()
    }

    override fun editTouchLayout() {
        menuOpen = false
        editingLayout = true
        updateRunning() // stays paused while editing
    }

    private fun finishEditing() {
        editingLayout = false
        val l = layout
        val forPortrait = portrait
        if (forPortrait) layoutPortrait = l else layoutLandscape = l
        lifecycleScope.launch(Dispatchers.IO) { profiles.saveTouchLayout(l, portrait = forPortrait) }
        updateRunning()
        applyViewport() // the window may have rotated while editing
    }

    /** Stick sliders / C-button switch in the pause menu (p = the live profile, edited). */
    override fun setPadProfile(p: GamepadProfile) {
        val pad = lastPadDeviceId?.let { pads[it] } ?: return
        val gb = gameButtons
        if (gb != null) {
            // Stick feel belongs to the controller; the C-button switch belongs to the game layout.
            if (gb.cButtonModifier != p.cButtonModifier) {
                gameButtons = gb.copy(cButtonModifier = p.cButtonModifier)
                saveGameSettings { it.copy(buttonMap = gameButtons?.encode()) }
            }
            pad.deviceProfile = pad.deviceProfile.copy(stickDeadzone = p.stickDeadzone, stickRange = p.stickRange)
        } else {
            pad.deviceProfile = p
        }
        val saved = pad.deviceProfile
        lifecycleScope.launch(Dispatchers.IO) { profiles.saveGamepadProfile(pad.device.descriptor, saved) }
        refreshPadProfiles()
        refreshMenuModel()
    }

    private fun saveGameSettings(change: (GameSettings) -> GameSettings) {
        val g = game ?: return
        val updated = change(gameSettings ?: GameSettings(g.id))
        gameSettings = updated
        lifecycleScope.launch(Dispatchers.IO) { (application as Den64App).database.gameSettings().upsert(updated) }
    }

    // ================================================================ gamepads
    @SuppressLint("RestrictedApi") // lint false positive: Activity.dispatchKeyEvent is public API
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val device = event.device
        if (device == null || !isGamepad(event.source) || phase !is Phase.Running) return super.dispatchKeyEvent(event)
        if (menuOpen && capturing != null) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                captureInput(device.id, event.keyCode)
                swallowKeyUp = event.keyCode
            }
            return true
        }
        if (event.action == KeyEvent.ACTION_UP && swallowKeyUp == event.keyCode) {
            swallowKeyUp = null
            return true
        }
        if (menuOpen && remapping && event.keyCode in listOf(Keys.BUTTON_B, Keys.BUTTON_MODE, Keys.BUTTON_START)) {
            if (event.action == KeyEvent.ACTION_UP) closeRemap()
            return true
        }
        if (menuOpen) {
            // Let Compose handle D-pad focus; map pad buttons to menu actions.
            return when (event.keyCode) {
                Keys.BUTTON_B, Keys.BUTTON_MODE -> { if (event.action == KeyEvent.ACTION_UP) resume(); true }
                Keys.BUTTON_START -> { if (event.action == KeyEvent.ACTION_UP) resume(); true }
                Keys.BUTTON_A -> super.dispatchKeyEvent(KeyEvent(event.action, KeyEvent.KEYCODE_DPAD_CENTER))
                else -> super.dispatchKeyEvent(event)
            }
        }
        if (editingLayout) return super.dispatchKeyEvent(event)
        val pad = padFor(device)
        if (event.repeatCount > 0) return true
        return when (pad.input.onKey(event.keyCode, event.action == KeyEvent.ACTION_DOWN)) {
            KeyResult.IGNORED -> super.dispatchKeyEvent(event)
            KeyResult.OPEN_MENU -> { pad.input.reset(); pushInput(); openMenu(); true }
            KeyResult.QUICK_SAVE -> { pushInput(); quickSave(); true }
            KeyResult.QUICK_LOAD -> { pushInput(); quickLoad(); true }
            KeyResult.FAST_FORWARD -> { pushInput(); toggleFastForward(); true }
            KeyResult.CONSUMED -> { onPadUsed(device.id); pushInput(); true }
        }
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val device = event.device
        if (device != null && capturing != null && isGamepad(event.source) && event.action == MotionEvent.ACTION_MOVE) {
            val code = GamepadInput.captureFromAxes(
                lt = maxOf(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE)),
                rt = maxOf(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS)),
                hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X),
                hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y),
            )
            if (code != null) captureInput(device.id, code)
            return true
        }
        if (device == null || !isGamepad(event.source) || event.action != MotionEvent.ACTION_MOVE ||
            phase !is Phase.Running || menuOpen || editingLayout
        ) return super.dispatchGenericMotionEvent(event)
        val pad = padFor(device)
        pad.input.onAxes(
            lx = event.getAxisValue(MotionEvent.AXIS_X),
            ly = event.getAxisValue(MotionEvent.AXIS_Y),
            rx = event.getAxisValue(MotionEvent.AXIS_Z),
            ry = event.getAxisValue(MotionEvent.AXIS_RZ),
            lt = maxOf(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE)),
            rt = maxOf(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS)),
            hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X),
            hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y),
        )
        // Idle Bluetooth sticks jitter; only count the pad as "in use" when it actually says
        // something after the deadzone, otherwise touch controls would re-hide right after a tap.
        if (pad.input.state() != PadState.NEUTRAL) onPadUsed(device.id)
        pushInput()
        return true
    }

    private fun padFor(device: InputDevice): Pad = pads.getOrPut(device.id) {
        val start = gameButtons?.let { GamepadProfile().withButtonsFrom(it) } ?: GamepadProfile()
        val pad = Pad(device, GamepadInput(start), GamepadProfile())
        // Load this controller's saved settings (created from the Modern Gamepad template).
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) { profiles.gamepadProfile(device.descriptor, device.name) }
            pad.deviceProfile = saved
            refreshPadProfiles()
        }
        pad
    }

    private fun onPadUsed(deviceId: Int) {
        lastPadDeviceId = deviceId
        if (touchVisibility == TouchVisibility.AUTO && touchVisible && !editingLayout) touchVisible = false
    }

    /** Recomputes every port and sends only what changed. */
    private fun pushInput() {
        val perPort = arrayOfNulls<PadState>(4)
        perPort[0] = touchState.toPad()
        for ((deviceId, pad) in pads) {
            val port = ports.portFor(deviceId, pad.device.descriptor) ?: continue
            val s = pad.input.state()
            perPort[port] = perPort[port]?.merge(s) ?: s
        }
        for (port in 0..3) {
            val s = perPort[port] ?: PadState.NEUTRAL
            if (s != lastSent[port]) {
                NativeBridge.setInput(port, s.mask, s.stickX, s.stickY, s.cX, s.cY)
                lastSent[port] = s
            }
        }
    }

    private fun isGamepad(source: Int) =
        source and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
            source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK
}

/** Translucent pill behind overlay text. */
private fun Modifier.androidxBackground(): Modifier =
    this.then(
        Modifier.background(
            androidx.compose.ui.graphics.Color(0xCC101418),
            androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        ),
    )
