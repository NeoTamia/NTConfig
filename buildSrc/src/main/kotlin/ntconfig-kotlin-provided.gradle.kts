import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

// Kotlin convention plugin for modules with production Kotlin, such as the optional extensions
// shipped by the format modules. `-provided` because the consuming project provides the stdlib, as
// in the template's `<prefix>-kotlin-provided`; NTConfig has no convention that ships it.
// Order matters: `kotlin("jvm")` is applied before `ntconfig-java`, otherwise `withSourcesJar()`
// runs before the Kotlin source directories exist, which produces a `-sources.jar` with
// `main/`-prefixed paths and without resources.
plugins {
    kotlin("jvm")
    id("ntconfig-java")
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
    // for Kotlin 2.1, not for the compiler's own version: metadata and stdlib calls stay readable
    // by Kotlin 2.1+ consumers. 2.1 is the oldest version the compiler accepts without a
    // deprecation warning (1.9 and 2.0 still compile but warn on every build, 1.8 is rejected).
    compilerOptions {
        languageVersion.set(KotlinVersion.KOTLIN_2_1)
        apiVersion.set(KotlinVersion.KOTLIN_2_1)
    }
}

spotless {
    kotlin {
        toggleOffOn()
        targetExclude("**/src/test/**")
        ktlint()
    }
}
