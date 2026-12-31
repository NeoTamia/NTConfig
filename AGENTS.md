# AI Agent Guidelines

All AI agents (Claude, Gemini, Codex, Junie, etc.) working on this project must follow these rules:

## Technical Context
- **Stack**: Java 21, Gradle, Multi-module project.
- **Project Structure**: 
  - Modules are located in the `modules/` directory.
  - Core logic resides in `modules/core`, a plain Java library.
  - `core` has one `api` dependency besides night-config: NTSchema core (`re.neotamia.schema:ntschema-core`), pinned in `gradle/libs.versions.toml` (`ntschema`) and resolved from `repo.neotamia.re/releases`. To co-develop with NTSchema, pass `-Pntschema.local=<absolute path of an NTSchema checkout>`: `settings.gradle.kts` then includes that build and substitutes the module. Never set it in CI; every publication is refused while it is set.
  - `json`, `toml` and `yaml` are Java libraries too, with optional Kotlin extensions in `src/main/kotlin` (`JsonExtensions.kt`, `TomlExtensions.kt`, `YamlExtensions.kt`). A Java project calls `XModule.register`, the extensions are sugar for Kotlin projects.
  - The root project is the **unpublished demo** (`src/main/kotlin/Main.kt`). It applies `ntconfig-kotlin-provided` because it contains production Kotlin, and declares `runtimeOnly(libs.kotlinStdlib)` so `MainKt` can run. It must not apply `ntconfig-publish`.
  - Build logic and common configurations are in `buildSrc`, through four convention plugins:
    - `ntconfig-java`: Java-only base plugin. `java-library`, `idea`, Spotless, JDK 21 toolchain, the `Automatic-Module-Name` manifest entry, `withSourcesJar()`/`withJavadocJar()`, `copyJars`, test configuration and the shared repositories. It brings no Kotlin dependency and does not publish.
    - `ntconfig-kotlin-provided`: for modules whose production Kotlin is limited to optional extensions. Applies `kotlin("jvm")` **before** `ntconfig-java`, declares the Kotlin stdlib as `compileOnly` plus a test dependency, compiles with `languageVersion`/`apiVersion` 2.1 (the oldest the compiler accepts without a deprecation warning, so Kotlin 2.1+ consumers can use the extensions), and adds the Kotlin Spotless/ktlint block.
    - `ntconfig-kotlin-tests`: for modules whose Kotlin is limited to tests (`core`). Applies `kotlin("jvm")` before `ntconfig-java`, puts the stdlib on the test classpath only, and wires `checkNoProductionKotlin` into `check`.
    - `ntconfig-publish`: publication. Applying it in a module's `plugins {}` block is what makes that module published. It declares the POM and publishes `components["java"]`; the sources and javadoc jars themselves are produced by `withSourcesJar()`/`withJavadocJar()` in `ntconfig-java`. It also wires `checkNoKotlinRuntime` into `check` and makes every `publish*` task wait for the root `checkNoKotlinRuntime` aggregator.
- **Tooling**:
  - Uses Gradle toolchains for JDK 21.
  - Plain JARs only: dependencies are declared, never bundled or relocated. `copyJars` copies the regular JAR to `build/repo` when `localJarRepo` is set.
  - Every JAR carries an `Automatic-Module-Name` (`ntconfig.core`, `ntconfig.json`, ... and `ntconfig` for the root demo), so the JPMS name does not depend on the file name.
  - Spotless is applied everywhere:
    - modules: Java runs `removeUnusedImports`, Cleanthat and `formatAnnotations` (test sources excluded); Kotlin runs ktlint (test sources excluded); `*.gradle.kts` runs ktlint.
    - `buildSrc`: its own Spotless setup runs ktlint on `src/**/*.kt` and on `*.gradle.kts` + `src/**/*.gradle.kts`. It is a separate build, so the root drives it with the `GradleBuild` tasks `spotlessCheckBuildSrc` / `spotlessApplyBuildSrc`, which are attached to `spotlessCheck` / `spotlessApply` and to nothing else: a badly formatted buildSrc does not break `help`, `build` or IDE sync, and `./gradlew spotlessApply` still fixes it. `-Pspotless.enforceCheck=false` is forwarded to buildSrc and relaxes its check too.
  - `kotlin.stdlib.default.dependency=false` in `gradle.properties` keeps the Kotlin plugin from adding the stdlib on its own, so it never leaks into a published POM.
  - Template sync: `.github/workflows/template-sync.yml` pulls `NeoTamia/kotlin-template` (`dev`) and opens a `chore/template-sync` PR. NTConfig was not generated from the template, so `.github/template-sync.yml` names the source; what is synced and how comes from the template's own config, and `local_exclude` lists the template files NTConfig deliberately does not take. The convention plugins carry the template's names (`<prefix>-java`, `<prefix>-kotlin-provided`, `<prefix>-kotlin-tests`, `<prefix>-publish`) so its updates land on them; keep them named that way.

## Kotlin Rules
1. **Kotlin stays an optional extra.** The libraries are Java artifacts: a `.kt` file under `src/main` is only allowed when it is an optional extension for Kotlin consumers, and the module then applies `ntconfig-kotlin-provided`. `core` has no production Kotlin, and `check` enforces it through `checkNoProductionKotlin`.
2. The Kotlin stdlib is declared `compileOnly` in `ntconfig-kotlin-provided` and test-only in `ntconfig-kotlin-tests`. No module declares it as `api` or `implementation`: the consuming Kotlin project provides it. `checkNoKotlinRuntime` checks what is published, not a classpath: it reads the generated POM and Gradle module metadata, and resolves every consumable configuration (`apiElements`, `runtimeElements`, any custom variant) from a detached copy of its dependencies, so an exclude or a substitution on `runtimeClasspath` hides nothing. It rejects any `org.jetbrains.kotlin` artifact published directly (BOMs excepted) plus any `kotlin-stdlib*` reached transitively (e.g. through `kotlinx-coroutines-core`); it runs on `check` and before every `publish*` task. The readers are in `KotlinRuntimeLeaks.kt`.
3. Every extension function is documented with KDoc stating that a Java project should call `XModule.register` instead.
4. Precompiled script plugins have no `libs.` accessors: read the version catalog with `catalogLibrary("<alias>")` (`VersionCatalogSupport.kt`), which fails with the alias name when it is missing.

## Publishing Rules
1. A module is published only if it applies `ntconfig-publish` in its `plugins {}` block. There is no `extra["publish"]` flag anymore.
2. If a `publish` or `publishToMavenLocal` run reaches no such module, the root guard fails the build instead of succeeding with nothing published. The guard registers no task of its own, so it never appears in `./gradlew tasks` and cannot collide with `maven-publish`. `build` never triggers it.
3. A published module must not expose the Kotlin runtime: `checkNoKotlinRuntime` fails `check` as soon as an `org.jetbrains.kotlin` artifact is published, or a `kotlin-stdlib*` is reached transitively through a published variant. The root build script registers a `checkNoKotlinRuntime` aggregator over every module, and every `publish*` task depends on it: no module publishes while another one leaks.
4. Nothing built against a local NTSchema checkout is published: while `-Pntschema.local` is set (non-blank), a `gradle.taskGraph.whenReady` guard of the root build script fails the build as soon as the task graph holds an `AbstractPublishToMaven` task, with a message naming the property. NTSchema (`re.neotamia.schema`) is resolved only from `neotamiaReleases` (`exclusiveContent` in `ntconfig-java`), so `mavenLocal()` never shadows the pinned release.

## Development Rules
1. **Code Style**: 
   - Strictly follow the styles enforced by Spotless.
   - Always run `./gradlew spotlessApply` after any code modification; it also formats `buildSrc` (through `spotlessApplyBuildSrc`).
   - Use Unix (LF) line endings.
2. **Java Best Practices**:
   - Use `final` variables whenever possible.
   - Provide Javadoc for all public APIs.
   - Use Type-safe project accessors when referencing modules.
3. **Testing**:
   - Use JUnit Platform for all tests.
   - Place Java tests in `src/test/java` and Kotlin tests in `src/test/kotlin`.
   - Verify changes by running `./gradlew build` or `./gradlew test` before finalizing tasks.
4. **Project Integrity**:
   - Do not bypass Spotless checks unless explicitly instructed.
   - Ensure all new dependencies are added to `gradle/libs.versions.toml`.
