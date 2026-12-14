rootProject.name = "mc-arbor"

include("bridge", "api", "agent", "example-mod", "example-client-mod", "example-registry", "test", "mods:playtest-probe",
    "tests:mods:svc-provider", "tests:mods:svc-consumer", "tests:mods:broken-load", "tests:mods:broken-listener", "tests:mods:missing-dep", "tests:mods:needs-newer",
    "tests:mods:config-demo", "tests:mods:vblock-demo", "tests:mods:filler-mods", "examples:getting-started", "examples:grove", "examples:strata-arcade", "wasm-host")
