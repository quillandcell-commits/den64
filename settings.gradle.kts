pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "N64 Emulator"
include(":app")        // Kotlin/Compose app (MVVM, Room, SAF)          - proprietary-free, GPL-compatible
include(":emubridge")  // libretro frontend: JNI + EGL/GLES3 + Oboe      - our code
include(":n64core")    // Mupen64Plus-Next + GLideN64 (GPLv2), unmodified upstream + documented patches
