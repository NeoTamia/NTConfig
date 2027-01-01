# Implementation Plan: Configuration schema for the editor, per version

**Branch**: `plan/001-editor-schema` (plan only; each phase of [tasks.md](tasks.md) is one branch and one
PR, stacked with `gh stack` from `dev` and merged into `dev` in order) | **Date**: 2026-12-28 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/001-editor-schema/spec.md`

## Summary

From a configuration model, its default instance and a format, NTConfig builds an NTSchema
`SchemaDocument`: the shapes come from the declared Java types, the key names, defaults and comments from
the tree the save renders for the default instance, and an invariant checks on every generation that the
schema describes every saved key. The document is written in draft-07 (default) or 2020-12 by the NTSchema
writer, under a file name that carries the version of the model; a schema describes the files of the
format it was generated for. On save, a model with a `SchemaReference` gets a reference to the schema of
its current version, after a migration as without one: the first header line in YAML, the root `$schema`
key in JSON and TOML (the TOML `#:schema` directive waits for a night-config spec). Decisions of the user
([research.md](research.md)): NTSchema as a pinned 0.x release with an opt-in composite build (R1); TOML
gets the root key now and the directive later (R17); the reference names the current version of the
model (R19).

## Technical Context

**Language/Version**: Java 21 (Gradle toolchains); tests in Kotlin (`src/test/kotlin`), as the existing
suites.

**Primary Dependencies**: night-config fork `re.neotamia.night-config` 3.12.0 (existing); **NTSchema core**
`re.neotamia.schema:ntschema-core` 0.1.0, new, `api` of `modules/core`, no runtime dependency of its
own (R1, R2). Test only: nothing new (JUnit Platform, Kotlin test, already there).

**Storage**: files. The configuration files (existing atomic write) and the schema files written on demand
(`GeneratedSchema.writeTo`).

**Testing**: JUnit Platform. Generation, reference and editor-proxy tests in `modules/core` (it reads
YAML, JSON and TOML in its tests); style registration tests in `modules/yaml`, `modules/json` and `modules/toml` (plus the
`#:schema` guard in `modules/toml`); golden
files for the example model;
the NTSchema `Validator` as a proxy of the editor (R22); a manual VS Code check
([quickstart.md](quickstart.md)).

**Target Platform**: any JVM 21: Minecraft servers (Paper, NeoForge, Fabric) and plain Java applications.
No Kotlin at runtime.

**Project Type**: library (multi-module Gradle: `core`, `json`, `toml`, `yaml`, plus the unpublished root
demo).

**Performance Goals**: no budget in spec B (generation is a developer action and does not run on save).
Spec C will generate on every load: the generation is deterministic, but it reads the state of the
`NTConfig` instance too (naming strategy of the format, type adapters, reference style), so a cache of C
keys on that state as well as on (model, defaults, format), or is dropped when the state changes (R24).

**Constraints**: no Kotlin stdlib in a POM (`checkNoKotlinRuntime`); no package shared between JARs; no
exhaustive `switch` over the NTSchema `Schema` outside one walker (R12); never read the text of
`format()`; the save keeps its existing order (render, unknown keys, strict check, backup, report, write).

**Scale/Scope**: about 12 production classes in `modules/core`, 1 line each in the YAML, JSON and TOML modules,
the root demo, the user documentation (`docs/configuration.md`, `README.md`).

## Constitution Check

*GATE: checked before Phase 0, checked again after Phase 1 (below).*

| Principle | Check | Status |
|---|---|---|
| I. The model is the only source of truth | Shapes from the declared types; keys, defaults and comments from the rendered default instance; reflection fallback only through `ConfigKeys` and the serde annotations; invariant on every generation (R4) | pass |
| II. No data loss, no silent behaviour | The reference never removes a key or a comment: only reference lines are replaced; a `$schema` written by hand is kept when the model has no reference (R15, R16); permissive keys produce warnings (R11); the save order and the unknown-key reporting are unchanged | pass |
| III. Java first, Kotlin optional | All API in Java in `core`; no Kotlin extension needed; NTSchema core is Java; packages `re.neotamia.config.schema` and `re.neotamia.schema` are distinct | pass |
| IV. Minimal and optional dependencies | One dependency, in the catalog, justified (R1, R2): the schema model and the report format of the roadmap contract; no transitive dependency; no fat JAR | pass |
| V. Tests first | Every task of [tasks.md](tasks.md) starts with a failing test and ends with a "Done when" command; `./gradlew build` closes each phase | pass |
| Technical constraints | Spotless, LF, `final`, Javadoc on the public API, typed project accessors, night-config consumed through the fork with no change (the TOML directive needs one: deferred, R17) | pass |
| Development flow | Branches from `dev`, conventional commits, documents in English, NTSchema owns the model and the report format | pass |

No violation: Complexity Tracking stays empty.

## Project Structure

### Documentation (this feature)

```text
specs/001-editor-schema/
├── spec.md
├── plan.md              # this file
├── research.md          # R1 to R24
├── data-model.md        # entities, type mapping, rules
├── quickstart.md        # validation guide
├── contracts/
│   ├── java-api.md          # public Java API
│   └── schema-reference.md  # file names and references written per format
├── checklists/requirements.md
└── tasks.md             # /speckit-tasks
```

### Source Code (repository root)

```text
gradle/libs.versions.toml                     # + ntschema version, ntschemaCore library
settings.gradle.kts                           # + opt-in includeBuild when -Pntschema.local is set
build.gradle.kts                              # + publish* refused while -Pntschema.local is set; runDemo task
modules/core/build.gradle.kts                 # + api(libs.ntschemaCore)
modules/core/src/main/java/re/neotamia/config/
├── NTConfig.java                             # + generateSchema, setSchemaReference, registerFormat(style)
├── SchemaGenerator.java                      # descent over the model, occurrences, invariant
├── SchemaTypeShapes.java                     # Java type -> builder (data-model, type mapping)
├── NumericBounds.java                        # bounds value the contributors narrow (R7)
├── SchemaFieldContributors.java              # ordered contributors; B: type capacity (R7)
├── SchemaNullability.java                    # rule R8
├── SchemaComments.java                       # description / markdownDescription (R9)
├── SchemaJsonValues.java                     # rendered night-config value -> JSON value
├── SchemaShapes.java                         # the single exhaustive walker over Schema (R12)
├── SchemaInference.java                      # Saveable roots (R21)
├── SchemaReferences.java                     # header-line and root-key splice on save (R15, R16)
└── schema/
    ├── GeneratedSchema.java
    ├── SchemaReference.java
    ├── SchemaReferenceStyle.java
    ├── SchemaWarning.java
    └── package-info.java
modules/core/src/test/kotlin/re/neotamia/config/          # unit tests of the package-private classes
modules/core/src/test/kotlin/re/neotamia/config/schema/   # generation, reference, editor-proxy, golden tests
modules/core/src/test/resources/schema/                   # golden files
modules/yaml/src/main/java/re/neotamia/config/yaml/YamlModule.java   # + header-line style
modules/yaml/src/test/kotlin/re/neotamia/config/yaml/test/           # style registration test
modules/json/src/main/java/re/neotamia/config/json/JsonModule.java   # + root-key style
modules/json/src/test/kotlin/re/neotamia/config/json/test/           # style registration test
modules/toml/src/main/java/re/neotamia/config/toml/TomlModule.java   # + root-key style
modules/toml/src/test/kotlin/re/neotamia/config/toml/test/           # style test, #:schema guard test
src/main/kotlin/Main.kt                        # demo: reference and schema file
docs/configuration.md, README.md               # user documentation
```

**Structure Decision**: the generation lives in `modules/core` (the format modules only declare their
reference style), the implementation package-private beside `NTConfig` as the existing helpers, the
public types in `re.neotamia.config.schema` (R23).

## Phases of delivery

Each phase is one PR, stacked with `gh stack` from `dev` and merged into `dev` in order; [tasks.md](tasks.md)
gives the tasks and their "Done when" commands.

| Phase | PR content | Needs |
|---|---|---|
| 1. Setup | NTSchema dependency, opt-in composite build refusing publication, smoke test | NTSchema 0.1.0 (published) |
| 2. Foundations | JSON value bridge, comments, nullability, capacity contributor, walker, public value types | 1 |
| 3. US1 generation | skeleton with an `any()` fallback, type mapping, metadata and skip rules, adapters, recursion, warnings, invariant, generated golden files | 2 |
| 4. US1 YAML reference | reference styles, `setSchemaReference`, YAML header splice, editor-proxy test | 3 |
| 5. US2 versions | the reference names the current version of the model, versioned file names | 4 |
| 6. US3 JSON and TOML | root `$schema` key in JSON and TOML on save and load, `#:schema` guard | 5 |
| 7. Polish | `Saveable` inference, demo and `runDemo`, documentation, roadmap | 6 |

**Release constraint**: phases 3, 4 and 5 reach users in the same NTConfig release. Phase 3 exposes
`generateSchema` and `writeTo`, and phase 4 the reference, but the version is only read in phase 5: before
it, `GeneratedSchema.version()` is empty, so `writeTo` names the file without a version, and the
reference is written without one (`resolve(null)`). Released before phase 5, a versioned model would
publish one unversioned schema that each later version overwrites, and older files would point at the
newer schema. Merging phases 3 and 4 into `dev` is safe (nothing is released from it by itself); the
release PR of release-please (the merge from `dev` to `main` is the maintainer's) is not merged while
phase 3 or 4 is in `dev` without phase 5. Folding the version handling into phase 4 was rejected:
its tests (T053) need the YAML splice of phase 4, and the two phases stay reviewable on their own.

## Post-design Constitution Check

Re-checked against [data-model.md](data-model.md) and [contracts/](contracts/): unchanged, all pass. The
design adds no module, publishes nothing new, keeps `core` free of production Kotlin, and refers to the
NTSchema model and writer without redefining them.

## Open points

1. **NTSchema release**: resolved. NTSchema has a `dev` branch and published
   `re.neotamia.schema:ntschema-core:0.1.0` on `repo.neotamia.re/releases` (not on Maven Central): spec 001
   and phases 1 and 2 of spec 002. Phase 1 can start; the later NTSchema phases (`UnionSchema`,
   `VerdictSchema`) arrive in later 0.x releases, each bump its own PR (R12).
2. **TOML directive** (US3 scenario 4, R17, decision of the user): the root `$schema` key ships in phase
   6, read by Taplo; `#:schema` (Taplo and Tombi, relative locations included) needs a spec in night-config:
   the TOML writer always writes `# ` before a header line, and its reader turns a hand-written `#:schema`
   into `# :schema` on the next save. Once the fork writes a header line that starts with `#` verbatim, as
   the YAML writer does, the TOML module also writes the directive (a style that carries both, plus its
   test; the guard T064 then changes with the contract).
3. **Spec C, arbitrary-precision numbers** (R24): C FR-013 reports a text converted to a number as a
   warning, while NTConfig writes `BigInteger`/`BigDecimal` as text. To settle in C.
4. **Spec C, explicit null on a non-nullable wrapper** (R8): the schema refuses it, and C reports
   `missing-value` for it; files that loaded before with such a null would then fail, which C SC-004
   (every file that loaded still loads) must account for.
5. **One reference per model class, one schema per format** (R18): a schema describes the files of one
   format (naming strategy, root `$schema`), and the file name does not carry the format. A
   model whose files use two formats needs two base names, hence two NTConfig instances. Documented;
   revisit if it is asked for.
6. **Nullability in Kotlin** (R8): Kotlin nullable types are invisible at runtime without a metadata
   library; the developer uses a null default or JSpecify `@Nullable`. Documented.
7. **Save without migration, outside spec B** (R19): a `load` then `save` writes the keys of the current
   model with the old version number, so the next `migrateAndLoad` runs the migration steps on a tree that
   already has the current shape. Existing behaviour; the reference names the current version, so the
   editor is right about the file, but the migration of such a file deserves its own fix or spec.
8. **Defaults of recursive sections** (R5): resolved. Every section the default instance writes is
   inlined with its per-key defaults; definitions only describe the levels it does not write, so FR-007
   holds without a limitation.
9. **`uri-reference` for `URI`, deferred** (R25): a `URI` field stays a plain text in this release; it
   becomes `string().format(URI_REFERENCE)` once NTSchema ships that format (NTSchema spec 002, phase 3b),
   with no option, as `URL` has none: the fork reads a `URI` with `URI.create`, which also refuses an
   unencoded space. An NTSchema bump, one row of the type mapping and its tests. Not a task of this plan.

10. **Follow-ups of the YAML header, outside spec B** (reviews of phase 4): a header of two paragraphs (two
    comment blocks separated by a blank line) reads its second paragraph as the comment of the first key,
    and a header whose blank line before the first key was removed by hand is written twice on the next
    save (stable after). Both exist without a reference (the comment copy of `UserComments`); the reference
    splice keeps them as they are. To fix in the comment handling, with its own tests.

## Complexity Tracking

No constitution violation. Two exceptions to the letter of principle V are accepted, because neither adds
a behaviour ("a new behaviour starts with a failing test"); every behaviour of the plan has its failing
test:

| Exception | Why Needed | Simpler Alternative Rejected Because |
|-----------|------------|-------------------------------------|
| T051 `EditorProxyTest` has no red state | It checks the US1 acceptance end to end through the NTSchema validator, after the behaviours of phases 3 and 4 each had their own red | Writing it before phase 3 would keep the branch red for twenty tasks, and a commit never lands on a red state |
| T064 `TomlSchemaDirectiveGuardTest` has no red state | It guards that no `#:schema` directive is written before its night-config spec (plan open point 2) | Without it, the directive could appear with no contract change |

The publication guard of the local build (T004, T005) is build logic: `buildSrc` has no test source set, so
its red and green are commands recorded in the PR, as for the existing `checkNoKotlinRuntime` and root
publish guards.
