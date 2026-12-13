// Grove: a demo client mod. A pure tree generator (GroveTree) plus a canvas painter that grows it with pose and clip calls.
plugins { java }
dependencies { compileOnly(project(":api")) }
tasks.jar { archiveFileName.set("grove.jar") }

// The generator check (no game, no test framework: a main class that exits non-zero on failure).
val check: SourceSet = sourceSets.create("check") {
    java.setSrcDirs(listOf("src-check"))
    resources.setSrcDirs(emptyList<String>())
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}
val groveTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Checks that the Grove tree generator is deterministic and bounded."
    classpath = check.runtimeClasspath
    mainClass.set("example.grove.GroveTreeCheck")
}
