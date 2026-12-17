// arbor build. Every module compiles with -Xlint:all -Werror at a fixed --release level:
// 21 for everything a mod or the bridge touches, 25 for the hook transformer and the checks that
// run it (java.lang.classfile is final in 25, and Minecraft 26.x needs 25 anyway).
// Run Gradle on a JDK 25 (JAVA_HOME). No third-party dependencies.

subprojects {
    apply(plugin = "java")
    // Coordinates for mods in other repos: a composite build (includeBuild of an arbor checkout)
    // substitutes compileOnly("dev.danielstephenson.arbor:api") with this build's :api.
    group = "dev.danielstephenson.arbor"
    version = "0.10.0-SNAPSHOT"

    extensions.configure<JavaPluginExtension> {
        sourceSets.named("main") {
            java.setSrcDirs(listOf("src"))
            resources.setSrcDirs(listOf("resources"))
        }
        sourceSets.named("test") {
            java.setSrcDirs(emptyList<String>())
            resources.setSrcDirs(emptyList<String>())
        }
    }

    tasks.withType<JavaCompile>().configureEach {
        options.release.set(21)
        options.encoding = "UTF-8"
        options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
    }

    // The robustness test mods (tests/mods/*): one jar each, named after the folder.
    if (path.startsWith(":tests:mods:")) {
        tasks.withType<Jar>().configureEach { archiveFileName.set("${project.name}.jar") }
    }

    tasks.withType<Jar>().configureEach {
        // Same bytes for the same sources: no timestamps, stable order.
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
    }
}

/** Collects the shipped jars where check.sh, the test-server script and the docs expect them. */
val jars by tasks.registering(Sync::class) {
    group = "build"
    description = "Builds all jars into build/jars."
    from(project(":bridge").tasks.named("jar"))
    from(project(":agent").tasks.named("jar"))
    from(project(":example-mod").tasks.named("jar"))
    from(project(":example-client-mod").tasks.named("jar"))
    from(project(":example-registry").tasks.named("jar"))
    from(project(":mods:playtest-probe").tasks.named("jar"))
    from(project(":wasm-host").tasks.named("jar"))
    into(layout.buildDirectory.dir("jars"))
}

/** The tiny test mods (provider, consumer, a broken one, ...) where check.sh and the tests expect them. */
val testMods by tasks.registering(Sync::class) {
    group = "build"
    description = "Builds the robustness test mods into build/test-mods."
    for (n in listOf("svc-provider", "svc-consumer", "broken-load", "broken-listener", "missing-dep", "needs-newer")) {
        from(project(":tests:mods:$n").tasks.named("jar"))
    }
    into(layout.buildDirectory.dir("test-mods"))
}

/** Client mods for the real-client Mods screen proofs (a long list, a mod with a config file but no screen). */
val clientTestMods by tasks.registering(Sync::class) {
    group = "build"
    description = "Builds the Mods screen test mods into build/client-test-mods."
    for (n in listOf("config-demo", "filler-mods")) {
        from(project(":tests:mods:$n").tasks.named("jar"))
    }
    into(layout.buildDirectory.dir("client-test-mods"))
}

/** The virtual block demo mod (scripts/run-test-vblocks.sh). */
val vblockTestMods by tasks.registering(Sync::class) {
    group = "build"
    description = "Builds the virtual block demo mod into build/vblock-test-mods."
    from(project(":tests:mods:vblock-demo").tasks.named("jar"))
    into(layout.buildDirectory.dir("vblock-test-mods"))
}

tasks.register("check") {
    group = "verification"
    description = "Builds the jars and runs the smoke test (plus TransformCheck when the game jars are given)."
    dependsOn(jars, testMods, clientTestMods, vblockTestMods, ":examples:getting-started:jar", ":examples:grove:jar", ":examples:grove:groveTest", ":examples:strata-arcade:jar", ":examples:strata-arcade:strataArcadeTest", ":test:smokeTest", ":test:robustnessTest", ":test:uiWireTest", ":test:serverScreensTest", ":test:virtualBlocksTest", ":test:playerSaveTagsTest", ":test:modSetTest", ":test:modApplyTest", ":test:transformCheck")
}

/**
 * The distribution for people who are not developers: build/dist/arbor-<version>.zip. The agent and bridge jars,
 * the example mods (examples/), start scripts, the launcher-argument tool, README-INSTALL.md and the LICENSE.
 * Reproducible: fixed timestamps, sorted entries, fixed modes. No game files, ever.
 */
val dist by tasks.registering(Zip::class) {
    group = "distribution"
    description = "Builds build/dist/arbor-<version>.zip (agent, bridge, examples, start scripts, README-INSTALL.md)."
    val root = "arbor-${project(":agent").version}"
    archiveFileName.set("$root.zip")
    destinationDirectory.set(layout.buildDirectory.dir("dist"))
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
    dirPermissions { unix("rwxr-xr-x") }
    filePermissions { unix("rw-r--r--") }
    from(project(":agent").tasks.named("jar")) { into(root) }
    from(project(":bridge").tasks.named("jar")) { into(root) }
    from(project(":example-mod").tasks.named("jar")) { into("$root/examples") }
    from(project(":example-client-mod").tasks.named("jar")) { into("$root/examples") }
    from(project(":mods:playtest-probe").tasks.named("jar")) { into("$root/examples") }
    from("dist") {
        include("start-server.bat", "arbor-launcher-args.ps1", "arbor-app.ps1", "arbor.ico", "arbor.png", "README-INSTALL.md",
            "arbor_splash_banner.png", "arbor_splash_bg.png", "ART-LICENSE.txt")
        into(root)
    }
    // the version the Arbor window shows
    from(resources.text.fromString("${project(":agent").version}\n").asFile()) { rename { "VERSION.txt" }; into(root) }
    from("dist") {
        include("start-server.sh", "arbor-launcher-args.py")
        filePermissions { unix("rwxr-xr-x") }
        into(root)
    }
    from("LICENSE") { into(root) }
    from("CHANGELOG.md") { into(root) }
    from("dist/mods-README.txt") { rename { "README.txt" }; into("$root/mods") }
}

/**
 * What a GitHub release carries, in build/release: the dist zip, arbor-agent.jar and arbor-bridge.jar (stable names a server
 * host pins by sha256; the agent loads the bridge from the same folder), arbor-api-<version>.jar (what mods compile against) and SHA256SUMS over all of them.
 * Needs no game files: the same build as `dist`.
 */
val releaseAssets by tasks.registering(Sync::class) {
    group = "distribution"
    description = "Builds build/release: dist zip, agent, bridge, api jars, SHA256SUMS."
    val version = project(":agent").version.toString()
    from(dist) { include("*.zip") }
    from(project(":agent").tasks.named("jar"))
    from(project(":bridge").tasks.named("jar"))
    from(project(":api").tasks.named("jar")) { rename { "arbor-api-$version.jar" } }
    into(layout.buildDirectory.dir("release"))
    doLast {
        val dir = destinationDir
        val lines = dir.listFiles { f -> f.isFile && f.name != "SHA256SUMS" }.orEmpty().sortedBy { it.name }.map { f ->
            val md = java.security.MessageDigest.getInstance("SHA-256")
            f.inputStream().use { ins -> val buf = ByteArray(65536); while (true) { val n = ins.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
            md.digest().joinToString("") { "%02x".format(it) } + "  " + f.name
        }
        File(dir, "SHA256SUMS").writeText(lines.joinToString("\n") + "\n")
    }
}
