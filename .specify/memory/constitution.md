# NTConfig Constitution

## Core Principles

### I. The configuration model is the only source of truth

Annotated classes and records describe the configuration once. Saving, the schema
for the editor, validation and the constraints MUST be derived from them, never described separately.
Any information that cannot be read in the model (effective key name, default value)
MUST be obtained by serializing the default instance, not recomputed.

**Rationale**: two descriptions of the same shape always end up diverging; that is the reason
why night-config's `ConfigSpec` is not used.

### II. No data loss, no silent behaviour

- A save MUST never remove data silently. A key that the model does not know about
  MUST be reported with its full path before being removed, and the file MUST be copied into
  a backup before any write that removes it. In strict mode, nothing is written.
- The comments written by the user above a key MUST survive a save and
  a migration. The file's comment wins over the model's, unless explicitly
  reset by a migration.
- Any implicit conversion, unknown key or refused value MUST be reported, with the full
  path of the value (list index included), what was expected and what was found.
- An error MUST NOT be masked by another: a report lists all the anomalies.

**Rationale**: configuration files are edited by hand by administrators who
often have no other feedback than the console.

### III. Java first, Kotlin optional

- The main modules (core and formats) MUST be written in Java and all their functionality
  MUST be accessible from Java.
- A Java module MAY contain production Kotlin only in the form of optional
  extensions intended for Kotlin projects; functionality MUST NOT be accessible only
  through them. Those modules apply the convention plugin `ntconfig-kotlin-provided`.
- The Kotlin standard library MUST never appear in the POM nor in the published
  runtime dependencies of a module: it is in `compileOnly`, provided by the consuming
  Kotlin project. A module in which only the tests are in Kotlin applies `ntconfig-kotlin-tests`, which
  forbids Kotlin in `src/main`.
- Two published JARs MUST never contain the same package.

**Rationale**: in the Minecraft ecosystem, the Kotlin stdlib is not guaranteed at runtime, and
module loaders (NeoForge, JPMS) refuse packages shared between JARs.

### IV. Minimal and optional dependencies

- Any new dependency MUST be declared in `gradle/libs.versions.toml` and justified.
- The optional integrations (Gson, Jackson, Kotlin) MUST be separate modules, with the
  integrated library declared as `compileOnly` when the environment provides it.
- A project that does not use an integration MUST NOT inherit it transitively.
- The library modules MUST NOT publish a fat JAR.
- Publication is opt-in: a module is published if and only if it applies the
  convention plugin `ntconfig-publish`. A publication task with no publishable module MUST fail.

### V. Tests first (NON-NEGOTIABLE)

- A new behaviour starts with a failing test (JUnit Platform).
- Each bug fixed MUST have a regression test that failed before the fix.
- `./gradlew build` MUST pass before any merge.

## Technical Constraints

- Java 21 through the Gradle toolchains; Gradle multi-module project (`modules/`), build logic in
  `buildSrc` (convention plugins `ntconfig-java`, `ntconfig-kotlin-provided`,
  `ntconfig-kotlin-tests` and `ntconfig-publish`).
- Spotless is mandatory and MUST NOT be bypassed: Cleanthat, removal of the unused imports and annotation formatting for Java, ktlint
  for Kotlin. `./gradlew spotlessApply` after each modification.
- LF line endings; `final` variables wherever possible; Javadoc on every public API.
- References between modules through the typed project accessors.
- night-config is consumed through the fork `re.neotamia.night-config`; any need to modify the
  fork goes through a spec in the night-config repository.

## Development Flow

- Branches start from `dev`; one branch per spec or per fix.
- Conventional commits; the versions and the changelog are produced by release-please.
- In 0.x, an API break is allowed if it is marked `!` in the commit and described in the
  changelog.
- The specs live in `specs/`; the cross-repository roadmap in `docs/roadmap.md`.
- Specifications, plans, task lists, the roadmap and the constitution are written in English.
- The schema model and the validation report format are defined by NTSchema; NTConfig
  refers to it and MUST NOT redefine them.

## Governance

This constitution prevails over the other practices of the repository. Every spec, every plan and every review
MUST check their compliance; a deviation MUST be justified in the "Complexity
Tracking" section of the plan.

Amendment: modification of this file by a dedicated PR, with the version updated according to
SemVer (MAJOR: principle removed or redefined in an incompatible way; MINOR: principle or section
added, or rule notably extended; PATCH: clarification). `AGENTS.md` gives the day-to-day
execution guidelines and MUST stay consistent with this constitution.

**Version**: 2.1.0 | **Ratified**: 2026-12-01 | **Last Amended**: 2026-12-14
