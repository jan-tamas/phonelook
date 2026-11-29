plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// CI passes these; a local build gets the defaults.
val versionCodeProp = (findProperty("versionCode") as String?)?.toInt() ?: 1
val versionNameProp = (findProperty("versionName") as String?) ?: "0.1-dev"

android {
    namespace = "net.tamasoft.phonelook"
    compileSdk = 36

    defaultConfig {
        applicationId = "net.tamasoft.phonelook"
        minSdk = 30                 // AccessibilityService.takeScreenshot
        targetSdk = 36
        versionCode = versionCodeProp
        versionName = versionNameProp
    }

    // The release key never enters the repository: CI reads it from the
    // repository's two secrets (.github/workflows/build.yml), a local release
    // build from the same environment variables. The key's name is no secret,
    // and its password is the keystore's, as the PKCS12 format requires.
    val keystore = System.getenv("KEYSTORE_FILE")
    signingConfigs {
        if (keystore != null) {
            create("release") {
                storeFile = file(keystore)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = "phonelook"
                keyPassword = System.getenv("KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (keystore != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        buildConfig = true
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation("androidx.core:core-ktx:1.17.0")
    testImplementation("junit:junit:4.13.2")
    // Android's org.json is a stub on the JVM; the real one runs the unit tests.
    testImplementation("org.json:json:20240303")
}
