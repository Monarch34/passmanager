// The `sbom` task (ADR-0016). An application names the configuration it ships and applies this file:
//
//     extra["sbomClasspath"] = "releaseRuntimeClasspath"
//     extra["sbomVersion"] = "1.2.3"
//     apply(from = rootProject.file("gradle/sbom.gradle.kts"))
//
// A library the verification record knows only by its signing key has no SHA-256 there to compare.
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

    /** (group:name, version, file name) to every SHA-256 the record holds for that file. */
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
    // External modules only: the project's own are not a supply, and resolving them would build them.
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
