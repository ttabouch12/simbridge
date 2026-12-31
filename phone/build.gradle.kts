import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.simbridge"
    compileSdk {
        version = release(37)
    }
    defaultConfig {
        applicationId = "io.github.simbridge"
        minSdk = 34
        targetSdk = 36
        versionCode = 343
        versionName = "2.14.0-beta3"
    }
    // Same signing source as the gateway app: a git-ignored signing.properties in the project root.
    val localSigning = Properties().apply {
        rootProject.file("signing.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
    }
    val releaseSigning = if (listOf("storeFile", "storePassword", "keyAlias", "keyPassword").all { localSigning.getProperty(it) != null }) {
        signingConfigs.create("release") {
            storeFile = file(localSigning.getProperty("storeFile"))
            storePassword = localSigning.getProperty("storePassword")
            keyAlias = localSigning.getProperty("keyAlias")
            keyPassword = localSigning.getProperty("keyPassword")
        }
    } else null
    // CI runs lint for the problems that crash or show the wrong language; everything else is taste.
    lint { checkOnly += setOf("NewApi", "MissingPermission", "MissingTranslation", "ExtraTranslation", "StringFormatMatches", "StringFormatInvalid") }

    buildTypes {
        release {
            signingConfig = releaseSigning
            optimization {
                enable = true
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    lint {
        checkReleaseBuilds = false
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // play: the Google Play edition, calls and texts only (docs/play-edition.md); no Google code either.
    // full: Google's code scanner for pairing, update check on. foss: no Google code (F-Droid);
    // pair with the camera app (it opens the simbridge://pair link) or paste the link.
    flavorDimensions += "store"
    productFlavors {
        create("full") {
            dimension = "store"
            buildConfigField("boolean", "UPDATE_CHECK_DEFAULT", "true")
            buildConfigField("boolean", "PLAY", "false")
            // ML Kit translation ships a ~16 MB native lib per ABI; Android 14+ phones are arm64.
            ndk { abiFilters += "arm64-v8a" }
        }
        create("foss") {
            dimension = "store"
            buildConfigField("boolean", "UPDATE_CHECK_DEFAULT", "false")
            buildConfigField("boolean", "PLAY", "false")
            // The voice filter's ONNX runtime ships a native lib per ABI: keep only phones and tablets.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        }
        create("play") {
            dimension = "store"
            applicationIdSuffix = ".play"
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            buildConfigField("boolean", "UPDATE_CHECK_DEFAULT", "false")
            buildConfigField("boolean", "PLAY", "true")
        }
    }
    sourceSets {
        getByName("play").kotlin.directories.add("src/foss/kotlin")
        // The voice filter's model: only where call translation is.
        for (f in listOf("full", "foss")) getByName(f).assets.directories.add("src/translate/assets")
        // Offline translation with Mozilla's models, for the same two; play has a stub.
        for (f in listOf("full", "foss")) getByName(f).kotlin.directories.add("src/translate/kotlin")
    }
    // The translation engine (C++), see src/translate/cpp. 64-bit phones only.
    externalNativeBuild { cmake { path = file("src/translate/cpp/CMakeLists.txt"); version = "3.22.1" } }
    ndkVersion = "27.2.12479018"
    // JVM unit tests for the translation logic; android.util.Log calls return defaults there.
    testOptions { unitTests.isReturnDefaultValues = true }
    packaging {
        resources.excludes += "META-INF/*.kotlin_module"
        // Native libraries stay uncompressed and run from inside the APK. Compressed ones make the
        // download smaller, but Android must unpack them at install, which fails on some ROMs (#32).
        jniLibs.useLegacyPackaging = false
    }
}

dependencies {
    implementation(project(":voice-api"))
    implementation(project(":sip"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.junit)
    // Encrypts the saved texts (BSD; 16 KB pages; its native library is about 2 MB).
    implementation("net.zetetic:sqlcipher-android:4.18.0")
    implementation("androidx.sqlite:sqlite:2.7.0")
    // Voice filter: runs the Silero speech detector (MIT) on the phone.
    for (f in listOf("full", "foss")) "${f}Implementation"("com.microsoft.onnxruntime:onnxruntime-android:1.26.0")
    "playCompileOnly"("com.microsoft.onnxruntime:onnxruntime-android:1.26.0")
    // The setup guide's download code for the SIM phone (same library as the gateway's pairing code).
    implementation("com.google.zxing:core:3.5.3")
    // WebSocket for Gemini Live Translate.
    for (f in listOf("full", "foss")) "${f}Implementation"("com.squareup.okhttp3:okhttp:4.12.0")
    "playCompileOnly"("com.squareup.okhttp3:okhttp:4.12.0")
    // QR scanning for pairing via Google Play services (no camera permission needed).
    "fullImplementation"("com.google.android.gms:play-services-code-scanner:16.1.0")
    "fullImplementation"("com.google.mlkit:smart-reply:17.0.4")
}

