// A playtester probe (docs: playtester's PROBE_CONTRACT.md) built on the public API only.
// Off unless -Dmclathe.playtest.out=DIR is given; then it writes DIR/state.json and DIR/events.jsonl.
plugins { java }
dependencies { compileOnly(project(":api")) }
tasks.jar { archiveFileName.set("playtest-probe.jar") }
