plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.chaquo.python")
}

android {
    namespace = "com.salman.rcxggbot"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.salman.rcxggbot"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"

        // Chaquopy ships per-ABI native libraries; keep the two ABIs that
        // cover effectively all real phones (and Salman's test devices).
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        // v1 is sideload-only (GitHub Release APK, like MobileHost / LAN TDM).
        // The release build is signed with the debug key so the APK produced
        // by CI is directly installable. Replace with a real keystore before
        // any wider distribution.
        getByName("debug") {
            // defaults are fine (AGP generates ~/.android/debug.keystore)
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    packaging {
        resources {
            excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
        }
    }
}

// ---------------------------------------------------------------------------
// Chaquopy: embedded CPython that runs the ORIGINAL RCX engine sources in
// src/main/python/ (main.py, br_engine.py, ... copied verbatim).
// pip packages mirror STUDY.md §7. aiohttp is kept for v1 because
// homor_rudp.py imports it for two HTTP calls (see BUILD_NOTES — APK cost).
// ---------------------------------------------------------------------------
chaquopy {
    defaultConfig {
        version = "3.12"
        pip {
            install("pycryptodome")
            install("protobuf")
            install("protobuf-decoder")
            install("google-play-scraper")
            install("requests")
            install("httpx")
            install("urllib3")
            install("colorama")
            install("aiohttp")
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
