---

description: "Task list: configuration schema for the editor, per version"
---

# Tasks: Configuration schema for the editor, per version

**Input**: documents of `specs/001-editor-schema/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/](contracts/), [quickstart.md](quickstart.md)

**Tests**: mandatory. The constitution (principle V, non-negotiable) requires a test that fails before each
new behaviour. Every behaviour is a pair: a test task with its **Expected red**, then the implementation
task with its **Done when** command.

**Organization**: the seven delivery phases of [plan.md](plan.md#phases-of-delivery). Each phase is one
branch and one PR, mergeable on its own: it ends on a green gate.

## Conventions (to read before any task)

- **Branches**: one linear stack from `dev` (`gh stack`), in phase order. Phase *n* is branch
  `feat/001-editor-schema-<n>`, created from the branch of phase *n-1* (phase 1 from `dev`), so each phase
  holds everything before it, and the PRs merge into `dev` in order. Never push from a task; the PR of a
  phase is a separate decision.
- **Gate of a phase** (last task of each phase): `./gradlew spotlessApply` then `./gradlew build` exits with
  code 0 (Spotless, the tests, JaCoCo, `checkNoProductionKotlin`, `checkNoKotlinRuntime`), and
  `grep -rnP "\x{2014}" modules src docs specs/001-editor-schema README.md AGENTS.md` prints nothing (no em
  dash, user rule).
- **Red / green**: run the test of a test task and observe the expected red before writing the code of the
  next task. A commit never lands on a red state: a test task and its implementation task share one commit.
- **Tests**: Kotlin, JUnit Platform, in `src/test/kotlin`. The package-private classes of
  `re.neotamia.config` are tested from `modules/core/src/test/kotlin/re/neotamia/config/` (same package,
  as `JsonPathSegmentTest.kt`); the public API from `modules/core/src/test/kotlin/re/neotamia/config/schema/`.
  The test models live in `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaModels.kt` (T022).
  A test outside `re.neotamia.config` that must validate a file (read it back with night-config, convert it
  to a JSON value) goes through `modules/core/src/test/kotlin/re/neotamia/config/SchemaTestAccess.kt`
  (T022), a test-only file of the same package that exposes `SchemaJsonValues.toJson` and
  `SchemaShapes.describes` as public top-level functions; no test calls a package-private class from
  another package.
  Files are written under a JUnit `@TempDir`.
- **Style**: Java 21, `final` wherever possible, Javadoc on every public member (types of
  `re.neotamia.config.schema` and the new `NTConfig` methods), no production Kotlin in `core`. Run
  `./gradlew spotlessApply` after each code task.
- **Sealed hierarchy** (R12): no `switch` over `re.neotamia.schema.Schema`, and no `instanceof` of a shape
  class, outside `SchemaShapes.java`. The generator only builds shapes.
- **Report API**: never read `ValidationReport.format()` in code or in an assertion; assert on
  `anomalies()` (`path()`, `category()`).
- **References**: "R n" is [research.md](research.md); "data-model.md `Entity.field`" is the canonical rule
  of that field; "type mapping row X" is the row of [data-model.md](data-model.md#type-mapping); "contract
  X" is `contracts/X.md`.
- **Commits**: conventional commits, one per test/implementation pair unless a task says otherwise.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: parallelizable: a resource or a document only, no code of the module touched by another open
  task. Each module has one test source set, so its code tasks follow each other in number order.
- **[Story]**: US1, US2, US3 of [spec.md](spec.md); setup, foundations and polish have none.

---

## Phase 1 (PR `feat/001-editor-schema-1`): Setup, the NTSchema dependency

**Purpose**: NTConfig resolves NTSchema core as a pinned release, with an opt-in composite build (R1, R2).

**Prerequisite**: NTSchema 0.1.0 is published on `repo.neotamia.re` or Maven Central (plan, open point 1).

- [ ] T001 Create branch `feat/001-editor-schema-1` from `dev` and record the baseline: `./gradlew build`
  exits with code 0 on the untouched tree, and
  `curl -sfI https://repo.neotamia.re/releases/re/neotamia/schema/ntschema-core/0.1.0/ntschema-core-0.1.0.pom`
  (or the Maven Central equivalent) answers 200. **Done when**: both are observed; otherwise stop, the
  phase is blocked.
- [ ] T002 Write `modules/core/src/test/kotlin/re/neotamia/config/schema/NtSchemaDependencyTest.kt`: build a
  `SchemaDocument` with one closed object holding an integer property, write it with
  `SchemaWriter.draft07().toJson(...)`, assert the text contains `"additionalProperties": false`.
  **Expected red**: does not compile (no NTSchema on the classpath).
- [ ] T003 Add `ntschema = "0.1.0"` to `[versions]` and
  `ntschemaCore = { module = "re.neotamia.schema:ntschema-core", version.ref = "ntschema" }` to
  `[libraries]` of `gradle/libs.versions.toml`, and `api(libs.ntschemaCore)` to
  `modules/core/build.gradle.kts`, with a comment pointing at research R2. **Done when**:
  `./gradlew :modules:core:test --tests 're.neotamia.config.schema.NtSchemaDependencyTest' :modules:core:checkNoKotlinRuntime`.
  **Commit (T002, T003)**: `build(deps): depend on NTSchema core`.
- [ ] TA01 Observe the red of the publication guard (R1). Build logic has no test source set (`buildSrc` has
  none, and the existing guards `checkNoKotlinRuntime` and the root publish guard are checked by commands),
  so the check is a command, and its output goes in the PR description. With
  `NTSCHEMA=/absolute/path/to/NTSchema` (a checkout of NTSchema `main`, not a path relative to the
  worktree): `./gradlew -Pntschema.local=$NTSCHEMA :modules:core:publishToMavenLocal --dry-run` exits with
  code 0. **Expected red**: it exits 0 (nothing refuses the publication; the property is not read yet).
- [ ] T004 Add the opt-in composite build to `settings.gradle.kts`: when `ntschema.local` is set,
  `includeBuild(<that path>)` with
  `dependencySubstitution { substitute(module("re.neotamia.schema:ntschema-core")).using(project(":modules:core")) }`;
  nothing otherwise. In the root `build.gradle.kts`, beside the existing publish guard, a
  `gradle.taskGraph.whenReady` check fails the build, with a message naming `ntschema.local`, when the
  property is set and the graph holds an `AbstractPublishToMaven` task. **Done when**, with `$NTSCHEMA` as
  in TA01: `./gradlew -Pntschema.local=$NTSCHEMA :modules:core:publishToMavenLocal --dry-run` exits non-zero
  with that message; `./gradlew :modules:core:publishToMavenLocal --dry-run` exits 0;
  `./gradlew :modules:core:dependencies --configuration runtimeClasspath` lists
  `re.neotamia.schema:ntschema-core:0.1.0`, and with `-Pntschema.local=$NTSCHEMA` lists it substituted by a
  project of the included build;
  `./gradlew -Pntschema.local=$NTSCHEMA :modules:core:test --tests 're.neotamia.config.schema.NtSchemaDependencyTest'`
  passes. **Commit (TA01, T004)**: `build: allow a local NTSchema checkout through -Pntschema.local, never published`.
- [ ] T005 [P] Document the dependency: `AGENTS.md` (Technical Context: NTSchema core is an `api`
  dependency of `core`, pinned in the catalog; `-Pntschema.local=<absolute path>` for co-development,
  never in CI, publication refused while it is set), `CONTRIBUTING.md` (how to work on NTConfig and
  NTSchema together), and `docs/roadmap.md` (the sentence "NTConfig does not depend on NTSchema yet" of
  "Contract changes announced to NTConfig" becomes "NTConfig depends on NTSchema 0.1.0 since phase 1 of
  B", the rest of the paragraph unchanged). **Done when**:
  `grep -n "ntschema.local" AGENTS.md CONTRIBUTING.md` shows both and
  `grep -c "does not depend on NTSchema yet" docs/roadmap.md` prints `0`. **Commit**:
  `docs: explain the NTSchema dependency and its local override`.
- [ ] T006 Gate of phase 1 (see Conventions).

---

## Phase 2 (PR `feat/001-editor-schema-2`): Foundations

**Purpose**: the building blocks every story uses: value bridge, comments, nullability, bounds, the walker,
the public value types.

**Checkpoint**: no user-visible behaviour yet; every class is unit-tested.

- [ ] T007 Write `modules/core/src/test/kotlin/re/neotamia/config/SchemaJsonValuesTest.kt` (data-model.md
  "Metadata of an occurrence", `default`): a night-config `Config` becomes an ordered `Map` (nested too), a
  `List` stays a list, `NullObject.NULL_OBJECT` and `null` become `null`, `0.1f` becomes
  `BigDecimal("0.1")`, a `Character` a one-character `String`, `Integer`/`Long`/`Double`/`Boolean`/`String`
  are kept, another Java object throws `IllegalArgumentException` naming its class. **Expected red**: does
  not compile (`SchemaJsonValues` absent).
- [ ] T008 Create `modules/core/src/main/java/re/neotamia/config/SchemaJsonValues.java` (package-private,
  `static Object toJson(Object rendered)`). **Done when**:
  `./gradlew :modules:core:test --tests 're.neotamia.config.SchemaJsonValuesTest'`.
  **Commit (T007, T008)**: `feat(core): convert rendered values to JSON values`.
- [ ] T009 Write `modules/core/src/test/kotlin/re/neotamia/config/SchemaCommentsTest.kt` (R9): a null or
  blank comment gives no description; one line gives the same `description` and `markdownDescription`;
  three lines keep their `\n` in `description` and become hard line breaks (`\` + LF) in
  `markdownDescription`; `*`, `_`, `` ` ``, `[`, `]`, `#`, `<`, `>` and `\` are escaped in the markdown
  only; trailing spaces of a line are dropped. **Expected red**: does not compile.
- [ ] T010 Create `modules/core/src/main/java/re/neotamia/config/SchemaComments.java` (applies both
  descriptions to a `SchemaBuilder`). **Done when**:
  `./gradlew :modules:core:test --tests 're.neotamia.config.SchemaCommentsTest'`.
  **Commit (T009, T010)**: `feat(core): turn comments into schema descriptions`.
- [ ] T011 Write `modules/core/src/test/kotlin/re/neotamia/config/SchemaNullabilityTest.kt`
  (data-model.md `Field occurrence.nullable`, R8): `int` field never nullable, even with an annotation;
  `Integer` with a non-null default not nullable; `String` with a null default nullable; a field annotated
  with a test annotation `@Retention(RUNTIME) annotation class Nullable` nullable; a field whose type use
  carries a `TYPE_USE` runtime `Nullable` nullable; `org.jetbrains.annotations.Nullable` (class retention)
  not nullable. **Expected red**: does not compile.
- [ ] T012 Create `modules/core/src/main/java/re/neotamia/config/SchemaNullability.java`
  (`static boolean acceptsNull(Field field, Object renderedDefault)`, the single place of the rule, Javadoc
  saying spec C reuses it). **Done when**:
  `./gradlew :modules:core:test --tests 're.neotamia.config.SchemaNullabilityTest'`.
  **Commit (T011, T012)**: `feat(core): decide which fields accept a missing value`.
- [ ] T013 Write `modules/core/src/test/kotlin/re/neotamia/config/SchemaFieldContributorsTest.kt` (R7, FR-011;
  data-model.md `NumericBounds.minimum`, `NumericBounds.maximum`), on the `NumericBounds` value only,
  never on a built shape: the capacity contributor gives `byte` `[-128, 127]`, `short`, `int`, `long` and
  their wrappers their bounds, `float` `[-Float.MAX_VALUE, Float.MAX_VALUE]`, unbounded for `double`,
  `BigInteger`, `BigDecimal`; `intersect` keeps the intersection (a declared `[1, 65535]` on an `int` stays
  `[1, 65535]`; a declared `[0, 5000000000]` on an `int` becomes `[0, 2147483647]`; an unbounded side keeps
  the other); contributors run in list order, each receiving the bounds the previous one produced; an
  empty intersection (`[10, 5]`) throws `IllegalStateException` naming the field. **Expected red**: does
  not compile.
- [ ] T014 Create `modules/core/src/main/java/re/neotamia/config/NumericBounds.java` (package-private
  value: optional `BigDecimal` minimum and maximum, `intersect`, `applyTo(IntegerSchema.Builder)` and
  `applyTo(NumberSchema.Builder)`, which only set what is bounded) and
  `modules/core/src/main/java/re/neotamia/config/SchemaFieldContributors.java` (internal contributor
  interface taking the field and the current `NumericBounds`, returning the narrowed ones; ordered list with
  the capacity contributor; the generator applies the final bounds to the builder once).
  **Done when**: `./gradlew :modules:core:test --tests 're.neotamia.config.SchemaFieldContributorsTest'`.
  **Commit (T013, T014)**: `feat(core): bound numeric keys by the capacity of their type`.
- [ ] T015 Write `modules/core/src/test/kotlin/re/neotamia/config/SchemaShapesTest.kt` (R12): on documents
  built by hand with every shape of the NTSchema release, `SchemaShapes.describes(document, keyPath)` is
  true for a property path, any key under a map, an item path of a list or of a tuple, a path through a
  `ref` (definitions, recursion terminates), a path that only a member of `anyOf` of an `any()` describes;
  false for a key a closed object does not declare; true for any path under an open object or an `any()`
  without logic. **Expected red**: does not compile.
- [ ] T016 Create `modules/core/src/main/java/re/neotamia/config/SchemaShapes.java`: the one exhaustive
  `switch` over `Schema`, no `default` branch, descending into `logic()` of every shape. **Done when**:
  `./gradlew :modules:core:test --tests 're.neotamia.config.SchemaShapesTest'` and
  `grep -rlnE "case [A-Za-z]*Schema |instanceof [A-Za-z]*Schema\b" modules/core/src/main/java` prints only
  `SchemaShapes.java`.
  **Commit (T015, T016)**: `feat(core): walk generated schemas in one place`.
- [ ] T017 Write `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaValueTypesTest.kt`:
  `SchemaReference.of` refuses a blank base name or one holding `/` or `\`, and a blank location or one
  holding `\` (data-model.md `SchemaReference.location`, `SchemaReference.baseName`); `https://x/y` is
  absolute, `schemas` and `../schemas` are relative;
  `fileName(null)` is `<base>.schema.json`, `fileName(3)` `<base>-v3.schema.json`, `fileName(1.2.0)`
  `<base>-v1.2.0.schema.json`; `resolve` joins with exactly one `/` (the three rows of contract
  schema-reference "Reference value"); `isAbsolute`; value equality.
  `SchemaReferenceStyle.headerLine`, `rootKey` refuse a blank argument; `none()` equals `none()`.
  `SchemaWarning` refuses null components. **Expected red**: does not compile.
- [ ] T018 Create `modules/core/src/main/java/re/neotamia/config/schema/SchemaReference.java`,
  `SchemaReferenceStyle.java`, `SchemaWarning.java` and `package-info.java`, as contract java-api.
  **Done when**: `./gradlew :modules:core:test --tests 're.neotamia.config.schema.SchemaValueTypesTest' :modules:core:javadoc`.
  **Commit (T017, T018)**: `feat(core): add the schema reference and warning types`.
- [ ] T019 Write `modules/core/src/test/kotlin/re/neotamia/config/schema/GeneratedSchemaTest.kt`
  (data-model.md `GeneratedSchema.document`, `GeneratedSchema.version`, `GeneratedSchema.warnings`):
  accessors; `toJson()` equals `SchemaWriter.draft07().toJson(document)`; `toJson(DRAFT_2020_12)` the
  2020-12 text; `writeTo(dir, reference)` creates a missing directory, names the file
  `reference.fileName(version)`, replaces an existing file, returns the path; with an absolute reference
  the written file holds `"$id"` equal to `reference.resolve(version)`, with a relative one no `$id`.
  **Expected red**: does not compile.
- [ ] T020 Create `modules/core/src/main/java/re/neotamia/config/schema/GeneratedSchema.java` (warnings
  logged once by `writeTo` through `System.Logger` `re.neotamia.config.schema`). **Done when**:
  `./gradlew :modules:core:test --tests 're.neotamia.config.schema.GeneratedSchemaTest'`.
  **Commit (T019, T020)**: `feat(core): hold and write a generated schema`.
- [ ] T021 Gate of phase 2.

---

## Phase 3 (PR `feat/001-editor-schema-3`): User Story 1 - The schema of a model (Priority: P1) 🎯 MVP

**Goal**: `NTConfig.generateSchema` describes every key with its written name, its type, its default and
its description (FR-001 to FR-011).

**Independent Test**: generate the schema of the example model (simple types, enumeration, nested
sections, lists, dictionaries, multi-line comments, adapter field) and compare it with its golden files;
the key-superset test passes for every test model.

- [ ] T022 [P] [US1] Write the test models in
  `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaModels.kt`: one class per row group of
  data-model "Type mapping" (scalars with every integer width, text formats, containers, maps with text
  and non-text keys, nested sections with two fields of the same class and different defaults, a
  `@JvmRecord` record, a generic holder used as `Holder<String>`, an abstract field, a self-recursive and a
  mutually recursive pair, two recursive classes with the same simple name in two objects, adapter fields
  of every written form, a model with `@ConfigVersion`, fields renamed by `@SerdeKey` and
  `@SerdeConfig(key)`, a `transient` and an `@SerdeSkip(ALWAYS)` field, a `@SerdeSkipSerializingIf(IS_EMPTY)`
  list), `SchemaTestAccess.kt` (see Conventions), and `ExampleModel.kt` beside the models, a copy of the `Config` model of `src/main/kotlin/Main.kt` with its
  `ResourceLocation` adapter, plus one field with a null default (`motd: String? = null`), which T063 adds to
  the demo too so that the two stay identical. **Done when**: `./gradlew :modules:core:compileTestKotlin`.
- [ ] T023 [P] [US1] Write by hand the golden files
  `modules/core/src/test/resources/schema/example-model.draft-07.json` and
  `example-model.2020-12.json`: the schema of `ExampleModel` for YAML with the default naming strategy,
  from data-model "Type mapping", "Metadata of an occurrence" and "Rules", and the NTSchema output contract
  (`json-schema-output.md` of NTSchema 001 and 002). **Done when**: both files parse
  (`python3 -m json.tool <file> > /dev/null`).
- [ ] T024 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaGenerationScalarsTest.kt`
  (FR-001, FR-003 to FR-007, FR-011; type mapping rows boolean to enum): keys follow the naming strategy of
  the format (`setNamingStrategy(YamlFormat::class.java, SNAKE_CASE)` changes them) and the renames; each
  scalar gets its shape and bounds; a `char` follows its written form; defaults are the rendered values;
  comments give both descriptions; the root and the sections are closed; no `required` anywhere; the
  version field has no `const` nor `enum`; the `transient` and `ALWAYS`-skipped fields are absent; the
  conditionally skipped field is present without a default (data-model rule 3); `generateSchema(Class, format)`
  on a class without a public no-argument constructor throws `NTConfigException` naming the class
  (data-model.md `Generation input.default instance`); the format decides the keys (data-model.md
  `Generation input.format`). **Expected red**:
  does not compile (`generateSchema` absent).
- [ ] T025 [US1] Create `modules/core/src/main/java/re/neotamia/config/SchemaGenerator.java` (descent of
  the root class, occurrences of data-model "Field occurrence", rendering through the same path as `save`'s
  `renderModel`, keys from the rendered tree else `ConfigKeys.keyOf` (data-model.md `Field occurrence.key`),
  comments per data-model.md `Field occurrence.comment`, contributors of T014, nullability of
  T012, comments of T010, defaults of T008) and
  `modules/core/src/main/java/re/neotamia/config/SchemaTypeShapes.java` (scalar rows), and add both
  `generateSchema` overloads to `NTConfig.java` (contract java-api). **Done when**:
  `./gradlew :modules:core:test --tests 're.neotamia.config.schema.SchemaGenerationScalarsTest'` and the
  whole `:modules:core:test` suite passes. **Commit (T024, T025)**: `feat(core): generate the schema of a configuration model`.
- [ ] T026 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaGenerationTextFormatsTest.kt`
  (FR-002; type mapping rows `BigInteger` to `Path`): `LocalDate` `date`, `LocalTime` and `LocalDateTime`
  the local formats (written as a pattern), `Instant` `date-time`, `OffsetDateTime` and `ZonedDateTime`
  plain texts, `UUID` `uuid`, `URI`/`URL` `uri`, `Path`/`File` plain texts, `BigInteger` and `BigDecimal`
  the `anyOf` of R6 with the text default; the default of a `LocalTime` of `10:00` validates against its
  own shape (NTSchema `Validator`). **Expected red**: the shapes are permissive (rows absent).
- [ ] T027 [US1] Add the text-format rows to `SchemaTypeShapes.java`. **Done when**:
  `./gradlew :modules:core:test --tests 're.neotamia.config.schema.SchemaGenerationTextFormatsTest'`.
  **Commit (T026, T027)**: `feat(core): describe dates, identifiers and big numbers`.
- [ ] T028 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaGenerationSectionsTest.kt`
  (FR-002, FR-003, FR-007, R5): a nested class is inlined and closed; two fields of the same class keep
  their own defaults; a record is described from its components; the items of an empty list of a class
  with a public no-argument constructor get the defaults of a fresh instance, none otherwise; a section
  whose default is null is nullable with no nested defaults; `Holder<String>` resolves its type variable.
  **Expected red**: nested sections are permissive.
- [ ] T029 [US1] Implement the model-class row (inlining, fresh-instance defaults, type-variable
  resolution) in `SchemaGenerator.java`. **Done when**:
  `./gradlew :modules:core:test --tests 're.neotamia.config.schema.SchemaGenerationSectionsTest'`.
  **Commit (T028, T029)**: `feat(core): describe nested sections`.
- [ ] T030 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaGenerationContainersTest.kt`
  (FR-002; type mapping rows `Set` to `Map<K, V>`): sets are unique lists, lists, iterables and arrays
  (primitive ones too, with the bounds on the items) are lists, nested lists, `Map<String, V>` a map of
  `V`, `Map<Int, V>` `any()` with a `NON_TEXT_MAP_KEY` warning at its path (data-model.md
  `SchemaWarning.path`, `SchemaWarning.reason`). **Expected red**: containers are permissive.
- [ ] T031 [US1] Implement the container rows in `SchemaTypeShapes.java` and `SchemaGenerator.java`.
  **Done when**: `./gradlew :modules:core:test --tests 're.neotamia.config.schema.SchemaGenerationContainersTest'`.
  **Commit (T030, T031)**: `feat(core): describe lists, sets and dictionaries`.
- [ ] T032 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaGenerationRecursionTest.kt`
  (FR-009, R5, rule 4): a self-recursive and a mutually recursive model terminate; each recursive class is
  one definition and every occurrence a reference carrying its own description and default; two recursive
  classes with the same simple name get distinct definition names, stable across runs. **Expected red**:
  `StackOverflowError` (or a timeout of 10 s set on the test).
- [ ] T033 [US1] Implement the descent stack and the definitions in `SchemaGenerator.java`. **Done when**:
  `./gradlew :modules:core:test --tests 're.neotamia.config.schema.SchemaGenerationRecursionTest'`.
  **Commit (T032, T033)**: `feat(core): terminate on recursive models`.
- [ ] T034 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaGenerationPermissiveTest.kt`
  (FR-009, R10, R11; data-model.md `SchemaWarning.path`, `SchemaWarning.javaType`, `SchemaWarning.reason`):
  `Object`, an interface, an abstract class, an unresolved type variable and a wildcard give `any()` and
  one warning each with the path and the type; an adapter field is described by the form of its rendered
  default (text for `ResourceLocation`, integer, boolean, list, open object), never with type bounds; an
  adapter field with a null default is `any()` with `ADAPTER_FORM_UNKNOWN`; a precise model has no warning.
  **Expected red**: no warning is produced.
- [ ] T035 [US1] Implement the permissive rows and the adapter row (`NTConfig.hasTypeAdapter`) in
  `SchemaTypeShapes.java` and `SchemaGenerator.java`. **Done when**:
  `./gradlew :modules:core:test --tests 're.neotamia.config.schema.SchemaGenerationPermissiveTest'`.
  **Commit (T034, T035)**: `feat(core): describe adapters and unknown types permissively, with warnings`.
- [ ] T036 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/SchemaKeySupersetTest.kt` (package
  `re.neotamia.config`: it calls `SchemaShapes` and the invariant check of `SchemaGenerator`)
  (FR-008, SC-002, rule 2): for every model of `SchemaModels.kt` and `ExampleModel`, in YAML, JSON and TOML
  and with the kebab, snake and identity naming strategies, every key path of the file `save` writes for
  the default instance (read back with night-config) is described (`SchemaShapes.describes`); and the
  invariant check of `SchemaGenerator`, given a hand-built document missing one key of a rendered tree,
  throws `NTConfigException` whose message holds that JSONPath. **Expected red**: the invariant check does
  not exist (does not compile).
- [ ] T037 [US1] Add the invariant check at the end of every generation in `SchemaGenerator.java`.
  **Done when**: `./gradlew :modules:core:test --tests 're.neotamia.config.SchemaKeySupersetTest'`.
  **Commit (T036, T037)**: `feat(core): check that the schema covers every saved key`.
- [ ] T038 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/ExampleModelSchemaGoldenTest.kt`
  (FR-010, R13): the schema of `ExampleModel` for YAML, written in draft-07 and in 2020-12, equals the
  golden files of T023 byte for byte; with `-Dntconfig.golden.update=true` the test rewrites the golden and
  fails; every model of `SchemaModels.kt` is written in both dialects without `DialectException`.
  **Expected red**: the system property is not forwarded and the output differs from the hand-written
  golden on at least the points the golden fixes by hand (review each difference: fix the code or the
  golden, never both without a reason in the commit body).
- [ ] T039 [US1] Forward `ntconfig.golden.update` to the test JVM in `modules/core/build.gradle.kts` (only
  when given), and fix the generator until the golden test passes. **Done when**:
  `./gradlew :modules:core:test --tests 're.neotamia.config.schema.ExampleModelSchemaGoldenTest'`.
  **Commit (T038, T039)**: `test(core): pin the schema of the example model`.
- [ ] T040 [US1] Gate of phase 3.

**Checkpoint**: the schema of any model can be generated and written; no file references it yet.

---

## Phase 4 (PR `feat/001-editor-schema-4`): User Story 1 - The YAML reference and the editor (Priority: P1)

**Goal**: a YAML file saved with a reference points to its schema on its first line, the declared header
kept (FR-021, FR-022, FR-027), and the schema behaves as the editor must (US1 scenarios 2 to 9).

**Independent Test**: save the example model as YAML with a reference, read its first lines, then validate
fixtures with the NTSchema validator against the generated schema.

- [ ] T041 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaReferenceStyleRegistrationTest.kt`
  (R14, data-model "SchemaReferenceStyle"): `registerFormat(format, style, ext)` records the style for the
  format class (`getSchemaReferenceStyle(format)`), `registerFormat(format, ext)` gives `none()`;
  `setSchemaReference(type, ref)` then `getSchemaReference(type)` gives it back, `null` disables it;
  `setSchemaReference(type, defaults, ref)` works for a class without a public no-argument constructor,
  while `setSchemaReference(type, ref)` on such a class throws `NTConfigException` naming the other
  overload (contract java-api, "Errors"). **Expected red**: does not compile.
- [ ] T042 [US1] Add `registerFormat(ConfigFormat, SchemaReferenceStyle, String...)`,
  `getSchemaReferenceStyle`, both `setSchemaReference` overloads (they keep the reference and the default
  instance; T050 reads its version) and `getSchemaReference` to `NTConfig.java` (thread-safe as the naming
  strategies). **Done when**:
  `./gradlew :modules:core:test --tests 're.neotamia.config.schema.SchemaReferenceStyleRegistrationTest'`.
  **Commit (T041, T042)**: `feat(core): register schema reference styles and references`.
- [ ] T043 [US1] Write `modules/yaml/src/test/kotlin/re/neotamia/config/yaml/test/YamlModuleSchemaStyleTest.kt`:
  after `YamlModule.register(ntConfig)` and after `registerYaml()`, the style of `YamlFormat` is
  `headerLine("yaml-language-server: $schema=")`. **Expected red**: the style is `none()`.
- [ ] T044 [US1] Register the style in `modules/yaml/src/main/java/re/neotamia/config/yaml/YamlModule.java`.
  **Done when**: `./gradlew :modules:yaml:test --tests 're.neotamia.config.yaml.test.YamlModuleSchemaStyleTest'`.
  **Commit (T043, T044)**: `feat(yaml): write schema references as a header line`.
- [ ] T045 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/YamlSchemaReferenceTest.kt`
  (FR-022, FR-027, R15, contract schema-reference "YAML"; YAML registered with the header-line style): the
  first line of a saved file is `# yaml-language-server: $schema=<resolve(null)>` for a model without a
  version; the `@ConfigHeader` lines follow, then a blank line; a file whose header the user edited keeps
  that header below the reference; an existing reference (other version, hand-written) is replaced, never
  duplicated; a reference read as the comment of the first key (blank line removed by hand) is removed from
  that comment; with no reference set, the header of the file, a hand-written reference included, is
  written back unchanged; the unknown-key report and the backup of a save are unchanged with a reference.
  **Expected red**: no reference line is written.
- [ ] T046 [US1] Create `modules/core/src/main/java/re/neotamia/config/SchemaReferences.java` (header-line
  splice of data-model "Reference on save") and call it in the private `save` of `NTConfig.java`, after
  `copyUserComments` and before `writeTree`. **Done when**:
  `./gradlew :modules:core:test --tests 're.neotamia.config.schema.YamlSchemaReferenceTest'` and the whole
  `:modules:core:test` and `:modules:yaml:test` suites. **Commit (T045, T046)**:
  `feat(core): write the schema reference on the first line of YAML files`.
- [ ] T047 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/EditorProxyTest.kt` (package
  `re.neotamia.config`: it calls `SchemaJsonValues`; R22, US1
  scenarios 2, 4, 5, 7, 9; SC-001 automated part): the YAML file saved for `ExampleModel`, read back with
  night-config and converted with `SchemaJsonValues`, validates against the generated document with no
  anomaly; fixtures derived from it give exactly: `nmae` instead of `name` `unknown-key` at `$.nmae`; a typo
  in a nested section `unknown-key` at its path; `toto: 3000000000` `out-of-range` at `$.toto`; an empty
  `toto:` `missing-value`; an empty value for a field that accepts it (a field of `ExampleModel` with a
  null default) no anomaly; `test: UWUX` `not-in-enum`; a removed key no anomaly. Assertions on
  `anomalies()` only. **Expected red**: none expected: this test adds no behaviour, it checks the US1
  acceptance end to end (accepted exception to principle V, see Notes); it must pass on first run, and a
  failure is a bug of phases 3 or 4.
- [ ] T048 [US1] Gate of phase 4. **Commit (T047)**: `test(core): check the editor behaviour of the example schema`.

**Checkpoint**: User Story 1 is complete: MVP.

---

## Phase 5 (PR `feat/001-editor-schema-5`): User Story 2 - One schema per version (Priority: P2)

**Goal**: the reference names the schema of the current version of the model that writes the file, after a
migration as without one (FR-023 to FR-025, R19, decision of the user).

**Independent Test**: a model at version 3 and a file at version 2 written by a v2 model: the untouched file
keeps its v2 reference; after `load` and `save` without migration, and after `migrateAndLoad`, it references
v3, with one reference line, and the saved file validates against the v3 schema.

- [ ] T049 [US2] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/YamlSchemaReferenceVersionTest.kt`
  (FR-023, FR-024, US2 scenarios 1, 2, 4, 5, 6, SC-003, SC-004, R19): an `int` version 3 gives `-v3`, a
  `String` version `1.2.0` gives `-v1.2.0`, a model without version the unversioned name; with a v2 model
  class and a v3 model class of the same file: a file written by the v2 class (reference v2) and never
  rewritten keeps its v2 reference and validates against the v2 schema; the same file loaded with `load`
  by the v3 class and saved references **v3**, and **the file actually saved** (read back, converted
  through `SchemaTestAccess.kt`) validates against the v3 schema with no anomaly although its version field
  still says 2; after `migrateAndLoad` (step 2 to 3) it references v3, one line; ten load, migrate and save
  cycles leave exactly one reference line; a file without the version key references v3; an absolute and a
  relative location give the references of contract schema-reference "Reference value". **Expected red**:
  the reference always uses the unversioned name.
- [ ] T050 [US2] Read, in `setSchemaReference`, the version of the default instance
  (`VersionUtils.extractVersion`, once) and use it in `SchemaReferences.java`. **Done when**:
  `./gradlew :modules:core:test --tests 're.neotamia.config.schema.YamlSchemaReferenceVersionTest'`.
  **Commit (T049, T050)**: `feat(core): point the schema reference at the current version of the model`.
- [ ] T051 [US2] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaReleaseTest.kt`
  (FR-020, FR-024, FR-025, US2 scenario 3): `generateSchema(...).version()` is the version of the default
  instance; `writeTo(dir, reference)` writes `<base>-v3.schema.json`; writing v3 leaves an existing
  `<base>-v2.schema.json` of the same directory untouched. **Expected red**: `version()` is empty (the
  generator does not read it).
- [ ] T052 [US2] Read the version of the default instance in `SchemaGenerator.java`. **Done when**:
  `./gradlew :modules:core:test --tests 're.neotamia.config.schema.SchemaReleaseTest'`.
  **Commit (T051, T052)**: `feat(core): name the schema files after the version of the model`.
- [ ] T053 [US2] Gate of phase 5.

---

## Phase 6 (PR `feat/001-editor-schema-6`): User Story 3 - JSON and TOML files (Priority: P3)

**Goal**: JSON and TOML files carry a root `$schema` key (FR-026, US3 scenarios 1 to 3, R16, R17, decision of
the user); the TOML `#:schema` directive (US3 scenario 4) waits for the night-config spec (plan open point 2).

**Independent Test**: save the example model as JSON and as TOML with a reference: `$schema` is the first
key, the schema allows it, a load neither passes it to the model nor reports it, a save of a file that holds
it reports nothing and backs nothing up.

- [ ] T054 [US3] Write `modules/json/src/test/kotlin/re/neotamia/config/json/test/JsonModuleSchemaStyleTest.kt`:
  after `JsonModule.register(ntConfig)` and after `registerJson()`, the style of the JSON format is
  `rootKey("$schema")`. **Expected red**: `none()`.
- [ ] T055 [US3] Register the style in `modules/json/src/main/java/re/neotamia/config/json/JsonModule.java`.
  **Done when**: `./gradlew :modules:json:test --tests 're.neotamia.config.json.test.JsonModuleSchemaStyleTest'`.
  **Commit (T054, T055)**: `feat(json): write schema references as a $schema key`.
- [ ] TB01 [US3] Write `modules/toml/src/test/kotlin/re/neotamia/config/toml/test/TomlModuleSchemaStyleTest.kt`:
  after `TomlModule.register(ntConfig)` and after `registerToml()`, the style of `TomlFormat` is
  `rootKey("$schema")`. **Expected red**: `none()`.
- [ ] TB02 [US3] Register the style in `modules/toml/src/main/java/re/neotamia/config/toml/TomlModule.java`.
  **Done when**: `./gradlew :modules:toml:test --tests 're.neotamia.config.toml.test.TomlModuleSchemaStyleTest'`.
  **Commit (TB01, TB02)**: `feat(toml): write schema references as a root $schema key`.
- [ ] T056 [US3] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/RootKeySchemaReferenceTest.kt`
  (FR-026, FR-027, R16, contract schema-reference "JSON" and "TOML"), parameterized over JSON and TOML, each
  registered with `rootKey("$schema")`:
  - save: a saved file has `$schema` as its first key (TOML: `"$schema" = ...`, before the tables), with the
    versioned reference; an existing `$schema` is replaced, one key after ten cycles; with no reference
    set, a hand-written `$schema` is kept unchanged; `save(FileConfig)` into a target loaded from a file
    without `$schema` writes it first too;
  - save of a file that already holds `$schema`: no `UNKNOWN_KEYS` warning, no backup file created, and a
    save with `Strictness` strict succeeds;
  - schema: the generated schema of a root-key format allows `$schema` at the root only (a nested
    `$schema` is `unknown-key`, through `SchemaTestAccess.kt`), the YAML one does not allow it;
  - load: no unknown key reported for it (warning handler), in normal and strict mode; a
    `SaveableCommented` model does not see it; a migration keeps it;
  - refusal: a model whose root key is `$schema` makes `generateSchema` for that format throw
    `NTConfigException`, and a save with a reference fail with nothing written.

  **Expected red**: no `$schema` is written, and a save or a load reports it as unknown.
- [ ] T057 [US3] Implement the root-key style (data-model "Reference on save"): the root `$schema` added to
  the `ignoredKeys` given to `UnknownKeyDetector.findUnknownPaths` by `findUnknownKeys` and
  `reportUnknownKeysOnLoad` in `NTConfig.java` (root-key formats only, beside the version keys, for the
  file tree and the in-memory target); the key put first into the rendered tree in `SchemaReferences.java`
  (the reference, else the value of the file); `writeTree` keeping it first in a loaded target (re-set the
  entries in rendered order when it is new or not first); `allowExtra` of the root in `SchemaGenerator.java`;
  the view given to a `Saveable` without it; the reserved-key refusal. **Done when**:
  `./gradlew :modules:core:test --tests 're.neotamia.config.schema.RootKeySchemaReferenceTest'` and the
  whole `:modules:core:test`, `:modules:json:test` and `:modules:toml:test` suites. **Commit (T056, T057)**:
  `feat(core): write and reserve the root $schema key of JSON and TOML files`.
- [ ] T058 [US3] Write `modules/toml/src/test/kotlin/re/neotamia/config/toml/test/TomlSchemaDirectiveGuardTest.kt`
  (US3 scenario 4, R17): with a reference set, the first key of a saved TOML file is `"$schema"` (below the
  header comment, if any), and no line starts with `#:schema` nor `# :schema`. A guard: it passes on first run (no behaviour
  added), and fails the day the directive is written without its contract update. **Done when**:
  `./gradlew :modules:toml:test --tests 're.neotamia.config.toml.test.TomlSchemaDirectiveGuardTest'`.
- [ ] T059 [P] [US3] Document TOML in `docs/configuration.md`: the root `$schema` key (read by Taplo / Even
  Better TOML "as an URL": use an absolute location), the association in the configuration of the tools
  that do not read it (`tombi.toml` `[[schemas]]`), and the `#:schema` directive to come (R17). **Done
  when**: `grep -n "tombi.toml" docs/configuration.md`. **Commit (T058, T059)**:
  `docs(toml): explain the schema reference of TOML files`.
- [ ] T060 [US3] Gate of phase 6.

---

## Phase 7 (PR `feat/001-editor-schema-7`): Polish & cross-cutting concerns

- [ ] T061 Write `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaInferenceTest.kt` (R21;
  data-model.md `SchemaWarning.reason`): the schema of a `SaveableCommented` root is inferred from its
  rendered default (texts, integers without bounds, numbers, booleans, lists by their first item, closed
  sections), with one `INFERRED_FROM_SAVEABLE` warning at `$`, and passes the key-superset invariant.
  **Expected red**: `generateSchema` on a `Saveable` describes no key (the invariant throws).
- [ ] T062 Create `modules/core/src/main/java/re/neotamia/config/SchemaInference.java` and route `Saveable`
  roots to it in `SchemaGenerator.java`. **Done when**:
  `./gradlew :modules:core:test --tests 're.neotamia.config.schema.SchemaInferenceTest'`.
  **Commit (T061, T062)**: `feat(core): infer the schema of Saveable models`.
- [ ] T063 [P] Update the demo `src/main/kotlin/Main.kt`: add the `motd: String? = null` field of
  `ExampleModel` (T022) to `Config`, `setSchemaReference` for `Config` (location
  `schemas`, base `config`) and `ServerConfig` (base `server`), and write both schemas to `schemas/` with
  `writeTo`, each generated for the format of its file (R18): `Config` for YAML (`config.yml`),
  `ServerConfig` for JSON (`server.json`). Register a `runDemo` `JavaExec` task in the root
  `build.gradle.kts` (main class `re.neotamia.config.main.MainKt`, the runtime classpath of the main source
  set, working directory `build/demo`, created first), so the demo runs from the command line. **Done when**: `./gradlew runDemo && head -n 1 build/demo/config.yml` prints the line of quickstart
  section 2, and `ls build/demo/schemas/` lists the two files it states. **Commit**: `docs(demo): write the editor schema and its reference`.
- [ ] T064 [P] Write the user documentation in `docs/configuration.md`, section "Editor schema": enable a
  reference, write the schema at each release and publish it, versions and earlier files (FR-025), YAML,
  JSON, TOML, which fields accept an empty value (R8: JSpecify `@Nullable` or a null default, Kotlin
  nullable types), adapters and warnings, the YAML 1.2 booleans trap (`yes`/`on` are texts), `25565.0` for
  an integer (underlined by the editor, accepted at runtime), an unpublished earlier schema (the editor
  reports it missing, no runtime effect), the one-reference-per-model limitation (R18); a five-step recipe
  for SC-005. Add the NTSchema artifact and its repository to `README.md` "Installation". **Done when**:
  `grep -n "Editor schema" docs/configuration.md` and `grep -n "NTSchema" README.md`. **Commit**:
  `docs: document the editor schema`.
- [ ] T065 [P] Update `docs/roadmap.md`: row B "delivered" with its PRs, and under "Contract changes
  announced to NTConfig" nothing to add; add to the open points of C the two items of plan.md (open points
  3 and 4) if C is not planned yet. **Done when**: `grep -n "001-editor-schema" docs/roadmap.md` shows the
  updated row. **Commit**: `docs(roadmap): mark spec B as delivered`.
- [ ] T066 Run [quickstart.md](quickstart.md) sections 1 to 5, the manual VS Code check (SC-001) included,
  and record the outcome of each step in the PR description of phase 7. **Done when**: every step gives the
  expected result, or a failure is reported with its step.
- [ ] T067 Gate of phase 7.

---

## Requirement coverage

| Requirement | Tasks |
|---|---|
| FR-001 | T024, T025 |
| FR-002 | T024 to T031 |
| FR-003 | T024, T028 |
| FR-004 | T011, T012, T024, T047 |
| FR-005 | T024 |
| FR-006 | T009, T010, T024 |
| FR-007 | T007, T008, T024, T028 |
| FR-008 | T036, T037 |
| FR-009 | T032 to T035 |
| FR-010 | T019, T038 |
| FR-011 | T013, T014, T024, T047 |
| FR-020 | T019, T020, T051 |
| FR-021 | T041, T042, T045 |
| FR-022 | T043 to T046 |
| FR-023 | T049, T050 |
| FR-024 | T017, T049, T051 |
| FR-025 | T051, T064 |
| FR-026 | T054 to T057, TB01, TB02 |
| FR-027 | T045, T046, T049, T056 |
| SC-001 | T047 (automated part), T066 (VS Code) |
| SC-002 | T036 |
| SC-003 | T049 |
| SC-004 | T049, T056 |
| SC-005 | T064, T066 |
| US3 scenario 3 (TOML `$schema`) | TB01, TB02, T056, T057, T059 |
| US3 scenario 4 (TOML `#:schema`) | T058 (guard); waits for the night-config spec, plan open point 2 |

## Dependencies & Execution Order

### Phases

One linear stack from `dev`, merged in this order.

| Phase (PR) | Tasks | Based on | Uses from below in the stack |
|---|---|---|---|
| 1 Setup | T001 to T006 | `dev` | NTSchema 0.1.0 published |
| 2 Foundations | T007 to T021 | `feat/001-editor-schema-1` | the dependency |
| 3 US1 generation | T022 to T040 | `feat/001-editor-schema-2` | every foundation |
| 4 US1 YAML reference | T041 to T048 | `feat/001-editor-schema-3` | `generateSchema`, `SchemaReference` |
| 5 US2 versions | T049 to T053 | `feat/001-editor-schema-4` | the reference splice |
| 6 US3 JSON and TOML | T054 to T060 (with TB01, TB02) | `feat/001-editor-schema-5` | the splice, the versioned names |
| 7 Polish | T061 to T067 | `feat/001-editor-schema-6` | everything |

### Within each phase

Resources and documents (`[P]`) first, then strict test then implementation pairs in number order (one test
source set per module), then the gate. A commit never lands on a red state.

### Parallel opportunities

The phases follow each other. Within a phase: T005 (phase 1); T022 and T023 (phase 3, before T024 which
reads them); T059 (phase 6); T063, T064 and T065 (phase 7). Phase 4 touches `modules/yaml` (T043, T044)
while the core tasks proceed, but T043 needs T042 merged in the branch first.

## Parallel Example: phase 3

```text
Agent A (resources): T022, T023
Agent B (code, in number order, once A is done): T024 -> T025 -> ... -> T040
```

## Implementation Strategy

### MVP first (phases 1 to 4, User Story 1)

1. Phases 1 and 2: the dependency and the building blocks.
2. Phase 3: the schema of any model, pinned by the golden files.
3. Phase 4: the YAML reference and the editor check. Stop and validate: this is the request behind the
   work (spec, US1 "Why this priority").

### Incremental delivery

1. Phase 5 (US2) once migrations are used with the reference.
2. Phase 6 (US3) for JSON; TOML waits for the fork (plan open point 2).
3. Phase 7: `Saveable`, demo, documentation, roadmap, quickstart run.

## Notes

- **Accepted exceptions to principle V**: T047 (`EditorProxyTest`) and T058 (`TomlSchemaDirectiveGuardTest`) add no
  behaviour: the first checks the US1 acceptance end to end through the validator, the second guards that
  TOML gets no `#:schema` directive before its night-config spec. Neither has a red state to observe; both must pass on first run.
- Review at each gate: re-read the diff against the cited contracts, check that every "Expected red" was
  observed, and that `SchemaShapes.java` is still the only file reading a finished shape.
- When NTSchema releases `UnionSchema` and `VerdictSchema`, the bump of `ntschema` in the catalog breaks
  only `SchemaShapes.java` (two branches to add, R12); the bump is its own PR, not a task of this list.
