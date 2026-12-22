# Den64 (working title): N64 emulator for Android

Bring-your-own-file Nintendo 64 emulator built on the Mupen64Plus-Next libretro core
with GLideN64 (OpenGL ES 3.0). No ROMs, BIOS files or box art are included (cover art is downloaded only if the player allows it).

* Architecture, licensing and the phased plan: [ARCHITECTURE.md](ARCHITECTURE.md)
* Build: open this folder in Android Studio and run the `app` configuration.
  The first native build unpacks the pinned core source from `n64core/third_party/` (takes a few minutes).
* Tests: `app/src/test` (JVM) and `app/src/androidTest` (device; boots `n64-av-test.z64`).

## Launching from ES-DE, Daijisho or Beacon
Den64 accepts `android.intent.action.VIEW` with the game's `content://` URI on
`com.quillandcell.den64/.launch.ExternalLaunchActivity`.

* **ES-DE** (custom_systems): in `es_find_rules.xml` add an emulator `DEN64` with an
  `androidpackage` rule `com.quillandcell.den64/.launch.ExternalLaunchActivity`, and in the n64 system
  of `es_systems.xml` a command such as
  `<command label="Den64 (Standalone)">%EMULATOR_DEN64% %ACTION%=android.intent.action.VIEW %DATA%=%ROMSAF%</command>`.
  See ES-DE's Android documentation for the exact file locations.
* **Daijisho / Beacon:** add a custom player with package `com.quillandcell.den64`, activity
  `com.quillandcell.den64.launch.ExternalLaunchActivity`, action `android.intent.action.VIEW`, data = the
  game's URI (`{file.uri}` in Daijisho).

If the game is also in one of Den64's library folders, that entry (settings, cover, saves) is used.

## Game files
`.z64 .v64 .n64 .bin .u1`, and the same inside `.zip` or `.7z` (every game in an archive becomes its own
library entry). `.bps`/`.ips` patches named like a game file and stored next to it are applied at start.

## Release build
1. Copy `keystore.properties.example` to `keystore.properties` and fill in your own key (never commit it).
2. `gradlew bundleRelease` (Play upload: `app/build/outputs/bundle/release/app-release.aab`)
   or `gradlew assembleRelease` (sideload APK).
3. `powershell -ExecutionPolicy Bypass -File tools\check_release.ps1` checks the signature and 16 KB alignment.
Without `keystore.properties` the release build is produced unsigned.

## License
This app is distributed under the GNU General Public License v2, because it includes the
GPLv2 Mupen64Plus-Next core. Third-party notices are in `app/src/main/assets/licenses/`.
The test ROM generator in `tools/testrom/` uses krom's public-domain IPL3 boot code (Unlicense).
