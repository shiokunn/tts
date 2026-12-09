plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.irodori.tts"
    compileSdk = 37
    compileSdkMinor = 1
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "dev.irodori.tts"
        minSdk = 29
        targetSdk = 36
        versionCode = 10
        versionName = "0.4.2"

        // speech.cpp and the preserved ONNX dependency both cover 64-bit ABIs. Keep
        // arm64-v8a for devices and x86_64 for emulators; there is no 32-bit build.
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }

        externalNativeBuild {
            cmake {
                // speech.cpp brings its own ggml fork. Only the JNI target is built; the
                // upstream CLI, tests and checks are not part of the APK.
                targets += "irodori_speech"
                arguments += listOf(
                    "-DANDROID_STL=c++_static",
                    "-DGGML_NATIVE=OFF",
                    "-DGGML_OPENMP=OFF",
                    "-DGGML_VULKAN=OFF",
                    "-DGGML_CUDA=OFF",
                    "-DGGML_METAL=OFF",
                )
                cppFlags += listOf("-O3")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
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
