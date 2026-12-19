plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Signing key (read from environment so the key never lives in the code).
// If KEYSTORE_FILE is not set, Android's default debug key is used.
val keystorePath: String? = System.getenv("KEYSTORE_FILE")

android {
    namespace = "com.pebbletap.keymapper"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.pebbletap.keymapper"   // must never change, or it becomes a different app
        minSdk = 26
        targetSdk = 34
        versionCode = 3          // must go up with every update
        versionName = "1.1"
    }

    signingConfigs {
        if (keystorePath != null && file(keystorePath).exists()) {
            create("keymapper") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfigs.findByName("keymapper")?.let { signingConfig = it }
        }
        getByName("release") {
            isMinifyEnabled = false
            signingConfigs.findByName("keymapper")?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}
