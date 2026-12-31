// The settings file is the entry point of every Gradle build.
// Its primary purpose is to define the subprojects.
// It is also used for some aspects of project-wide configuration, like managing plugins, dependencies, etc.
// https://docs.gradle.org/current/userguide/settings_file_basics.html

dependencyResolutionManagement {
    // Use Maven Central as the default repository (where Gradle will download dependencies) in all subprojects.
    @Suppress("UnstableApiUsage")
    repositories {
        mavenCentral()
    }
}

plugins {
    // Use the Foojay Toolchains plugin to automatically download JDKs required by subprojects.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")
rootProject.name = "NTConfig"

file("modules").listFiles()?.forEach { file ->
    if (file.isDirectory and !file.name.equals("build")) {
        println("Include modules:${file.name}")
        include(":modules:${file.name}")
    }
}

// Opt-in co-development with NTSchema (research R1 of specs/001-editor-schema): with
// `-Pntschema.local=/absolute/path/to/NTSchema`, the build uses that checkout instead of the pinned
// release of the catalog. CI never sets it, and the root build script refuses every publication
// while it is set: the POM would name the pinned release while the classes were compiled against
// the checkout.
// A blank value (`-Pntschema.local=`) counts as unset.
providers.gradleProperty("ntschema.local").orNull?.takeIf { it.isNotBlank() }?.let { ntschemaLocal ->
    includeBuild(ntschemaLocal) {
        dependencySubstitution {
            substitute(module("re.neotamia.schema:ntschema-core")).using(project(":modules:core"))
        }
    }
}
