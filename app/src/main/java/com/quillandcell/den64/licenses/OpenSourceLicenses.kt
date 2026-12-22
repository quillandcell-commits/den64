package com.quillandcell.den64.licenses

/**
 * Components shipped in the APK and the license each one is under. The full texts live
 * in assets/licenses/. GPL section 3: the complete corresponding source for the GPL'd core
 * (and this app) is offered via [SOURCE_REPOSITORY]; the build also contains the exact
 * upstream archive and patches (n64core/third_party, n64core/patches).
 */
object OpenSourceLicenses {
    /** Public repository with this app's complete source (publish before release). */
    const val SOURCE_REPOSITORY = "https://github.com/quillandcell-commits/den64"
    const val CORE_UPSTREAM = "https://github.com/libretro/mupen64plus-libretro-nx"
    const val CORE_COMMIT = "8623e490a8773fcb6c10f424cebbdb0ac44e88ea"

    /** Releases are tagged v<versionName> in [SOURCE_REPOSITORY]. */
    fun sourceForVersion(versionName: String) = "$SOURCE_REPOSITORY/tree/v$versionName"

    data class Component(
        val name: String,
        val license: String,
        val url: String,
        val note: String,
        val licenseAsset: String,
    )

    val components = listOf(
        Component(
            name = "Mupen64Plus-Next (libretro core)",
            license = "GNU GPL v2",
            url = "$CORE_UPSTREAM/tree/$CORE_COMMIT",
            note = "Emulation core, including Mupen64Plus core, GLideN64 renderer, RSP HLE, " +
                "cxd4 RSP and angrylion RDP. Built from commit ${CORE_COMMIT.take(12)} with the " +
                "documented patches in our source repository. The per-game defaults table is " +
                "generated from the core's GPLv2 ROM catalogue (mupen64plus.ini).",
            licenseAsset = "licenses/GPL-2.0.txt",
        ),
        Component(
            name = "Mupen64Plus-Next third-party notices",
            license = "GPL v2, CC0, MIT and others",
            url = CORE_UPSTREAM,
            note = "Per-component copyright and license notices for code inside the core.",
            licenseAsset = "licenses/mupen64plus-next-NOTICES.txt",
        ),
        Component(
            name = "LZMA SDK (7-Zip decoder)",
            license = "Public domain",
            url = "https://www.7-zip.org/sdk.html",
            note = "Igor Pavlov's decoder, used to open .7z game files.",
            licenseAsset = "licenses/LZMA-SDK.txt",
        ),
        Component(
            name = "Cover art: libretro-thumbnails and libretro-database",
            license = "Downloaded on request, not bundled",
            url = "https://github.com/libretro-thumbnails/Nintendo_-_Nintendo_64",
            note = "Optional box art downloads (Settings → Cover pictures) and the No-Intro game name " +
                "list used to match them. No cover art ships inside Den64.",
            licenseAsset = "licenses/cover-art-NOTICE.txt",
        ),
        Component(
            name = "Oboe",
            license = "Apache License 2.0",
            url = "https://github.com/google/oboe",
            note = "Low-latency audio output.",
            licenseAsset = "licenses/Apache-2.0.txt",
        ),
        Component(
            name = "AndroidX, Jetpack Compose, Room, Kotlin",
            license = "Apache License 2.0",
            url = "https://developer.android.com/jetpack/androidx",
            note = "Android app framework libraries.",
            licenseAsset = "licenses/Apache-2.0.txt",
        ),
    )
}
