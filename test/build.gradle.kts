// Checks that run without the game (smokeTest) or against the real game jars, read only
// (transformCheck: MC_SERVER_INNER_JAR / MC_CLIENT_JAR, plus MC_SERVER_LIBS / MC_CLIENT_LIBS).
plugins { java }

val agent = project(":agent")
// Stand-ins for the game classes the client API reflects on (names only; not game code). Kept out of
// the TransformCheck class path: the verifier must see the real game classes, not these.
val fakes: SourceSet = sourceSets.create("fakes") {
    java.setSrcDirs(listOf("src-fakes"))
    resources.setSrcDirs(emptyList<String>())
}
sourceSets.main {
    compileClasspath += fakes.output
    runtimeClasspath += fakes.output
}
val java25: SourceSet = sourceSets.create("java25") {
    java.setSrcDirs(listOf("src25"))
    resources.setSrcDirs(emptyList<String>())
}

dependencies {
    implementation(project(":bridge"))
    implementation(project(":api"))
    implementation(project(":agent"))
    "java25Implementation"(sourceSets.main.get().output)
    "java25Implementation"(project(":bridge"))
    "java25Implementation"(project(":api"))
    "java25Implementation"(project(":agent"))
    "java25Implementation"(agent.extensions.getByType<SourceSetContainer>()["java25"].output)
}
tasks.named<JavaCompile>("compileJava25Java") { options.release.set(25) }

val smokeDir = layout.buildDirectory.dir("smoke")
val prepareSmoke by tasks.registering(Sync::class) {
    from(project(":example-mod").tasks.named("jar"))
    from(project(":example-client-mod").tasks.named("jar"))
    into(smokeDir.map { it.dir("mods") })
}

val smokeTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Loads the real example mod jars and fires bridge events at them (no game)."
    dependsOn(prepareSmoke)
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("dev.danielstephenson.arbor.agent.DispatchSmokeTest")
    doFirst {
        val dir = smokeDir.get().asFile
        dir.resolve("config").mkdirs()
        dir.resolve("config/hello-arbor.properties").writeText("greeting=Hi there\nprotect-at-or-below-y=-62\ndeny-place-at-or-above-y=-50\ncancel-generic-damage-above=6\n")
        dir.resolve("config/hello-arbor-client.properties").delete()
    }
    args(smokeDir.get().asFile.absolutePath)
}

/** Runs TransformCheck for one side when its game jar is given in the environment. */
fun transformCheck(side: String, jarVar: String, libsVar: String) = tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Real HookTransformer on the real $side classes, plus the JDK verifier ($jarVar)."
    val gameJar = System.getenv(jarVar)
    onlyIf("$jarVar is set") { !gameJar.isNullOrBlank() }
    classpath = java25.runtimeClasspath
    mainClass.set("dev.danielstephenson.arbor.agent.TransformCheck")
    val libs = System.getenv(libsVar).orEmpty().split(' ', ':', '\n').filter { it.isNotBlank() }
    args(listOf(side, gameJar.orEmpty()) + libs)
}

val transformCheckServer by transformCheck("server", "MC_SERVER_INNER_JAR", "MC_SERVER_LIBS")
val transformCheckClient by transformCheck("client", "MC_CLIENT_JAR", "MC_CLIENT_LIBS")
tasks.register("transformCheck") {
    group = "verification"
    dependsOn(transformCheckServer, transformCheckClient)
}

val robustnessDir = layout.buildDirectory.dir("robustness")
val robustnessTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Mod metadata, dependency order, rejected and failing mods, services (no game)."
    dependsOn(rootProject.tasks.named("testMods"))
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("dev.danielstephenson.arbor.agent.ModRobustnessTest")
    args(rootProject.layout.buildDirectory.dir("test-mods").get().asFile.absolutePath,
        file("mod-template/TemplateMod.java.txt").absolutePath, robustnessDir.get().asFile.absolutePath)
}

val uiWireTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Server screen wire codec: round trips and malformed input (no game)."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("dev.danielstephenson.arbor.agent.UiWireTest")
}

val modSetTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Mod set fingerprint (the spec's test vectors), messages, diff and policy (no game)."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("dev.danielstephenson.arbor.agent.ModSetTest")
}

val modApplyTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Mod set staging, apply at launch, backup and rollback on real files (no game)."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("dev.danielstephenson.arbor.agent.ModApplyTest")
}

val serverScreensTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Server screen sessions and abuse checks with a fake transport (no game)."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("dev.danielstephenson.arbor.agent.ServerScreensTest")
}
val virtualBlocksTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Virtual block records (atomic files, stale handling) and the place/use/break flow against a fake world (no game)."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("dev.danielstephenson.arbor.agent.VirtualBlocksTest")
}
val playerSaveTagsTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "PlayerSave over scoreboard tags: round trip, namespaces, limits (no game)."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("dev.danielstephenson.arbor.agent.PlayerSaveTagsTest")
}
// The language-neutral API schema (docs/api-schema.json), generated from the compiled api module by reflection.
// `./gradlew apiSchema` rewrites the checked-in copy; `apiSchemaCheck` (part of `check`) fails when it is stale.
val apiSchemaFile = rootProject.layout.projectDirectory.file("docs/api-schema.json").asFile
val apiSchema by tasks.registering(JavaExec::class) {
    group = "build"
    description = "Regenerates docs/api-schema.json from the api module."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("dev.danielstephenson.arbor.agent.ApiSchemaTool")
    args("write", apiSchemaFile.absolutePath)
}
val apiSchemaCheck by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Fails when the checked-in docs/api-schema.json is stale."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("dev.danielstephenson.arbor.agent.ApiSchemaTool")
    args("check", apiSchemaFile.absolutePath)
}
tasks.named("check") { dependsOn(apiSchemaCheck) }
