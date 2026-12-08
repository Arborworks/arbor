// The first real mod on mc-lathe: /sethome and /home. Built against the public API only.
plugins { java }
dependencies { compileOnly(project(":api")) }
tasks.jar { archiveFileName.set("homes.jar") }
