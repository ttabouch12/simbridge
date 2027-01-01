plugins {
    alias(libs.plugins.android.library)
}

// Opus for the Bluetooth link, made with the codec Android itself brings. Used by both apps.
android {
    namespace = "io.github.sparkcyf.voicesipagent.opus"
    compileSdk {
        version = release(37)
    }
    defaultConfig {
        minSdk = 30
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":sip"))
}
