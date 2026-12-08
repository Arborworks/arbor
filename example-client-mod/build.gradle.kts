plugins { java }
dependencies { compileOnly(project(":api")) }
tasks.jar { archiveFileName.set("hello-lathe-client.jar") }
