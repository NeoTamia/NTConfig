import com.diffplug.spotless.LineEnding
import org.gradle.api.tasks.testing.logging.TestLogEvent

// Java-only convention plugin: applied by every module, and by the Kotlin convention plugins.
// It must never pull a Kotlin dependency, so that modules using it stay Kotlin-free at compile
// and at runtime. Publishing is deliberately not part of it: see `ntconfig-publish`.
plugins {
    idea
    `java-library`
    jacoco
    id("com.diffplug.spotless")
}

group = "re.neotamia.config"
version = findProperty("version")!!

// Shared with `ntconfig-publish` (`ModuleNames.kt`), so the artifact id never depends on when
// this plugin set `archivesName`.
base {
    archivesName.set(moduleBaseName())
}

// Stable module name, so JPMS consumers do not depend on the JAR file name (automatic modules
// derive it from there and a renamed artifact would otherwise change the module name).
tasks.named<Jar>("jar") {
    manifest {
        attributes("Automatic-Module-Name" to automaticModuleName())
    }
}

repositories {
    mavenCentral()
    mavenLocal()
    maven {
        name = "jitpack"
        url = uri("https://jitpack.io")
    }
    val neotamiaReleases =
        maven {
            name = "neotamiaReleases"
            url = uri("https://repo.neotamia.re/releases")
        }
    // NTSchema is resolved from its release repository only: `mavenLocal()` must never shadow the
    // pinned release with a jar a local NTSchema build published under the same version. A local
    // checkout goes through `-Pntschema.local` (see `settings.gradle.kts`), which refuses publication.
    exclusiveContent {
        forRepositories(neotamiaReleases)
        filter {
            includeGroup("re.neotamia.schema")
        }
    }
    maven {
        name = "neotamiaSnapshots"
        url = uri("https://repo.neotamia.re/snapshots")
    }
    maven {
        name = "neotamiaPrivate"
        url = uri("https://repo.neotamia.re/private")
    }
}

dependencies {
    // `@NotNull`/`@Nullable` used by the Java sources. `compileOnly` keeps them out of the POM:
    // they are annotations, resolved with CLASS retention, and never needed at runtime.
    compileOnly(catalogLibrary("annotations"))
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }

    withSourcesJar()
    withJavadocJar()
}

spotless {
    isEnforceCheck = findProperty("spotless.enforceCheck")?.toString()?.toBoolean() ?: true
    lineEndings = LineEnding.UNIX

    java {
        toggleOffOn()
        targetExclude("**/src/test/**")

        removeUnusedImports()
        // Cleanthat will refactor your code, but it may break your style: apply it before your formatter
        cleanthat()
        formatAnnotations()
    }

    // Gradle scripts are Kotlin whatever the module is written in, so they are formatted here.
    kotlinGradle {
        toggleOffOn()
        target("*.gradle.kts")
        ktlint()
    }
}

// Spotless keeps its dependency registry under `build/tmp`; `clean` deletes `build/`, so the two
// race when they share a command line (`./gradlew spotlessApply clean build`).
// `named(Spec)` filters by name only, so the other tasks are not realized.
tasks.named { it.startsWith("spotless") }.configureEach {
    mustRunAfter(tasks.named("clean"))
}

val copyJars = tasks.register<Copy>("copyJars") {
    group = "publishing"
    description = "Copies the built JAR to a local directory."
    from(tasks.jar)
    enabled = false
}

project.afterEvaluate {
    if (project.extra.has("localJarRepo")) {
        copyJars.configure {
            into(rootProject.layout.buildDirectory.dir("repo"))
            enabled = true
        }
    }
}

tasks.build {
    finalizedBy(copyJars)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()

    testLogging {
        events(
            TestLogEvent.FAILED,
            TestLogEvent.PASSED,
            TestLogEvent.SKIPPED
        )
    }

    // The shared `jvm-test.yml` workflow only runs `./gradlew test` and then uploads whatever the
    // JaCoCo report paths hold, so the report has to hang off the test task, not off `check`.
    finalizedBy(tasks.jacocoTestReport)
}

tasks.jacocoTestReport {
    dependsOn(tasks.test)

    reports {
        xml.required.set(true)
        html.required.set(true)
    }
}
