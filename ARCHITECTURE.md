# Den64 (working title): N64 emulator for Android, architecture and build plan

Status: **Phases 1–2 verified on device (OnePlus CPH2749, Android 17). Phase 3 written, waiting for your build + review.**

---

## 1. Module layout

```
N64 Emulator/
├── app/          Kotlin + Compose (Material 3), MVVM, Room, SAF. Phase 1: test bench + licenses screen
├── emubridge/    libn64bridge.so: our libretro *frontend* (JNI, EGL/GLES 3, Oboe, input) + Kotlin API
├── n64core/      libmupen64plus_next_gles3.so: Mupen64Plus-Next + GLideN64 (GPLv2), built from
│                 the pinned upstream archive in third_party/ plus documented patches in patches/
├── tools/
│   ├── testrom/     make_test_rom.py: builds our own A/V test ROM (public domain boot code by krom)
│   ├── host-test/   Linux runner that boots ROMs through the same LibretroHost code, no GPU needed
│   └── gen_sources.py, dump.mk: regenerate the core source list when updating the core
└── homebrew-test-roms/n64-av-test.z64   copy this to the phone to try the Phase 1 test bench
```

```
 Compose UI ──► ViewModels ──► Repositories ──► Room (library, settings, states, profiles)
     │                              │
     │                              └──► SAF (OpenDocumentTree / OpenDocument), no storage permission
     ▼
 EmulationActivity (process ":emu") ──► NativeBridge (Kotlin, JNI via RegisterNatives)
                                              │
                         libn64bridge.so ─────┤  EmuSession thread: EGL ctx + GlRenderer + Oboe
                                              │  LibretroHost: env callbacks, options, input, A/V
                                              ▼  dlopen() + libretro C API only
                         libmupen64plus_next_gles3.so (GPLv2 core, unmodified + patches/)
```

## 2. Native libretro bridge

### Threads and processes
* **One emulation thread** (`EmuSession`) owns *everything* stateful: the EGL context, the GL objects, the core (`retro_*`), and save RAM and save states. Other threads only `post()` commands to it or wait on `call()` futures. Input (`setInput`) and stats are lock-free atomics.
* **Oboe callback thread** reads from a lock-free SPSC `AudioRing` (250 ms of 44.1 kHz stereo).
* **`:emu` process.** Libretro cores keep global state, so the emulator screen runs in its own process and kills it on exit. Every boot starts clean, and a crash in the core can't take down the library UI. Room uses `enableMultiInstanceInvalidation()` for the two processes.

### Video (OpenGL ES 3.0)
* EGL: ES3 context, RGBA8888 config. A **1×1 pbuffer** keeps the context alive whenever there is no window (backgrounded, rotating), so GLideN64's `context_reset` runs exactly once per game.
* Hardware path (GLideN64): the core renders into **our FBO** (RGBA8 texture + D24S8), via `get_current_framebuffer`. Then `GlRenderer` draws that texture to the window with a 2-triangle shader, letterboxed to the core's aspect ratio. `bottom_left_origin` means no flip.
* Software path (angrylion, for tests/reference): the XRGB8888 frame is uploaded to a texture and swizzled/flipped in the shader. A CPU copy is kept for screenshots, thumbnails and tests.
* `SET_GEOMETRY` / `SET_SYSTEM_AV_INFO` can arrive mid-frame, so FBO resizes are deferred until `retro_run()` returns.
* `get_proc_address`: `dlsym(libGLESv3)` first, then `eglGetProcAddress` (older Android doesn't return core functions from EGL).

### Audio
* The core outputs 44.1 kHz int16 stereo via `audio_sample_batch`, which goes into the `AudioRing`, then into the Oboe stream (LowLatency, Shared, `Usage::Game`). Oboe resamples to the device rate. Underruns play silence; route changes (Bluetooth/headphones) reopen the stream.
* Pacing (Phase 1): a time-based frame scheduler at the core's fps, plus swap-interval 1. **Phase 2:** add dynamic rate control (±0.5 % resampling based on ring fill), to remove the occasional crackle caused by clock drift over long sessions.

### Input
* The app's mapper produces a set of `N64Button`s plus 4 stick axes. `N64Input` converts them to **RetroPad bits under the core's `alt-map`** layout (unit-tested against the core source), so touch, gamepad and remap profiles share one path.
* Right stick to C-buttons is native in the core (the right analog becomes 4 digital C directions).

### Persistence
* **Battery saves** (EEPROM/SRAM/FlashRAM/Controller Pak) live in `RETRO_MEMORY_SAVE_RAM`. They load after `retro_load_game` and are written (atomic tmp + rename) on pause and on exit, as `files/saves/<CRC1-CRC2>.srm`.
* **Save states** are `retro_serialize` blobs (~16 MB) written atomically. Thumbnails come from `captureFrame()`.

### Environment callbacks implemented
`GET_SYSTEM/SAVE/CORE_ASSETS_DIRECTORY`, `GET_LOG_INTERFACE`, `SET_PIXEL_FORMAT`, `SET_HW_RENDER` (GLES2/3/3.x), `SET_VARIABLES`, `GET_VARIABLE(_UPDATE)` (with `GET_CORE_OPTIONS_VERSION` returning false, the core falls back to v0 variables, which we parse), `GET_RUMBLE_INTERFACE`, `GET_INPUT_BITMASKS`, `GET_CAN_DUPE`, `GET_JIT_CAPABLE`, `SET_GEOMETRY`, `SET_SYSTEM_AV_INFO`, `SET_MESSAGE`, and the RetroArch extensions Mupen64Plus-Next uses (`GET_CLEAR_ALL_THREAD_WAITS_CB`, `POLL_TYPE_OVERRIDE`).

### JNI surface (`NativeBridge`)
`start, stop, loadGame, setOption(s), setSurface, setPaused, reset, setInput, saveState, loadState, flushSaveRam, captureFrame, stats, rumble, coreName`. Methods are bound with `RegisterNatives`, so a signature mismatch fails at load time.

## 3. CMake setup

### `:n64core`
1. **Pinned source.** `third_party/mupen64plus-libretro-nx-8623e490a877.tar.gz` (upstream commit `8623e490a8773fcb6c10f424cebbdb0ac44e88ea`, git archive, unmodified). CMake extracts it once into `n64core/src/main/cpp/x/` (git-ignored; the tiny folder name keeps Windows paths under 260 chars). A lock file guards against Gradle configuring two ABIs at once.
2. **Patches** (`patches/*.cmake`, applied in order after extraction, each failing loudly if upstream changed):
   * `0001-ai-dram-address-mask`: the AI DMA address is masked to the 24 bits real hardware decodes. Without it, homebrew that writes a KSEG0 address crashes the core (found with krom's PCM demos). Retail games are unaffected.
3. **Source list.** `core_sources.cmake` is generated from upstream's own `Makefile.common` by `tools/gen_sources.py`, so we compile exactly what upstream's Android build compiles.
4. **asm_defines.** Upstream uses `strings | awk` (not available on Windows). `gen_asm_defines.cmake` reads the offsets straight out of the compiled object in pure CMake. Verified byte-identical to upstream's awk output.
5. **Configuration:**

| | arm64-v8a (phones/handhelds) | x86_64 (Studio emulator) |
|---|---|---|
| CPU | new dynarec (`NEW_DYNAREC=4`, `linkage_arm64.S`) | cached interpreter (`NO_ASM`) |
| Video | GLideN64 (GLES 3.0) + angrylion (software) | same |
| RSP | HLE + cxd4 LLE (needed by angrylion) | same |
| Flags | `-O2` always (even Debug), `-std=gnu11/gnu++11`, upstream defines | same |
| Link | upstream `link.T` (exports only `retro_*`), `--no-undefined`, 16 KB pages | same |

### `:emubridge`
C++17, Oboe 1.10 via prefab, links `android log EGL GLESv3`, `-fvisibility=hidden` (only `JNI_OnLoad` is exported), 16 KB pages. `c++_shared` STL in both libraries.

## 4. Room schema (v1, exported to `app/schemas/`)

| Table | Key columns | Notes |
|---|---|---|
| `library_folders` | `id`, `tree_uri` (unique), `display_name`, `last_scan_at` | One row per SAF tree the player grants |
| `games` | `id`, `folder_id` → folders (cascade), `document_uri`+`zip_entry` (unique), header fields (`header_title`, `game_code`, `region_code`, `revision`, `crc1`, `crc2`), `display_title`, `custom_art_uri`, `is_favorite`, `last_played_at`, `play_time_seconds`, `missing` | We store where the ROM is and what its header says, never the ROM. Art is only ever a picture the player picks. |
| `game_settings` | `game_id` (PK, cascade), `graphics_preset`, `pak_type`, `upscale_factor` (1–3), `widescreen`, `controller_profile_id` → profiles (set null), `last_used_slot` | A row exists only for overrides |
| `save_states` | `id`, `game_id` (cascade), `slot` (unique per game; 0 = auto), `state_path`, `thumbnail_path`, `created_at`, `core_version` | States are core-version specific, so the version is stored |
| `controller_profiles` | `id`, `name` (unique), `layout` (MODERN_GAMEPAD / SMART_TOUCH / CUSTOM), `is_builtin`, `device_descriptor`, `mapping_json`, `stick_deadzone`, `c_button_modifier`, `touch_layout_json` | Built-ins are seeded on first run; custom profiles for everyone |

Identity: `crc1-crc2` from the header (same key Mupen64Plus' own ini uses). Per-game defaults (Phase 4) attach to it.

## 5. Licensing and monetization (please read)

* **Mupen64Plus core is GPL v2 *only*** (not "or later"). Shipping it in-process makes the APK a combined work under the conservative reading, so **plan to publish this app's full source under GPL v2** (as you did with DS Den, but v2 here, since GPLv3 is *incompatible* with GPLv2-only code). Selling GPL apps on Google Play is allowed. The Licenses screen links to the repo (`quillandcell-commits/den64`, placeholder) and shows the full GPL text plus every bundled notice.
* **Model: paid upfront ($4.99–$6.99), no billing SDK, nothing gated.** The Google Play Billing Library is proprietary, and putting it in the same app as GPLv2 code is a license conflict. Every feature (2x/3x upscale, widescreen, unlimited save states, custom touch profiles, save backup) is included for every buyer.
* Zero ads, zero analytics, no accounts. Since v1.1.0 the INTERNET permission exists for one thing only: optional cover art (`OnlineCovers`), which sends a game name in an HTTPS image request to raw.githubusercontent.com (libretro-thumbnails). The player is asked once and can turn it off.
* Never bundled: BIOS, ROMs, box art. The only ROM anywhere in the repo is our own generated test ROM, which ships only inside the *test* APK and `homebrew-test-roms/`.
* Store hygiene: avoid "N64"/"Nintendo" in the app title, no Nintendo logos, no game names or screenshots of commercial games in the listing.

## 6. Phased build plan

| Phase | Scope | Exit criteria |
|---|---|---|
| **1 ✅ (device-verified)** | Native bridge, core build, Room schema, ROM header parser, presets→options, input mapping, test ROM, test bench screen, Licenses screen, unit + instrumented tests | Boots the homebrew test ROM with video + audio on device; all tests green |
| **2 ✅ (device-verified)** | **Library + controls**: SAF folder picker + scanner (.z64/.n64/.v64/.zip, header parse, missing-file tracking), adaptive grid (phone/tablet/foldable), ROM detail sheet; **Modern Gamepad** mapper (per-device profile, R1 modifier, deadzone), **Smart Touch overlay** (Compose canvas: analog, Z near left index, C diamond, edit mode), rumble to device vibrator, dynamic audio rate control, in-game pause menu | 10 commercial-game smoke list playable with a Bluetooth pad and with touch |
| **3 ✅ (device-verified)** | **Saves + QoL**: save-state slots with thumbnails (Auto, Quick, 8 manual), 1-tap Quick Save/Load (+ Select+RB / Select+LB), Auto-save on exit + Auto-resume with “Start fresh”, battery save flushed every 30 s when changed, fast-forward 2–4× (menu, Select+Y, touch ▶▶), SAF backup/restore .zip, controller focus navigation in the library, stick range slider | States survive app restart; backup restores on a clean install |
| **4 ✅ (device-verified)** | **Smart defaults + power features** (all included, no gating): per-game defaults table (preset, pak, hacks) keyed by CRC. Pak rule: **Memory Pak for games that save only to the Controller Pak; Rumble Pak for games that save to the cartridge and support rumble** (cartridge-save games that also offer optional Controller Pak extras, like ghost data, keep Memory Pak so nothing is lost), 2x/3x upscale, widescreen hack toggle, custom touch profiles, full remap UI, SAF backup of saves/states | Performance pass on a low-end device + a Retroid/Odin handheld |
| **5 🔧 (ready to build)** | **Release**: signing (`D:\Keys\den64.jks`), store listing, publish GPL repo, privacy policy (no data collected), closed test track | Play Console approval |

## 7. What Phase 1 verified, and where

| Check | Result | Where |
|---|---|---|
| Core compiles with our CMake (all 275 files) and links with `--no-undefined` | ✅ | Linux host build |
| `gen_asm_defines.cmake` output == upstream awk output | ✅ identical | Linux |
| arm64 dynarec assembly assembles against generated header | ✅ | clang `--target=aarch64-linux-android26` |
| **Test ROM boots through `LibretroHost`**: 300 frames, 640×240 video, colour bars correct, 219,827 audio frames (= 5.0 s @ 44.1 kHz), save state save + restore | ✅ | `tools/host-test` (software renderer) |
| Bridge C++ (JNI, EGL, renderer, Oboe, session) compiles warning-free | ✅ syntax-checked | real Oboe + JDK headers, stub NDK headers |
| Kotlin unit tests (14): header parser, byte orders, checksum, Shift-JIS titles, every preset value valid in the core, alt-map input bits, deadzone | ✅ 14/14 | kotlinc 2.0 + JUnit |
| **Full Android build + instrumented tests (GLideN64 hardware path)** | ⏳ **your PC** | needs Android Studio, since Google's Maven/SDK aren't reachable from my workspace |

## 8. Review fixes (Antigravity review, Dec 8)
* `AudioRing::clear()` no longer writes `read_` from the emulation thread (that broke single-producer/single-consumer). The producer publishes a `clearTo_` mark and the Oboe thread skips to it.
* ROM memory: the bridge no longer keeps its own 64 MB copy (the core copies the ROM itself), and `RomLoader` reads into one exactly-sized array when the size is known. **Phase 2:** stream SAF into a direct ByteBuffer so the ROM never sits on the Java heap.
* `captureFrame()` resets `GL_PIXEL_PACK_BUFFER` and pack row/skip state before `glReadPixels`; uploads reset the unpack equivalents (GLideN64 uses PBOs).
* The surface is attached once; `surfaceChanged` no longer recreates the EGL surface, and re-attaching the same window is a no-op.
* The core's `--version-script` path is passed relative to the build dir, so the space in "N64 Emulator" can't break the lld link on Windows.

## 9. Phase 2 design notes
* **Library.** `LibraryScanner` walks each granted SAF tree with `DocumentsContract` queries (max depth 6, hidden folders skipped). It reads only the 64-byte header (`RomProbe`), or the first ROM's header inside a .zip. Files with the same size and timestamp are skipped, so rescans are near-instant. Removed files are flagged `missing`, not deleted, so favourites and play time survive an SD card being unplugged. The library rescans quietly every time it opens.
* **Library UI.** `LazyVerticalGrid(GridCells.Adaptive(150.dp))` gives 2 columns on a phone held upright and 4–8 on tablets, foldables and landscape. There's a "Continue playing" row, search, sort and favourites. Tap a game to play; long-press or ⋮ opens the detail sheet (per-game preset, Controller Pak, cover, rename). Covers are your own image or an original generated tile.
* **Zero-copy ROM load.** `RomLoader.loadDirect` reads SAF straight into a direct `ByteBuffer` and fixes the byte order in place. JNI passes the buffer's address to `retro_load_game`, so the ROM never sits on the Java heap.
* **Gamepads.** `GamepadInput` + `GamepadProfile` (Modern preset). The optional RB modifier turns the face buttons into C-buttons. Stick deadzone is radial. Triggers go through analog axes or key codes, and the hat switch drives the D-pad. Pressing Start + Select or the Guide/Home button opens the menu. Each controller gets its own saved profile (`controller_profiles.device_descriptor`). Up to 4 pads are assigned to N64 ports 1–4 in the order they're first used.
* **Smart Touch.** `TouchInputEngine` is pure Kotlin and unit-tested; `TouchControls` draws it. The stick floats in the lower-left zone. You can slide your finger between buttons. The D-pad and C-buttons are 8-way. The menu button fires on release. Edit mode lets you drag, resize and change opacity, and the layout is saved in the "Smart Touch" profile row. In Auto mode the on-screen controls hide when a controller is used and come back on tap.
* **Rumble.** Polled at about 30 Hz when the Rumble Pak is chosen. It pulses that port's controller motor if it has one, otherwise the phone.
* **Audio drift (DRC).** A PI-controlled resampler (±0.5 %) in the Oboe callback holds the ring at about 40–50 ms. It primes after a start or underrun. Host simulation over 10 minutes at ±0.3 % clock drift: 0 drops and 0 underruns with it, versus about 69k dropped or 79k underrun frames without.

## 10. Phase 3 notes (and Phase 2 review fixes)
* **Ports.** All 4 controller ports are plugged into the core (before and after load). The chosen Controller Pak applies to all four players, so 2–4 player games behave like player 1.
* **Auto-hide.** A pad counts as "in use" only when its post-deadzone state is non-neutral, so idle stick jitter no longer re-hides touch controls.
* **Missing files.** The diff runs in Kotlin and updates go in chunks of 500 ids, which avoids SQLite's 999-parameter limit on older Android (tested with 1,500 games).
* **Battery saves.** The `.srm` is compared byte-for-byte with the last write every 30 s and written atomically only when it changed, plus on pause and on exit.
* **Save states.** Stored at `files/states/<CRC>/slot<N>.state` + `.png` (320×240 thumbnail). Slot 0 = Auto, 1 = Quick, 2–9 = Slots 1–8. The files are the source of truth; Room keeps a row per slot. The core refuses states before its first frame, so the bridge runs one silent frame first when needed (that's what makes auto-resume at boot work).
* **Auto-save.** Written on exit (time-boxed to 4 s) and whenever the app goes to the background, because Android may kill it there without warning.
* **Fast-forward.** N emulated frames per displayed frame. Audio is counted but not queued, and the ring is cleared on each change, so there's no lag or crackle when normal speed resumes.
* **Backup.** `.zip` = manifest + `saves/*.srm` + `states/**/*.state|.png` (files/saves is also the core's save dir, so GLideN64 shader caches there are left out). Restore checks the manifest first, resolves each path and only writes it if the real location is inside `saves/` or `states/` (so `saves/../system/x` is skipped) and it's a file type we'd have written.
* **Controllers in the library.** Game cards show a focus ring. Y, X or Menu opens details. A selects and B goes back (explicitly in the main window, and via Android's gamepad fallbacks in sheets and dialogs).

## 11. Known gaps (deliberate, by phase)
* Remapping happens in the pause menu (it needs the controller live in the game window); Settings has no remap screen.
* Custom touch profiles beyond the one editable Smart Touch layout: later.
* Threaded GLideN64 renderer is off (simpler, deterministic). It will be evaluated as a "Performance" boost in Phase 4.
* A ROM that never starts video makes `retro_run()` block. Exit is time-boxed (3 s) and then the `:emu` process is killed.

## 12. Phase 4 notes
* **Smart defaults.** `assets/gamedb.tsv` (~1,900 games) is generated by `tools/gen_gamedb.py` from the core's own `mupen64plus.ini` (GPLv2, already in the source tarball), keyed by the header CRC pair (`Game.crcKey`). `RefMD5` aliases are resolved; for duplicate CRCs the verified `[!]` dump wins. Rule (`GameDb.Entry.recommendedPak`, unit-tested): uses a Controller Pak at all → Memory Pak; else supports rumble → Rumble Pak; else the app default (Memory Pak). The player's pick always wins; "Auto (…)" chips in the game sheet and pause menu show and restore the smart default.
* **Resolution / widescreen.** Per game: "From preset", 1×, 2×, 3× and a 16:9 switch (GLideN64's "adjusted" widescreen hack). The core outputs at its *screen size* option, not the internal resolution, so the output size moves with the factor (4:3: 640×480, 640×480, 960×720; 16:9: 640×360, 960×540, 1280×720). Otherwise 3× would be scaled back down to 640×480. These options are read only at boot, so the pause menu offers **Restart game to apply**: save to Auto → finish → `RestartActivity` (main process) waits for the old `:emu` process to really exit → relaunch with `resume=true`.
* **Remapping.** Pause menu → Controller → Remap buttons: pick an N64 button, then press any gamepad button, trigger or D-pad direction. The new input replaces the button's old ones, and the input stops doing what it did before. A trigger is one input (the L2/R2 key and the analog axis move together), and a hat D-pad follows the D-pad key bindings. Select and Home are reserved for the menu and shortcuts, so nobody can lock themselves out. Saved per physical controller (descriptor); "Reset to Modern Gamepad" restores the default buttons but keeps the stick settings. Capture uses an inline banner, not a dialog, because a dialog window would take the key press.

## 13. Phase 5 (release) notes
* **Signing.** `app/build.gradle.kts` reads `storeFile`, `storePassword`, `keyAlias`, `keyPassword` from `keystore.properties` in the project root (git-ignored; template: `keystore.properties.example`) or from `DEN64_STORE_FILE` / `DEN64_STORE_PASSWORD` / `DEN64_KEY_ALIAS` / `DEN64_KEY_PASSWORD`. If neither is set, the release build is left unsigned, so anyone can build the GPL source. `*.jks` and `keystore.properties` are in `.gitignore`.
* **R8.** Minify and resource shrinking are on. `app/proguard-rules.pro` keeps the JNI class and natives (also in `:emubridge` consumer rules), `RoomDatabase` subclasses (found by name), and the names of our enums (stored by name in Room, prefs, profiles). `GameDb` and `BackupArchive` use no reflection. `Log.v/d` are stripped. Native symbol tables go into the bundle (`debugSymbolLevel = SYMBOL_TABLE`) for Play crash reports.
* **Android backup.** Cloud backup (25 MB quota, stops entirely when exceeded) now covers only the database and `saves/`. Save states (MBs each) move only in device-to-device transfer and Den64's own backup .zip. GLideN64's shader cache lives in `system/Mupen64plus/` and is never backed up.
* **16 KB pages.** All our `.so` are linked with `-z max-page-size=16384`; NDK r28's `libc++_shared.so` and Oboe 1.10 are already 16 KB aligned; `.so` files are stored uncompressed. `tools/check_release.ps1` checks the signature, `zipalign -P 16` and every ELF LOAD segment.
* **GPL.** Each Play release is tagged `v<versionName>` in the public repo; the Licenses screen links to both the repo and the tag for the installed version.
* **Store assets.** `store/listing.txt` (trademark-clean title/short/full description, Data safety and content-rating answers), `store/graphics/` (512 px icon, 1024×500 feature graphic, both generated from the vector icon), `docs/privacy-policy.html` (zero data collected).


## 14. Production-readiness fixes (AG audit, Dec 8)
* **Exit budget.** `EmulationActivity.onDestroy` runs Auto-save → play time → `NativeBridge.stop()` in order on one worker thread with a single 3.5 s budget (was up to 7 s+ on the main thread), then kills `:emu`. All writes are temp-file + rename, so a cut-off write keeps the old file.
* **Launch after exit.** `EmuProcess.awaitExit()` is used by both the library's Play and `RestartActivity`, so a new game screen never starts inside a `:emu` process that is shutting down. `RestartActivity` survives recreation (saved "launched" flag).
* **Pickers.** Every SAF picker goes through `launchSafely()`: no crash on devices without a Files app.
* **Lint.** `windowLayoutInDisplayCutoutMode` moved to `values-v27`; `dispatchKeyEvent` RestrictedApi false positives suppressed.
* **Trademarks.** No "N64"/"Nintendo" in any user-facing string (Controller/Rumble/Memory Pak wording kept as the accessories' functional names).
* **Accessibility.** Settings switches and radio rows are single TalkBack elements (`toggleable` / `selectable`).
* **Deferred to v1.1 (not release blockers):** portrait layout, frontend launch intent (ES-DE/Daijisho/Beacon), scanline/CRT shader, cheats, undo quick-load, core-version message for incompatible states, Room migration test (needed before the first schema change).

## 15. Competitive features (Dec 8, before first release)
* **Database v2.** `cheats` table, `games.auto_art_uri`, `game_settings.expansion_pak` / `button_map`. Additions only, so Room's `AutoMigration(1, 2)` handles it; `MigrationTest` (androidTest) checks a v1 database upgrades with its data intact.
* **Frontend launching.** `launch/ExternalLaunchActivity` (exported) takes `ACTION_VIEW` + a `content://` URI (ES-DE `%ROMSAF%`, Daijisho `{file.uri}`, Beacon). If the same cartridge (CRC) is already in a library folder that entry is used; otherwise the file becomes a single-file game. The read grant is passed on to the game screen with `FLAG_GRANT_READ_URI_PERMISSION`. Shared import logic: `GameImporter`.
* **Portrait.** Setting Landscape / Portrait / Auto-rotate (`requestedOrientation`). In portrait the `SurfaceView` is resized to the picture's height at the top (below the camera cutout) and the touch controls live in the space underneath, with their own default layout (`TouchLayout.PORTRAIT_DEFAULT`), saved separately (`SMART_TOUCH_PORTRAIT` row).
* **Screen filter.** Off / Scanlines / CRT, done in the existing present shader (240-line scanlines, RGB aperture grille and soft corners for CRT), only when the picture is >= 480 px tall. Thumbnails and readback stay clean.
* **Cheats.** Player-typed GameShark-format codes, validated by `CheatCodes` (8+4 hex per line, max 128 lines), stored per game, applied with `retro_cheat_reset/set` after load and on every change. Patch 0002 fixes an off-by-one stack write and an unbounded array in the core's cheat parser. The CMake extract stamp now includes the patch files, so new patches re-extract automatically.
* **Per-game button layouts.** Remap screen: "This controller, all games" or "This game only". A game layout supplies buttons, triggers and the C-button modifier; each controller keeps its own stick deadzone/range.
* **Undo state load.** Every state load first snapshots the current moment to `cache/undo-load.state`; "Undo" appears for 6 s and stays in the pause menu.
* **Expansion Pak.** Automatic from the core catalogue (`DisableExtraMem`, flag `X` in gamedb.tsv: 3 games) with a per-game override (needs a restart, offered in the pause menu).
* **Transfer Pak.** The player picks a Game Boy game (+ optional save) in the game sheet; Den64 copies them to `files/transfer/<CRC>/game.z64.gb/.sav` and loads the N64 game with that virtual path, which is where the core looks. Player 1 gets the Transfer Pak, others a Memory Pak. Save export via SAF.
* **Texture packs.** Imported from a folder, a .zip (zip-slip-safe, `TexturePacks.targetFor`) or .hts/.htc into `system/Mupen64plus/hires_texture/`; `txHiresEnable` is on only when packs exist and the setting is on.
* **Covers.** `CoverMatcher` pairs the player's own pictures (a chosen folder such as ES-DE's covers, plus pictures next to ROMs) with games by file name, then loosely by name/title. Chosen custom art always wins. Then `OnlineCovers`: cartridge ID + revision → No-Intro name (assets/covernames.tsv, from libretro-database) → libretro-thumbnails box art, cached in filesDir/covers; a cleaned file name is the fallback. Then the generated tile.
* **Automatic backup.** A file the player creates (e.g. in a Drive folder); rewritten when the library resumes and a save or state changed. Den64 stays offline; the cloud app syncs the file.
* **Not done, on purpose:** Vulkan/ParaLLEl-RDP (new rendering path and wide GPU-driver risk for ~5–10 games; GLideN64's built-in per-game fixes already cover the known problem titles) and rewind (states are ~16.8 MB each). Netplay and RetroAchievements would need more network use than the cover-art-only INTERNET permission allows; not planned.

## 16. Archives and ROM-hack patches (Dec 8)
* **.7z.** `libden7z.so` (emubridge, its own small library so the library screen never loads the core): Igor Pavlov's public-domain LZMA SDK 26.06 decoder (`third_party/lzma`, unmodified, PPMd enabled) behind three JNI calls: list, header read, extract into a direct ByteBuffer. Library scans read only the first 64 bytes of each game: for single-coder LZMA / LZMA2 / Copy folders the decoder stops as soon as those bytes are out (other methods fall back to a full extract). Reads use `pread` on the SAF file descriptor; providers that hand out a pipe get a temporary copy in the cache. Host check: `tools/host-test/sevenzip_test.cpp` (LZMA, LZMA2, solid multi-file, Copy, BCJ, PPMd, damaged/non-seekable input; clean under AddressSanitizer). Device check: `SevenZipTest`.
* **Several games in one archive.** A .zip or .7z with several ROMs (e.g. regional versions) becomes one library entry per game (`games.zip_entry` = entry name; the unique index is already `(document_uri, zip_entry)`), up to 64 per archive. Opening such a file from outside adds all of them and starts the first.
* **More dump names.** `.bin` and `.u1` are scanned too; the 64-byte header check keeps non-games out.
* **Patches.** `RomPatcher` (BPS with source/target/patch CRC checks, IPS with RLE and truncation) applies a hack or translation in memory at game start; the file is never changed. Patches live in `files/patches/<gameId>.bps|.ips`: set from the game sheet, or picked up during a scan when `Game.bps` sits next to `Game.z64`/`Game.zip` (RetroArch convention). A patched game's battery save gets its own file (`<CRC>-P<patch CRC32>.srm`), since many hacks keep the original header. xdelta is not supported (apply it on a PC).
* **Still not supported, on purpose:** .rar (non-free decoder licence), zips that use LZMA/bzip2/zstd inside the .zip (rare; standard Deflate zips work), 64DD disks (need the player's own IPL BIOS; a later possibility).


## 17. Review-audit batch (Dec 8, v1.1 candidate)
From ~150 low/mid-star competitor reviews (M64Plus FZ / Pro, Super64 Pro, Retro64, Nin64):
* **Combo touch buttons** (`TouchElement.COMBO1/2`, default Z+A and Z+B, editable to any 2-3 of
  A/B/Z/L/R/Start). Hidden by default; `TouchLayout.hidden` lets any control except MENU be hidden.
  Layout string gains `hide=`, `COMBOnbtn=`, `sdz=`, `srch=`; v1.0 strings decode unchanged.
* **On-screen stick feel**: `TouchLayout.stickDeadzone` / `stickReach`, sliders in the layout
  editor when the stick is selected. (Physical controllers already had per-controller sliders.)
* **Players**: `PortAssigner` remembers descriptor -> port (`AppSettings.controllerPorts`); the
  pause menu's Players section swaps ports. Touch is always merged into port 1.
* **Game volume**: `NativeBridge.setVolume` -> `OboeAudio` Q15 gain (squared curve, attenuate only).
  Oboe never requests audio focus, so other apps' music keeps playing.
* **Settings survive**: `den64_settings.xml` added to Auto Backup / device transfer; Den64's backup
  .zip carries `config/settings.txt` + both touch layouts (restored as text, never written as
  files; exact names, 64 KB cap). Folder/file URIs are not portable and are dropped on start when
  their permission is missing.
* **Crash recovery**: slot 10 "Recovery", written every 2/5/10 min of actual play (default 5) via
  tmp + rename; shown in the pause menu once it exists; not counted as a manual save.
* **Android TV**: leanback feature (optional), LEANBACK_LAUNCHER, 320x180 `tv_banner`. Many TV
  devices have no folder picker; games still open through ACTION_VIEW from file managers/frontends.
  Play lists the app on TV only after opting into the TV form factor in Play Console (TV review).

## 18. Home screen and Den family look (Dec 9)
* `home/HomeScreen.kt` is the start screen, matching Cartridge Den's HomeActivity (same layout,
  sizes, wording and colours): header with logo + time-of-day greeting + settings, Continue
  playing (Auto-state thumbnail, "6 days ago · 12m played", Resume), four tiles (My library,
  Add games, Saves, ROM hacks), Recently played, footer. Max 560 dp column on wide screens.
  No demo-games section: Den64 ships no games. An empty library shows a "Let's get you playing" card.
* Navigation: HOME -> LIBRARY (back arrow / Back returns Home) -> SETTINGS (returns to where it came from).
* `ui/Theme.kt` now uses the fixed Den palette (`Den.*`, same hex values as Cartridge Den's `Ui`)
  everywhere, with no dynamic (wallpaper) colour and no light theme, so both apps look like one family.
* Play time: `saves/PlayTime` (files/playtime/<crcKey>, seconds), added every 15 s of actual play
  by EmulationActivity's play-time/recovery loop. Not part of backups.

## 19. "More from the Den" cross-links (Dec 9)
* `den/DenFamily.kt` (package com.quillandcell.den64.den) is Cartridge Den's shared file, copied
  unchanged except the package line. Update it in one Den app and copy it to the others; set an
  app's `listed = true` in every Den app once it is on Google Play.
* Icons: res/drawable/den_icon_<key>_bg/_fg.xml (each app's launcher layers), kept by
  res/raw/keep.xml (`tools:keep="@drawable/den_icon_*"`) because they are looked up by name.
* AndroidManifest `<queries>` lists the four sister packages so an installed one shows "Open".
* The file builds Android Views; Den64 hosts them in Compose with `AndroidView`:
  Home (after Recently played, 18 dp top margin) and Settings ("More from the Den", above About).
  Colours: `ui/Theme.kt` `DenFamilyStyle` (Den surface, text, dim text, accent, on-accent).
* Release builds show nothing until a sister app is `listed`; debug builds show all four as
  previews with a "Soon" button. No internet needed: taps open the app or the Play Store app.
