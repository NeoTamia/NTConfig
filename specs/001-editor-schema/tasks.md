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
  `feature/001-editor-schema-<n>`, created from the branch of phase *n-1* (phase 1 from `dev`), so each phase
  holds everything before it, and the PRs merge into `dev` in order. Never push from a task; the PR of a
  phase is a separate decision.
- **Gate of a phase** (last task of each phase): `./gradlew spotlessApply` then `./gradlew build` exits with
  code 0 (Spotless, the tests, JaCoCo, `checkNoProductionKotlin`, `checkNoKotlinRuntime`), and
  `grep -rnP --exclude-dir=build --exclude-dir=.gradle "\x{2014}" modules src docs specs/001-editor-schema README.md AGENTS.md`
  prints nothing (no em dash, user rule).
- **Red / green**: run the test of a test task and observe the expected red before writing the code of the
  next task. A commit never lands on a red state: a test task and its implementation task share one commit.
- **Tests**: Kotlin, JUnit Platform, in `src/test/kotlin`. The package-private classes of
  `re.neotamia.config` are tested from `modules/core/src/test/kotlin/re/neotamia/config/` (same package,
  as `JsonPathSegmentTest.kt`); the public API from `modules/core/src/test/kotlin/re/neotamia/config/schema/`.
  The test models live in `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaModels.kt` (T023).
  A test outside `re.neotamia.config` that must validate a file (read it back with night-config, convert it
  to a JSON value) goes through `modules/core/src/test/kotlin/re/neotamia/config/SchemaTestAccess.kt`
  (T023), a test-only file of the same package that exposes `SchemaJsonValues.toJson` (and its sentinel
  `NO_VALUE`) and
  `SchemaShapes.describes` as public top-level functions; no test calls a package-private class from
  another package.
  Files are written under a JUnit `@TempDir`.
- **Style**: Java 21, `final` wherever possible, Javadoc on every public member (types of
  `re.neotamia.config.schema` and the new `NTConfig` methods), no production Kotlin in `core`. Run
  `./gradlew spotlessApply` after each code task.
- **Sealed hierarchy** (R12): no `switch` over NTSchema's `Schema`, and no `instanceof` of a shape
  class, outside `SchemaShapes.java`. The generator only builds shapes.
- **Kotlin strings**: the tests are Kotlin, where `"$schema"` interpolates a variable: write the key
  `"\$schema"` in a Kotlin string literal (`@SerdeKey("\$schema")`), as the tasks do.
- **Report API**: never read `ValidationReport.format()` in code or in an assertion; assert on
  `anomalies()` (`path()`, `category()`).
- **References**: "R n" is [research.md](research.md); "data-model.md `Entity.field`" is the canonical rule
  of that field; "type mapping row X" is the row of [data-model.md](data-model.md#type-mapping); "contract
  X" is `contracts/X.md`.
- **Commits**: conventional commits, one per test/implementation pair unless a task says otherwise.

- **Numbering**: T074 and T075 were added after the numbers were frozen, because spec C cites the tasks
  of B by number. They run where they stand, after T035, not in number order.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: parallelizable: a resource or a document only, no code of the module touched by another open
  task. Each module has one test source set, so its code tasks follow each other in number order.
- **[Story]**: US1, US2, US3 of [spec.md](spec.md); setup, foundations and polish have none.

---

## Phase 1 (PR `feature/001-editor-schema-1`): Setup, the NTSchema dependency

**Purpose**: NTConfig resolves NTSchema core as a pinned release, with an opt-in composite build (R1, R2).

**Prerequisite**: NTSchema 0.1.0, published on `repo.neotamia.re/releases` only (not Maven Central; plan,
open point 1, resolved).

- [x] T001 Create branch `feature/001-editor-schema-1` from `dev` and record the baseline: `./gradlew build`
  exits with code 0 on the untouched tree, and
  `curl -sfI https://repo.neotamia.re/releases/re/neotamia/schema/ntschema-core/0.1.0/ntschema-core-0.1.0.pom`
  answers 200. **Done when**: both are observed.
- [x] T002 Write `modules/core/src/test/kotlin/re/neotamia/config/schema/NtSchemaDependencyTest.kt`: build a
  `SchemaDocument` with one closed object holding an integer property, write it with
  `SchemaWriter.draft07().toJson(...)`, assert the text contains `"additionalProperties": false`.
  **Expected red**: does not compile (no NTSchema on the classpath).
- [x] T003 Add `ntschema = "0.1.0"` to `[versions]` and
  `ntschemaCore = { module = "re.neotamia.schema:ntschema-core", version.ref = "ntschema" }` to
  `[libraries]` of `gradle/libs.versions.toml`, and `api(libs.ntschemaCore)` to
  `modules/core/build.gradle.kts`, with a comment pointing at research R2. **Done when**:
  `./gradlew :modules:core:test --tests 'NtSchemaDependencyTest' :modules:core:checkNoKotlinRuntime`.
  **Commit (T002, T003)**: `build(deps): depend on NTSchema core`.
- [x] T004 Observe the red of the publication guard (R1). Build logic has no test source set (`buildSrc` has
  none, and the existing guards `checkNoKotlinRuntime` and the root publish guard are checked by commands),
  so the check is a command, and its output goes in the PR description. With
  `NTSCHEMA=/absolute/path/to/NTSchema` (a checkout of NTSchema `dev`, not a path relative to the
  worktree): `./gradlew -Pntschema.local=$NTSCHEMA :modules:core:publishToMavenLocal --dry-run` exits with
  code 0. **Expected red**: it exits 0 (nothing refuses the publication; the property is not read yet).
- [x] T005 Add the opt-in composite build to `settings.gradle.kts`: when `ntschema.local` is set,
  `includeBuild(<that path>)` with
  `dependencySubstitution { substitute(module("re.neotamia.schema:ntschema-core")).using(project(":modules:core")) }`;
  nothing otherwise. In the root `build.gradle.kts`, beside the existing publish guard, a
  `gradle.taskGraph.whenReady` check fails the build, with a message naming `ntschema.local`, when the
  property is set and the graph holds an `AbstractPublishToMaven` task. **Done when**, with `$NTSCHEMA` as
  in T004: `./gradlew -Pntschema.local=$NTSCHEMA :modules:core:publishToMavenLocal --dry-run` exits non-zero
  with that message; `./gradlew :modules:core:publishToMavenLocal --dry-run` exits 0;
  `./gradlew :modules:core:dependencies --configuration runtimeClasspath` lists
  `re.neotamia.schema:ntschema-core:0.1.0`, and with `-Pntschema.local=$NTSCHEMA` lists it substituted by a
  project of the included build;
  `./gradlew -Pntschema.local=$NTSCHEMA :modules:core:test --tests 'NtSchemaDependencyTest'`
  passes. **Commit (T004, T005)**: `build: allow a local NTSchema checkout through -Pntschema.local, never published`.
- [x] T006 [P] Document the dependency: `AGENTS.md` (Technical Context: NTSchema core is an `api`
  dependency of `core`, pinned in the catalog; `-Pntschema.local=<absolute path>` for co-development,
  never in CI, publication refused while it is set), `CONTRIBUTING.md` (how to work on NTConfig and
  NTSchema together), and `docs/roadmap.md` (the sentence "NTConfig does not depend on NTSchema yet" of
  "Contract changes announced to NTConfig" becomes "NTConfig depends on NTSchema 0.1.0 since phase 1 of
  B", the rest of the paragraph unchanged). **Done when**:
  `grep -n "ntschema.local" AGENTS.md CONTRIBUTING.md` shows both and
  `grep -c "does not depend on NTSchema yet" docs/roadmap.md` prints `0`. **Commit**:
  `docs: explain the NTSchema dependency and its local override`.
- [x] T007 Gate of phase 1 (see Conventions).

---

## Phase 2 (PR `feature/001-editor-schema-2`): Foundations

**Purpose**: the building blocks every story uses: value bridge, comments, nullability, bounds, the walker,
the public value types.

**Checkpoint**: no user-visible behaviour yet; every class is unit-tested.

- [x] T008 Write `modules/core/src/test/kotlin/re/neotamia/config/SchemaJsonValuesTest.kt` (data-model.md
  "Metadata of an occurrence", `default`): a night-config `Config` becomes an ordered `Map` (nested too), a
  `List` stays a list, `NullObject.NULL_OBJECT` and `null` become `null`, `0.1f` becomes
  `BigDecimal("0.1")`, a `Character` a one-character `String`, `Byte`/`Short`/`Integer`/`Long`/`Double`/`Boolean`/`String`
  are kept (a `byte` or `short` field renders as `Byte` or `Short`); a `NaN` or infinite `Float` or `Double`,
  alone or inside a section or a list, has no JSON value: `toJson` returns the sentinel
  `SchemaJsonValues.NO_VALUE` (never `null`, which is the JSON value of `NullObject` and a real default
  for NTSchema), and the generator then omits that `default`, since NTSchema refuses a non-finite one; another Java object throws `IllegalArgumentException` naming its class. **Expected red**: does
  not compile (`SchemaJsonValues` absent).
- [x] T009 Create `modules/core/src/main/java/re/neotamia/config/SchemaJsonValues.java` (package-private,
  `static Object toJson(Object rendered)`, and `static final Object NO_VALUE`, a package-private sentinel
  returned for a value with no JSON form; `toJson` of a section or a list that holds a non-finite number
  returns `NO_VALUE` for the whole value). **Done when**:
  `./gradlew :modules:core:test --tests 'SchemaJsonValuesTest'`.
  **Commit (T008, T009)**: `feat(core): convert rendered values to JSON values`.
- [x] T010 Write `modules/core/src/test/kotlin/re/neotamia/config/SchemaCommentsTest.kt` (R9): a null or
  blank comment gives no description; one line gives the same `description` and `markdownDescription`;
  three lines keep their `\n` in `description` and become hard line breaks (`\` + LF) in
  `markdownDescription`; `*`, `_`, `` ` ``, `[`, `]`, `#`, `<`, `>` and `\` are escaped in the markdown
  only; trailing spaces of a line are dropped. **Expected red**: does not compile.
- [x] T011 Create `modules/core/src/main/java/re/neotamia/config/SchemaComments.java` (applies both
  descriptions to a `SchemaBuilder`). **Done when**:
  `./gradlew :modules:core:test --tests 'SchemaCommentsTest'`.
  **Commit (T010, T011)**: `feat(core): turn comments into schema descriptions`.
- [x] T012 Write `modules/core/src/test/kotlin/re/neotamia/config/SchemaNullabilityTest.kt`
  (data-model.md `Field occurrence.nullable`, R8): `int` field never nullable, even with an annotation;
  `Integer` with a non-null default not nullable; `String` with a null default nullable; a field annotated
  with a test annotation `@Retention(RUNTIME) annotation class Nullable` nullable; a field whose type use
  carries a `TYPE_USE` runtime `Nullable` nullable; `org.jetbrains.annotations.Nullable` (class retention;
  qualified because several annotations are named `Nullable`) not nullable. **Expected red**: does not compile.
- [x] T013 Create `modules/core/src/main/java/re/neotamia/config/SchemaNullability.java`
  (`static boolean acceptsNull(Field field, Object renderedDefault)`, the single place of the rule, Javadoc
  saying spec C reuses it). **Done when**:
  `./gradlew :modules:core:test --tests 'SchemaNullabilityTest'`.
  **Commit (T012, T013)**: `feat(core): decide which fields accept a missing value`.
- [x] T014 Write `modules/core/src/test/kotlin/re/neotamia/config/SchemaFieldContributorsTest.kt` (R7, FR-011;
  data-model.md `NumericBounds.minimum`, `NumericBounds.maximum`), on the `NumericBounds` value only,
  never on a built shape: the capacity contributor gives `byte` `[-128, 127]`, `short`, `int`, `long` and
  their wrappers their bounds, `float` `[-Float.MAX_VALUE, Float.MAX_VALUE]`, unbounded for `double`,
  `BigInteger`, `BigDecimal`; `intersect` keeps the intersection (a declared `[1, 65535]` on an `int` stays
  `[1, 65535]`; a declared `[0, 5000000000]` on an `int` becomes `[0, 2147483647]`; an unbounded side keeps
  the other); contributors run in list order, each receiving the bounds the previous one produced; an
  empty intersection (`[10, 5]`) throws `IllegalStateException` naming the field. **Expected red**: does
  not compile.
- [x] T015 Create `modules/core/src/main/java/re/neotamia/config/NumericBounds.java` (package-private
  value: optional `BigDecimal` minimum and maximum, `intersect`, `applyTo(IntegerSchema.Builder, String owner)` (rounded
  inwards, refusing bounds that hold no integer with the owner) and `applyTo(NumberSchema.Builder)`, which
  only set what is bounded) and
  `modules/core/src/main/java/re/neotamia/config/SchemaFieldContributors.java` (internal contributor
  interface taking the field and the current `NumericBounds`, returning the narrowed ones; ordered list with
  the capacity contributor; the generator applies the final bounds to the builder once).
  **Done when**: `./gradlew :modules:core:test --tests 'SchemaFieldContributorsTest'`.
  **Commit (T014, T015)**: `feat(core): bound numeric keys by the capacity of their type`.
- [x] T016 Write `modules/core/src/test/kotlin/re/neotamia/config/SchemaShapesTest.kt` (R12): on documents
  built by hand with every shape of NTSchema 0.1.0 (the 13 permits of `Schema`, `ConstSchema` included), `SchemaShapes.describes(document, keyPath)` is
  true for a property path, any key under a map, an item path of a list or of a tuple, a path through a
  `ref` (definitions, recursion terminates), a path that only a member of `anyOf` of an `any()` describes;
  false for a key a closed object does not declare; true for any path under an open object or an `any()`
  without logic. **Expected red**: does not compile.
- [x] T017 Create `modules/core/src/main/java/re/neotamia/config/SchemaShapes.java`: the one exhaustive
  `switch` over `Schema`, no `default` branch, descending into `logic()` of every shape. **Done when**:
  `./gradlew :modules:core:test --tests 'SchemaShapesTest'` and
  `grep -rlnE "case [A-Za-z]*Schema |instanceof [A-Za-z]*Schema\b" modules/core/src/main/java` prints only
  `SchemaShapes.java`.
  **Commit (T016, T017)**: `feat(core): walk generated schemas in one place`.
- [x] T018 Write `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaValueTypesTest.kt`:
  `SchemaReference.of` refuses a blank base name or one holding a character outside the RFC 3986
  unreserved set (`my#plugin`, `my plugin`, `a/b`, `a\b`, `50%`) or a Windows device name (`NUL`, `con`,
  `COM1`, `lpt9`; `nul2` and `console` are accepted), and a blank location, one holding `\`,
  a query or a fragment (`https://x/y?v=1`, `https://x/y#a`) (data-model.md `SchemaReference.location`,
  `SchemaReference.baseName`); `https://x/y` is
  absolute, `schemas` and `../schemas` are relative;
  `fileName(null)` is `<base>.schema.json`, `fileName(3)` `<base>-v3.schema.json`, `fileName(1.2.0)`
  `<base>-v1.2.0.schema.json`; `resolve` joins with exactly one `/` (the three rows of contract
  schema-reference "Reference value"); `isAbsolute`; value equality.
  `SchemaReferenceStyle.headerLine`, `rootKey` refuse a blank argument; `none()` equals `none()`.
  `SchemaWarning` refuses null components. **Expected red**: does not compile.
- [x] T019 Create `modules/core/src/main/java/re/neotamia/config/schema/SchemaReference.java`,
  `SchemaReferenceStyle.java`, `SchemaWarning.java` and `package-info.java`, as contract java-api.
  **Done when**: `./gradlew :modules:core:test --tests 'SchemaValueTypesTest' :modules:core:javadoc`.
  **Commit (T018, T019)**: `feat(core): add the schema reference and warning types`.
- [x] T020 Write `modules/core/src/test/kotlin/re/neotamia/config/schema/GeneratedSchemaTest.kt`
  (data-model.md `GeneratedSchema.document`, `GeneratedSchema.version`, `GeneratedSchema.warnings`):
  accessors; `toJson()` equals `SchemaWriter.draft07().toJson(document)`; `toJson(DRAFT_2020_12)` the
  2020-12 text; `writeTo(dir, reference)` creates a missing directory, names the file
  `reference.fileName(version)`, replaces an existing file, returns the path; with an absolute reference
  the written file holds `"$id"` equal to `reference.resolve(version)`, with a relative one no `$id`.
  **Expected red**: does not compile.
- [x] T021 Create `modules/core/src/main/java/re/neotamia/config/schema/GeneratedSchema.java` (warnings
  logged once per `writeTo` call through `System.Logger` `re.neotamia.config.schema`). **Done when**:
  `./gradlew :modules:core:test --tests 'GeneratedSchemaTest'`.
  **Commit (T020, T021)**: `feat(core): hold and write a generated schema`.
- [x] T022 Gate of phase 2.

---

## Phase 3 (PR `feature/001-editor-schema-3`): User Story 1 - The schema of a model (Priority: P1) 🎯 MVP

**Goal**: `NTConfig.generateSchema` describes every key with its written name, its type, its default and
its description (FR-001 to FR-011).

**Independent Test**: generate the schema of the example model (simple types, enumeration, nested
sections, lists, dictionaries, multi-line comments, adapter field) and compare it with its golden files;
the key-superset test passes for every test model.

- [x] T023 [P] [US1] Write the test models in
  `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaModels.kt`: one class per row group of
  data-model "Type mapping" (scalars with every integer width, a `char` field in a model of its own (T040
  leaves that model out of the JSON and TOML legs, so the other scalars keep them), text formats, containers, maps with text
  and non-text keys (the non-text-key map defaults to empty: with entries the serializer refuses it, and
  generation fails as the save does), nested sections with two fields of the same class and different defaults, a
  `@JvmRecord` record, address models (R25: a `URL` field with an absolute default, a `List<URL>`, a `Set<URL>`, a
  `URL[]`, a `Map<String, URL>`, a `List<List<URL>>`, a nested section with its own `URL` field, a `URI`
  field, and a `URL` default `URL("https://example.com/a b")` alone and inside a `List<URL>`), a subclass model whose base class declares fields of its own (every inherited key
  is described, data-model "Type mapping" model-class row), a generic holder used as `Holder<String>`, an abstract field, a self-recursive and a
  mutually recursive pair, a generic recursive `Node<T>` used as `Node<String>` and `Node<Integer>` and one
  holding a `Node<List<T>>`, two recursive classes with the same simple name in two objects, adapter fields
  of every written form, a model with `@ConfigVersion`, fields renamed by `@SerdeKey` and
  `@SerdeConfig(key)`, a `transient` and an `@SerdeSkip(ALWAYS)` field, a `@SerdeSkipSerializingIf(IS_EMPTY)`
  list with an empty and with a non-empty default, an `@SerdeSkip(IS_NULL)` field with a null default), `SchemaTestAccess.kt` (see Conventions), and `ExampleModel.kt` beside the models, a copy of the `Config` model of `src/main/kotlin/Main.kt` with its
  `ResourceLocation` adapter, plus a one-line `@SerdeComment` on `nested` and a two-line comment (two
  `@SerdeComment`) on `multiline`, so that hover shows both and the line break (quickstart section 3),
  plus one field with a null default skipped when null
  (`@SerdeSkipSerializingIf(SkipSerIf.IS_NULL) val motd: String? = null`: nullable for the editor, and
  savable in TOML, whose format refuses a null value), which T069 adds to the demo too so that the two stay
  identical. **Done when**: `./gradlew :modules:core:compileTestKotlin`.
- [x] T024 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaGenerationSkeletonTest.kt`
  (FR-001, FR-003, FR-004, FR-007; data-model.md `Generation input.default instance`,
  `Generation input.format`, `Field occurrence.key`): on a model of plain fields, one property per key in
  the rendered order, with the key of the naming strategy of the format
  (`setNamingStrategy(YamlFormat::class.java, SNAKE_CASE)` changes them) and of the renames (`@SerdeKey`,
  `@SerdeConfig(key)`); each property's `default` is the rendered value; the root is closed; no `required`
  anywhere; a type no row maps yet is `any()` (the fallback that the later reds rely
  on); `generateSchema(Class, format)` on a class without a public no-argument constructor throws
  `NTConfigException` naming the class. **Expected red**: does not compile (`generateSchema` absent).
- [x] T025 [US1] Create `modules/core/src/main/java/re/neotamia/config/SchemaGenerator.java` (descent of
  the root class, occurrences of data-model "Field occurrence", rendering through the same path as `save`'s
  `renderModel`, keys from the rendered tree else `ConfigKeys.keyOf`, defaults of T009) and
  `modules/core/src/main/java/re/neotamia/config/SchemaTypeShapes.java` with **only** the fallback: every
  declared type is `any()`, no warning; add both `generateSchema` overloads to `NTConfig.java` (contract
  java-api). **Done when**:
  `./gradlew :modules:core:test --tests 'SchemaGenerationSkeletonTest'` and the
  whole `:modules:core:test` suite. **Commit (T024, T025)**: `feat(core): generate the skeleton of the schema of a model`.
- [x] T026 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaGenerationScalarsTest.kt`
  (FR-002, FR-005, FR-011; type mapping rows `boolean` to enum): each scalar gets its shape and the bounds
  of its type (through the contributors of T015); a `char` is a one-character text (`string().minLength(1).maxLength(1)`); an enumeration lists
  its constant names; the version field has its type and no `const` nor `enum`. **Expected red**: every
  scalar is `any()` (the fallback of T025).
- [x] T027 [US1] Add the scalar rows to `SchemaTypeShapes.java`, and apply the final `NumericBounds` of the
  contributors once per numeric key in `SchemaGenerator.java`. **Done when**:
  `./gradlew :modules:core:test --tests 'SchemaGenerationScalarsTest'`.
  **Commit (T026, T027)**: `feat(core): describe the scalar keys with the bounds of their type`.
- [x] T028 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaGenerationMetadataTest.kt`
  (FR-004, FR-006, FR-007; data-model.md `Field occurrence.comment`, `Field occurrence.nullable`, rule 3):
  the comments of `@SerdeComment` and `@SerdeConfig(comments)` give both descriptions, line breaks kept; a
  field with a null default or a runtime `@Nullable` is nullable, a primitive never; the `transient` and
  `@SerdeSkip(ALWAYS)` fields are absent; a field skipped on a condition (`@SerdeSkipSerializingIf(IS_EMPTY)`
  with an empty default, `@SerdeSkip(IS_NULL)` with a null default) is present without a default, and the
  same field with a default the instance writes (a non-empty list) is present with that default; a key
  whose default is `Double.NaN` (and one whose default is a section holding `Double.POSITIVE_INFINITY`) has
  no `default` keyword, not `"default": null` (data-model "Metadata of an occurrence", `default`).
  **Expected red**: no description, nothing nullable, the conditionally skipped fields absent.
- [x] T029 [US1] Apply comments (T011), nullability (T013), the skip rules (rule 3) and the omission of a
  default for which `SchemaJsonValues.toJson` returns `NO_VALUE` in `SchemaGenerator.java`. **Done when**:
  `./gradlew :modules:core:test --tests 'SchemaGenerationMetadataTest'`.
  **Commit (T028, T029)**: `feat(core): describe comments, missing values and skipped keys`.
- [x] T030 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaGenerationTextFormatsTest.kt`
  (FR-002; type mapping rows `BigInteger` to `Path`): `LocalDate` `date`, `LocalTime` and `LocalDateTime`
  the local formats (written as a pattern), `Instant` `date-time`, `OffsetDateTime` and `ZonedDateTime`
  plain texts, `UUID` `uuid`, `URL` `uri` with an absolute default (T074 covers the elements and a refused
  default), `URI` a plain text (a relative `URI`
  default validates against its own shape; `uri-reference` is deferred, R25), `Path`/`File` plain texts, `BigInteger` and `BigDecimal`
  the `anyOf` of R6 with the text default; the default of a `LocalTime` of `10:00` validates against its
  own shape (NTSchema `Validator`). **Expected red**: the shapes are `any()` (the fallback of T025).
- [x] T031 [US1] Add the text-format rows to `SchemaTypeShapes.java`. **Done when**:
  `./gradlew :modules:core:test --tests 'SchemaGenerationTextFormatsTest'`.
  **Commit (T030, T031)**: `feat(core): describe dates, identifiers and big numbers`.
- [x] T032 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaGenerationSectionsTest.kt`
  (FR-002, FR-003, FR-007, R5): a nested class is inlined and closed; two fields of the same class keep
  their own defaults; a record is described from its components; the subclass model of T023 describes the keys of its base
  class with their defaults; a section whose default is null is nullable, and its nested keys get the defaults of a fresh instance
  when its class has a public no-argument constructor, none otherwise (R4; both cases tested); `Holder<String>` resolves its type variable.
  **Expected red**: nested sections are `any()` (the fallback of T025).
- [x] T033 [US1] Implement the model-class row (inlining, the fresh-instance defaults of R4 for a section
  without a rendered value, type-variable
  resolution) in `SchemaGenerator.java`. **Done when**:
  `./gradlew :modules:core:test --tests 'SchemaGenerationSectionsTest'`.
  **Commit (T032, T033)**: `feat(core): describe nested sections`.
- [x] T034 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaGenerationContainersTest.kt`
  (FR-002; type mapping rows `Set` to `Map<K, V>`): sets are unique lists, lists, iterables and arrays
  (primitive ones too, with the bounds on the items) are lists, nested lists, `Map<String, V>` a map of
  `V`, `Map<Int, V>` `any()` with a `NON_TEXT_MAP_KEY` warning at its path (data-model.md
  `SchemaWarning.path`, `SchemaWarning.reason`), with its empty default; the same field with a
  `mapOf(1 to "a")` default makes `generateSchema` throw `NTConfigException` whose message holds
  `Map keys must be strings` (contract java-api, "Errors"; spec edge case); the items of a list of a model
  class (empty or not: the written items are the default of the list key) with a public no-argument
  constructor get the per-key defaults of a fresh instance, none otherwise (FR-007, R4; moved here from
  T032, since lists are `any()` until T035). **Expected red**: containers are `any()` (the fallback of T025).
- [x] T035 [US1] Implement the container rows in `SchemaTypeShapes.java` and `SchemaGenerator.java`.
  **Done when**: `./gradlew :modules:core:test --tests 'SchemaGenerationContainersTest'`.
  **Commit (T034, T035)**: `feat(core): describe lists, sets and dictionaries`.
- [x] T074 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaGenerationAddressTest.kt`
  (FR-012, R25; type mapping rows `URL` and `URI`; data-model.md `SchemaWarning.path`,
  `SchemaWarning.reason`), on the address models of T023:
  - a `URL` field is `string().format(URI)`; the NTSchema `Validator` refuses `https://example.com/a b`
    against it (`invalid-format`, the editor proxy of R22) and accepts `https://example.com/a%20b`;
  - elements: a `List<URL>`, a `Set<URL>`, a `URL[]`, a `Map<String, URL>` (its values), a `List<List<URL>>`
    and the `URL` field of a nested section all have items or values `string().format(URI)`;
  - a `URI` field is a plain `string()` (a relative `URI` default validates; `uri-reference` is deferred);
  - refused default: a `URL` field whose default is `URL("https://example.com/a b")` keeps
    `string().format(URI)` and has no `default` (NTSchema refuses a default its shape refuses), with exactly
    one `DEFAULT_REFUSED` warning (first named `ADDRESS_DEFAULT_REFUSED`) whose path is the field and whose message names the value and says
    the fork cannot load it back (`new URI(value).toURL()`) and the default is left out; the `Validator`
    refuses that value against the generated schema; a `List<URL>` whose default holds one or two such items
    gets one warning for the field, naming the first refused value, keeps the format on its items and has no
    `default`; `generateSchema` does not throw in either case.

  **Expected red**: `generateSchema` throws NTSchema's `InvalidSchemaException` ("the default value does not
  conform to its shape"), since no check of the defaults exists; the format and element assertions already
  pass through T031 and T035, and pin them.
- [x] T075 [US1] Add `ADDRESS_DEFAULT_REFUSED` (renamed `DEFAULT_REFUSED` by the review of phase 3) to `SchemaWarning.Reason` (contract java-api, with its
  Javadoc), and in `SchemaGenerator.java` check the written default of each `URL` field (each element of a collection) with
  the NTSchema `Validator` and add the warning, keeping the format and leaving the default out. **Done when**:
  `./gradlew :modules:core:test --tests 'SchemaGenerationAddressTest' --tests 'SchemaGenerationTextFormatsTest'`
  and the whole `:modules:core:test` suite. **Commit (T074, T075)**: `feat(core): describe URL with the uri format` (the row itself comes with T031;
  this commit adds the elements test and the warning on a refused default).
- [x] T036 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaGenerationRecursionTest.kt`
  (FR-007, FR-009, R5, rule 4): a self-recursive and a mutually recursive model terminate; with a default
  instance that writes two levels of the recursive section, both levels are inlined with their own
  per-key defaults (two occurrences with different values keep different defaults); the levels the
  default instance does not write (a null `next`, the items of a `children` list) reference one definition
  per recursive resolved type, whose child defaults are those of a fresh instance, none without a public
  no-argument constructor; with a default instance whose `children` list holds two items with different
  values, the `children` key has exactly those two items as its default, its item shape references the
  definition with the fresh-instance child defaults, and no `prefixItems` is written (R5 "Collections,
  decision", FR-007); a model with two fields `Node<String>` and `Node<Integer>` of a generic recursive
  `Node<T>` gets two definitions (`Node_String`, `Node_Integer`), each with its own value type; a
  `Node<T>` holding a `Node<List<T>>` terminates, its repeated level referencing the definition of `Node`
  with an unresolved type variable and an `UNRESOLVED_TYPE` warning; the key-superset invariant holds; two recursive
  classes with the same simple name get distinct definition names, stable across runs. **Expected red**:
  `StackOverflowError` (or a timeout of 10 s set on the test).
- [x] T037 [US1] Implement the descent stack and the definitions, both keyed by resolved type (R5), in
  `SchemaGenerator.java`. **Done when**:
  `./gradlew :modules:core:test --tests 'SchemaGenerationRecursionTest'`.
  **Commit (T036, T037)**: `feat(core): terminate on recursive models`.
- [x] T038 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaGenerationPermissiveTest.kt`
  (FR-009, R10, R11; data-model.md `SchemaWarning.path`, `SchemaWarning.javaType`, `SchemaWarning.reason`):
  `Object`, an interface, an abstract class, an unresolved type variable and a wildcard give `any()` and
  one warning each with the path and the type; an adapter field is described by the form of its rendered
  default (text for `ResourceLocation`, integer, boolean, list, open object), never with type bounds; an
  adapter field with a null default is `any()` with `ADAPTER_FORM_UNKNOWN`; a precise model has no warning.
  Added by the review of phase 3: the items and values of an adapted type take the form of the first written
  one (`ADAPTER_FORM_UNKNOWN` only for an empty collection); a type no row maps (`kotlin.Pair`) warns
  `UNMAPPED_TYPE`; raw containers and an unresolved map key warn `UNRESOLVED_TYPE`; and, in
  `SchemaGenerationDefaultsTest`, a default its own shape refuses is left out with `DEFAULT_REFUSED`, null
  items make the element nullable unless declared non-null, a subclass instance is `any()` with
  `RUNTIME_SUBTYPE`, a fresh instance that cannot be rendered gives no defaults, a `Saveable` root is
  refused with an explicit message until T068. Second review: the defaults are checked in a second pass
  (recursive `Menu`, `MenuHolder`, `TimedMenu` with `Instant.MAX` in a written child), a written null in a
  field of an item section makes that key nullable (`ServersModel`), and the element annotation of a
  container is resolved through its supertype (`RegistryModel`).
  **Expected red**: the fallback of T025 gives `any()` with no warning.
- [x] T039 [US1] Implement the permissive rows and the adapter row (`NTConfig.hasTypeAdapter`) in
  `SchemaTypeShapes.java` and `SchemaGenerator.java`. **Done when**:
  `./gradlew :modules:core:test --tests 'SchemaGenerationPermissiveTest'`.
  **Commit (T038, T039)**: `feat(core): describe adapters and unknown types permissively, with warnings`.
- [x] T040 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/SchemaKeySupersetTest.kt` (package
  `re.neotamia.config`: it calls `SchemaShapes` and the invariant check of `SchemaGenerator`)
  (FR-008, SC-002, rule 2): for every model of `SchemaModels.kt` and `ExampleModel`, in YAML, JSON and TOML
  and with the kebab, snake and identity naming strategies (the TOML leg leaves out the models that render
  a null value: `TomlFormat.supportsType(null)` is false; the JSON and TOML legs leave out the model with a
  `char` field: the render keeps a `Character`, which their writers refuse; one assertion per exclusion
  records what that save does today, without changing it), every key path of the file `save` writes for
  the default instance (read back with night-config) is described (`SchemaShapes.describes`); and the
  invariant check of `SchemaGenerator`, given a hand-built document missing one key of a rendered tree,
  throws `NTConfigException` whose message holds that JSONPath. **Expected red**: the invariant check does
  not exist (does not compile).
- [x] T041 [US1] Add the invariant check at the end of every generation in `SchemaGenerator.java`.
  **Done when**: `./gradlew :modules:core:test --tests 'SchemaKeySupersetTest'`.
  **Commit (T040, T041)**: `feat(core): check that the schema covers every saved key`.
- [x] T042 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/ExampleModelSchemaGoldenTest.kt`
  (FR-010, R13): the schema of `ExampleModel` for YAML, written in draft-07 and in 2020-12, equals
  `modules/core/src/test/resources/schema/example-model.draft-07.json` and `example-model.2020-12.json` byte
  for byte; a missing or different golden fails with a message naming
  `-Dntconfig.golden.update=true`, and with that flag the test rewrites the golden and still fails; every
  model of `SchemaModels.kt` is written in both dialects without `DialectException`. **Expected red**: the
  golden files do not exist: the test fails with the regeneration hint.
- [x] T043 [US1] Forward `ntconfig.golden.update` to the test JVM in `modules/core/build.gradle.kts` (only
  when given), generate the two golden files with
  `./gradlew :modules:core:test --tests 'ExampleModelSchemaGoldenTest' -Dntconfig.golden.update=true`,
  then review them line by line against data-model "Type mapping", "Metadata of an occurrence" and
  "Rules" and the NTSchema output contract; a difference is fixed in the code (then regenerate), never
  by editing the golden. **Done when**:
  `./gradlew :modules:core:test --tests 'ExampleModelSchemaGoldenTest'`.
  **Commit (T042, T043)**: `test(core): pin the schema of the example model`.
- [x] T044 [US1] Gate of phase 3.

**Checkpoint**: the schema of any model can be generated and written; no file references it yet. Not to
release before phase 5 (plan, "Release constraint").

---

## Phase 4 (PR `feature/001-editor-schema-4`): User Story 1 - The YAML reference and the editor (Priority: P1)

**Goal**: a YAML file saved with a reference points to its schema on its first line, the declared header
kept (FR-021, FR-022, FR-027), and the schema behaves as the editor must (US1 scenarios 2 to 9).

**Independent Test**: save the example model as YAML with a reference, read its first lines, then validate
fixtures with the NTSchema validator against the generated schema.

- [x] T045 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaReferenceStyleRegistrationTest.kt`
  (R14, data-model "SchemaReferenceStyle"): `registerFormat(format, style, ext)` records the style for the
  format class (`getSchemaReferenceStyle(format)`), `registerFormat(format, ext)` gives `none()` (and, after the review of
  phase 4, keeps a style already registered; the style is found for the other classes of the hierarchy,
  fancy and minimal JSON share one);
  `setSchemaReference(type, ref)` then `getSchemaReference(type)` gives it back, `null` disables it;
  `setSchemaReference(type, defaults, ref)` works for a class without a public no-argument constructor,
  while `setSchemaReference(type, ref)` on such a class throws `NTConfigException` naming the other
  overload; with JSON registered as `rootKey("\$schema")`, a model with a root field
  `@SerdeKey("\$schema")` is refused with `NTConfigException`, while the same annotation on a `@Transient`
  (Kotlin) field is not refused (serde ignores it); on an instance whose only root-key style is a test
  format registered as `rootKey("meta")`, a model with a root field `@SerdeKey("\$schema")` is accepted
  and one with `@SerdeKey("meta")` is refused (contract java-api, "Errors"). **Expected red**: does not compile.
- [x] T046 [US1] Add `registerFormat(ConfigFormat, SchemaReferenceStyle, String...)`,
  `getSchemaReferenceStyle`, both `setSchemaReference` overloads (they keep the reference and the default
  instance; T054 reads its version; they refuse a root field whose fixed key is the key of a root-key style registered on the instance
  (`RootKey.key()`, never a literal `$schema`) and that `ConfigKeys.isIgnoredBySerde` does not ignore,
  research R16)
  and `getSchemaReference` to `NTConfig.java` (thread-safe as the naming strategies). **Done when**:
  `./gradlew :modules:core:test --tests 'SchemaReferenceStyleRegistrationTest'`.
  **Commit (T045, T046)**: `feat(core): register schema reference styles and references`.
- [x] T047 [US1] Write `modules/yaml/src/test/kotlin/re/neotamia/config/yaml/test/YamlModuleSchemaStyleTest.kt`:
  after `YamlModule.register(ntConfig)` and after `registerYaml()`, the style of `YamlFormat` is
  `headerLine("yaml-language-server: \$schema=")`. **Expected red**: the style is `none()`.
- [x] T048 [US1] Register the style in `modules/yaml/src/main/java/re/neotamia/config/yaml/YamlModule.java`.
  **Done when**: `./gradlew :modules:yaml:test --tests 'YamlModuleSchemaStyleTest'`.
  **Commit (T047, T048)**: `feat(yaml): write schema references as a header line`.
- [x] T049 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/YamlSchemaReferenceTest.kt`
  (FR-022, FR-027, R15, contract schema-reference "YAML"; YAML registered with the header-line style): the
  first line of a saved file is `# yaml-language-server: $schema=<resolve(null)>` for a model without a
  version; the `@ConfigHeader` lines follow, then a blank line; a file whose header the user edited keeps
  that header below the reference; an existing reference (other version, hand-written) is replaced, never
  duplicated; a reference read as the comment of the first key (blank line removed by hand) is removed from
  that comment; with no reference set, the header of the file, a hand-written reference included, is
  written back unchanged; the unknown-key report and the backup of a save are unchanged with a reference.
  **Expected red**: no reference line is written.
- [x] T050 [US1] Create `modules/core/src/main/java/re/neotamia/config/SchemaReferences.java` (header-line
  splice of data-model "Reference on save") and call it in the private `save` of `NTConfig.java`, after
  `copyUserComments` and before `writeTree`. **Done when**:
  `./gradlew :modules:core:test --tests 'YamlSchemaReferenceTest'` and the whole
  `:modules:core:test` and `:modules:yaml:test` suites. **Commit (T049, T050)**:
  `feat(core): write the schema reference on the first line of YAML files`.
- [x] T051 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/EditorProxyTest.kt` (package
  `re.neotamia.config`: it calls `SchemaJsonValues`; R22, US1
  scenarios 2, 4, 5, 7, 9; SC-001 automated part): the YAML file saved for `ExampleModel`, read back with
  night-config and converted with `SchemaJsonValues` (the saved file holds no non-finite number, so the
  conversion never gives `NO_VALUE`: the test asserts it), validates against the generated document with no
  anomaly; fixtures derived from it give exactly: `nmae` instead of `name` `unknown-key` at `$.nmae`; a typo
  in a nested section `unknown-key` at its path; `toto: 3000000000` `out-of-range` at `$.toto`; an empty
  `toto:` `missing-value`; an empty value for a field that accepts it (a field of `ExampleModel` with a
  null default) no anomaly; `test: UWUX` `not-in-enum`; a removed key no anomaly. Assertions on
  `anomalies()` only. **Expected red**: none expected: this test adds no behaviour, it checks the US1
  acceptance end to end (accepted exception to principle V, see Notes); it must pass on first run, and a
  failure is a bug of phases 3 or 4.
- [x] T052 [US1] Gate of phase 4. **Commit (T051)**: `test(core): check the editor behaviour of the example schema`.

**Checkpoint**: User Story 1 is complete: MVP, to validate, not to release on its own: phase 5 must reach
`dev` before the next NTConfig release (plan, "Release constraint", which covers phases 3, 4 and 5).

---

## Phase 5 (PR `feature/001-editor-schema-5`): User Story 2 - One schema per version (Priority: P2)

**Goal**: the reference names the schema of the current version of the model that writes the file, after a
migration as without one (FR-023 to FR-025, R19, decision of the user).

**Independent Test**: a model at version 3 and a file at version 2 written by a v2 model: the untouched file
keeps its v2 reference; after `load` and `save` without migration, and after `migrateAndLoad`, it references
v3, with one reference line, and the saved file validates against the v3 schema.

- [ ] T053 [US2] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/YamlSchemaReferenceVersionTest.kt`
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
- [ ] T054 [US2] Read, in `setSchemaReference`, the version of the default instance
  (`VersionUtils.extractVersion`, once) and use it in `SchemaReferences.java`. **Done when**:
  `./gradlew :modules:core:test --tests 'YamlSchemaReferenceVersionTest'`.
  **Commit (T053, T054)**: `feat(core): point the schema reference at the current version of the model`.
- [ ] T055 [US2] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaReleaseTest.kt`
  (FR-020, FR-024, FR-025, US2 scenario 3): `generateSchema(...).version()` is the version of the default
  instance; `writeTo(dir, reference)` writes `<base>-v3.schema.json`; writing v3 leaves an existing
  `<base>-v2.schema.json` of the same directory untouched. **Expected red**: `version()` is empty (the
  generator does not read it).
- [ ] T056 [US2] Read the version of the default instance in `SchemaGenerator.java`. **Done when**:
  `./gradlew :modules:core:test --tests 'SchemaReleaseTest'`.
  **Commit (T055, T056)**: `feat(core): name the schema files after the version of the model`.
- [ ] T057 [US2] Gate of phase 5.

---

## Phase 6 (PR `feature/001-editor-schema-6`): User Story 3 - JSON and TOML files (Priority: P3)

**Goal**: JSON and TOML files carry a root `$schema` key (FR-026, US3 scenarios 1 to 3, R16, R17, decision of
the user); the TOML `#:schema` directive (US3 scenario 4) waits for the night-config spec (plan open point 2).

**Independent Test**: save the example model as JSON and as TOML with a reference: `$schema` is the first
key, the schema allows it, a load neither passes it to the model nor reports it, a save of a file that holds
it reports nothing and backs nothing up.

- [ ] T058 [US3] Write `modules/json/src/test/kotlin/re/neotamia/config/json/test/JsonModuleSchemaStyleTest.kt`:
  after `JsonModule.register(ntConfig)` and after `registerJson()`, the style of the JSON format is
  `rootKey("\$schema")`. **Expected red**: `none()`.
- [ ] T059 [US3] Register the style in `modules/json/src/main/java/re/neotamia/config/json/JsonModule.java`.
  **Done when**: `./gradlew :modules:json:test --tests 'JsonModuleSchemaStyleTest'`.
  **Commit (T058, T059)**: `feat(json): write schema references as a $schema key`.
- [ ] T060 [US3] Write `modules/toml/src/test/kotlin/re/neotamia/config/toml/test/TomlModuleSchemaStyleTest.kt`:
  after `TomlModule.register(ntConfig)` and after `registerToml()`, the style of `TomlFormat` is
  `rootKey("\$schema")`. **Expected red**: `none()`.
- [ ] T061 [US3] Register the style in `modules/toml/src/main/java/re/neotamia/config/toml/TomlModule.java`.
  **Done when**: `./gradlew :modules:toml:test --tests 'TomlModuleSchemaStyleTest'`.
  **Commit (T060, T061)**: `feat(toml): write schema references as a root $schema key`.
- [ ] T062 [US3] Write `modules/core/src/test/kotlin/re/neotamia/config/schema/RootKeySchemaReferenceTest.kt`
  (FR-026, FR-027, R16, contract schema-reference "JSON" and "TOML"), parameterized over JSON and TOML, each
  registered with `rootKey("\$schema")`:
  - save: a saved file has `$schema` as its first key (TOML: `"$schema" = ...`, before the tables), with the
    versioned reference; an existing `$schema` is replaced, one key after ten cycles; with no reference
    set, a hand-written `$schema` is kept unchanged; `save(FileConfig)` into a target loaded from a file
    without `$schema` writes it first too; with no reference set, a `$schema` the caller sets on its
    `FileConfig` target in memory (absent from the file on disk) is written; with no reference set and a
    file whose `$schema` differs from the one the target holds (the user edited the file after the load),
    the file value is written and one `SCHEMA_REFERENCE_NOT_WRITTEN` warning gives both values (its
    `unknownKeys` empty), with no
    backup created;
  - save of a file that already holds `$schema`: no `UNKNOWN_KEYS` warning, no backup file created, and a
    save with `Strictness` strict succeeds;
  - schema: the generated schema of a root-key format allows `$schema` at the root only (a nested
    `$schema` is `unknown-key`, through `SchemaTestAccess.kt`), the YAML one does not allow it;
  - load: no unknown key reported for it (warning handler), in normal and strict mode; a migration keeps
    it;
  - another key (R16, "The key of the style"): with a test format registered as `rootKey("meta")`, the
    reference is written as the root key `meta`, reserved on load and on save, allowed by the schema, and
    `$schema` is an ordinary unknown key there; a `SCHEMA_REFERENCE_NOT_WRITTEN` raised there names the path
    `$['meta']`;
  - `Saveable` (R16): a `SaveableCommented` sees the root `$schema` on load, as before; one whose default
    instance does not write it gets the reserved behaviour (the reference spliced, the file value kept);
    one whose default instance writes a root `$schema` owns it: its value is written, no warning; when the
    current object omits it, the key is reported as unknown, the file backed up and the key removed (the
    existing behaviour of an omitted key); with a reference set its save fails with nothing written;
  - a model that declares `$schema` (R16): with `@SerdeKey("\$schema")`, and no reference, its field is
    loaded from the file, saved from the field, described as a plain property by `generateSchema` (no
    `allowExtra`); a field that a naming strategy turns into `$schema` makes a save with a reference fail
    with nothing written.

  **Expected red**: no `$schema` is written, and a save or a load reports it as unknown.
- [ ] T063 [US3] Implement the root-key style (data-model "Reference on save"), always with the key the style
  registered (`RootKey.key()`), never a literal `$schema` (R16, "The key of the style"): the root key added to
  the `ignoredKeys` given to `UnknownKeyDetector.findUnknownPaths` by `findUnknownKeys` and
  `reportUnknownKeysOnLoad` in `NTConfig.java` (root-key formats only, beside the version keys, for the
  file tree and the in-memory target); the key put first into the rendered tree in `SchemaReferences.java`
  (the reference, else the value of the file, else the in-memory value of the target, and the
  `SCHEMA_REFERENCE_NOT_WRITTEN` kind added to `NTConfigWarning.java` for a target value not written: only with no reference and a file `$schema` that differs from it); `writeTree` keeping it first in a loaded target (re-set the
  entries in rendered order when it is new or not first); `allowExtra` of the root in `SchemaGenerator.java` (only when the model does not declare `$schema`);
  all of it only when the model does not declare `$schema` (a root field, or a `Saveable` whose default
  instance writes it, decided once per class and format), and the refusal of a save with a reference when it does; the view given to a `Saveable` stays
  the whole tree. **Done when**:
  `./gradlew :modules:core:test --tests 'RootKeySchemaReferenceTest'` and the
  whole `:modules:core:test`, `:modules:json:test` and `:modules:toml:test` suites. **Commit (T062, T063)**:
  `feat(core)!: write and reserve the root $schema key of JSON and TOML files`, with a
  `BREAKING CHANGE:` footer: the new `NTConfigWarning.Kind.SCHEMA_REFERENCE_NOT_WRITTEN` breaks an exhaustive
  `switch` over `Kind` (add the case or a `default`; contract java-api, "Compatibility").
- [ ] T064 [US3] Write `modules/toml/src/test/kotlin/re/neotamia/config/toml/test/TomlSchemaDirectiveGuardTest.kt`
  (US3 scenario 4, R17): with a reference set, the first key of a saved TOML file is `"$schema"` (below the
  header comment, if any), and no line starts with `#:schema` nor `# :schema`. A guard: it passes on first run (no behaviour
  added), and fails the day the directive is written without its contract update. **Done when**:
  `./gradlew :modules:toml:test --tests 'TomlSchemaDirectiveGuardTest'`.
- [ ] T065 [P] [US3] Document TOML in `docs/configuration.md`: the root `$schema` key (read by Taplo / Even
  Better TOML "as an URL": use an absolute location), the association in the configuration of the tools
  that do not read it (`tombi.toml` `[[schemas]]`), and the `#:schema` directive to come (R17). **Done
  when**: `grep -n "tombi.toml" docs/configuration.md`. **Commit (T064, T065)**:
  `docs(toml): explain the schema reference of TOML files`.
- [ ] T066 [US3] Gate of phase 6.

---

## Phase 7 (PR `feature/001-editor-schema-7`): Polish & cross-cutting concerns

- [ ] T067 Write `modules/core/src/test/kotlin/re/neotamia/config/schema/SchemaInferenceTest.kt` (R21;
  data-model.md `SchemaWarning.reason`): the schema of a `SaveableCommented` root is inferred from its
  rendered default (texts, integers without bounds, numbers, booleans, closed sections, list items merged
  over every item, R21), with one `INFERRED_FROM_SAVEABLE` warning at `$`, and passes the key-superset
  invariant; a list `[{"a": 1}, {"b": 2}]` gets one closed item section with `a` and `b`; a list mixing a
  text and a number gets `any()` items; an empty list gets `any()` items.
  **Expected red**: `generateSchema` on a `Saveable` throws `NTConfigException` ("a Saveable root is not supported by the schema generation yet", the interim refusal of phase 3).
- [ ] T068 Create `modules/core/src/main/java/re/neotamia/config/SchemaInference.java` and route `Saveable`
  roots to it in `SchemaGenerator.java`. **Done when**:
  `./gradlew :modules:core:test --tests 'SchemaInferenceTest'`.
  **Commit (T067, T068)**: `feat(core): infer the schema of Saveable models`.
- [ ] T069 [P] Update the demo `src/main/kotlin/Main.kt`: add the `motd` field and the comments of
  `nested` and `multiline` of `ExampleModel` (T023) to `Config`, `setSchemaReference` for `Config` (location
  `schemas`, base `config`) and `ServerConfig` (base `server`), and write both schemas to `schemas/` with
  `writeTo`, each generated for the format of its file (R18): `Config` for YAML (`config.yml`),
  `ServerConfig` for JSON (`server.json`). Register a `runDemo` `JavaExec` task in the root
  `build.gradle.kts` (main class `re.neotamia.config.main.MainKt`, qualified because `JavaExec` takes the binary name, the runtime classpath of the main source
  set, working directory `build/demo`, created first), so the demo runs from the command line. **Done when**: `./gradlew runDemo && head -n 1 build/demo/config.yml` prints the line of quickstart
  section 2, `grep -c '"\$schema"' build/demo/server.json` prints `1` (the demo's `migrateAndLoad` saves
  the file it migrates from version 1: `NTConfig.migrateAndLoad` calls `save` when the migration changed
  it), and `ls build/demo/schemas/` lists the two files it states. **Commit**: `docs(demo): write the editor schema and its reference`.
- [ ] T070 [P] Write the user documentation in `docs/configuration.md`, section "Editor schema": enable a
  reference, write the schema at each release and publish it, versions and earlier files (FR-025), YAML,
  JSON, TOML, which fields accept an empty value (R8: JSpecify `@Nullable` or a null default, Kotlin
  nullable types), adapters and warnings, addresses (`URL` always with the `uri` format, as the load accepts, elements
  included; a refused default warned about, since a file saved from it will not load; `URI` plain until
  `uri-reference`, R25), the YAML 1.2 booleans trap (`yes`/`on` are texts), `25565.0` for
  an integer (underlined by the editor, accepted at runtime), an unpublished earlier schema (the editor
  reports it missing, no runtime effect), the one-reference-per-model limitation (R18); a five-step recipe
  for SC-005. Add the NTSchema artifact and its repository to `README.md` "Installation". **Done when**:
  `grep -n "Editor schema" docs/configuration.md` and `grep -n "NTSchema" README.md`. **Commit**:
  `docs: document the editor schema`.
- [ ] T071 [P] Update `docs/roadmap.md`: row B "delivered" with its PRs, and under "Contract changes
  announced to NTConfig" nothing to add; add to the open points of C the two items of plan.md (open points
  3 and 4) if C is not planned yet. **Done when**: `grep -n "001-editor-schema" docs/roadmap.md` shows the
  updated row. **Commit**: `docs(roadmap): mark spec B as delivered`.
- [ ] T072 Run [quickstart.md](quickstart.md) sections 1 to 5, the manual VS Code check (SC-001) included,
  and record the outcome of each step in the PR description of phase 7. **Done when**: every step gives the
  expected result, or a failure is reported with its step.
- [ ] T073 Gate of phase 7.

---

## Requirement coverage

| Requirement | Tasks |
|---|---|
| FR-001 | T024, T025 |
| FR-002 | T026, T027, T030 to T039, T074, T075 |
| FR-003 | T024, T032 |
| FR-004 | T012, T013, T024, T028, T029, T051 |
| FR-005 | T026 |
| FR-006 | T010, T011, T028, T029 |
| FR-007 | T008, T009, T024, T028, T032 |
| FR-008 | T040, T041 |
| FR-009 | T036 to T039 |
| FR-010 | T020, T042 |
| FR-011 | T014, T015, T026, T027, T051 |
| FR-012 | T023, T030, T074, T075, T070 |
| FR-020 | T020, T021, T055 |
| FR-021 | T045, T046, T049 |
| FR-022 | T047 to T050 |
| FR-023 | T045, T046, T053, T054 |
| FR-024 | T018, T053, T055 |
| FR-025 | T055, T070 |
| FR-026 | T058 to T063 |
| FR-027 | T049, T050, T053, T062 |
| SC-001 | T051 (automated part), T072 (VS Code) |
| SC-002 | T040 |
| SC-003 | T053 |
| SC-004 | T053, T062 |
| SC-005 | T070, T072 |
| US3 scenario 3 (TOML `$schema`) | T060 to T063, T065 |
| US3 scenario 4 (TOML `#:schema`) | T064 (guard); waits for the night-config spec, plan open point 2 |

## Dependencies & Execution Order

### Phases

One linear stack from `dev`, merged in this order.

| Phase (PR) | Tasks | Based on | Uses from below in the stack |
|---|---|---|---|
| 1 Setup | T001 to T007 | `dev` | NTSchema 0.1.0 (published) |
| 2 Foundations | T008 to T022 | `feature/001-editor-schema-1` | the dependency |
| 3 US1 generation | T023 to T044, with T074 and T075 after T035 | `feature/001-editor-schema-2` | every foundation |
| 4 US1 YAML reference | T045 to T052 | `feature/001-editor-schema-3` | `generateSchema`, `SchemaReference` |
| 5 US2 versions | T053 to T057 | `feature/001-editor-schema-4` | the reference splice |
| 6 US3 JSON and TOML | T058 to T066 | `feature/001-editor-schema-5` | the splice, the versioned names |
| 7 Polish | T067 to T073 | `feature/001-editor-schema-6` | everything |

### Within each phase

Resources and documents (`[P]`) first, then strict test then implementation pairs in number order (one test
source set per module), then the gate. A commit never lands on a red state.

### Parallel opportunities

The phases follow each other. Within a phase: T006 (phase 1); T023 (phase 3, before T024 which reads it);
T065 (phase 6); T069, T070 and T071 (phase 7). Phases 4 and 6 touch `modules/yaml`, `modules/json` and
`modules/toml` (T047, T048, T058, T059, T060, T061) while the core tasks proceed, but each needs T046
in the branch first.

## Parallel Example: phase 3

```text
Agent A (resources): T023
Agent B (code, in number order, once A is done): T024 -> T025 -> ... -> T044
```

## Implementation Strategy

### MVP first (phases 1 to 4, User Story 1)

1. Phases 1 and 2: the dependency and the building blocks.
2. Phase 3: the schema of any model, pinned by the golden files.
3. Phase 4: the YAML reference and the editor check. Stop and validate: this is the request behind the
   work (spec, US1 "Why this priority"). Do not release before phase 5 is in `dev` (plan, "Release
   constraint").

### Incremental delivery

1. Phase 5 (US2) once migrations are used with the reference.
2. Phase 6 (US3): the root `$schema` key in JSON and TOML; only the TOML `#:schema` directive waits for the
   night-config spec (plan open point 2).
3. Phase 7: `Saveable`, demo, documentation, roadmap, quickstart run.

## Notes

- **Accepted exceptions to principle V**: T051 (`EditorProxyTest`) and T064 (`TomlSchemaDirectiveGuardTest`) add no
  behaviour: the first checks the US1 acceptance end to end through the validator, the second guards that
  TOML gets no `#:schema` directive before its night-config spec. Neither has a red state to observe; both must pass on first run.
- Review at each gate: re-read the diff against the cited contracts, check that every "Expected red" was
  observed, and that `SchemaShapes.java` is still the only file reading a finished shape.
- When NTSchema releases `UnionSchema` and `VerdictSchema`, the bump of `ntschema` in the catalog breaks
  only `SchemaShapes.java` (two branches to add, R12); the bump is its own PR, not a task of this list.
