import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin { jvmToolchain(17) }

// Rendering experiments: -PskikoVersion=... -PjvmExtra="-Dskiko.renderApi=OPENGL"
(project.findProperty("skikoVersion") as String?)?.let { v ->
    configurations.all { resolutionStrategy.eachDependency { if (requested.group == "org.jetbrains.skiko") useVersion(v) } }
}

/** FFmpeg's native libraries for the computer this is built on (each OS builds its own installer). */
val ffmpegPlatform: String = run {
    val os = System.getProperty("os.name").lowercase()
    val arm = System.getProperty("os.arch").let { it == "aarch64" || it == "arm64" }
    when {
        os.contains("win") -> "windows-x86_64"
        os.contains("mac") -> if (arm) "macosx-arm64" else "macosx-x86_64"
        else -> if (arm) "linux-arm64" else "linux-x86_64"
    }
}

dependencies {
    implementation(project(":core"))
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    // FFmpeg decodes every format the servers send (FLAC, MP3, Opus, AAC, ALAC, Vorbis...) and streams over HTTP.
    implementation("org.bytedeco:javacv:1.5.10") { isTransitive = false }
    implementation("org.bytedeco:javacpp:1.5.10")
    implementation("org.bytedeco:javacpp:1.5.10:$ffmpegPlatform")
    implementation("org.bytedeco:ffmpeg:6.1.1-1.5.10")
    implementation("org.bytedeco:ffmpeg:6.1.1-1.5.10:$ffmpegPlatform")
    // Songs are downloaded by the app (instant seeking) and handed to FFmpeg; the same OkHttp the core uses.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Core Audio (Mac sample-rate switching), WASAPI exclusive (Windows) and the system media controls.
    implementation("net.java.dev.jna:jna:5.15.0")
    implementation("net.java.dev.jna:jna-platform:5.15.0")
    // Linux media controls (MPRIS over D-Bus).
    implementation("com.github.hypfvieh:dbus-java-core:5.1.0")
    implementation("com.github.hypfvieh:dbus-java-transport-native-unixsocket:5.1.0")
}

dependencies {
    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
}

/** Developer check: decodes a file or URL with the bundled FFmpeg (gradle :desktop:ffmpegCheck -Pinput=...). */
tasks.register<JavaExec>("ffmpegCheck") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.andy.sonica.desktop.FfmpegCheckKt")
    args(project.findProperty("input")?.toString() ?: "")
}

tasks.register<JavaExec>("seekCheck") {
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.andy.sonica.desktop.SeekCheck")
    args((project.findProperty("checkArgs")?.toString() ?: "").split(' '))
}

tasks.register<JavaExec>("engineCheck") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.andy.sonica.desktop.EngineCheckKt")
    args((project.findProperty("checkArgs")?.toString() ?: "").split(' '))
}

tasks.register<JavaExec>("shots") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.andy.sonica.desktop.ShotsKt")
    args((project.findProperty("checkArgs")?.toString() ?: "").split(' '))
}

/** The installers. CI sets SONICA_BUILD (its run number) so each build has a higher version. */
compose.desktop {
    application {
        mainClass = "com.andy.sonica.desktop.MainKt"
        (project.findProperty("runJavaHome") as String?)?.let { javaHome = it }
        jvmArgs += listOf("-Xmx768m", "-Dfile.encoding=UTF-8")
        (project.findProperty("jvmExtra") as String?)?.split(' ')?.filter { it.isNotBlank() }?.let { jvmArgs += it }
        buildTypes.release.proguard { isEnabled.set(false) }
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Exe, TargetFormat.Deb, TargetFormat.Rpm)
            packageName = "Sonica"
            packageVersion = "1.0." + (System.getenv("SONICA_BUILD") ?: "0")
            description = "Music player for Jellyfin, Emby and Plex"
            vendor = "Sonica"
            copyright = "Sonica contributors"
            modules("java.desktop", "java.prefs", "java.naming", "java.sql", "java.management", "jdk.unsupported", "jdk.crypto.ec", "jdk.zipfs")
            linux {
                // Named jellywave until the app became Sonica (December 2026): the sonica package installs beside it, and
                // the old one can be removed (sudo dnf remove jellywave). Builds from here on upgrade sonica in place.
                packageName = "sonica"
                iconFile.set(project.file("icons/sonica.png"))
                debMaintainer = "dxtchman@users.noreply.github.com"
                menuGroup = "AudioVideo;Audio;Player"
                appCategory = "sound"
                rpmLicenseType = "Proprietary"
            }
            windows {
                iconFile.set(project.file("icons/sonica.ico"))
                menuGroup = "Sonica"
                menu = true
                shortcut = true
                perUserInstall = true
                dirChooser = true
                // Never change: it's how Windows knows a new build is an update of the same app.
                upgradeUuid = "6c3b6f43-2d0e-4c1a-9a55-6f8a1b8f4e21"
            }
            macOS {
                // It's how macOS knows a new build is the same app (and keeps its permissions): changed once, when the app
                // became Sonica (it was com.andy.jellywave); never again.
                bundleID = "com.andy.sonica"
                dockName = "Sonica"
                // Room tuning listens through the microphone; macOS closes apps that ask without saying why.
                infoPlist {
                    extraKeysRawXml = """
                        <key>NSMicrophoneUsageDescription</key>
                        <string>Sonica listens to a test sound through the microphone to tune the EQ to your room.</string>
                        <key>LSApplicationCategoryType</key>
                        <string>public.app-category.music</string>
                    """
                }
                project.file("icons/sonica.icns").takeIf { it.exists() }?.let { iconFile.set(it) }
            }
        }
    }
}

tasks.register<JavaExec>("featureShots") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.andy.sonica.desktop.FeatureShotsKt")
    args((project.findProperty("checkArgs")?.toString() ?: "").split(' '))
}

tasks.register<JavaExec>("promptCheck") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.andy.sonica.desktop.PromptCheckKt")
    args((project.findProperty("checkArgs")?.toString() ?: "").split(' '))
}
