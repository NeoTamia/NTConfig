import org.gradle.api.Project
import org.gradle.api.artifacts.MinimalExternalModuleDependency
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.provider.Provider
import org.gradle.kotlin.dsl.getByType

/**
 * Resolves a library alias from `gradle/libs.versions.toml`.
 *
 * Precompiled script plugins do not get the `libs.` accessors, so the catalog is read explicitly.
 * Failing here names the alias, which a generic resolution error would not.
 */
fun Project.catalogLibrary(alias: String): Provider<MinimalExternalModuleDependency> =
    extensions
        .getByType<VersionCatalogsExtension>()
        .named("libs")
        .findLibrary(alias)
        .orElseThrow {
            IllegalStateException("Missing version catalog alias '$alias' in gradle/libs.versions.toml")
        }
