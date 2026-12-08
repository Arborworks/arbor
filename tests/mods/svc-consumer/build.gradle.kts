plugins { java }
dependencies {
    compileOnly(project(":api"))
    compileOnly(project(":tests:mods:svc-provider"))
}
