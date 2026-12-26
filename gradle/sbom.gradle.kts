// ADR-0016, R-SUPPLY-03: the `sbom` task. An application applies this file and names the
// configuration that goes into what it ships:
//
//     extra["sbomClasspath"] = "releaseRuntimeClasspath"
//     apply(from = rootProject.file("gradle/sbom.gradle.kts"))
//
// It writes build/sbom/<project>.cdx.json in CycloneDX 1.5: every third-party library on that
// classpath with its version, package URL and the SHA-256 of the very file the build packs.
// The project's own modules (core/*) are the application, not a supply; they are not listed.
//
// Tied to ADR-0009's record twice: the task refuses to run unless dependency verification is
// strict, so every file it hashes has passed the record's SHA-256 or signature; and where the
// record names a SHA-256 for that file, the computed one must be among them. Most libraries
// are signed and recorded by key only, so a missing SHA-256 is not itself a failure.
//
// A script plugin rather than the CycloneDX plugin: no new build dependency (ADR-0016 D1).
// No timestamp and sorted components, so the same build gives the same bytes.

import java.security.MessageDigest
import javax.xml.parsers.DocumentBuilderFactory
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedArtifactResult
import org.gradle.api.artifacts.verification.DependencyVerificationMode
import org.w3c.dom.Element

abstract class Sbom : DefaultTask() {
    @get:Internal
    abstract val artifacts: SetProperty<ResolvedArtifactResult>

    /** What the hash depends on: each artifact's coordinates, read once at execution. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val files: ConfigurableFileCollection

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val verificationMetadata: RegularFileProperty

    @get:Input
    abstract val verificationMode: Property<String>

    @get:Input
    abstract val applicationName: Property<String>

    @get:Input
    abstract val applicationVersion: Property<String>

    @get:OutputFile
    abstract val output: RegularFileProperty

    @TaskAction
    fun write() {
        check(verificationMode.get() == DependencyVerificationMode.STRICT.name) {
            "The SBOM is only made under strict dependency verification (ADR-0009, ADR-0016); " +
                "this build runs ${verificationMode.get()}."
        }
        val recorded = recordedSha256(verificationMetadata.get().asFile)
        val components = artifacts.get()
            .mapNotNull { artifact ->
                val id = artifact.id.componentIdentifier as? ModuleComponentIdentifier
                    ?: return@mapNotNull null
                val hash = sha256(artifact.file)
                val known = recorded[Triple("${id.group}:${id.module}", id.version, artifact.file.name)]
                check(known == null || hash in known) {
                    "${artifact.file.name} hashes to $hash; verification-metadata.xml records $known"
                }
                Component(id.group, id.module, id.version, artifact.file.extension, hash)
            }
            .distinct()
            .sortedWith(compareBy({ it.group }, { it.name }, { it.version }, { it.type }))
        check(components.isNotEmpty()) { "No third-party library resolved; the classpath name is wrong." }
        output.get().asFile.apply { parentFile.mkdirs() }.writeText(json(components))
        logger.lifecycle("sbom: ${components.size} libraries -> ${output.get().asFile}")
    }

    private data class Component(
        val group: String,
        val name: String,
        val version: String,
        val type: String,
        val sha256: String,
    ) {
        val purl get() = "pkg:maven/$group/$name@$version" + if (type == "jar") "" else "?type=$type"
    }

    private fun json(components: List<Component>): String = buildString {
        append("{\n")
        append("  \"bomFormat\": \"CycloneDX\",\n")
        append("  \"specVersion\": \"1.5\",\n")
        append("  \"version\": 1,\n")
        append("  \"metadata\": {\n")
        append("    \"component\": {\"type\": \"application\", \"name\": ${q(applicationName.get())}, ")
        append("\"version\": ${q(applicationVersion.get())}}\n")
        append("  },\n")
        append("  \"components\": [\n")
        components.forEachIndexed { i, c ->
            append("    {\"type\": \"library\", \"bom-ref\": ${q(c.purl)}, \"group\": ${q(c.group)}, ")
            append("\"name\": ${q(c.name)}, \"version\": ${q(c.version)}, \"purl\": ${q(c.purl)}, ")
            append("\"hashes\": [{\"alg\": \"SHA-256\", \"content\": ${q(c.sha256)}}]}")
            append(if (i < components.lastIndex) ",\n" else "\n")
        }
        append("  ]\n")
        append("}\n")
    }

    /** Maven coordinates, versions and file names hold no character JSON must escape but these. */
    private fun q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun sha256(file: java.io.File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** (group:name, version, file name) to the SHA-256 values the record holds for that file. */
    private fun recordedSha256(file: java.io.File): Map<Triple<String, String, String>, Set<String>> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        val document = factory.newDocumentBuilder().parse(file)
        val out = HashMap<Triple<String, String, String>, MutableSet<String>>()
        val components = document.getElementsByTagNameNS("*", "component")
        for (i in 0 until components.length) {
            val component = components.item(i) as Element
            val key = "${component.getAttribute("group")}:${component.getAttribute("name")}"
            val version = component.getAttribute("version")
            val artifactNodes = component.getElementsByTagNameNS("*", "artifact")
            for (j in 0 until artifactNodes.length) {
                val artifact = artifactNodes.item(j) as Element
                val hashes = artifact.getElementsByTagNameNS("*", "sha256")
                for (k in 0 until hashes.length) {
                    out.getOrPut(Triple(key, version, artifact.getAttribute("name"))) { HashSet() }
                        .add((hashes.item(k) as Element).getAttribute("value"))
                }
            }
        }
        return out
    }
}

val sbomClasspath = extra["sbomClasspath"] as String
val sbomVersion = extra["sbomVersion"] as String

tasks.register<Sbom>("sbom") {
    group = "verification"
    description = "Lists every third-party library this application ships (CycloneDX 1.5, ADR-0016)."
    // Only external modules: the project's own are built, not supplied, and resolving them
    // here would build them for nothing.
    val external = configurations.named(sbomClasspath).map { configuration ->
        configuration.incoming.artifactView { componentFilter { it is ModuleComponentIdentifier } }.artifacts
    }
    artifacts.set(external.flatMap { it.resolvedArtifacts })
    files.from(external.map { it.artifactFiles })
    verificationMetadata.set(rootProject.layout.projectDirectory.file("gradle/verification-metadata.xml"))
    verificationMode.set(gradle.startParameter.dependencyVerificationMode.name)
    applicationName.set(project.path.removePrefix(":").replace(':', '-'))
    applicationVersion.set(sbomVersion)
    output.set(layout.buildDirectory.file("sbom/${project.name}.cdx.json"))
}
