plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.irodori.tts"
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "dev.irodori.tts"
        minSdk = 29
        targetSdk = 36
        versionCode = 2
        versionName = "0.2.0"

        // ONNX Runtime Android ships arm64-v8a / x86_64. Restricting to 64-bit keeps the
        // APK small while covering real devices and emulators.
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = false
            // The skeleton ships release builds signed with the debug key so that the
            // GitHub Actions artifacts are directly installable. Swap in a real keystore
            // for distribution (see README).
            signingConfig = signingConfigs.getByName("debug")
        }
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

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.compose.animation:animation")

    // Liquid glass (blur + tint) for cards, bottom bar and mini player.
    implementation("dev.chrisbanes.haze:haze:1.3.0")
    implementation("dev.chrisbanes.haze:haze-materials:1.3.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    // Present so the ONNX Runtime engine can be dropped in later without touching Gradle.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
}
