pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    // Settings' repositories win: the Kotlin plugin adds its own for the web version's build tools, declared below.
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
        // The web version's build tools, which Kotlin downloads for the browser build: Node.js, Yarn and Binaryen.
        ivy("https://nodejs.org/dist/") {
            name = "Node.js"
            patternLayout { artifact("v[revision]/[artifact](-v[revision]-[classifier]).[ext]") }
            metadataSources { artifact() }
            content { includeModule("org.nodejs", "node") }
        }
        ivy("https://github.com/yarnpkg/yarn/releases/download") {
            name = "Yarn"
            patternLayout { artifact("v[revision]/[artifact](-v[revision]).[ext]") }
            metadataSources { artifact() }
            content { includeModule("com.yarnpkg", "yarn") }
        }
        ivy("https://github.com/WebAssembly/binaryen/releases/download") {
            name = "Binaryen"
            patternLayout { artifact("version_[revision]/[module]-version_[revision]-[classifier].[ext]") }
            metadataSources { artifact() }
            content { includeModule("com.github.webassembly", "binaryen") }
        }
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
