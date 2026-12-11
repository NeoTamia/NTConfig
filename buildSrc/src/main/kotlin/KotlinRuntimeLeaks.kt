import groovy.json.JsonSlurper
import org.gradle.api.artifacts.component.ComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentSelector
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The readers behind `checkNoKotlinRuntime`, kept apart from the task so that the task only wires
 * inputs to them.
 *
 * The libraries are Java: no `org.jetbrains.kotlin` artifact may be published (a BOM excepted, it
 * only aligns versions), and no published dependency may bring `kotlin-stdlib*` transitively.
 * Two kinds of sources are read:
 * - the resolved graph of every published variant, which is the only place a transitive leak shows
 *   up (`kotlinx-coroutines-core` brings the stdlib without naming it);
 * - the generated POM and Gradle module metadata, which are what the publication really emits,
 *   whatever the configurations say.
 */
object KotlinRuntimeLeaks {
    /** Group of every Kotlin runtime artifact. */
    const val KOTLIN_GROUP = "org.jetbrains.kotlin"

    private const val KOTLIN_STDLIB_PREFIX = "kotlin-stdlib"
    private const val PLATFORM_CATEGORY = "platform"
    private const val ENFORCED_PLATFORM_CATEGORY = "enforced-platform"

    /** A BOM only aligns versions and carries no runtime, so it is never reported. */
    fun isBom(name: String?, category: String?): Boolean =
        name?.endsWith("-bom") == true ||
            category == PLATFORM_CATEGORY ||
            category == ENFORCED_PLATFORM_CATEGORY

    /** `true` when the coordinates belong to the Kotlin group and are not a BOM. */
    fun isKotlinArtifact(group: String?, name: String?, category: String? = null): Boolean = group == KOTLIN_GROUP && name != null && !isBom(name, category)

    /**
     * Leaks of one resolved published variant: any Kotlin artifact it declares directly (the
     * requested selector also covers a dependency that failed to resolve), and any `kotlin-stdlib*`
     * reached transitively, reported with the path that brings it.
     */
    fun resolvedVariantLeaks(variant: String, root: ResolvedComponentResult): List<String> {
        val leaks = linkedSetOf<String>()

        root.dependencies
            .map { it.requested }
            .filterIsInstance<ModuleComponentSelector>()
            .filter { isKotlinArtifact(it.group, it.module) }
            .forEach { leaks += "$variant -> ${it.displayName} (declared)" }

        val visited = mutableSetOf(root.id)

        fun walk(component: ResolvedComponentResult, path: List<String>) {
            component.dependencies.filterIsInstance<ResolvedDependencyResult>().forEach { dependency ->
                val selected = dependency.selected
                val id = selected.id
                val next = path + describe(id)
                if (id is ModuleComponentIdentifier && id.group == KOTLIN_GROUP && id.module.startsWith(KOTLIN_STDLIB_PREFIX)) {
                    leaks += "$variant -> ${next.joinToString(" -> ")}"
                } else if (visited.add(id)) {
                    walk(selected, next)
                }
            }
        }

        walk(root, emptyList())
        return leaks.toList()
    }

    /**
     * Reads `/project/dependencies/dependency` only: `<dependencyManagement>`, where constraints and
     * imported platforms land, is not a dependency of the consumer.
     */
    fun pomLeaks(pom: File): List<String> {
        val document =
            DocumentBuilderFactory
                .newInstance()
                .apply {
                    isNamespaceAware = false
                    setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
                }.newDocumentBuilder()
                .parse(pom)

        val project = document.documentElement
        val dependencies =
            (0 until project.childNodes.length)
                .map { project.childNodes.item(it) }
                .firstOrNull { it.nodeName == "dependencies" }
                ?: return emptyList()

        return (0 until dependencies.childNodes.length).mapNotNull { index ->
            val dependency = dependencies.childNodes.item(index)
            if (dependency.nodeName != "dependency") return@mapNotNull null

            var group: String? = null
            var artifact: String? = null
            val children = dependency.childNodes
            for (childIndex in 0 until children.length) {
                val node = children.item(childIndex)
                when (node.nodeName) {
                    "groupId" -> group = node.textContent.trim()
                    "artifactId" -> artifact = node.textContent.trim()
                }
            }
            if (isKotlinArtifact(group, artifact)) "POM -> $group:$artifact" else null
        }
    }

    /**
     * Reads the `dependencies` of every variant. Excludes, `dependencyConstraints` and platforms
     * (category `platform`) are not dependencies of the consumer.
     */
    fun moduleMetadataLeaks(metadata: File): List<String> {
        val root = JsonSlurper().parse(metadata) as? Map<*, *> ?: return emptyList()
        val variants = root["variants"] as? List<*> ?: return emptyList()

        return variants.filterIsInstance<Map<*, *>>().flatMap { variant ->
            val variantName = variant["name"] as? String ?: "?"
            val dependencies = variant["dependencies"] as? List<*> ?: return@flatMap emptyList()
            dependencies.filterIsInstance<Map<*, *>>().mapNotNull { dependency ->
                val group = dependency["group"] as? String
                val module = dependency["module"] as? String
                val category = (dependency["attributes"] as? Map<*, *>)?.get("org.gradle.category") as? String
                if (isKotlinArtifact(group, module, category)) "module metadata ($variantName) -> $group:$module" else null
            }
        }
    }

    private fun describe(component: ComponentIdentifier): String =
        when (component) {
            is ProjectComponentIdentifier -> "project ${component.projectPath}"
            is ModuleComponentIdentifier -> "${component.group}:${component.module}:${component.version}"
            else -> component.displayName
        }
}
