plugins { java }
dependencies { compileOnly(project(":api")) }
tasks.jar { archiveFileName.set("hello-registry.jar") }
