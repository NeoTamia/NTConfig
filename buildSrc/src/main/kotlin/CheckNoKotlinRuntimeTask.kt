import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.artifacts.component.ComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.provider.ListProperty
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
 * Two complementary inputs: every `org.jetbrains.kotlin` artifact declared on the publication
 * configurations (`apiElements`, `runtimeElements`, which is what the POM and the `.module` are
 * built from), and the resolved `runtimeClasspath` graph, which catches a stdlib pulled in
 * transitively.
 *
 * The graphs are read from providers, so the task never touches the `Project` at execution time
 * and stays configuration-cache compatible.
 */
abstract class CheckNoKotlinRuntimeTask : DefaultTask() {
    @get:Input
    abstract val apiElementsDependencies: ListProperty<String>

    @get:Input
    abstract val runtimeElementsDependencies: ListProperty<String>

    @get:Input
    abstract val runtimeClasspathComponent: Property<ResolvedComponentResult>

    @get:Input
    abstract val moduleCoordinates: Property<String>

    @TaskAction
    fun check() {
        val leaks = mutableListOf<String>()

        apiElementsDependencies.get().sorted().forEach { leaks += "apiElements -> $it (compile scope in the POM)" }
        runtimeElementsDependencies.get().sorted().forEach { leaks += "runtimeElements -> $it" }

        val visited = mutableSetOf<ComponentIdentifier>()

        fun walk(component: ResolvedComponentResult) {
            if (!visited.add(component.id)) return

            val id = component.id
            if (id is ModuleComponentIdentifier && id.group == KOTLIN_GROUP && id.module.startsWith(KOTLIN_STDLIB_PREFIX)) {
                leaks += "runtimeClasspath -> ${id.group}:${id.module}:${id.version}"
            }

            component.dependencies.forEach { dependency ->
                if (dependency is ResolvedDependencyResult) walk(dependency.selected)
            }
        }

        walk(runtimeClasspathComponent.get())

        if (leaks.isEmpty()) return

        throw GradleException(
            "${moduleCoordinates.get()} would expose the Kotlin runtime to its consumers: " +
                leaks.distinct().joinToString("; ") +
                ". This library is Java: no `org.jetbrains.kotlin` artifact may be published, so " +
                "keep them out of `api`, `compileOnlyApi`, `implementation` and `runtimeOnly` " +
                "(use `compileOnly` or a test dependency) and Java consumers inherit nothing."
        )
    }

    private companion object {
        const val KOTLIN_GROUP = "org.jetbrains.kotlin"
        const val KOTLIN_STDLIB_PREFIX = "kotlin-stdlib"
    }
}
