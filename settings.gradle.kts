pluginManagement {
    repositories {
        google()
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

rootProject.name = "Jellywave"
include(":app")
// Measures songs on the computer that has the files (see analyzer/README.md).
include(":analyzer")
// Shared code and screens for the desktop and iPhone apps (Kotlin Multiplatform + Compose Multiplatform).
include(":core")
// The Windows, macOS and Linux app.
include(":desktop")
