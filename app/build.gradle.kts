import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.hilt.android)
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.googleServices)
    alias(libs.plugins.androidx.baselineprofile)
}

val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) {
    localProperties.load(localPropertiesFile.inputStream())
}

android {
    namespace = "cloud.wafflecommons.pixelbrainreader"

    // NDK r26d. The actual native code in this project is a no-op stub
    // (`src/main/cpp/stub.cpp`). It exists ONLY to make AGP bundle
    // libc++_shared.so, which DJL's `libdjl_tokenizer.so` dynamically
    // links against. AGP auto-installs this NDK on first build if missing.
    ndkVersion = "26.3.11579264"

    defaultConfig {
        applicationId = "cloud.wafflecommons.pixelbrainreader"
        minSdk = 36
        compileSdk = 37
        targetSdk = 36
        // 8.0 milestone: full Material 3 Expressive redesign (theme, motion, haptics,
        // Expressive components) + a major toolchain jump (AGP 9.2.1 / Kotlin 2.2.10 /
        // Compose 1.12 / compileSdk 37), Life Stats revamp, reminder-notification overhaul.
        // versionName is the single source of truth — surfaced in Settings via
        // BuildConfig.VERSION_NAME (no more hardcoded string to drift).
        // versionCode = major×10000 + minor×100 + patch since 12.10.0 (owner, 2026-11-10): the
        // old major×100 + minor×10 + patch would have given 13.0.0 a LOWER code than 12.10+, and
        // Android refuses a lower code (an uninstall). 12.10.0 = 121000, 13.0.0 = 130000.
        versionCode = 140100
        versionName = "14.1.0"

        // GitHub OAuth "Device Flow" client id (public — no secret needed for device flow).
        // Register an OAuth App at github.com/settings/developers, enable Device Flow, and
        // put its client id in local.properties as `githubOauthClientId=...`. Empty by
        // default → the "Login with GitHub" button is simply hidden and PAT login is used.
        buildConfigField(
            "String",
            "GITHUB_OAUTH_CLIENT_ID",
            "\"${localProperties.getProperty("githubOauthClientId", "")}\""
        )

        // PlayStation Network (12.17, RFC-009, owner's D10): the PlayStation App's public client id
        // and secret, as the open-source PSN libraries publish them, kept in local.properties as
        // `psnClientId=...` and `psnClientSecret=...` so this public repository doesn't carry Sony's
        // app credentials. Empty by default → the PSN row is hidden and Games works by hand.
        // A wrong secret only shows at the token step, after the NPSSO was accepted: "4102 Bad
        // client credentials" (13.2.3: 12.17's secret had one character too many, and it read as a
        // Sony block); a wrong id fails earlier, at the authorize step. So the build warns when a
        // value lacks the published shape, or only one of the two is set, never printing either.
        val psnClientId = localProperties.getProperty("psnClientId", "")
        val psnClientSecret = localProperties.getProperty("psnClientSecret", "")
        if (psnClientId.isEmpty() != psnClientSecret.isEmpty()) {
            project.logger.warn("local.properties: only one of psnClientId and psnClientSecret is set: the PSN sign-in stays off until both are.")
        }
        if (psnClientId.isNotEmpty() && !Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}").matches(psnClientId)) {
            project.logger.warn(
                "local.properties: psnClientId isn't a lowercase 8-4-4-4-12 hex client id (it has ${psnClientId.length} characters): " +
                    "PlayStation will refuse the sign-in."
            )
        }
        if (psnClientSecret.isNotEmpty() && !Regex("[A-Za-z0-9]{16}").matches(psnClientSecret)) {
            project.logger.warn(
                "local.properties: psnClientSecret isn't 16 letters and digits (it has ${psnClientSecret.length} characters): " +
                    "PlayStation will refuse the sign-in (4102)."
            )
        }
        buildConfigField("String", "PSN_CLIENT_ID", "\"$psnClientId\"")
        buildConfigField("String", "PSN_CLIENT_SECRET", "\"$psnClientSecret\"")

        // Xbox (13.3, XB1): the owner's own Microsoft Entra app, a public client (no secret), kept in
        // local.properties as `xboxClientId=...` (documentation/how-to/xbox-app-registration.md). Empty by
        // default → the Xbox row is hidden and Games works by hand. A wrong id only fails at the sign-in, so
        // the build warns when the value isn't a lowercase 36-character client id, giving its length only.
        val xboxClientId = localProperties.getProperty("xboxClientId", "")
        if (xboxClientId.isNotEmpty() && !Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}").matches(xboxClientId)) {
            project.logger.warn(
                "local.properties: xboxClientId isn't a lowercase 36-character client id (it has ${xboxClientId.length} characters): " +
                    "Microsoft will refuse the sign-in."
            )
        }
        buildConfigField("String", "XBOX_CLIENT_ID", "\"$xboxClientId\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
        // The stub native library at src/main/cpp triggers libc++_shared.so
        // packaging. We only ship for the four ABIs Android currently supports
        // — without this filter, AGP would also try to build for emulator
        // variants we don't care about.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
        }
        externalNativeBuild {
            cmake {
                cppFlags += "-std=c++17"
                // Force dynamic linkage against the C++ STL. With the default
                // c++_static, AGP doesn't bundle libc++_shared.so — and our
                // stub library is too trivial to trigger automatic packaging.
                // DJL's libdjl_tokenizer.so needs the shared STL at runtime.
                arguments += "-DANDROID_STL=c++_shared"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    // Local release signing — credentials come from local.properties (gitignored).
    // Required keys: storeFile, storePassword, keyAlias, keyPassword.
    // Falls back to debug signing if any field is missing so debug builds keep working.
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
            // If local.properties supplies signing credentials, use them; else
            // AGP falls back to the debug keystore (clearly logged at build time).
            val releaseConfig = signingConfigs.getByName("release")
            signingConfig = if (releaseConfig.storeFile != null) releaseConfig
                            else signingConfigs.getByName("debug")
        }
        debug {
            // Debug builds stay unminified for fast iteration (resource shrinking
            // is already off by default for debug).
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "META-INF/INDEX.LIST"
            excludes += "META-INF/DEPENDENCIES"
            excludes += "META-INF/LICENSE"
            excludes += "META-INF/NOTICE"
            excludes += "META-INF/LICENSE.txt"
            excludes += "META-INF/NOTICE.txt"
        }
    }

    // Make android.util.Log return defaults instead of throwing in JVM unit tests
    testOptions {
        unitTests {
            isReturnDefaultValues = true
        }
    }

    lint {
        // The baseline is 0 errors / 0 warnings, with deliberate ignores documented in lint.xml.
        // A new warning now fails the build instead of quietly growing the count.
        warningsAsErrors = true
    }

    // AI Models (TFLite) must not be compressed. We mmap them from disk
    // after staging to cacheDir; the AAPT compression heuristic must not
    // touch them. The tokenizer JSON is just a config blob — compressible.
    androidResources {
        noCompress += "tflite"
    }
}

// The app's start-up profile (15.0's CS; the owner's answers of 2026-12-18). :baselineprofile walks the
// app on the phone emulator and the plugin keeps what it ran in src/main/generated/baselineProfiles:
// baseline-prof.txt (ART compiles those methods ahead of time) and startup-prof.txt (R8 lays the
// start's classes out first). Never regenerated by a build: run on purpose, with the emulator's
// serial, as the how-to release-signed-build says.
baselineProfile {
    mergeIntoMain = true
    saveInSrc = true
    automaticGenerationDuringBuild = false
    dexLayoutOptimization = true
}

androidComponents {
    // The plugin's two builds (nonMinifiedRelease generates the profile, benchmarkRelease measures
    // it) install over the emulator's debug app: with the debug key, whatever local.properties holds,
    // so the emulator keeps its data (the sandbox login), and the release-signed Fold refuses them.
    onVariants { variant ->
        if (variant.buildType == "nonMinifiedRelease" || variant.buildType == "benchmarkRelease") {
            variant.signingConfig.setConfig(android.signingConfigs.getByName("debug"))
        }
    }
}

// Built-in Kotlin (AGP 9): compiler options live here now, not android.kotlinOptions.
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// CORRECTION DU CRASH "Duplicate Class"
configurations.all {
    resolutionStrategy {
        exclude(group = "org.jetbrains", module = "annotations-java5")
        // material3 1.5.0-alpha23 requires Compose 1.12.0-alpha03. Force the whole
        // Compose core to that version so BOM-pinned artifacts (ui-tooling, ui-test,
        // etc.) don't skew against the version material3 drags in.
        eachDependency {
            if (requested.group in setOf(
                    "androidx.compose.ui",
                    "androidx.compose.foundation",
                    "androidx.compose.runtime",
                    "androidx.compose.animation"
                )
            ) {
                useVersion("1.12.0-alpha03")
            }
        }
    }
}

// Settled decision #9, made mechanical: every resolved version is pinned in gradle.lockfile, so an
// upgrade or a downgrade (a library bumped by another one included) shows up as a diff. A
// deliberate change regenerates it in its own commit: ./gradlew :app:dependencies --write-locks
dependencyLocking {
    lockAllConfigurations()
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.core)
    implementation(libs.androidx.material.icons.extended)


    // Fold & Adaptive
    implementation(libs.androidx.material3.adaptive)
    implementation(libs.androidx.material3.adaptive.layout)
    implementation(libs.androidx.material3.adaptive.navigation)
    implementation(libs.androidx.material3.adaptive.navigation.suite)
    implementation(libs.androidx.window)

    // Navigation
    implementation(libs.androidx.navigation.compose)

    // Hilt
    implementation(libs.hilt.android)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.compose.remote.creation.core)
    ksp(libs.androidx.room.compiler)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)
    
    // WorkManager & Hilt Work
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    // Network
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)

    // Utils
    implementation(libs.androidx.security.crypto)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.health.connect)

    // Images & Markdown
    implementation(libs.coil.compose)
    implementation(libs.markwon.core)
    implementation(libs.markwon.ext.strikethrough)
    implementation(libs.markwon.ext.tables)
    implementation(libs.markwon.ext.tasklist)
    implementation(libs.markwon.linkify)
    implementation(libs.markwon.image)
    // Syntax Highlighting
    implementation(libs.markwon.syntax.highlight)
    implementation(libs.prism4j)
    
    // JGit (Local-First Version Control)
    implementation(libs.jgit)

    // Location
    implementation(libs.play.services.location)

    // HTML Parsing & Conversion (Phase B: Universal Collector)
    implementation(libs.jsoup)
    implementation(libs.flexmark.html2md.converter)
    implementation(libs.markwon.html)

    // AI Core & On-Device RAG (V4.0: Neural Vault)
    implementation(libs.kotlinx.coroutines.play.services)
    // Phase-3 local embedder: raw TFLite + HuggingFace tokenizer.
    implementation(libs.tensorflow.lite)
    implementation(libs.djl.huggingface.tokenizers)
    implementation(libs.djl.android.tokenizer.native)
    implementation(libs.kotlinx.coroutines.guava)
    implementation(libs.mlkit.genai.prompt)
    // Capture anything (13.0, X2): a photo's text read on the phone, the model in the APK.
    implementation(libs.mlkit.text.recognition)
    // A second device reads its phone's confidentiality list from a QR code (15.0, SD4).
    implementation(libs.zxing.core)

    // Home Screen Widget (Jetpack Glance)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)

    // Test
    // The start-up profile's generator (15.0's CS): its output lands in src/main/generated/baselineProfiles.
    baselineProfile(project(":baselineprofile"))
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlinx.coroutines.test)

    // RSS Parser
    implementation(libs.rssparser)

    // YAML & Serialization
    implementation(libs.snakeyaml)
    implementation(libs.kaml)
    implementation(libs.kotlinx.serialization.json)

    // Charting (Vico)
    implementation(libs.vico.compose.m3)
    implementation(libs.vico.core)
    implementation(libs.vico.views)

    // Sensory Polish
    implementation(libs.konfetti.compose)

    // Google Auth & Ecosystem
    implementation(libs.play.services.auth)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)
    implementation(libs.google.api.client.android)
    implementation(libs.google.api.services.calendar)
    implementation(libs.google.api.services.tasks)

    // The watch companion (v14, WO2): the bridge's shared messages (the owner's Q30) and the Data
    // Layer (W5, approved 2026-11-28), messages to nearby nodes only (Q25).
    implementation(project(":wearbridge"))
    implementation(libs.play.services.wearable)
}

