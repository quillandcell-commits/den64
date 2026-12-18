// :emubridge — libretro frontend (JNI + EGL/GLES3 + Oboe) and its Kotlin API.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.quillandcell.den64.bridge"
    compileSdk = 36
    ndkVersion = libs.versions.ndk.get()

    defaultConfig {
        minSdk = 26
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_shared")
            }
        }
        consumerProguardFiles("consumer-rules.pro")
    }

    buildFeatures {
        prefab = true // Oboe ships as a prefab AAR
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

dependencies {
    implementation(libs.oboe)
    // The core .so must be packaged with the bridge that dlopen()s it.
    api(project(":n64core"))
}
