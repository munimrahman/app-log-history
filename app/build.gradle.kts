plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Every CI run gets a higher version code, so a new APK installs over the old one.
val buildNumber = (System.getenv("BUILD_NUMBER") ?: System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "com.munim.browselog"
    compileSdk = 35

    defaultConfig {
        // Different from Browse Log's own "com.munim.browselog", so this installs as a
        // separate app alongside it instead of trying to overwrite it.
        applicationId = "com.munim.devicelog"
        minSdk = 30
        targetSdk = 35
        versionCode = buildNumber
        versionName = "1.0.$buildNumber"
    }

    // A fixed key, so every build can be installed as an update without uninstalling.
    signingConfigs {
        create("fixed") {
            storeFile = file("browselog.keystore")
            storePassword = "browselog"
            keyAlias = "browselog"
            keyPassword = "browselog"
        }
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("fixed")
            buildConfigField("boolean", "SKIP_LOCK", "false")
        }
        debug {
            signingConfig = signingConfigs.getByName("fixed")
            // Development only: the debug build opens without fingerprint or PIN.
            buildConfigField("boolean", "SKIP_LOCK", "true")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}
