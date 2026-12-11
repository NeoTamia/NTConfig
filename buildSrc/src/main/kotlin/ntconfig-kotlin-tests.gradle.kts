// Kotlin convention plugin for modules that only contain Kotlin in tests.
// It keeps the stdlib out of the main classpath, so a `.kt` file dropped in `src/main` does not
// silently compile, and it fails `check` when such a file appears.
// Order matters: `kotlin("jvm")` is applied before `ntconfig-build` so the `-sources.jar` keeps
// plain `re/...` paths and includes resources.
plugins {
    kotlin("jvm")
    id("ntconfig-build")
}

dependencies {
    // Test-only Kotlin: the stdlib never reaches the main or the runtime classpath.
    testImplementation(catalogLibrary("kotlinStdlib"))
    testImplementation(catalogLibrary("kotlinTest"))
}

kotlin {
    jvmToolchain(21)
}

val checkNoProductionKotlin = tasks.register<CheckNoProductionKotlinTask>("checkNoProductionKotlin") {
    group = "verification"
    description = "Fails when a Kotlin-tests-only module contains Kotlin in src/main."
    projectDirectory.set(layout.projectDirectory)
    mainKotlinSources.from(
        layout.projectDirectory
            .dir("src/main")
            .asFileTree
            .matching { include("**/*.kt") }
    )
}

tasks.named("check") {
    dependsOn(checkNoProductionKotlin)
}
