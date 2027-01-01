import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/**
 * Fails when a module that is only allowed to have Kotlin in tests also has Kotlin in `src/main`.
 *
 * The convention plugin keeps the Kotlin stdlib out of the main classpath, but that only makes
 * such a file fail to compile for some content; this task makes the rule explicit.
 */
abstract class CheckNoProductionKotlinTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val mainKotlinSources: ConfigurableFileCollection

    @get:Internal
    abstract val projectDirectory: DirectoryProperty

    @TaskAction
    fun check() {
        val root = projectDirectory.get().asFile
        val found = mainKotlinSources.files
        if (found.isEmpty()) return

        throw GradleException(
            "Production Kotlin is not allowed in this module, but found " +
                found.sortedBy { it.path }.joinToString(", ") { it.relativeTo(root).path } +
                ". Apply the ntconfig-kotlin-provided plugin if this module is meant to expose Kotlin."
        )
    }
}
