import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

// Release signing comes from keystore.properties (git-ignored, next to settings.gradle.kts)
// or from environment variables. Passwords never live in the repo. Without them, the release
// build is simply left unsigned (so anyone can build the GPL source).
val keystoreProps = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) }
}
fun signingValue(key: String, env: String): String? =
    keystoreProps.getProperty(key)?.takeIf { it.isNotBlank() } ?: System.getenv(env)?.takeIf { it.isNotBlank() }

android {
    namespace = "com.quillandcell.den64"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.quillandcell.den64"
        minSdk = 26
        targetSdk = 36
        // Bump versionCode by 1 for every upload to Play; versionName is what players see.
        versionCode = 6
        versionName = "1.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Each instrumented test gets a fresh process (libretro cores are process-global).
        testInstrumentationRunnerArguments["clearPackageData"] = "true"
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    signingConfigs {
        create("release") {
            signingValue("storeFile", "DEN64_STORE_FILE")?.let { storeFile = file(it) }
            storePassword = signingValue("storePassword", "DEN64_STORE_PASSWORD")
            keyAlias = signingValue("keyAlias", "DEN64_KEY_ALIAS") ?: "den64"
            keyPassword = signingValue("keyPassword", "DEN64_KEY_PASSWORD")
        }
    }

    buildTypes {
        debug {
            // Installs next to the Play Store copy ("Den64 (test)"), so testing on a real phone
            // never replaces the purchased app or its saves.
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release").takeIf { it.storeFile?.isFile == true }
            // Native symbol tables in the bundle, so Play Console can symbolicate native crashes.
            ndk { debugSymbolLevel = "SYMBOL_TABLE" }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        execution = "ANDROIDX_TEST_ORCHESTRATOR"
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        jniLibs {
            // Keep .so files page-aligned & uncompressed in the APK (fast load, 16 KB ready).
            useLegacyPackaging = false
        }
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(project(":emubridge"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.documentfile)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestUtil(libs.androidx.test.orchestrator)
}
