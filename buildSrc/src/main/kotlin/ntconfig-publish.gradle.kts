import org.gradle.api.publish.maven.tasks.AbstractPublishToMaven
import org.gradle.api.publish.maven.tasks.GenerateMavenPom
import org.gradle.api.publish.tasks.GenerateModuleMetadata
import org.gradle.internal.extensions.stdlib.capitalized

// Publication convention plugin: a module is published only if it applies this plugin.
// Keeping it out of `ntconfig-java` makes the intent explicit in the module's `plugins {}` block
// and keeps the publishing machinery away from the modules that are not published.
//
// Everything below is registered from `withPlugin`, and the artifact id is computed from the
// project path, so this plugin no longer depends on being applied after `ntconfig-kotlin-provided`:
// `plugins { id("ntconfig-publish"); id("ntconfig-kotlin-provided") }` works as well.
plugins {
    `maven-publish`
}

// Path-based, so it does not matter whether `ntconfig-kotlin-provided` was applied before this plugin.
val publishedArtifactId = moduleArtifactId()

// No module may publish while another one leaks the Kotlin runtime, so every publication also
// waits for the aggregator of the root build script, which depends on the check of every module.
// `matching {}` rather than `named()`: the collection is resolved when the task graph is built, and
// a root script without the aggregator leaves it empty instead of failing the configuration.
val buildWideKotlinRuntimeCheck = rootProject.tasks.matching { it.name == "checkNoKotlinRuntime" }

pluginManager.withPlugin("java-library") {
    // A published module must never ship the Kotlin runtime: `kotlin.stdlib.default.dependency`
    // is only a setting, this task is the actual guarantee.
    val checkNoKotlinRuntime =
        tasks.register<CheckNoKotlinRuntimeTask>("checkNoKotlinRuntime") {
            group = "verification"
            description = "Fails when the Kotlin runtime would be published by this module."
            // `project.group` explicitly: inside this lambda `group` is the task's own group.
            moduleCoordinates.set(provider { "${project.group}:$publishedArtifactId" })
            // What the publication really emits. A task collection is a live file collection, so the
            // publication created in `afterEvaluate` below is picked up, and both files are generated
            // before the check runs.
            metadataFiles.from(tasks.withType<GenerateMavenPom>(), tasks.withType<GenerateModuleMetadata>())
        }

    tasks.named("check") {
        dependsOn(checkNoKotlinRuntime)
    }

    // A manual `publish*` must not be able to bypass the control, neither of this module nor of
    // another one.
    tasks.withType<AbstractPublishToMaven>().configureEach {
        dependsOn(checkNoKotlinRuntime, buildWideKotlinRuntimeCheck)
    }

    // The published files only name direct dependencies: a transitive leak (`kotlinx-coroutines-core`
    // brings the stdlib) only shows in a resolved graph. Each consumable configuration (`apiElements`,
    // `runtimeElements`, or a custom variant added to the java component) is resolved on its own,
    // from a detached copy of its dependencies: unlike `runtimeClasspath`, no exclude, substitution
    // or `configurations.all {}` rule of the project reaches it, so it resolves what a consumer of
    // the POM resolves. Only the excludes of the variant itself are kept, they are published too.
    //
    // `default` and `archives` are legacy configurations the java component does not publish, and
    // `mainSourceElements` only repeats `implementation`, which `runtimeElements` already covers.
    project.afterEvaluate {
        val skipped = setOf("default", "archives", "mainSourceElements")
        configurations
            .filter { it.isCanBeConsumed && it.name !in skipped && it.allDependencies.isNotEmpty() }
            .forEach { variant ->
                val variantName = variant.name
                val view =
                    configurations.detachedConfiguration(*variant.allDependencies.toTypedArray()).apply {
                        dependencyConstraints.addAll(variant.allDependencyConstraints)
                        variant.hierarchy.flatMap { it.excludeRules }.forEach { rule ->
                            exclude(
                                buildMap {
                                    rule.group?.let { put("group", it) }
                                    rule.module?.let { put("module", it) }
                                }
                            )
                        }
                        // The runtime view of each dependency, a superset of its API: what a
                        // consumer finally runs with.
                        attributes {
                            attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
                            attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
                            attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
                            attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
                            attribute(
                                TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE,
                                objects.named(TargetJvmEnvironment.STANDARD_JVM)
                            )
                        }
                    }
                checkNoKotlinRuntime.configure {
                    publishedVariantLeaks.addAll(
                        view.incoming.resolutionResult.rootComponent
                            .map { KotlinRuntimeLeaks.resolvedVariantLeaks(variantName, it) }
                    )
                }
            }
    }

    project.afterEvaluate {
        publishing {
            repositories {
                mavenLocal()
                maven {
                    var repository = System.getProperty("repository.name", "snapshots")
                    name = "neotamia${repository.capitalized()}"
                    url = uri("https://repo.neotamia.re/$repository")
                    credentials(PasswordCredentials::class) {
                        username = (findProperty("${name}Username") ?: System.getenv("MAVEN_USERNAME")) as String?
                        password = (findProperty("${name}Password") ?: System.getenv("MAVEN_PASSWORD")) as String?
                    }
                }
            }

            publications {
                create<MavenPublication>("mavenJava") {
                    artifactId = publishedArtifactId
                    pom {
                        name = "NTConfig ${project.name}"
                        description = "NTConfig, ${project.name} module."
                        url = "https://github.com/NeoTamia/NTConfig"
                        developers {
                            developer {
                                id = "NeoTamia"
                                url = "https://github.com/NeoTamia"
                            }
                        }
                        scm {
                            connection = "scm:git:https://github.com/NeoTamia/NTConfig.git"
                            developerConnection = "scm:git:ssh://git@github.com:NeoTamia/NTConfig.git"
                            url = "https://github.com/NeoTamia/NTConfig"
                        }
                    }
                    // `withSourcesJar()` and `withJavadocJar()` are declared by `ntconfig-java`;
                    // publishing the java component is what adds them to the publication.
                    from(components["java"])
                }
            }
        }
    }
}
