import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.artifacts.component.ComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentSelector
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction

/**
 * Fails when the Kotlin stdlib would be published by a module.
 *
 * `kotlin.stdlib.default.dependency=false` is a setting, not a guarantee, and a runtime-only check
 * misses what a publication actually exposes: `compileOnlyApi` leaks into the POM and the Gradle
 * module metadata without ever reaching `runtimeClasspath`.
 *
 * Two resolved graphs are walked, one per published view of the module:
 * - the published API (`api` + `compileOnlyApi`, resolved with `java-api` attributes), which is
 *   what `apiElements` and the compile scope of the POM expose;
 * - `runtimeClasspath`, which covers `implementation`, `runtimeOnly` and `api`, that is what
 *   `runtimeElements` and the runtime scope of the POM expose.
 *
 * In each graph, any `org.jetbrains.kotlin` artifact declared directly by the module is rejected
 * (`kotlin-reflect` in compile scope brings the stdlib back to every consumer), and so is any
 * `kotlin-stdlib*` reached transitively, for instance through `kotlinx-coroutines-core`.
 *
 * The graphs are read from providers, so the task never touches the `Project` at execution time
 * and stays configuration-cache compatible.
 */
abstract class CheckNoKotlinRuntimeTask : DefaultTask() {
    /** Root of the resolved published API graph (`api` + `compileOnlyApi`). */
    @get:Input
    abstract val publishedApiComponent: Property<ResolvedComponentResult>

    /** Root of the resolved `runtimeClasspath` graph. */
    @get:Input
    abstract val runtimeClasspathComponent: Property<ResolvedComponentResult>

    /** `group:artifactId` of the checked module, used in the failure message. */
    @get:Input
    abstract val moduleCoordinates: Property<String>

    @TaskAction
    fun check() {
        val leaks =
            kotlinLeaks("published API", publishedApiComponent.get()) +
                kotlinLeaks("runtimeClasspath", runtimeClasspathComponent.get())

        if (leaks.isEmpty()) return

        throw GradleException(
            "${moduleCoordinates.get()} would expose the Kotlin runtime to its consumers: " +
                leaks.distinct().joinToString("; ") +
                ". This library is Java: no `org.jetbrains.kotlin` artifact may be published and no " +
                "published dependency may bring `kotlin-stdlib`, so keep them out of `api`, " +
                "`compileOnlyApi`, `implementation` and `runtimeOnly` (use `compileOnly` or a test " +
                "dependency) and Java consumers inherit nothing."
        )
    }

    private fun kotlinLeaks(graph: String, root: ResolvedComponentResult): List<String> {
        val leaks = mutableListOf<String>()

        // Direct declarations: the requested selector also covers a dependency that failed to resolve.
        root.dependencies
            .map { it.requested }
            .filterIsInstance<ModuleComponentSelector>()
            .filter { it.group == KOTLIN_GROUP }
            .sortedBy { it.displayName }
            .forEach { leaks += "$graph -> ${it.displayName} (declared)" }

        val visited = mutableSetOf<ComponentIdentifier>()

        fun walk(component: ResolvedComponentResult) {
            if (!visited.add(component.id)) return

            val id = component.id
            if (id is ModuleComponentIdentifier && id.group == KOTLIN_GROUP && id.module.startsWith(KOTLIN_STDLIB_PREFIX)) {
                leaks += "$graph -> ${id.group}:${id.module}:${id.version}"
            }

            component.dependencies.forEach { dependency ->
                if (dependency is ResolvedDependencyResult) walk(dependency.selected)
            }
        }

        walk(root)
        return leaks
    }

    private companion object {
        const val KOTLIN_GROUP = "org.jetbrains.kotlin"
        const val KOTLIN_STDLIB_PREFIX = "kotlin-stdlib"
    }
}
