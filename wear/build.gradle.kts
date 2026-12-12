import java.util.Properties

// The watch companion (v14, RFC-010 in the vault; plan 2026-12-12-14.0, WO1). Its own Compose core
// (Q20: Wear Compose 1.7.2 on Compose 1.10.6, no force): the phone's 1.12.0-alpha03 force stays in :app.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) {
    localProperties.load(localPropertiesFile.inputStream())
}

android {
    namespace = "cloud.wafflecommons.pixelbrainreader.wear"
    compileSdk = 37

    defaultConfig {
        // The phone's application id and release key: the Data Layer joins only apps that share both.
        applicationId = "cloud.wafflecommons.pixelbrainreader"
        // minSdk to be read off the watch (Wear OS 7); 36 until then. targetSdk 36, as the phone (Q27).
        minSdk = 36
        targetSdk = 36
        // The phone's version, bumped with it.
        versionCode = 140000
        versionName = "14.0.0"
    }

    // The phone's release signing, from local.properties (gitignored). Q28: the watch only takes
    // release-signed builds; a debug build is for the emulators, paired with a debug phone.
    signingConfigs {
        create("release") {
            val storeFilePath = localProperties.getProperty("storeFile")
            val storePwd = localProperties.getProperty("storePassword")
            val alias = localProperties.getProperty("keyAlias")
            val keyPwd = localProperties.getProperty("keyPassword")
            if (!storeFilePath.isNullOrBlank() && !storePwd.isNullOrBlank()
                && !alias.isNullOrBlank() && !keyPwd.isNullOrBlank()
            ) {
                storeFile = file(storeFilePath)
                storePassword = storePwd
                keyAlias = alias
                keyPassword = keyPwd
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
                enableV4Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val releaseConfig = signingConfigs.getByName("release")
            signingConfig = if (releaseConfig.storeFile != null) releaseConfig
                            else signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
    lint {
        warningsAsErrors = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// Settled decision #9: the watch's resolved versions are pinned in wear/gradle.lockfile.
// A deliberate change regenerates it in its own commit: ./gradlew :wear:dependencies --write-locks
dependencyLocking {
    lockAllConfigurations()
}

dependencies {
    // Never androidx.compose.material3 here: the watch's components are Wear Compose's own.
    implementation(libs.wear.compose.core.runtime)
    implementation(libs.wear.compose.core.ui)
    implementation(libs.wear.compose.core.foundation)
    implementation(libs.wear.compose.foundation)
    implementation(libs.wear.compose.material3)
    implementation(libs.androidx.activity.compose)

    // The W5 libraries (the owner's approval, 2026-11-28), pinned now, used from WO2 on.
    implementation(libs.wear.tiles)
    implementation(libs.wear.protolayout)
    implementation(libs.wear.protolayout.material3)
    implementation(libs.wear.protolayout.expression)
    implementation(libs.wear.complications.data.source.ktx)
    implementation(libs.wear.ongoing)
    implementation(libs.play.services.wearable)
    implementation(libs.wear.coroutines.play.services)

    // The bridge's messages, shared with the phone app (v14, WO2; the owner's Q30).
    implementation(project(":wearbridge"))

    // The watch's pure parts on the JVM (WO3): the outbox, the Mood screen's steps, the tile's look.
    testImplementation(libs.junit)
}
