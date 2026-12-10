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

// Path-based, so it does not matter whether `ntconfig-kotlin` was applied before this plugin.
val publishedArtifactId = moduleArtifactId()

pluginManager.withPlugin("java-library") {
    // What `apiElements` publishes (compile scope of the POM), as a graph that can be resolved:
    // `apiElements` itself is consumable only. `compileOnlyApi` never reaches `runtimeClasspath`,
    // so without this view a `compileOnlyApi(kotlinx-coroutines-core)` would publish the stdlib
    // unnoticed.
    val publishedApiClasspath =
        configurations.resolvable("publishedApiClasspath") {
            description = "Resolves the published API (api + compileOnlyApi) for checkNoKotlinRuntime."
            extendsFrom(configurations.getByName("api"), configurations.getByName("compileOnlyApi"))
            attributes {
                attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_API))
                attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
                attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
                attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
                attribute(
                    TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE,
                    objects.named(TargetJvmEnvironment.STANDARD_JVM)
                )
            }
        }

    // A published module must never ship the Kotlin runtime: `kotlin.stdlib.default.dependency`
    // is only a setting, this task is the actual guarantee.
    val checkNoKotlinRuntime = tasks.register<CheckNoKotlinRuntimeTask>("checkNoKotlinRuntime") {
        group = "verification"
        description = "Fails when the Kotlin stdlib would be published by this module."
        publishedApiComponent.set(publishedApiClasspath.flatMap { it.incoming.resolutionResult.rootComponent })
        runtimeClasspathComponent.set(
            configurations
                .named("runtimeClasspath")
                .flatMap { it.incoming.resolutionResult.rootComponent }
        )
        // `project.group` explicitly: inside this lambda `group` is the task's own group.
        moduleCoordinates.set(provider { "${project.group}:$publishedArtifactId" })
    }

    tasks.named("check") {
        dependsOn(checkNoKotlinRuntime)
    }

    // A manual `publish*` must not be able to bypass the control.
    tasks.withType<AbstractPublishToMaven>().configureEach {
        dependsOn(checkNoKotlinRuntime)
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
                    // `withSourcesJar()` and `withJavadocJar()` are declared by `ntconfig-build`;
                    // publishing the java component is what adds them to the publication.
                    from(components["java"])
                }
            }
        }
    }
}
