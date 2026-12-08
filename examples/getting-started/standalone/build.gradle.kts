import java.net.URI
import java.security.MessageDigest

// A standalone Arbor mod build: compiles against the api jar of an Arbor release, downloaded once and
// checked against a pinned sha256. No Arbor checkout, no game files.
plugins { java }

// Take the version and the sha256 from the release page (the SHA256SUMS file lists arbor-api-<version>.jar).
val arborVersion = "0.3.0"
val arborApiSha256 = "0ad4c42624c3e3ad126896e9bf17da1ca4c6f879e20469cd4f1eba63cd1f35b1"
// -Parbor.apiUrl=file:///path/arbor-api-x.jar points the build at a local jar (a build of the Arbor repository).
val arborApiUrl = providers.gradleProperty("arbor.apiUrl").orElse(
    "https://github.com/Arborworks/arbor/releases/download/v$arborVersion/arbor-api-$arborVersion.jar").get()
val arborApiExpected = providers.gradleProperty("arbor.apiSha256").orElse(arborApiSha256).get()

val apiJar = layout.buildDirectory.file("arbor/arbor-api-$arborVersion.jar")

val fetchArborApi by tasks.registering {
    val target = apiJar.get().asFile
    inputs.property("url", arborApiUrl)
    inputs.property("sha256", arborApiExpected)
    outputs.file(target)
    doLast {
        require(arborApiExpected.matches(Regex("[0-9a-f]{64}"))) {
            "set arborApiSha256 in build.gradle.kts to the sha256 of arbor-api-$arborVersion.jar from the release's SHA256SUMS"
        }
        val bytes = URI(arborApiUrl).toURL().openStream().use { it.readAllBytes() }
        val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        check(actual == arborApiExpected) { "arbor api jar sha256 is $actual, expected $arborApiExpected" }
        target.parentFile.mkdirs()
        target.writeBytes(bytes)
    }
}

dependencies { compileOnly(files(apiJar).builtBy(fetchArborApi)) }

tasks.withType<JavaCompile>().configureEach {
    options.release.set(21)
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}
sourceSets.main {
    java.setSrcDirs(listOf("src"))
    resources.setSrcDirs(listOf("resources"))
}
tasks.jar { archiveFileName.set("${project.name}.jar") }
