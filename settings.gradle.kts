pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Pixel Brain Reader"
include(":app")
// The watch companion (v14, WO1).
include(":wear")
// The bridge's messages, shared by the phone app and the watch (v14, WO2; the owner's Q30).
include(":wearbridge")
// The watch face, resource only (v14, WF; the owner's Q29, Q31).
include(":watchface")
// The app's start-up profile, generated and measured on the phone emulator (15.0's CS).
include(":baselineprofile")
