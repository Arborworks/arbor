plugins { java }
dependencies { compileOnly(project(":api")) }
tasks.jar { archiveFileName.set("hello-arbor-client.jar") }
