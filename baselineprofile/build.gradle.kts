// The app's start-up profile (15.0's CS; the owner's answers of 2026-12-18): this test module walks
// the phone app on the phone emulator, so the Baseline Profile Gradle plugin keeps what a start runs
// in app/src/main/generated/baselineProfiles, and measures a cold start with and without it.
//
//   ANDROID_SERIAL=<the phone emulator> ./gradlew :app:generateBaselineProfile \
//       -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true
//
// ANDROID_SERIAL keeps the run off every other device (the watch emulator holds the watch app,
// which carries the phone's application id); the property keeps the app, and the emulator's sandbox
// login, installed after the run.
plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.androidx.baselineprofile)
}

android {
    namespace = "cloud.wafflecommons.pixelbrainreader.baselineprofile"
    compileSdk = 37

    defaultConfig {
        // The app's: minSdk 36, targetSdk 36.
        minSdk = 36
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The phone emulator is where it runs (the owner's answer): its timings compare one start
        // with another there, never with a device's, so Macrobenchmark is told to accept it.
        testInstrumentationRunnerArguments["androidx.benchmark.suppressErrors"] = "EMULATOR"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    targetProjectPath = ":app"
    // Macrobenchmark drives the app from its own process.
    experimentalProperties["android.experimental.self-instrumenting"] = true
}

// Built-in Kotlin (AGP 9), as the app's.
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

baselineProfile {
    // The connected phone emulator, named by ANDROID_SERIAL: no managed device, no new system image.
    useConnectedDevices = true
}

dependencies {
    implementation(libs.androidx.junit)
    implementation(libs.androidx.uiautomator)
    implementation(libs.androidx.benchmark.macro.junit4)
}

// Settled decision #9: the module's resolved versions are pinned in baselineprofile/gradle.lockfile.
// A deliberate change regenerates it in its own commit: ./gradlew :baselineprofile:dependencies --write-locks
dependencyLocking {
    lockAllConfigurations()
}
