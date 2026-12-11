pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "CrossDrop"
include(":app", ":core")
// The desktop app (Compose Multiplatform) only when its folder is there: F-Droid's recipe deletes it, since the Android
// build never needs it (nothing in :app or :core depends on :desktop; it is the one copying shared files from :app).
if (file("desktop").isDirectory) include(":desktop")
