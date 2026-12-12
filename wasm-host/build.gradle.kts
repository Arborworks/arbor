// The WebAssembly host mod: loads mods/*.wasm with Chicory (pure Java, Apache-2.0). Optional: it is a
// normal Arbor mod that only uses the public api, nothing in the agent knows about it. Its jar bundles
// Chicory (a fat jar); the wasm mods themselves are separate files.
plugins { java }

repositories { mavenCentral() }

val bundled: Configuration by configurations.creating
dependencies {
    compileOnly(project(":api"))
    implementation("com.dylibso.chicory:runtime:1.7.5")
    bundled("com.dylibso.chicory:runtime:1.7.5")
}

tasks.jar {
    archiveFileName.set("wasm-host.jar")
    dependsOn(bundled)
    from({ bundled.filter { it.name.endsWith(".jar") }.map { zipTree(it) } }) {
        exclude("META-INF/MANIFEST.MF", "META-INF/*.SF", "META-INF/*.RSA", "META-INF/*.DSA", "module-info.class")
    }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

// No-game checks (fuel and time limits): `./gradlew :wasm-host:check`.
val check: SourceSet = sourceSets.create("check") {
    java.setSrcDirs(listOf("src-check"))
    resources.setSrcDirs(emptyList<String>())
    compileClasspath += sourceSets.main.get().output + sourceSets.main.get().compileClasspath
    runtimeClasspath += sourceSets.main.get().output + sourceSets.main.get().runtimeClasspath
}
val wasmHostCheck by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Fuel/time limits of the wasm host, without a game."
    classpath = check.runtimeClasspath
    mainClass.set("dev.danielstephenson.arbor.wasm.WasmHostCheck")
}
tasks.named("check") { dependsOn(wasmHostCheck) }
