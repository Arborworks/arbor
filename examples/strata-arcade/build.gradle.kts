// Strata Arcade: a client mod that shows a Strata-rendered 3D game live inside an Arbor canvas screen.
// Uses java.lang.foreign (final since Java 22), so this one module compiles for Java 25 like the game does.
plugins { java }
dependencies { compileOnly(project(":api")) }
tasks.withType<JavaCompile>().configureEach { options.release.set(25) }
tasks.jar { archiveFileName.set("strata-arcade.jar") }

val check: SourceSet = sourceSets.create("check") {
    java.setSrcDirs(listOf("src-check"))
    resources.setSrcDirs(emptyList<String>())
    compileClasspath += sourceSets.main.get().output + configurations.compileClasspath.get()
    runtimeClasspath += sourceSets.main.get().output
}
// No game, no libstrata: the game rules only.
val strataArcadeTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Checks the marble game rules are deterministic and bounded (no libstrata needed)."
    classpath = check.runtimeClasspath
    mainClass.set("example.arcade.ArcadeGameCheck")
}
// Needs libstrata (-Pstrata.lib=/path/libstrata.so) and software GL on a box without a GPU: not part of `check`.
val strataArcadeHarness by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Runs the game headless through libstrata for N frames with scripted input and writes a PNG strip."
    classpath = check.runtimeClasspath
    mainClass.set("example.arcade.HeadlessHarness")
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    systemProperty("strata.lib", (findProperty("strata.lib") ?: System.getenv("STRATA_LIB") ?: "").toString())
    args((findProperty("harness.out") ?: layout.buildDirectory.dir("harness").get().asFile.path).toString())
    environment("LIBGL_ALWAYS_SOFTWARE", "1")
    environment("GALLIUM_DRIVER", "llvmpipe")
}
