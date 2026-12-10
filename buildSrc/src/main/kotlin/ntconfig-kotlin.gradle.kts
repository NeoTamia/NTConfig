import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

// Kotlin convention plugin for modules with production Kotlin, such as the optional extensions
// shipped by the format modules.
// Order matters: `kotlin("jvm")` is applied before `ntconfig-build`, otherwise `withSourcesJar()`
// runs before the Kotlin source directories exist, which produces a `-sources.jar` with
// `main/`-prefixed paths and without resources.
plugins {
    kotlin("jvm")
    id("ntconfig-build")
}

dependencies {
    // The extension functions are optional sugar for Kotlin projects: the Kotlin stdlib is the
    // responsibility of the consuming project. `compileOnly` keeps it out of the published POM.
    compileOnly(catalogLibrary("kotlinStdlib"))

    // Tests do run the extensions, so the stdlib is a real test dependency.
    testImplementation(catalogLibrary("kotlinStdlib"))
    testImplementation(catalogLibrary("kotlinTest"))
}

kotlin {
    jvmToolchain(21)

    // The consuming Kotlin project brings its own compiler and stdlib, so the extensions are built
    // for the oldest Kotlin the current compiler still accepts (1.9; 1.8 is rejected), not for
    // the compiler's own 2.x: metadata and stdlib calls stay readable by Kotlin 1.9+ consumers.
    // The compiler reports 1.9 as deprecated: raise it when a Kotlin update rejects it.
    compilerOptions {
        languageVersion.set(KotlinVersion.KOTLIN_1_9)
        apiVersion.set(KotlinVersion.KOTLIN_1_9)
    }
}

spotless {
    kotlin {
        toggleOffOn()
        targetExclude("**/src/test/**")
        ktlint()
    }
}
