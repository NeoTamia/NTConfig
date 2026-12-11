import com.diffplug.spotless.LineEnding

// `kotlin-dsl` compiles the convention plugins, so buildSrc is Kotlin code and must be formatted
// like the rest of the repository. The Spotless plugin id comes from the version catalog.
plugins {
    `kotlin-dsl`
    alias(libs.plugins.spotless)
}

repositories {
    gradlePluginPortal()
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(libs.kotlinGradlePlugin)
    implementation(libs.spotlessGradlePlugin)
}

spotless {
    // Same switch as the modules, so `-Pspotless.enforceCheck=false` can also relax buildSrc.
    isEnforceCheck = findProperty("spotless.enforceCheck")?.toString()?.toBoolean() ?: true
    lineEndings = LineEnding.UNIX

    kotlin {
        target("src/**/*.kt")
        ktlint()
    }

    // Build scripts and the precompiled script plugins are Kotlin too.
    kotlinGradle {
        target("*.gradle.kts", "src/**/*.gradle.kts")
        ktlint()
    }
}
