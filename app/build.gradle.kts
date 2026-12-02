
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ai.nexola"
    compileSdk = 35

    signingConfigs {
        create("ciDebug") {
            storeFile = rootProject.file("ci-debug.keystore")
            storePassword = "NexulaCI-Debug-2026"
            keyAlias = "nexula-debug"
            keyPassword = "NexulaCI-Debug-2026"
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("ciDebug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    defaultConfig {
        applicationId = "ai.nexola"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "1.1.0"
    }
}

dependencies {
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")
    // On-device Kokoro-82M TTS (MediaPipe Tasks Audio + LiteRT-LM).
    implementation("com.google.mediapipe:tasks-audio:1.2.3")
    testImplementation("junit:junit:4.13.2")
}
