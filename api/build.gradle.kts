// The public mod API. Shipped inside the agent jar; mods compile against it (compileOnly).

// Parameter names are kept in the class files: docs/api-schema.json (the language-neutral schema) lists them.
tasks.withType<JavaCompile>().configureEach { options.compilerArgs.add("-parameters") }
