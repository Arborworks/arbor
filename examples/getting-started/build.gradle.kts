// The tutorial mod of docs/getting-started.md. In this repository it compiles against the :api project;
// the standalone build a mod author uses (the release api jar) is in the same document and in the template.
plugins { java }
dependencies { compileOnly(project(":api")) }
tasks.jar { archiveFileName.set("greeter.jar") }
