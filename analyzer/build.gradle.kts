plugins {
    id("org.jetbrains.kotlin.jvm")
}

kotlin {
    jvmToolchain(17)
    // The same song-analysis math the app uses.
    sourceSets.getByName("main").kotlin.srcDirs("src", "../shared/src")
}

/** One runnable file: java -jar analyzer/build/libs/jellywave-analyzer.jar */
tasks.register<Jar>("analyzerJar") {
    archiveFileName.set("jellywave-analyzer.jar")
    manifest { attributes["Main-Class"] = "com.andy.jellywave.analyzer.MainKt" }
    from(sourceSets.main.get().output)
    dependsOn(configurations.runtimeClasspath)
    from({ configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) } })
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}
