plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    buildFeatures { aidl = true }
    namespace = "tarjimplay.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.tarjimplay.app"
        minSdk = 24
        targetSdk = 34
        versionCode = 20
        versionName = "1.9.9-unified-capture-diagnostics"
        ndk { abiFilters += listOf("armeabi-v7a") }
    }

    // Fixed debug key: every build is signed the same way, so a new APK installs over the old one
    // and keeps the saved PS5 registration. (Debug use only, not a release key.)
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug { isDebuggable = true }
        release { isMinifyEnabled = false }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    packaging {
        resources.excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
        // libc++_shared.so is shipped both by our jniLibs and by ML Kit; keep one copy.
        jniLibs.pickFirsts += "**/libc++_shared.so"
    }

    // The Piper voice model (.onnx) is a large, already-compressed-looking binary; storing it
    // uncompressed in the APK avoids wasted packaging time and lets the native loader read it
    // without an extra decompression step.
    androidResources {
        noCompress += listOf("onnx")
    }
}

dependencies {
    implementation(project(":core"))

    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")

    // Shizuku API: use the already-running Shizuku service on the TV.
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

    // ML Kit brings its own OCR models and native libraries, so they are not copied into this project.
    implementation("com.google.mlkit:text-recognition:16.0.0")
    implementation("com.google.mlkit:translate:17.0.2")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")

    // On-device Arabic text-to-speech (Piper VITS voice "kareem", via sherpa-onnx).
    // Local .aar (see settings.gradle.kts flatDir) rather than a Maven coordinate.
    implementation(group = "", name = "sherpa-onnx-2.0.3", ext = "aar")
}
