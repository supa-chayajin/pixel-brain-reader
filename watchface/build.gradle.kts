import java.util.Properties

// The watch face (v14, plan 2026-12-12-14.0: WF, the owner's Q29, Q31, Q36): a Watch Face Format
// face, resource only. No code, no dependencies; res/raw/watchface.xml is the whole face.
plugins {
    alias(libs.plugins.android.application)
}

val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) {
    localProperties.load(localPropertiesFile.inputStream())
}

/** A local.properties value, null when absent or blank. */
fun localProperty(name: String): String? = localProperties.getProperty(name)?.takeIf { it.isNotBlank() }

android {
    namespace = "cloud.wafflecommons.pixelbrainreader.watchface"
    compileSdk = 37
    // No Kotlin here: AGP's built-in Kotlin would otherwise put the Kotlin standard library
    // (2 MB of dex) into a face that holds no code.
    enableKotlin = false

    defaultConfig {
        // Its own application id (Q29): a face installs and updates on its own.
        applicationId = "cloud.wafflecommons.pixelbrainreader.watchface"
        // As the watch app: minSdk 36 (Wear OS 6, the format's version 4), targetSdk 36 (Q27).
        minSdk = 36
        targetSdk = 36
        // The phone's version, bumped with it.
        versionCode = 140100
        versionName = "14.1.0"
    }

    // The phone's release signing, from local.properties (gitignored), as the watch app's (Q28):
    // the watch only takes release-signed builds; a debug build is for the emulator.
    signingConfigs {
        create("release") {
            val keys = listOf("storeFile", "storePassword", "keyAlias", "keyPassword")
            if (keys.all { localProperty(it) != null }) {
                storeFile = file(localProperty("storeFile")!!)
                storePassword = localProperty("storePassword")
                keyAlias = localProperty("keyAlias")
                keyPassword = localProperty("keyPassword")
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
                enableV4Signing = true
            }
        }
    }

    buildTypes {
        release {
            // No minify: the APK keeps the generated R classes as a 2 KB dex that never loads
            // (android:hasCode is false). R8 would drop it, but lint then asks for resource
            // shrinking, which could drop what res/raw/watchface.xml reads by name (a tools:keep on
            // a values file doesn't reach the release build, as the apps' capabilities showed).
            isMinifyEnabled = false
            val releaseConfig = signingConfigs.getByName("release")
            signingConfig = if (releaseConfig.storeFile != null) releaseConfig
                            else signingConfigs.getByName("debug")
        }
    }
    lint {
        warningsAsErrors = true
    }
}

// Settled decision #9: the face's resolved versions (the build's own tools) are pinned in
// watchface/gradle.lockfile. A deliberate change regenerates it in its own commit:
// ./gradlew :watchface:dependencies --write-locks
dependencyLocking {
    lockAllConfigurations()
}
