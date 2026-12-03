plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

/**
 * Everything the desktop and iPhone apps share: songs and servers (Jellyfin, Emby, Plex), the library, lyrics,
 * the queue, the equalizer math and all the screens. Each app adds only its audio player and a window.
 */
kotlin {
    jvmToolchain(17)
    jvm("desktop")
    // The web version: the same app in a browser (WebAssembly), see web/README.md.
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        moduleName = "sonica"
        browser {
            commonWebpackConfig { outputFileName = "sonica.js" }
        }
        binaries.executable()
    }
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = "SonicaCore"
            isStatic = true
        }
    }

    sourceSets {
        // Daylist and playlists from a sentence, shared with the Android app.
        commonMain { kotlin.srcDir("../shared/common") }
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            // Only the small core icon set; the music icons are drawn in ui/Icons.kt.
            implementation("org.jetbrains.compose.material:material-icons-core:1.7.0")
            implementation(compose.ui)
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
            implementation("org.jetbrains.kotlinx:kotlinx-io-core:0.5.4")
            implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.6.1")
            implementation("io.ktor:ktor-client-core:3.0.1")
            api("com.russhwolf:multiplatform-settings:1.2.0")
            implementation("io.coil-kt.coil3:coil-compose:3.0.0")
            implementation("io.coil-kt.coil3:coil-network-ktor3:3.0.0")
            implementation("com.squareup.okio:okio:3.9.1")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        val desktopMain by getting {
            // The Android app's own code (features and screens) runs on the desktop: see src/desktopMain/README.md.
            kotlin.srcDir("../shared/src")
            // The DJ Deck: the same engine and screen as the Android app.
            kotlin.srcDir("../shared/dj")
            // Screens shared with the Android app: the AI visualizer.
            kotlin.srcDir("../shared/ui")
            dependencies {
                implementation("io.ktor:ktor-client-okhttp:3.0.1")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
                implementation("com.squareup.okhttp3:okhttp:4.12.0")
                implementation("org.json:json:20240303")
                // Reading tags and covers of music files on this computer.
                implementation("net.jthink:jaudiotagger:3.0.1")
                implementation(compose.materialIconsExtended)
                implementation(compose.desktop.common)
                implementation(compose.animation)
                implementation("net.java.dev.jna:jna:5.15.0")
                implementation("net.java.dev.jna:jna-platform:5.15.0")
            }
        }
        val wasmJsMain by getting {
            // The PC app's own code (src/desktopMain, shared/src, shared/dj), compiled for the browser too: the browser
            // gets stand-ins for the Java it uses (src/wasmJsMain/kotlin/jvm). Left out: the iPhone side's desktop
            // bits (core/), which the browser has its own of, and the PC's XML reader (the browser has its own).
            kotlin.srcDir("src/desktopMain/kotlin").apply {
                exclude("com/andy/sonica/core/**")
                exclude("org/xmlpull/**")
                exclude("com/andy/sonica/jvmonly/**")
            }
            kotlin.srcDir("../shared/src")
            kotlin.srcDir("../shared/dj")
            kotlin.srcDir("../shared/ui")
            dependencies {
                implementation(compose.materialIconsExtended)
                implementation(compose.animation)
                implementation("io.ktor:ktor-client-js:3.0.1")
            }
        }
        iosMain.dependencies {
            implementation("io.ktor:ktor-client-darwin:3.0.1")
        }
    }
}
