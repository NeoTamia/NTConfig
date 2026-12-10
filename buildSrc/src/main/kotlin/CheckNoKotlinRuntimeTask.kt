import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/**
 * Fails when the Kotlin runtime would be published by a module.
 *
 * `kotlin.stdlib.default.dependency=false` is a setting, not a guarantee, and a classpath is not a
 * publication: an exclude or a substitution on `runtimeClasspath` hides a leak that the POM still
 * carries, and a dependency declared on `runtimeElements` or on a custom variant never reaches any
 * classpath. So the task reads what is published:
 * - [publishedVariantLeaks]: the leaks of every consumable configuration, each resolved on its own
 *   from a detached copy of its dependencies, which no rule of the project's configurations reaches;
 * - [metadataFiles]: the generated POM and Gradle module metadata, read as files.
 *
 * The readers live in [KotlinRuntimeLeaks]. Everything comes from task inputs, so the task never
 * touches the `Project` at execution time and stays configuration-cache compatible.
 */
abstract class CheckNoKotlinRuntimeTask : DefaultTask() {
    /** Leaks found in the resolved graph of each published variant, already described. */
    @get:Input
    abstract val publishedVariantLeaks: ListProperty<String>

    /** Generated POM and Gradle module metadata of the module's publications. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val metadataFiles: ConfigurableFileCollection

    /** `group:artifactId` of the checked module, used in the failure message. */
    @get:Input
    abstract val moduleCoordinates: Property<String>

    @TaskAction
    fun check() {
        val leaks =
            buildList {
                addAll(publishedVariantLeaks.get())
                metadataFiles.files.sortedBy { it.name }.forEach { file ->
                    when {
                        file.name.endsWith(".module") || file.name == "module.json" -> {
                            addAll(KotlinRuntimeLeaks.moduleMetadataLeaks(file))
                        }
                        file.name.endsWith(".pom") || file.name.endsWith(".xml") -> {
                            addAll(KotlinRuntimeLeaks.pomLeaks(file))
                        }
                    }
                }
            }.distinct()

        if (leaks.isEmpty()) return

        throw GradleException(
            buildString {
                appendLine("${moduleCoordinates.get()} would expose the Kotlin runtime to its consumers:")
                leaks.forEach { appendLine("  - $it") }
                appendLine()
                appendLine("This library is Java: no `org.jetbrains.kotlin` artifact may be published and no published")
                appendLine("dependency may bring `kotlin-stdlib`. Keep them out of `api`, `compileOnlyApi`, `implementation`,")
                appendLine("`runtimeOnly` and every published variant (use `compileOnly` or a test dependency). An exclude")
                appendLine("or a substitution on `runtimeClasspath` does not help: the POM still declares the dependency.")
            }
        )
    }
}
