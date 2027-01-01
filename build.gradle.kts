import org.gradle.api.publish.maven.tasks.AbstractPublishToMaven

plugins {
    id("ntconfig-kotlin-provided")
}

dependencies {
    api(projects.modules.core)
    api(projects.modules.json)
    api(projects.modules.toml)
    api(projects.modules.yaml)

    implementation(libs.bundles.nightConfigModule)

    // This project is the non-published demo: `ntconfig-kotlin-provided` only puts the Kotlin stdlib on
    // the compile classpath, while `Main.kt` needs it to run.
    runtimeOnly(libs.kotlinStdlib)
}

// Build-wide publication gate: `ntconfig-publish` makes every publish task of every module depend on
// this aggregator, which depends on the `checkNoKotlinRuntime` of every module, so no module
// publishes while another one leaks the Kotlin runtime. The task collection is live, so a module
// configured after this script is still picked up. No group nor description: it only exists as a
// dependency target, and running it runs every module's check.
tasks.register("checkNoKotlinRuntime") {
    dependsOn(subprojects.map { it.tasks.withType<CheckNoKotlinRuntimeTask>() })
}

// `ntconfig-publish` is opt-in per module. A publish run that reaches no such module would
// succeed while publishing nothing, so this guard fails it. It registers no task of its own, so
// nothing named `publish` shows up in `./gradlew tasks` and no collision is possible if this
// project ever applies `maven-publish` itself.
fun nothingPublishedMessage(requested: String): String =
    "Publishing was requested ($requested), but no module applies the `ntconfig-publish` " +
        "convention plugin, so nothing would be published. Add `id(\"ntconfig-publish\")` to the " +
        "`plugins {}` block of every module that must be published."

// Gradle's task selector splits both names into camel-case segments and requires each requested
// segment to be a prefix of the matching one, the first included (`pTML` -> `publishToMavenLocal`).
// A plain prefix test would either miss `pTML` or catch unrelated tasks like `javaToolchains`.
fun matchesTaskName(fragment: String, candidate: String): Boolean {
    val segments = Regex("(?=\\p{Lu})")
    val requested = fragment.split(segments).filter { it.isNotEmpty() }
    val available = candidate.split(segments).filter { it.isNotEmpty() }

    if (requested.isEmpty() || requested.size > available.size) return false
    return requested.zip(available).all { (prefix, segment) -> segment.startsWith(prefix, ignoreCase = true) }
}

fun isPublishRequest(fragment: String): Boolean = listOf("publish", "publishToMavenLocal").any { matchesTaskName(fragment, it) }

gradle.projectsEvaluated {
    val published = subprojects
        .filter { it.plugins.hasPlugin("ntconfig-publish") }
        .map { it.path }

    if (published.isNotEmpty()) return@projectsEvaluated

    // Without `ntconfig-publish` there is no publish task at all, so Gradle would stop with a bare
    // "task not found": report the real cause while the modules are still known.
    val requested = startParameter.taskNames.filter { isPublishRequest(it.substringAfterLast(':')) }
    if (requested.isNotEmpty()) throw GradleException(nothingPublishedMessage(requested.joinToString(", ")))
}

// `-Pntschema.local` (see `settings.gradle.kts`) compiles against a local NTSchema checkout, while the
// POM still names the pinned release: nothing built that way may be published.
gradle.taskGraph.whenReady {
    // Blank counts as unset, as in `settings.gradle.kts`.
    val ntschemaLocal = providers.gradleProperty("ntschema.local").orNull?.takeIf { it.isNotBlank() } ?: return@whenReady
    val publishing = allTasks.filterIsInstance<AbstractPublishToMaven>()
    if (publishing.isNotEmpty()) {
        throw GradleException(
            "Publishing is refused while `ntschema.local` is set ($ntschemaLocal): the classes are " +
                "compiled against a local NTSchema checkout, but the POM names the pinned release. " +
                "Run without `-Pntschema.local` to publish (${publishing.joinToString(", ") { it.path }})."
        )
    }
}

// Runs the demo (`src/main/kotlin/Main.kt`) in build/demo, where it writes its configuration files and
// the editor schemas they reference (spec 001, quickstart section 2).
val demoDirectory = layout.buildDirectory.dir("demo")
tasks.register<JavaExec>("runDemo") {
    group = "application"
    description = "Runs the demo in build/demo."
    mainClass.set("re.neotamia.config.main.MainKt")
    classpath = sourceSets["main"].runtimeClasspath
    workingDir = demoDirectory.get().asFile
    doFirst {
        workingDir.mkdirs()
    }
}

// `buildSrc` is a build of its own: it is compiled before this build is configured, so nothing here
// can depend on its tasks directly, and `gradle.includedBuild("buildSrc")` throws "not found".
// Driving it with `GradleBuild` keeps its formatting check opt-in: a badly formatted `buildSrc` no
// longer breaks `help`, `build`, IDE sync, or the `spotlessApply` that is supposed to fix it.
fun GradleBuild.configureBuildSrc(vararg tasksToRun: String) {
    dir = file("buildSrc")
    // `buildSrc` is a reserved name for a build, and two nested builds of the same directory must
    // not share a path in one invocation: each task names its own.
    buildName = name
    tasks = tasksToRun.toList()
    // buildSrc does not inherit this build's `-P` properties (notably `spotless.enforceCheck`).
    startParameter.projectProperties = gradle.startParameter.projectProperties
}

val spotlessCheckBuildSrc = tasks.register<GradleBuild>("spotlessCheckBuildSrc") {
    group = "verification"
    description = "Runs Spotless on buildSrc, which is a separate build."
    configureBuildSrc("spotlessCheck")
}

val spotlessApplyBuildSrc = tasks.register<GradleBuild>("spotlessApplyBuildSrc") {
    group = "verification"
    description = "Formats buildSrc, which is a separate build."
    configureBuildSrc("spotlessApply")
}

tasks.named("spotlessCheck") {
    dependsOn(spotlessCheckBuildSrc)
}

tasks.named("spotlessApply") {
    dependsOn(spotlessApplyBuildSrc)
}
