// The bridge between the phone app and its watch companion (v14, WO2; the owner's Q30): ONE shared
// definition of the Data Layer messages, in kotlinx JSON, that both apps compile against, all of it
// tested on the JVM. Never Compose or Android UI here: plain Kotlin models and their codec.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "cloud.wafflecommons.pixelbrainreader.bridge"
    compileSdk = 37

    defaultConfig {
        // As the phone and the watch (:app, :wear).
        minSdk = 36
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        warningsAsErrors = true
    }
}

// Built-in Kotlin (AGP 9), as :app and :wear.
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// Settled decision #9: the bridge's resolved versions are pinned in wearbridge/gradle.lockfile.
// A deliberate change regenerates it in its own commit: ./gradlew :wearbridge:dependencies --write-locks
dependencyLocking {
    lockAllConfigurations()
}

dependencies {
    // The phone's JSON library (the owner's Q30), new to the watch: api, so both apps decode the
    // models they receive with the same runtime.
    api(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
}
