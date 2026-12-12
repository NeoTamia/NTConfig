import org.gradle.api.Project

/**
 * Name shared by the archives and the published artifact: `NTConfig`, `NTConfig-core`, ...
 *
 * Kept in one place so the publishing plugin can compute the artifact id without depending on
 * when `ntconfig-build` sets `base.archivesName`.
 */
fun Project.moduleBaseName(): String {
    val relative = path.removePrefix(":modules").replace(":", "-")
    return if (relative == "-" || relative.isEmpty()) "NTConfig" else "NTConfig$relative"
}

/**
 * Maven artifact id: `NTConfig-core` -> `ntconfig-core`.
 */
fun Project.moduleArtifactId(): String = moduleBaseName().replace(Regex("(?<=[a-z])(?=[A-Z])"), "-").lowercase()

/**
 * JPMS automatic module name: `:modules:core` -> `ntconfig.core`, root project -> `ntconfig`.
 */
fun Project.automaticModuleName(): String {
    val suffix = path.removePrefix(":modules").replace(":", ".")
    return if (suffix == "." || suffix.isEmpty()) "ntconfig" else "ntconfig$suffix"
}
