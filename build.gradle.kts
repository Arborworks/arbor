// arbor build. Every module compiles with -Xlint:all -Werror at a fixed --release level:
// 21 for everything a mod or the bridge touches, 25 for the hook transformer and the checks that
// run it (java.lang.classfile is final in 25, and Minecraft 26.x needs 25 anyway).
// Run Gradle on a JDK 25 (JAVA_HOME). No third-party dependencies.

subprojects {
    apply(plugin = "java")
    // Coordinates for mods in other repos: a composite build (includeBuild of an arbor checkout)
    // substitutes compileOnly("dev.danielstephenson.arbor:api") with this build's :api.
    group = "dev.danielstephenson.arbor"
    version = "0.3.0-SNAPSHOT"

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

tasks.register("check") {
    group = "verification"
    description = "Builds the jars and runs the smoke test (plus TransformCheck when the game jars are given)."
    dependsOn(jars, testMods, clientTestMods, ":test:smokeTest", ":test:robustnessTest", ":test:transformCheck")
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
        include("start-server.bat", "arbor-launcher-args.ps1", "README-INSTALL.md")
        into(root)
    }
    from("dist") {
        include("start-server.sh", "arbor-launcher-args.py")
        filePermissions { unix("rwxr-xr-x") }
        into(root)
    }
    from("LICENSE") { into(root) }
    from("CHANGELOG.md") { into(root) }
    from("dist/mods-README.txt") { rename { "README.txt" }; into("$root/mods") }
}
