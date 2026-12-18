// :n64core — builds libmupen64plus_next_gles3.so (Mupen64Plus-Next + GLideN64, GPLv2)
// from the pinned upstream archive in third_party/. No Kotlin/Java code lives here.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.quillandcell.den64.core"
    compileSdk = 36
    ndkVersion = libs.versions.ndk.get()

    defaultConfig {
        minSdk = 26
        ndk {
            // arm64 = every Play device we target; x86_64 = Android Studio emulator.
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                // cxd4 LLE RSP: lets the software (angrylion) renderer run, used by the
                // pixel-exact boot test and an optional "accurate" preset later.
                arguments += listOf("-DN64CORE_WITH_LLE=ON", "-DANDROID_STL=c++_shared")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
