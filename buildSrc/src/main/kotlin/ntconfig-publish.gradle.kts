import org.gradle.api.publish.maven.tasks.AbstractPublishToMaven
import org.gradle.internal.extensions.stdlib.capitalized

// Publication convention plugin: a module is published only if it applies this plugin.
// Keeping it out of `ntconfig-build` makes the intent explicit in the module's `plugins {}` block
// and keeps the publishing machinery away from the modules that are not published.
//
// Everything below is registered from `withPlugin`, and the artifact id is computed from the
// project path, so this plugin no longer depends on being applied after `ntconfig-kotlin`:
// `plugins { id("ntconfig-publish"); id("ntconfig-kotlin") }` works as well.
plugins {
    `maven-publish`
}

private val kotlinGroup = "org.jetbrains.kotlin"

// Path-based, so it does not matter whether `ntconfig-kotlin` was applied before this plugin.
val publishedArtifactId = moduleArtifactId()

// Reading the declarations of the publication configurations is what catches `compileOnlyApi`:
// it shows up in the POM and the `.module`, but never on `runtimeClasspath`. The whole
// `org.jetbrains.kotlin` group is rejected, not only `kotlin-stdlib*`: `kotlin-reflect` published
// in compile scope brings the stdlib back to every consumer.
fun kotlinArtifactsDeclaredOn(configuration: String): List<String> =
    configurations
        .getByName(configuration)
        .allDependencies
        .filter { it.group == kotlinGroup }
        .map { dependency -> listOfNotNull(dependency.group, dependency.name, dependency.version).joinToString(":") }

pluginManager.withPlugin("java-library") {
    // A published module must never ship the Kotlin runtime: `kotlin.stdlib.default.dependency`
    // is only a setting, this task is the actual guarantee.
    val checkNoKotlinRuntime = tasks.register<CheckNoKotlinRuntimeTask>("checkNoKotlinRuntime") {
        group = "verification"
        description = "Fails when the Kotlin stdlib would be published by this module."
        runtimeClasspathComponent.set(
            configurations
                .named("runtimeClasspath")
                .flatMap { it.incoming.resolutionResult.rootComponent }
        )
    }

    tasks.named("check") {
        dependsOn(checkNoKotlinRuntime)
    }

    // A manual `publish*` must not be able to bypass the control.
    tasks.withType<AbstractPublishToMaven>().configureEach {
        dependsOn(checkNoKotlinRuntime)
    }

    project.afterEvaluate {
        // Resolved here, outside the task configuration lambda: inside it `group` would be the
        // task's own group (`verification`).
        val publishedCoordinates = "${project.group}:$publishedArtifactId"

        checkNoKotlinRuntime.configure {
            apiElementsDependencies.set(kotlinArtifactsDeclaredOn("apiElements"))
            runtimeElementsDependencies.set(kotlinArtifactsDeclaredOn("runtimeElements"))
            moduleCoordinates.set(publishedCoordinates)
        }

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
                    // `withSourcesJar()` and `withJavadocJar()` are declared by `ntconfig-build`;
                    // publishing the java component is what adds them to the publication.
                    from(components["java"])
                }
            }
        }
    }
}
