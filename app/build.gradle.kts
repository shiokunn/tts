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
        versionCode = 35
        versionName = "1.2.0"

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
                targets += "irodori_zonos"
                targets += "irodori_llm"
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

    signingConfigs {
        // Stable CI signing: when ANDROID_KEYSTORE_FILE is set (GitHub Actions decodes
        // the RELEASE_KEYSTORE_BASE64 secret into it), both variants sign with that
        // keystore, so every CI build shares one signature and updates install in
        // place. Without the env vars (local builds, fork PRs) the default debug
        // keystore is used unchanged.
        val ciKeystorePath = System.getenv("ANDROID_KEYSTORE_FILE")
        val ciStorePassword = System.getenv("KEYSTORE_PASSWORD")
        val ciKeyAlias = System.getenv("KEY_ALIAS") ?: "irodori"
        val ciKeyPassword = System.getenv("KEY_PASSWORD") ?: ciStorePassword
        if (!ciKeystorePath.isNullOrBlank()) {
            getByName("debug") {
                storeFile = file(ciKeystorePath)
                storePassword = ciStorePassword
                keyAlias = ciKeyAlias
                keyPassword = ciKeyPassword
            }
        }
        create("release") {
            if (!ciKeystorePath.isNullOrBlank()) {
                storeFile = file(ciKeystorePath)
                storePassword = ciStorePassword
                keyAlias = ciKeyAlias
                keyPassword = ciKeyPassword
            }
        }
    }

    // Two release flavors from the same source/version, same applicationId:
    // switching builds on a device is a plain reinstall (data/models are kept).
    // standard   = ARMv8-A baseline kernels (wide compatibility, default)
    // performance = ARMv9 + DotProd/i8mm/SVE2 kernels for recent SoCs
    //               (requires FEAT_DotProd + FEAT_I8MM + FEAT_SVE; see CMakeLists)
    flavorDimensions += "edition"
    productFlavors {
        create("standard") {
            dimension = "edition"
        }
        create("superPerformance") {
            dimension = "edition"
            externalNativeBuild.cmake.arguments += "-DIRODORI_SUPER=ON"
        }
        create("performance") {
            dimension = "edition"
            externalNativeBuild {
                cmake {
                    // CrispASR measured slower under the armv9 flags; keep its
                    // ggml on the baseline arch (see CMakeLists.txt).
                    arguments += listOf(
                        "-DIRODORI_ARM_ARCH=armv9-a+dotprod+i8mm+sve2",
                        "-DIRODORI_ZONOS_ARM_ARCH=armv8-a",
                    )
                }
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = false
            // Stable release key in CI (see signingConfigs); debug key locally so
            // local artifacts remain directly installable.
            val releaseSigning = signingConfigs.getByName("release")
            signingConfig = if (releaseSigning.storeFile != null) {
                releaseSigning
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/LICENSE.txt",
                "META-INF/NOTICE.txt",
                "META-INF/DEPENDENCIES",
            )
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

    // Lightweight dictionary-based Japanese tokenizer for the STEP2 tag editor
    // (Lucene kuromoji IPADIC, Apache-2.0). Loaded lazily only when STEP2 opens.
    implementation("org.apache.lucene:lucene-analyzers-kuromoji:8.11.4")

    // Liquid glass (blur + tint) for cards, bottom bar and mini player.
    implementation("dev.chrisbanes.haze:haze:1.3.0")
    implementation("dev.chrisbanes.haze:haze-materials:1.3.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    // Present so the ONNX Runtime engine can be dropped in later without touching Gradle.

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
}
