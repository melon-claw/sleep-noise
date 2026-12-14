plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Signing comes from env vars in CI (GitHub secrets); local builds without them get an unsigned release.
val ksPath: String? = System.getenv("SIGNING_KEYSTORE_PATH")

android {
    namespace = "io.github.melonclaw.sleepnoise"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.melonclaw.sleepnoise"
        minSdk = 26
        targetSdk = 36
        versionCode = (project.findProperty("versionCode") as String?)?.toInt() ?: 1
        versionName = "1.0." + versionCode
    }

    signingConfigs {
        if (ksPath != null) {
            create("upload") {
                storeFile = file(ksPath)
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            if (ksPath != null) signingConfig = signingConfigs.getByName("upload")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin { jvmToolchain(17) }
    // Raw PCM loops must not be compressed/altered.
    androidResources {
        noCompress += listOf("wav")
        generateLocaleConfig = true // per-app language setting (Android 13+): 中文 / English
    }
}
