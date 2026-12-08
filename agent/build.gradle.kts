// The Java agent. main = Java 21 code; java25 = the HookTransformer (java.lang.classfile, Java 25).
// The jar holds agent + java25 + api classes; the bridge is NOT inside it (it goes on the
// bootstrap class path through Boot-Class-Path, as a separate jar next to the agent).
plugins { java }

val java25: SourceSet = sourceSets.create("java25") {
    java.setSrcDirs(listOf("src25"))
    resources.setSrcDirs(emptyList<String>())
    compileClasspath += sourceSets.main.get().output + sourceSets.main.get().compileClasspath
}

dependencies {
    compileOnly(project(":bridge"))
    implementation(project(":api"))
}

tasks.named<JavaCompile>("compileJava25Java") { options.release.set(25) }

tasks.jar {
    archiveFileName.set("mc-lathe-agent.jar")
    from(java25.output)
    from(project(":api").sourceSets.main.get().output)
    manifest {
        attributes(
            "Premain-Class" to "dev.danielstephenson.mclathe.agent.LatheAgent",
            "Boot-Class-Path" to "mc-lathe-bridge.jar",
        )
    }
}
