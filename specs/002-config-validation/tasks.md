---

description: "Task list: configuration validation with path and reason, constraints and strict mode"
---

# Tasks: Configuration validation with path and reason, constraints and strict mode

**Input**: documents of `specs/002-config-validation/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/](contracts/), [quickstart.md](quickstart.md); spec B
(`specs/001-editor-schema/`) implemented below in the stack or merged.

**Tests**: mandatory. The constitution (principle V, non-negotiable) requires a test that fails before each
new behaviour. Every behaviour is a pair: a test task with its **Expected red**, then the implementation
task with its **Done when** command.

**Organization**: the five delivery phases of [plan.md](plan.md#phases-of-delivery). Each phase is one
branch and one PR, mergeable on its own: it ends on a green gate. Phase 4 needs night-config spec 004
released; phases 1 to 3 do not.

## Conventions (to read before any task)

- **Branches**: one linear stack (`gh stack`), in phase order. Phase *n* is branch
  `feature/002-config-validation-<n>`, created from the branch of phase *n-1*; phase 1 from the last branch of
  B's stack (named `feat/001-editor-schema-7` in B's tasks; use the name B's branch actually has) while B is
  open, from `dev` once B is merged. The names follow `CONTRIBUTING.md` (`feature/<name>`); every PR targets
  `dev` (or the branch below it in the stack) and has a plain-sentence title, its commits stay
  conventional. The PRs merge into
  `dev` in order. Never push from a task; the PR of a phase is a separate decision.
- **Gate of a phase** (last task of each phase): `./gradlew spotlessApply` then `./gradlew build` exits with
  code 0 (Spotless, the tests of every module, JaCoCo, `checkNoProductionKotlin`, `checkNoKotlinRuntime`),
  and
  `grep -rnP --exclude-dir=build --exclude-dir=.gradle "\x{2014}" modules src docs specs/002-config-validation README.md AGENTS.md`
  prints nothing (no em dash, user rule).
- **Red / green**: run the test of a test task and observe the expected red before writing the code of the
  next task. A commit never lands on a red state: a test task and its implementation task share one commit.
- **Tests**: Kotlin, JUnit Platform, in `src/test/kotlin`. Package-private classes of `re.neotamia.config`
  are tested from `modules/core/src/test/kotlin/re/neotamia/config/` (same package); the public behaviour
  from `modules/core/src/test/kotlin/re/neotamia/config/validation/`. Test models live in
  `modules/core/src/test/kotlin/re/neotamia/config/validation/ValidationTestModels.kt`, fixtures in
  `modules/core/src/test/resources/validation/` (T002). Files are written under a JUnit `@TempDir`. A test
  outside `re.neotamia.config` reaches a package-private class only through the test-only
  `modules/core/src/test/kotlin/re/neotamia/config/SchemaTestAccess.kt` of B, extended here when needed.
- **Report API**: never read `ValidationReport.format()` in code to take a decision, nor in an assertion
  but the one of T009 (the message of the exception is `format()` by contract); assert on `anomalies()`,
  `errors()`, `warnings()` (`path().toString()`, `category()`, `severity()`, `expected()`, `found()`).
  Messages are asserted only with `contains` on a contractual fragment (a suggested key, a hint of
  [contracts/report.md](contracts/report.md)).
- **night-config 004**: only `DeclaredConstraints.java` imports its API (R3): `SerdeConstraints`,
  `FieldConstraints`, `ConstraintValidator`, `ConstraintViolation`, `SerdeConstraintException`,
  `SerdeEvaluator`, `ModelEvaluation`, `FieldViolation`, `AssertionFailure`. Tests use its annotations
  (`@SerdeMin`, `@SerdeMax`, `@SerdeDecimalMin`, `@SerdeDecimalMax`, `@SerdeLength`, `@SerdeSize`,
  `@SerdePattern`, `@SerdeAllowedValues`). Names as of 004 at 3a7c54b1; T039 checks them against the
  release.
- **Style**: Java 21, `final` wherever possible, Javadoc on every public member, no production Kotlin in
  `core`. Run `./gradlew spotlessApply` after each code task.
- **References**: "R n" is [research.md](research.md); "data-model.md `Entity.field`" is the canonical rule
  of that field; "contract X" is `contracts/X.md`; "B R n" is `specs/001-editor-schema/research.md`.
- **Commits**: conventional commits, one per test/implementation pair unless a task says otherwise.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: parallelizable: a resource or a document only, no code of the module touched by another open
  task. `modules/core` has one test source set, so its code tasks follow each other in number order.
- **[Story]**: US1 to US4 of [spec.md](spec.md); foundations and polish have none.

---

## Phase 1 (PR `feature/002-config-validation-1`): Foundations

**Purpose**: the building blocks every story uses: the read tree as a JSON value, the walk of the model,
the public report types, the warning change, the messages, the cache of the validation models.

**Checkpoint**: no load behaviour changes yet; every class is unit-tested.

- [x] T001 Create branch `feature/002-config-validation-1` (base: see Conventions) and record the baseline:
  `./gradlew build` exits with code 0 on the untouched tree and
  `grep -n "generateSchema" modules/core/src/main/java/re/neotamia/config/NTConfig.java` shows the method of
  B. **Done when**: both are observed.
- [x] T002 [P] Create the test models and fixtures. `ValidationTestModels.kt` (every property of every
  model has a valid default, so Kotlin generates a no-argument constructor and the first use of R15
  passes): `Server(host: String = "localhost", port: Int = 25565)`, `Root(servers: List<Server>,
  difficulty: Difficulty enum EASY/NORMAL/HARD, port: Int, ratio: Int,
  big: BigInteger, precise: Double, small: Float, day: LocalDate, path: Path, uri: URI,
  url: URL = URL("https://example.com"),
  names: Map<String, String>, version field)`, `NullableModel` (a JSpecify `@Nullable Integer`, an
  `Integer` with a null default, an `Integer` with default 25565), `AdaptedModel` (two fields of a type with
  a test adapter that refuses `"bad"`), `AssertedModel` (two `String` fields with
  `@SerdeAssert(CUSTOM, customCheck = "notBlank")` (Kotlin form), a check refusing a blank text, and the defaults
  `"a"` and `"b"`, valid in both phases; a `CUSTOM` assertion, never exported to the schema, R25, so the
  backstop and the scratch cases of T026 and T032 stay the same once T045 exports `NOT_EMPTY`), `BadDefaultModel`
  (`site: URL = URL("https://example.com/a b")`: an address with a space, which B's `uri` format refuses, B
  leaving the `default` out with a `DEFAULT_REFUSED` warning; not a null list item, which B makes nullable
  when the written default holds one, B R8), a
  `Saveable` root, a `LegacyV1` / `CurrentV2` pair with one renamed key and its migration step, `InheritedModel` (a model extending a base class
  that declares `host`), `SchemaOwnerModel` (a
  root `String` field with `@SerdeKey("\$schema")`, the `$` escaped in the Kotlin string, B R16). Fixtures
  under `modules/core/src/test/resources/validation/`: `valid.yml` (every key of `Root`, valid),
  `three-errors.yml` (every key of `Root`, with `servers[2].port: "abc"`, `difficulty: easy`,
  `port: 3000000000`), `lenient.yml` (every key of `Root`, valid, plus `prot: 25565` and with
  `ratio: 2.0`), `typo.yml` (`valid.yml` with `port` renamed `prot`), `missing.yml` (`valid.yml` without
  `port`, without the section of `names`, and with a server item without `port`), `conversions.yml`,
  `explicit-null.yml` (every key of `NullableModel`, the one with default 25565 written `port:`), and the
  JSON and TOML twins of `valid` and `three-errors`; `ItemWithoutDefault` (a list of a record item type)
  for the `missing-key` case. **Done when**: `./gradlew :modules:core:compileTestKotlin` exits 0.
  **Commit**: `test(core): add the models and fixtures of the validation`.
- [x] T003 Write `modules/core/src/test/kotlin/re/neotamia/config/ReadTreeValuesTest.kt` (R5): a parsed YAML
  tree becomes a `LinkedHashMap` in file order (nested too), lists stay lists, `NullObject` and `null`
  become `null`, `25565.0` stays a `Double`, a YAML `BigInteger` stays one, a `Character` becomes a
  one-character text, the TOML native `LocalDate`, `LocalTime`, `LocalDateTime`, `OffsetDateTime` become
  ISO texts with seconds (`12:00:00` read as `LocalTime.of(12, 0)` gives `"12:00:00"`; TOML 1.0 refuses
  `12:00` without seconds), another object is kept
  as is. **Expected red**: does not compile (`ReadTreeValues` absent).
- [x] T004 Create `modules/core/src/main/java/re/neotamia/config/ReadTreeValues.java` (package-private,
  `static Object toJson(Object read)`). **Done when**:
  `./gradlew :modules:core:test --tests 'ReadTreeValuesTest'`.
  **Commit (T003, T004)**: `feat(core): turn a read tree into a JSON value`.
- [x] T005 Write `modules/core/src/test/kotlin/re/neotamia/config/ModelValueWalkerTest.kt` (R7,
  data-model.md `Visited value.path`, `Visited value.field`, `Visited value.declared type`): on `Root`, the
  visited paths include `$.servers[2].port` with field `Server.port` and type `int`, `$.names.a` with the
  map value type, the version key; the fields of a superclass are visited after those of the class
  (`InheritedModel` of T002); an absent key is not visited; keys follow the naming strategy of the
  format (`setNamingStrategy(YamlFormat::class.java, KEBAB_CASE)`); a record model is walked by its
  components; and every path visited on the rendered default tree of every model of T002 is described by
  the schema of `generateSchema` (`SchemaTestAccess` `describes`). **Expected red**: does not compile.
- [x] T006 Create `modules/core/src/main/java/re/neotamia/config/ModelValueWalker.java` (keys through
  `ConfigKeys`, type resolution as B's generator). **Done when**:
  `./gradlew :modules:core:test --tests 'ModelValueWalkerTest'`.
  **Commit (T005, T006)**: `feat(core): pair the read values with the fields of the model`.
- [x] T007 Write `modules/core/src/test/kotlin/re/neotamia/config/validation/NTConfigCategoriesTest.kt`
  (data-model.md `NTConfigCategories` table): the codes and default severities of the first four (T023
  adds `DEFAULT_FILLED` and its case); `Category.of` of the
  same code equals the constant. **Expected red**: does not compile.
- [x] T008 Create `modules/core/src/main/java/re/neotamia/config/NTConfigCategories.java` (contract
  java-api). **Done when**: `./gradlew :modules:core:test --tests 'NTConfigCategoriesTest'`.
  **Commit (T007, T008)**: `feat(core): add the ntconfig categories of the report`.
- [x] T009 Write `modules/core/src/test/kotlin/re/neotamia/config/validation/NTConfigValidationExceptionTest.kt`
  (data-model.md `NTConfigValidationException.message`, `.file`, `.report`, `.operation`): it is an
  `NTConfigException`; `file()`, `report()` and `operation()` return what was given; the message is the
  header line of its operation (`LOAD`, `SAVE`) with the file and the number of errors, LF, then
  `report.format()`. **Expected red**: does not compile.
- [x] T010 Create `modules/core/src/main/java/re/neotamia/config/NTConfigValidationException.java`.
  **Done when**: `./gradlew :modules:core:test --tests 'NTConfigValidationExceptionTest'`.
  **Commit (T009, T010)**: `feat(core): carry the report in a validation exception`.
- [x] T011 Write `modules/core/src/test/kotlin/re/neotamia/config/validation/NTConfigWarningReportTest.kt`
  (data-model.md `NTConfigWarning.report`, `NTConfigWarning.kind`): a warning built with a null report has
  `ValidationReport.empty()`; `Kind.VALIDATION` exists; a `VALIDATION` warning keeps its report.
  **Expected red**: does not compile (no `report` component).
- [x] T012 Add the `report` component and `Kind.VALIDATION` to
  `modules/core/src/main/java/re/neotamia/config/NTConfigWarning.java` (contract java-api), and pass
  `ValidationReport.empty()` at the four existing `new NTConfigWarning(` call sites of `NTConfig.java` and
  the migration manager, and in the tests that build one. **Done when**:
  `./gradlew :modules:core:test --tests 'NTConfigWarningReportTest'` and `./gradlew test`.
  **Commit (T011, T012)**: `feat(core)!: give the warnings a validation report`.
- [x] T013 Write `modules/core/src/test/kotlin/re/neotamia/config/ReportMessagesTest.kt` (R19, contract
  report "Messages NTConfig rewrites"): a `missing-value` anomaly gets the hint, with path, category,
  severity, expected and found unchanged; a `wrong-type` anomaly expected `boolean` found `"Yes"` gets the
  YAML 1.2 hint; found `"maybe"` keeps its message; the typo link (R19): an `unknown-key` `prot` and a
  `ntconfig:default-filled` `port` in the same section, `port` being the closest declared key of the
  section under NTSchema's condition, each get the other named (`did you mean "port"? "port" took its
  default value 25565`; `"prot" may be a typo of it`); `x` and a filled `y` are not linked (distance not
  smaller than the longer key); `timeout`, `mode` and `motd` are not linked to a filled `port` (distance
  above two), `PORT` is (case-folded); `prot` is not linked to a filled `post` when the present key `port` is
  closer or first in the model; an absent key of another section is not linked; other
  categories are unchanged. **Expected red**: does not compile.
- [x] T014 Create `modules/core/src/main/java/re/neotamia/config/ReportMessages.java`. **Done when**:
  `./gradlew :modules:core:test --tests 'ReportMessagesTest'`.
  **Commit (T013, T014)**: `feat(core): add hints to the messages of the report`.
- [x] T015 Write `modules/core/src/test/kotlin/re/neotamia/config/ValidationModelsTest.kt` (R14, R15,
  data-model.md `Validation model.schema`, `.normal`, `.strict`): two gets of (`Root`, YAML) return the same
  entry; (`Root`, JSON) another; each of `registerTypeAdapter`, both `setNamingStrategy`,
  `clearNamingStrategy`, both `registerFormat` makes the next get build a new entry; `normal` reports an
  unknown key as WARNING, `strict` as ERROR; the first get of `BadDefaultModel` builds an entry and throws
  nothing (its refused address is not a first-use error, R15: a file that gives `site` loads; T022 checks
  that a file without it reports `invalid-format` at `$.site` with the hint `(from the defaults of
  BadDefaultModel)`).
  **Expected red**: does not compile.
- [x] T016 Create `modules/core/src/main/java/re/neotamia/config/ValidationModels.java` (data-model.md
  `Validation model.plan`, filled with the fields, keys and probe kinds of `ModelValueWalker`; per instance,
  `ConcurrentHashMap` keyed by model class and format class, plus the validating signature of R14 from
  T023; no check of the default values, R15) and call its `clear()` from the six `NTConfig`
  mutators. **Done when**: `./gradlew :modules:core:test --tests 'ValidationModelsTest'`.
  **Commit (T015, T016)**: `feat(core): cache the validation model of a configuration class`.
- [x] T017 Gate of phase 1 (see Conventions).

---

## Phase 2 (PR `feature/002-config-validation-2`): US1 and US2, the complete report and its receiver (P1)

**Goal**: every load validates before deserializing and fails with every error; warnings reach the
receiver once per load.

**Independent Test**: load `three-errors.yml`: one `NTConfigValidationException` with three errors at their
paths; load `lenient.yml` with a receiver: exactly two warnings in one `VALIDATION` warning.

- [x] T018 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/validation/LoadReportTest.kt` (US1
  scenarios 1 to 5 and 7, SC-001, data-model.md "Pipeline of a load"), in YAML, JSON and TOML
  (`three-errors.*`): `load(path, Root::class.java)` throws `NTConfigValidationException` whose `errors()`
  are exactly `$.servers[2].port` `wrong-type` (expected `integer`, found `"abc"`), `$.difficulty`
  `not-in-enum` (expected lists `"EASY"`, `"NORMAL"`, `"HARD"`, message contains `"EASY"`, the case
  suggestion), `$.port` `out-of-range` (expected the
  bounds of `int`); `load(path, instance)` leaves every field of the instance at its default;
  `valid.*` loads, and `validate` would be empty (asserted in T032). **Expected red**: the load throws the
  night-config `NTConfigException` of the first error, not an `NTConfigValidationException`.
- [x] T019 [US1] Create `modules/core/src/main/java/re/neotamia/config/ConfigValidation.java` (R2: model
  from `ValidationModels`, `ReadTreeValues`, the validator of the mode, merge) and call it in
  `NTConfig.load(Path, T, Strictness)` and `load(FileConfig, Class, Strictness)` before `loadFromConfig`,
  for a model that is not a `Saveable` root (R18); the other `load` overloads delegate to these two. The
  unknown keys of the load are still reported by `reportUnknownKeysOnLoad` in this task (T021 switches).
  Existing strict-load tests that assert the old message of `strictUnknownKeysOnLoadMessage` assert the
  report instead (`unknown-key` errors). **Done when**: `./gradlew :modules:core:test --tests
  'LoadReportTest'` and `./gradlew test`. **Commit (T018, T019)**: `feat(core): validate the file before
  loading it and report every error`.
- [x] T020 [US2] Write `modules/core/src/test/kotlin/re/neotamia/config/validation/ValidationWarningTest.kt`
  (US2 scenarios 1 to 4, FR-020 to FR-022, data-model.md `NTConfigWarning.kind`, `.unknownKeys`,
  `.removing`, `.backupPath`): loading `lenient.yml` with a recording handler gives exactly one warning,
  kind `VALIDATION`, the file, a report with exactly `$.prot` `unknown-key` and `$.ratio`
  `decimal-for-integer` (both WARNING), `unknownKeys == ["$.prot"]`, `removing` false, no backup, and no
  `UNKNOWN_KEYS` warning; `valid.yml` gives no warning; a handler that throws does not fail the load. And
  `modules/core/src/test/kotlin/re/neotamia/config/WarningsLogLinesTest.kt` (same package as `Warnings`):
  the package-private `Warnings.logLines(warning)` of a `VALIDATION` warning gives one line per anomaly,
  `"<file>: <line of format()>"`, and one line for the other kinds. **Expected red**: the
  handler receives one `UNKNOWN_KEYS` warning and nothing for `ratio`.
- [x] T021 [US2] Deliver the warnings of the report once per load as `Kind.VALIDATION` from
  `ConfigValidation`; remove the load-side `reportUnknownKeysOnLoad` (the save keeps
  `UnknownKeyDetector`, R10); fill `MigrationResult.unknownKeys()` from the `unknown-key` paths (moved to
  T031: `migrateAndLoad` is validated only there, so until then its no-write path still reports
  `UNKNOWN_KEYS`); log a
  `VALIDATION` warning as one record per anomaly in `Warnings.java` (`logLines`); update the load
  expectations of the existing tests (`YamlLoadUnknownKeysTest`, `YamlStrictnessTest`,
  `JsonUnknownKeysTest` and the core tests that expect `UNKNOWN_KEYS` on a load) to `VALIDATION`; drop the
  scratch instance of the strict `load(Path, T, Strictness)`, now useless since a refused load deserializes
  nothing.
  **Done when**: `./gradlew :modules:core:test --tests 'ValidationWarningTest' --tests
  'WarningsLogLinesTest'` and `./gradlew test`. **Commit (T020, T021)**: `feat(core)!: send the warnings of
  a load to the receiver as one report`.
- [x] T022 [US2] Write `modules/core/src/test/kotlin/re/neotamia/config/validation/DefaultFillTest.kt`
  (FR-009, US2 scenario 5, R27, data-model.md "Rules" 4): loading `missing.yml` as `Root`, in normal and in
  strict mode, succeeds; `port` has its default value, the section of `names` its default, the item server
  its default `port`; the `VALIDATION` warning holds exactly three `ntconfig:default-filled` warnings at
  `$.port`, `$.names`, `$.servers[1].port`, whose messages contain the default value; the bytes of the file
  are unchanged; `load(fileConfig, Root::class.java)` leaves the caller's `FileConfig` without `port`;
  `typo.yml` gives one `unknown-key` (`$.prot`, suggesting `"port"`) and one `ntconfig:default-filled`
  (`$.port`) in the same warning; a list item of `ItemWithoutDefault` without a key gives one `missing-key`
  error at its path; an explicit null is not filled (`explicit-null.yml` still gives `missing-value`);
  (the same file through `validate` is checked in T032, which adds `validate`); `load(path, instance)` with an instance whose
  `port` is 1234 fills `port` with 1234 (the instance of this call), and a second call with another
  instance fills with that one's value (R27 fill source); a plain `load` of a path that does not exist
  throws `NTConfigException` naming the path and creates no file; an existing **zero-byte** file loads
  `Root`, in YAML, JSON and TOML (the core test registers its JSON leg with
  `JsonFormat.emptyTolerantInstance()`, the instance `JsonModule` registers after T023, since a core test
  registers its formats itself), with every default and one `ntconfig:default-filled` warning per root key
  (the version with `defaultVersion()`), and stays empty on disk; a JSON file holding only a newline or
  spaces is still a parse error (the empty-tolerant parser accepts zero bytes only), an `NTConfigException`
  with nothing written (and
  `modules/json/src/test/kotlin/re/neotamia/config/json/test/JsonEmptyFileTest.kt`: after
  `JsonModule.register`, an empty `.json` file loads with every default, and a save of the model writes the
  same text as `JsonFormat.fancyInstance()` writes for it); a file without the version key, on a plain load
  of a model whose `@ConfigVersion(defaultVersion = "1")` field is at version 3, loads with the version 1
  and one `ntconfig:default-filled` warning at the version key, never the current version 3; a kebab-case
  file that holds `configVersion: 3` under the raw field name (a legacy variant) loads, on a plain load,
  with version 3, no `ntconfig:default-filled` for the version and no `unknown-key` for the variant, and
  its next save writes `config-version: 3` and drops the variant with no warning and no backup; two
  variants with different versions throw the `NTConfigException` of the migrating calls; a field skipped on save when empty (`@SerdeSkip(IS_EMPTY)`
  with an empty default), absent from the file, gives no warning and its implied value; a present section
  whose default is null gets its missing child keys from a fresh instance of its class; a live instance
  holding a value that fails a write `CUSTOM` assertion loads a file that gives every key, since nothing of
  the source is read then (R27 lazy fill source; the constraint case of phase 4 is in T048); two instances of a class without a public no-argument constructor, one with a null `motd` and
  one with `motd = "x"`, give each its own validation model: an explicit `motd: null` is accepted with the
  first and a `missing-value` with the second (R14 validating signature); a class without a public
  no-argument constructor whose instance fails a write `CUSTOM` assertion and holds a `names` list with a
  null item loads, at its first use, a file that gives every key (R15 never checks the values of an
  instance the caller passes), and a file without `names` gets the list filled and reported
  (`missing-value` at `$.names[1]`, hint `(from the given instance)`); a second instance of that class with
  the same validating signature but a valid `names`, loaded after it, fills that key with no anomaly
  (nothing of the first instance is kept); a root model with `@SerdeAssert(NOT_EMPTY) name = ""`
  (a public no-argument constructor) loads a file that gives `name` (the file without it is reported
  through the backstop: T026); `BadDefaultModel` with a file without `site` reports `invalid-format` at
  `$.site` with the hint `(from the defaults of BadDefaultModel)` (and no "remove the key" hint: the file
  does not hold the value), and with a file that gives a valid `site` loads. **Expected red**:
  the load fails with "Missing configuration entry" at the first absent key.
- [x] T023 [US2] Create `modules/core/src/main/java/re/neotamia/config/DefaultFiller.java` (a copy of the
  tree; the values of the absent keys read lazily from the fill source of the call, field by field, or
  from fresh instances of section classes; the version key filled from the template on a migrating call,
  and on a plain load from a legacy key variant the tree holds (`VersionUtils.extractVersion`, moved to the
  right key, the variant removed from the copy, not reported) else from `@ConfigVersion.defaultVersion()`;
  the keys NTConfig never writes left out, R27), the existence check of a plain `load` and of `validate`
  (a missing file throws `NTConfigException` before any `FileConfig` is built, so nothing is created, R27;
  after the first-use checks of R15, so a refused model gives its own error first), and in
  `modules/json/src/main/java/re/neotamia/config/json/JsonModule.java` the registration of
  `JsonFormat.emptyTolerantInstance()` instead of `fancyInstance()`, kept in one static field of
  `JsonModule` (the method returns a new object per call, and a second instance would add a second entry
  to `FormatRegistry`; the same `FancyJsonWriter`, a parser that accepts zero-byte input; the existing JSON
  tests that compare the format instance updated),
  and the validating signature of R14 in the cache key of `ValidationModels.java` for classes without a
  public no-argument constructor, and run it in `ConfigValidation.java` before the validation, deserializing the filled copy
  with the serde context of the format; apply `ReportMessages.withSources` to the merged report (the
  `(from ...)` hints, which only the fill gives; the full `ReportMessages.rewrite` is T029); add
  `DEFAULT_FILLED` to `NTConfigCategories.java`. **Done when**:
  `./gradlew :modules:core:test --tests 'DefaultFillTest' --tests 'NTConfigCategoriesTest'`,
  `./gradlew :modules:json:test --tests 'JsonEmptyFileTest'` and `./gradlew test`. **Commit (T022, T023)**: `feat(core)!: fill the absent keys with their default value
  and warn`.
- [x] T024 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/validation/ImplicitConversionTest.kt`
  (FR-010, FR-011, FR-014, R8, R20, data-model.md `Probe kind`, contract report rows): `ratio: 2.0` gives
  `decimal-for-integer` WARNING and loads `2`; `precise: 9007199254740993` gives
  `ntconfig:precision-loss` WARNING and loads; in YAML, `precise: 9223372036854775808` (2^63),
  `precise: 18446744073709551617` and `precise: 1` followed by 400 zeros (integers beyond a signed 64-bit
  integer, read as `BigInteger`) each give one `ntconfig:precision-loss` ERROR in both modes at
  `$.precise`, `found` the value as NTSchema renders it (`<integer of 1329 bits>` for the last), never a `NumberFormatException` nor a raw exception (the fork has no conversion for
  them, R8; the test asserts category, severity, path and `found`, not the message); in JSON and TOML,
  `precise: 18446744073709551617` loads `1.0` with no anomaly, in a test named
  `jsonAndTomlWrapHugeIntegersKnownNightConfigGap` (the known parser gap of R8, plan open point 6, pinned so
  a fix of night-config shows); `small: 16777217` (a primitive `float`, which the fork rounds silently)
  gives `ntconfig:precision-loss` WARNING and loads `16777216`, the same value for a boxed `Float?` field
  gives `ntconfig:precision-loss` ERROR (the fork refuses it), and `small: 0.1` gives ERROR (R8, measured on
  night-config 3.12.0);
  `precise: .nan`, `precise: .inf` and `small: .inf` load with no anomaly, `small: .nan` gives `wrong-type`
  (the fork refuses a `NaN` for a `float`, R5), never `ntconfig:precision-loss`;
  `big: "123456789012345678901234567890"` and `big: 12` give no anomaly; `big: "abc"` gives
  `no-alternative-matches`; `day: "2026-13-01"` gives `invalid-format`; `path: "a\u0000b"`
  (a NUL the platform refuses, `InvalidPathException` from `Paths.get`) gives `invalid-format` expected
  `Path text`, never a bare exception; a `URI` field holding `"a b"` gives `invalid-format` expected
  `URI text` (B writes `URI` as a plain string); `url: "https://example.com/a b"` gives `invalid-format` from
  the type schema (B's `uri` format) and no probe anomaly; `url: "foo:bar"` (an absolute URI with a
  protocol `java.net.URL` does not know) gives `invalid-format` expected `URL text` from the probe; `precise: .nan` and `.inf` (YAML) load with no anomaly,
  while `.nan` for `port` (an `int`) is `wrong-type`; for `TemporalModel` (`moment: OffsetDateTime`, defined in this test,
  not in `Root`), a YAML text `moment: "2026-12-30T10:00:00Z"` gives one `ntconfig:deserialization` naming
  the missing type adapter (the fork reads no `OffsetDateTime` from a text, R8), and a TOML native
  date-time for `moment` loads; a TOML native date for `day` gives no anomaly. **Expected red**: no
  `ntconfig:precision-loss` anomaly, and `path`/`small`/`moment` fail through night-config or escape as raw
  exceptions.
- [x] T025 [US1] Create `modules/core/src/main/java/re/neotamia/config/ValueChecks.java` (precision loss and
  the `FLOATING`, `TEXT_TYPE` and `UNREADABLE_TEXT` probes through `SerdeContext.deserialize(Object, Type)`,
  catching every exception of the conversion, only on values with no conversion error at or above their
  path, R8) and run it from `ConfigValidation`. **Done when**:
  `./gradlew :modules:core:test --tests 'ImplicitConversionTest'`. **Commit (T024, T025)**:
  `feat(core): report the implicit conversions of a load`.
- [x] T026 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/validation/AdapterAndBackstopTest.kt`
  (R4, R8, edge case "fields converted by an adapter"): `AdaptedModel` with both fields `"bad"` gives two
  `ntconfig:adapter` errors at their paths with the message of the adapter, whose test adapter throws an
  `IllegalArgumentException` (a raw exception of a standalone conversion, caught by the probe, R8); `AssertedModel` with both fields
  empty fails with `NTConfigValidationException` holding one `ntconfig:assertion` anomaly at the path of
  the first field (interim state, R9; T048 changes it); a test deserializer registered for a type that
  always throws gives `ntconfig:deserialization` at the mapped key path (a model with a kebab-case
  strategy gives `$.server-list` for a failure in the field chain `serverList.port` of the second item, the
  index lost, R4), and `$` for a chain that cannot be mapped; a `ValueDeserializerProvider` whose
  `provide` throws a raw `IllegalStateException` (it runs outside the `try` of the field loop) gives,
  provided that its field is of a test type no standard provider claims (with a `String` field the
  standard provider wins and the throwing one is never called) and that the file holds a section for it
  (a text would be reported first by the `UNREADABLE_TEXT` probe of R8 at `$.<key>`), for a
  root field, one `ntconfig:deserialization` at `$` with the hint of R4, and, for a field of a nested
  section, one at the mapped path of that section (`$.section`, the outer loop wraps it); a
  `ValueDeserializer` whose `deserialize` throws is wrapped by the field loop and gives its anomaly at the
  mapped key path (`$.<key>`, R4); no test sees a bare `SerdeException`, a raw runtime exception or a plain
  `NTConfigException`; a root model with `@SerdeAssert(NOT_EMPTY) name = ""` (the model of T022) and a file
  without `name` reports one `ntconfig:assertion` at `$.name` through the backstop with the hint
  `(from the defaults of <class>)` (moved from T022, which has no backstop yet). **Expected red**: the
  adapter error is a plain `NTConfigException` of the first field.
- [x] T027 [US1] Add the `ADAPTER` probe to `ValueChecks.java` and create
  `modules/core/src/main/java/re/neotamia/config/DeserializationBackstop.java` (the Java field chain of the
  exception, as `SerdeErrorFormatter` reads it, mapped to keys through `ModelValueWalker`, R4), with a
  `catch (Exception)` (an `Error` propagates, R4), wrapping the `deserializeFields` call of `loadFromConfig` and
  `loadFromMergedConfig` in the validated load paths.
  **Done when**: `./gradlew :modules:core:test --tests 'AdapterAndBackstopTest'`. **Commit (T026,
  T027)**: `feat(core): report adapter errors and a refused deserialization at their path`.
- [x] T028 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/validation/ExplicitNullTest.kt` (R21,
  edge case, SC-004 exception; after the review of phase 2, `LoadsTodayTest` also carries the `NULLABLE`
  override of R28 brought forward from T045 for a read-phase `@SerdeDefault(whenValue = IS_NULL)` and a
  `@SerdeSkipDeserializingIf(IS_NULL)`, whose explicit null loads, primitives included; and, after the
  re-check of phase 2, `ReadReplacedTest` carries the permissive validation schema of R28: a field
  night-config may replace or ignore on read (a read skip other than `IS_MISSING`, a conditional
  `@SerdeSkip`, a read default other than `IS_MISSING`) is never type-checked, probed or filled inside):
  `explicit-null.yml` on `NullableModel` gives one `missing-value` error at
  `$.port` whose message contains `remove the key to use the default value`; a JSON `null` for an `int`
  gives `missing-value`; null for the `@Nullable` field and for the null-default field gives no anomaly;
  the absence of `port` gives one `ntconfig:default-filled` warning and no error; `valid.yml`, `lenient.yml` and `conversions.yml` (files the previous
  version loads) load in normal mode (SC-004). **Expected red**: the message has no hint (`ReportMessages` is not
  in the pipeline: T023 applies only `ReportMessages.withSources`).
- [x] T029 [US1] Apply `ReportMessages.rewrite` (the `missing-value` and YAML hints, the typo link) to the
  merged report in `ConfigValidation.java`, instead of `withSources`. **Done when**:
  `./gradlew :modules:core:test --tests 'ExplicitNullTest' --tests 'LoadReportTest'`. **Commit (T028,
  T029)**: `feat(core): tell how to fix a null value`.
- [x] T030 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/validation/MigrationValidationTest.kt`
  (FR-006, US1 scenario 8, R13): a `LegacyV1` file migrated by `migrateAndLoad` to `CurrentV2` gives no
  `unknown-key` for the renamed key; a V1 file with a wrong type in a key the migration keeps fails with
  `NTConfigValidationException` at the path of V2, and the bytes of the file are unchanged afterwards; a
  key that neither the V1 file nor the migration provides is filled from `currentTemplate` and warned once;
  a file already at the current version that lacks a key is rewritten by `migrateAndLoad` with
  `MERGE_MISSING_ONLY` (`wasWritten()` true, the file holds the value of the template), and a second
  `migrateAndLoad` of it gives no `ntconfig:default-filled` (the merge runs on the unfilled tree, R13);
  an unversioned file is migrated from its `defaultVersion` and its version key filled from the template;
  an unversioned file whose `defaultVersion` equals the current version (returned unchanged by
  `migrateRaw`) loads, its version key filled, with no `missing-key` and no `ntconfig:deserialization`
  (phase 4 checks it again with the evaluation, T048):
  with a template whose `port` is 1234 (not the class default 25565) the loaded object holds 1234, the
  warning says 1234, and with `MERGE_MISSING_ONLY` the saved file holds `port: 1234`; with
  `MergeStrategy.OVERRIDE` a V1 file with a wrong type is not refused (not loaded, replaced by the template
  after a backup, no `VALIDATION` warning); a night-config error of the merged load is reported by the
  backstop like the others; a migration that saves a file with an unknown key delivers both a `VALIDATION`
  warning (the load found it) and an `UNKNOWN_KEYS` warning (the save removes it after a backup), for the
  same key, as R10 states;
  `loadAndUpdate` behaves the same; a migration with warnings only delivers one `VALIDATION` warning and
  saves as before. **Expected red**: the migrated file with an error is rewritten, or fails with the
  first exception.
- [x] T031 [US1] Fill (T023) and validate the migrated tree in `NTConfig.migrateAndLoad` (private overload)
  after `migrateRaw` and `moveLegacyVersion`, before the merge, throwing before any save, except with
  `MergeStrategy.OVERRIDE` (R13); fill `MigrationResult.unknownKeys()` from the `unknown-key` paths of the
  report (moved from T021) and drop the load-side `reportUnknownKeysOnLoad`; wrap `loadFromMergedConfig` in
  the backstop (T027). **Done when**:
  `./gradlew :modules:core:test --tests 'MigrationValidationTest'` and `./gradlew test`.
  **Commit (T030, T031)**: `feat(core): validate the migrated content and write nothing when it fails`.
- [x] T032 [US1] Write `modules/core/src/test/kotlin/re/neotamia/config/validation/ValidateApiTest.kt`
  (FR-001, contract java-api `validate`, R18): `validate(valid.yml, Root)` is empty and successful;
  `validate(three-errors.yml, Root)` has the three errors of T018 and throws nothing; no warning is
  delivered; the file is unchanged; a missing file throws `NTConfigException` and is still absent
  afterwards (`validate` creates no file); `Strictness.STRICT` makes
  `lenient.yml` unsuccessful; a `Saveable` root gives an empty report, also one without a public
  no-argument constructor; `validate(missing.yml, Root)` fills `port` with the class default while
  `validate(missing.yml, rootWithPort1234)` fills it with 1234 and leaves `rootWithPort1234` unchanged;
  `validate(missing.yml, Root)` holds the three `ntconfig:default-filled` warnings of T022;
  `validate(path, NoDefaultCtorModel::class.java)` throws `NTConfigException` naming `validate(Path, T)`,
  and `validate(path, NoDefaultCtorModel(...))` validates, with one `ntconfig:deserialization` warning at
  `$` saying its conversion is not checked; a model whose no-argument constructor throws (a singleton
  refusing a second instance) and one whose no-argument constructor is private give the same warning,
  never an exception; `validate(path, Rec::class.java)` of a public record root throws the
  `NTConfigException` of R27 first (fill source), and `validate(path, recordInstance)` reports one
  `ntconfig:deserialization` ERROR at `$` ("no load can fill a record root"), in both modes; for a test
  model **without assertions or constraints**, a root type adapter and a general
  `ValueDeserializerProvider` registered for the model type are never called by the scratch conversion
  of `validate` (it runs `deserializeFields`, as a load, R11; the evaluation of phase 4 is the case of
  T048); the scratch conversion of `validate` (R11) reports what only a
  load meets: with the test deserializer of T026 that always throws, `validate` gives the same
  `ntconfig:deserialization` as the load, and on `AssertedModel` with an empty field (phases 2 and 3,
  before the evaluation) it gives the first failed assertion as `ntconfig:assertion` through the backstop,
  as the load does (the null-into-primitive case needs the `NULLABLE` override of phase 4 and is in T048).
  **Expected red**: does not compile (`validate` absent).
- [x] T033 [US1] Add `validate(Path, Class)`, `validate(Path, T)` and their `Strictness` overloads to
  `NTConfig.java` (Javadoc and order of checks of the contract; when the report holds no error,
  `deserializeFields` of the filled tree into a scratch built by `getDeclaredConstructor().newInstance()`
  without `setAccessible`, with the backstop; every failure to build the scratch caught into the warning,
  never thrown, `NTConfig.newInstance` not reused; the record-root error, R11). **Done when**: `./gradlew :modules:core:test --tests 'ValidateApiTest'`.
  **Commit (T032, T033)**: `feat(core): validate a file without loading it`.
- [x] T034 Gate of phase 2 (see Conventions). In the PR description, state the interim assertion behaviour
  (R9, plan open point 2).

---

## Phase 3 (PR `feature/002-config-validation-3`): US4, strict mode (P2)

**Goal**: strict mode turns the warnings of questionable content (unknown keys, implicit conversions) into
errors, globally or per call; `ntconfig:default-filled` stays a warning (R27).

**Independent Test**: `lenient.yml` loads with two warnings in normal mode and fails with two errors in
strict mode.

- [x] T035 [US4] Write `modules/core/src/test/kotlin/re/neotamia/config/validation/StrictValidationTest.kt`
  (US4 scenarios 2 to 4 and 6, FR-040, FR-041, FR-043, R12, contract report "Strict" column):
  `setStrictMode(true)` and `lenient.yml` plus `precise: 9007199254740993` fail with three errors
  (`unknown-key`, `decimal-for-integer`, `ntconfig:precision-loss`), nothing written, the instance
  untouched; the same instance with `Strictness.LENIENT` loads with three warnings; a non-strict instance
  with `Strictness.STRICT` fails; `validate` follows the same rules; an unknown key `nmae` in the second
  server is at `$.servers[1].nmae` and its message contains `"host"` or the closest known key; `prot`
  suggests `"port"`. **Expected red**: in strict mode `decimal-for-integer` and `ntconfig:precision-loss`
  stay warnings and the load succeeds.
- [x] T036 [US4] Set the strict options (`decimal-for-integer -> ERROR`) in `ValidationModels.java` and
  apply `withSeverity(NTConfigCategories.PRECISION_LOSS, ERROR)` to the merged report in strict mode in
  `ConfigValidation.java`; extend the Javadoc of `Strictness.java` and `NTConfig.setStrictMode` (contract
  java-api "Strictness"). **Done when**: `./gradlew :modules:core:test --tests 'StrictValidationTest'`.
  **Commit (T035, T036)**: `feat(core): make the implicit conversions errors in strict mode`.
- [x] T037 [US4] Write `modules/core/src/test/kotlin/re/neotamia/config/UnknownKeysDifferentialTest.kt` (R10,
  FR-042, US4 scenarios 1 and 5; accepted exception to principle V, plan Complexity Tracking: no red): for
  every model of T002 and a file with unknown keys at the root, in a section, in a list item and in a map
  of sections, the `unknown-key` paths of `validate` equal `UnknownKeyDetector.findUnknownPaths` on the
  same tree, including a JSON file with a root `$schema` for a model that does not declare it (neither
  reports it), a file holding its version under a legacy key variant (neither reports the variant,
  R27), and for `SchemaOwnerModel` of T002 (a root field with `@SerdeKey("\$schema")`: neither reports
  it, and a number there is `wrong-type` in the report, B R16); a normal load then a save of that file gives one `VALIDATION` warning, then one
  `UNKNOWN_KEYS` warning with `removing` true and a backup that holds the original bytes; a strict save
  writes nothing. **Done when**: `./gradlew :modules:core:test --tests 'UnknownKeysDifferentialTest'`
  passes on first run. **Commit**: `test(core): pin that the report and the save agree on unknown keys`.
- [x] T038 Gate of phase 3 (see Conventions).

---

## Phase 4 (PR `feature/002-config-validation-4`): US3, constraints read from night-config (P2)

**Goal**: the constraints declared with night-config 004 are in the schema and in the report, from one
declaration; every failed assertion is reported; a save of an invalid object reports every violation and
writes nothing.

**Independent Test**: `port` annotated `@SerdeMin(1) @SerdeMax(65535)`: `70000` gives `out-of-range` in the
report and `"minimum": 1, "maximum": 65535` in the schema.

**Prerequisite**: night-config specs 003 and 004 released in one fork version (R3).

- [ ] T039 [US3] Check R3 against the released night-config 004 (accepted exception, plan Complexity
  Tracking): for each row of the "What C uses" table of R3, record in the PR description "as in R3" or the
  difference and its consequence (R3 is written against the reviewed evaluator of 004 at dfca1ec4); when a
  difference changes a task of this phase, update `research.md` R3 and the task in the same commit. Check that `SerdeConstraints.evaluator(SerdeContext)` is present for the
  serde context NTConfig builds (default engine with its key description); if it is empty, stop and bring
  FR-005 to the user. Confirm also that `evaluateWrite` writes through
  `ConfigSerializer.serializeFields(source, destination)` and looks up no value serializer for the root
  (R9; otherwise the root-adapter skip applies to the write too). **Done when**: the PR description holds
  the table and
  `curl -sfI https://repo.neotamia.re/releases/re/neotamia/night-config/core/<version>/core-<version>.pom`
  answers 200. **Commit**: `docs(specs): check the constraint contract against night-config 004`.
- [ ] T040 [US3] Write `modules/core/src/test/kotlin/re/neotamia/config/validation/ConstraintTestModels.kt`
  (every model has a valid default for every property, unless it is one of the refused models below, so
  step 2 of R15 passes at first use: `Bounded`: `@SerdeMin(1) @SerdeMax(65535) port = 25565`,
  `@SerdeDecimalMin(value = 0.0, exclusive = true) @SerdeDecimalMax(1.0) ratio: Double = 0.5`,
  `@SerdeDecimalMin(0.5) count: Int = 1`; `Texts`: `@SerdeLength(min = 1, max = 16)
  @SerdePattern("^[a-z][a-z0-9_]*$") name = "server"`, `@SerdeAllowedValues("survival", "creative") mode =
  "survival"`; `Sized`: `@SerdeSize(max = 5) servers: List<String> = listOf("a")`, `@SerdeSize(min = 1)
  names: Map<String, String> = mapOf("a" to "b")`; `BadItem`: a list of `Item` whose fresh `Item()` has
  `@SerdeAssert(NOT_EMPTY) host: String = ""` (an assertion only, so first use does not refuse it);
  `Asserted` (every default valid, R15): `@SerdeAssert(NOT_NULL) motd: String? = "hello"`,
  `@SerdeAssert(NOT_EMPTY) tags: List<String> = listOf("a")`, a `CUSTOM` check `even` on an `Int` with
  default `2`, a `CUSTOM` check that throws for a negative value with default `1`,
  `@SerdeAssert({NOT_NULL, NOT_EMPTY}) label: String? = "x"`, a nested section `inner` whose class carries
  only assertions (valid defaults); `SharedSection`: a model whose two fields hold the same section
  instance with a `@SerdeMax(10)` field; `AdaptedBounded`: a `@SerdeMin(1)` on a field of a type with a
  test adapter, and `@SerdeAssert(value = CUSTOM, customCheck = "even") count: Int = 2`; `WideNumber`: `@SerdeMin(1) @SerdeMax(65535) big: BigInteger = 1`; `ReplacedOnRead`:
  `@SerdeDefault(IS_EMPTY) @SerdeLength(min = 1) name` and `@SerdeDefault(IS_NULL) @SerdeAssert(NOT_NULL)
  motd`; `EmptySection`: `@SerdeAssert(NOT_EMPTY) inner: Inner`; `EmptyAllowed`:
  `@SerdeAllowedValues("", "a") @SerdeAssert(NOT_EMPTY) mode = "a"`; `SameField`: `@SerdeLength(max = 16) @SerdeAssert(value = CUSTOM, customCheck = "noSpace") name = "server"`;
  `SizedServers`: `@SerdeSize(max = 5) servers: List<ServerItem> = listOf(ServerItem())`, `ServerItem` with an
  adapted field (the test adapter refusing `"bad"`) and a `CUSTOM` check on `port` (valid defaults); three refused models, one rule each
  (`MinAboveMax`: `@SerdeMin(10) @SerdeMax(1)`; `UncheckablePattern`: a `@SerdePattern` of the portable
  subset that NTSchema 0.1.0 refuses, chosen by T039 from the whitelist of NTSchema 001-R8, the case dropped
  if none exists; `BadDefault`: `@SerdeMin(1) port = 0`)) and
  `modules/core/src/test/kotlin/re/neotamia/config/validation/NightConfigConstraintsSmokeTest.kt`: the serde
  context of YAML deserializing `Bounded` from a tree holding `port: 70000` and `ratio: 0` throws a
  `SerdeConstraintException` with two violations. **Expected red**: does not compile (annotations absent in
  3.12.0).
- [ ] T041 [US3] Set `nightConfig` to the released version in `gradle/libs.versions.toml`. **Done when**:
  `./gradlew :modules:core:test --tests 'NightConfigConstraintsSmokeTest'` and `./gradlew test`.
  **Commit (T040, T041)**: `build(deps): update night-config to the release of the serde constraints`.
- [ ] T042 [US3] Write `modules/core/src/test/kotlin/re/neotamia/config/DeclaredConstraintsTest.kt` (R16,
  R25, data-model.md `Declared constraint values` rows `NumericBounds`, `TextConstraints`,
  `SizeConstraints`, and data-model.md "Mapping of a night-config violation"): each field of the models of
  T040 read into its value (`ratio`: minimum 0 exclusive, maximum 1 inclusive; `count`: minimum 0.5
  inclusive; `name`: length 1 to 16 and the pattern source; `mode`: the two allowed values; `servers`: size
  max 5, no minimum; `tags`: minimum 1 from `NOT_EMPTY`; `motd`: not nullable from `NOT_NULL`); a field of
  `AdaptedBounded` gives no value and a `CONSTRAINT_NOT_EXPORTED` marker; a `ConstraintViolation` of each
  kind, an `AssertionFailure` (one anomaly per failed condition: the two conditions of
  `@SerdeAssert({NOT_NULL, NOT_EMPTY})` failing give two anomalies at one path, expected
  `@SerdeAssert(NOT_NULL)` and `@SerdeAssert(NOT_EMPTY)`), an `AssertionFailure` with an empty path (anchored
  at `$`, the message naming the class), a `ConstraintViolation` with an empty path (a section converted by an adapter of its own) anchored at `$` the same way, a `SerdeEvaluationException` (its partial evaluation mapped, its
  cause one `ntconfig:deserialization`, a `SerdeConstraintException` cause one anomaly per violation), and
  a `SerdeConstraintException` of two violations map to the anomalies of the mapping table (category, path
  `$.servers`, `expected`, `found`); for `port` at `70000` the `expected` is `>= 1 and <= 65535` and for
  `name` of 17 characters `length <= 16`, each equal to the `expected` NTSchema gives for the same value
  against the exported keywords; `big`, `ReplacedOnRead`, `EmptySection` and `AdaptedBounded` give no value
  and a `CONSTRAINT_NOT_EXPORTED` marker (R28); and a load of `AdaptedBounded` with `0`, through the seam
  of T043 returning `Optional.empty()`, gives `out-of-range` at its path from the backstop, never
  `ntconfig:deserialization`. **Expected red**: does not compile.
- [ ] T043 [US3] Create `modules/core/src/main/java/re/neotamia/config/DeclaredConstraints.java` (the only
  importer of the 004 API: reading, mapping, and later the validator and the evaluator),
  `TextConstraints.java` and `SizeConstraints.java`; wire the backstop of T027 to the mapping of
  `DeclaredConstraints`, so a `SerdeConstraintException` of a load gives one anomaly per violation with the
  category of its kind (R4); give `DeclaredConstraints` its package-private constructor taking the
  evaluator lookup (`Function<SerdeContext, Optional<SerdeEvaluator>>`, default
  `SerdeConstraints::evaluator`), the test seam T048 also uses. **Done when**:
  `./gradlew :modules:core:test --tests 'DeclaredConstraintsTest'` (its backstop load case included).
  **Commit (T042, T043)**:
  `feat(core): read the constraints declared with night-config`.
- [ ] T044 [US3] Write `modules/core/src/test/kotlin/re/neotamia/config/validation/ConstraintSchemaParityTest.kt`
  (FR-031, FR-033, SC-002, US3 scenarios 1 to 3 and 6 to 9, R16, R25, R26, data-model.md "Rules" 9 and 10):
  `generateSchema(...).toJson()` of the models of T040 holds `minimum`/`maximum` intersected with the type,
  `exclusiveMinimum: 0` for `ratio`, `minimum: 1` (no exclusive keyword) for `count`, `pattern` as declared,
  `minLength`/`maxLength`, `"enum": ["survival", "creative"]` for `mode`, `maxItems: 5`,
  `minProperties: 1`, `minItems: 1` for `tags`, `motd` not nullable; `AdaptedBounded` gets no bound and one
  `SchemaWarning` `CONSTRAINT_NOT_EXPORTED` at its path; `big: 70000` (a number) on `WideNumber` gives
  exactly one anomaly, the `no-alternative-matches` of NTSchema whose integer alternative holds the
  `out-of-range`, the evaluation's own `out-of-range` dropped (a held alternative of that category, R9);
  `WideNumber` gets `minimum: 1`/`maximum: 65535` on
  the integer member of its `anyOf`, none on the text member, one warning, and `big: "70000"` passes the
  schema and gives exactly one `out-of-range` (from the backstop through the mapping of T043 until T049,
  from the evaluation after: the test asserts the category, the path and the count only); `ReplacedOnRead` exports neither `minLength` nor the
  non-nullability; `motd` (`@SerdeDefault(IS_NULL)` with `NOT_NULL`) is nullable, `NULLABLE` winning over
  `NOT_NULL`, while `name` (`IS_EMPTY`) keeps B's nullability; it warns twice, and `name: ""` and
  `motd: null` load with the night-config defaults and no `missing-value`; a primitive field with
  `@SerdeSkipDeserializingIf(IS_EMPTY)` stays non-nullable (an explicit null is a `missing-value`), and one
  with a `CUSTOM` read skip is nullable;
  `EmptySection` exports no `minProperties`, warns, and `inner: {}` loads; `EmptyAllowed` writes
  `"enum": ["a"]`; for each constraint, a value just inside loads and
  a value just outside gives the matching category with the expected of NTSchema; a file with two bounds
  violated gives both in one `NTConfigValidationException`; a golden file
  `modules/core/src/test/resources/schema/constrained.draft-07.json` pins the schema of `Bounded`, `Texts`
  and `Sized`. **Expected red**: the schema has no declared keyword, and the load fails with the backstop
  anomalies.
- [ ] T045 [US3] Extend B's seam (plan "Changes to spec B"; the `NULLABLE` override of a read-phase
  `IS_NULL` default or skip is already in `SchemaNullability` since phase 2, T045 adds the `CUSTOM` read
  skip, `NOT_NULLABLE` and "nullable wins"): exclusive flags in
  `modules/core/src/main/java/re/neotamia/config/NumericBounds.java` (intersection and the integer rounding
  of R16), the enumeration for allowed values in `SchemaTypeShapes.java`, `NOT_NULL` in
  `SchemaNullability.java`, `Reason.CONSTRAINT_NOT_EXPORTED` in `schema/SchemaWarning.java`, register
  `DeclaredConstraints` as the second contributor of `SchemaFieldContributors.java`, and the flag "declared
  rules on/off" of the generation (plan "Changes to spec B" item 9): with "off", the declared-constraints
  contributor returns only the `NULLABLE` override (no declared constraint, no enumeration of allowed
  values, no `NOT_NULLABLE`); `ValidationModels.java` builds that type schema and its `Validator` with the
  **normal** options beside the full one (R14), so `count: 11.0` on a `@SerdeMax(10)` integer is not a
  conversion error; the public `generateSchema` always
  uses "on". **Done when**:
  `./gradlew :modules:core:test --tests 'ConstraintSchemaParityTest' --tests 'DeclaredConstraintsTest'` and
  `./gradlew test` (B's golden files unchanged). **Commit (T044, T045)**: `feat(core): export the declared
  constraints and assertions into the schema`.
- [ ] T046 [US3] Write `modules/core/src/test/kotlin/re/neotamia/config/validation/ConstraintFirstUseTest.kt`
  (FR-032, US3 scenarios 4 and 5, R15): the first `load` of `MinAboveMax` throws `NTConfigException` whose
  message holds the one of night-config (`Invalid constraint on field`, the class and the field); of
  `UncheckablePattern`, one naming the field and the pattern; of `BadDefault`, one naming `$.port` and the
  bound (step 2 of R15, before B's render); a fresh item class whose default violates a constraint
  (`@SerdeLength(min = 1) host = ""` in an item) throws one naming `$.items[*].host` (step 2); a model whose
  default fails a read-phase `CUSTOM` assertion (`@SerdeAssert(value = CUSTOM, phase = DESERIALIZING)`) is
  **not** refused and loads a file that gives that key; `BadItem` (an assertion only) is **not** refused:
  a file whose items all give `host` loads with no anomaly, and a file with an item without `host` gives an
  error at `$.items[0].host` with the hint `(from the defaults of Item)`; each refused model, loaded from a
  path that does not exist, throws its first-use `NTConfigException` (the test asserts its message, not
  the missing-file one: the first-use checks run before the existence check, T023), and nothing is read
  nor written; `validate` throws the same. **Expected red**: the
  inconsistent model fails with the bare `SerdeException` or an `InvalidSchemaException`, and `BadDefault`
  fails with the `SerdeConstraintException` of B's render.
- [ ] T047 [US3] In `ValidationModels.java`, run the steps of R15 in order through `DeclaredConstraints`
  (`checkDeclarations`; `evaluateWrite` of the default NTConfig builds and of every fresh item, map-value
  and section class, its constraint violations only; B's generation with its fallback when the render
  throws; the schema build), wrapping every refusal into `NTConfigException` naming the field, before the
  file is read; nothing is checked of an instance the caller passed (R15). **Done when**:
  `./gradlew :modules:core:test --tests 'ConstraintFirstUseTest'`. **Commit (T046, T047)**: `feat(core):
  refuse an inconsistent constraint at the first use of the model`.
- [ ] T048 [US3] Write `modules/core/src/test/kotlin/re/neotamia/config/validation/AssertionReportTest.kt`
  (FR-005, US1 scenario 6, R9, data-model.md `Validation model.evaluatesRead`): `Asserted` with `even: 3`, the
  throwing check, and a wrong type in a third field gives three anomalies, two `ntconfig:assertion`
  (`@SerdeAssert(CUSTOM even)` and `@SerdeAssert(CUSTOM <the throwing check>)`, the second with the message
  of the cause) and the `wrong-type`; `AssertedModel`
  of T002 with both fields empty gives exactly two `ntconfig:assertion` (`@SerdeAssert(CUSTOM notBlank)`,
  both from the evaluation), and `AdapterAndBackstopTest` changes its interim expectation of T026 to them;
  `Asserted.tags` (`NOT_EMPTY`, exported by T045) empty gives exactly one `invalid-size` of NTSchema with the
  `(@SerdeAssert NOT_EMPTY)` hint, the evaluation's `ntconfig:assertion` dropped (its schema category at that
  path, R9); `AdaptedBounded` with `0` and a failing `CUSTOM` assertion in another field of the same
  model gives both (the backstop alone would stop at the first `SerdeAssertException`, raised during the
  conversion before the constraints are walked, 004 C5); the same field (`SameField`: `@SerdeLength(max =
  16)` and a `CUSTOM` check on `name`) with a 17-character value that also fails the check gives the
  `invalid-length` of NTSchema and the `ntconfig:assertion`, the evaluation's own length violation dropped
  (same path and category) and the value kept (R9); a container (`SizedServers`: `@SerdeSize(max = 5)
  servers` of items with an adapted field and a `CUSTOM` check) with 6 items, item 2 refused by its
  adapter and item 4 failing its check, gives `invalid-size` at `$.servers`, `ntconfig:adapter` at
  `$.servers[2]...` and `ntconfig:assertion` at `$.servers[4]...` in one load (R8, R9); the lazy fill
  source of phase 4: a live instance with a `@SerdeMax(10)` field at 99 loads a file that gives every key,
  and a file without that key reports `out-of-range` at it with the hint `(from the given instance)`; a record section with a
  component with an assertion reports none (004 E9); a failed assertion in a nested section that carries only
  assertions is at its real path (`$.section.field`) and comes before the failure of the field that holds the
  section (post-order on read), and the assertion failures come before the constraint violations of the
  evaluation; a conversion error that stops the evaluation keeps the assertion failures collected before it
  (`SerdeEvaluationException.getPartialEvaluation()`); a list whose item 1 has a wrong type and whose item 2
  fails an assertion reports both, at `[1]` and `[2]` (the refused item replaced by a fresh default item,
  indices kept, R9); an adapter that starts a nested conversion violating a constraint stops the evaluation,
  the assertion failures collected before it kept and the violation reported by kind; an absent key is
  filled (R27) and its default fails nothing; a refused value replaced by a template value that the
  evaluation would refuse adds no anomaly (dropped under the replaced path, R9); a stopped evaluation on a
  tree with a replaced value drops an empty-path failure of its partial evaluation whose class a replaced
  value holds (no spurious `$` anomaly), and keeps an empty-path failure of an unrelated class (a
  `CUSTOM` assertion of another section, reported at `$`, R9); a list whose item 1 has a wrong type, whose item class has no default instance, and whose item
  2 fails an assertion reports both, the failure of item 2 at `[2]` (the refused item left out of the
  evaluated list and the index mapped back, R9); a model with neither a declared no-argument constructor
  nor a record with a public canonical constructor (loaded with `load(path, instance)` and checked with
  `validate(path, instance)`)
  skips the evaluation: a `"70000"` for its `@SerdeMax(65535) BigInteger` is still `out-of-range` in both
  (the field-by-field check through `FieldConstraints.violatedBy`), the load reports its first assertion
  through the backstop, and `validate` holds one `ntconfig:assertion` warning at `$` saying its assertions
  are not checked; a field of it with `@SerdeDefault(IS_EMPTY) @SerdeLength(min = 1)` and an empty text in
  the file gives no `invalid-length` from the field-by-field check (night-config replaces the empty value
  first, R9), the load succeeding with the default, and the `validate` warning names that field kind
  (that model has no no-argument constructor, so `validate` also gives the "conversion not checked"
  warning of R11 when its report holds no error); a
  nested conversion started by the default provider of one field that violates a constraint, in a load
  where another field has a wrong type (so the evaluation has a replaced value), is still reported (an
  independent cause, kept, R9); one with a private no-argument constructor is evaluated (night-config's rule);
  a model with a primitive `int` field under a `CUSTOM` read-skip predicate that returns false for null
  (nullable in the schema from T045, R28) and a file holding `count: null` gives, in the load and in
  `validate` (its scratch conversion, R11), one `ntconfig:deserialization` at `$` for the raw
  `NullPointerException` of night-config (004 E10; `count` is a root field: in a nested section the outer
  loop wraps it at `$.section`), with the hint of R4, never a bare exception; the truncated-path rule of
  R9: a one-item list `serverList` whose item 1 has a wrong type (replaced) and a backstop cause whose path stops at
  `$.server-list` (a failure under `serverList[1]`) drops that cause; with item 1 replaced and item 2 kept, a cause truncated at
  `$.server-list` (an independent failure of item 2) is kept, reported at the container; a nested conversion started by the
  default provider of a root field that violates a constraint gives its cause at `$` (the provider message
  names the field without backticks, R9) and keeps it;
  a model with one `@SerdeAssert` whose root type is claimed by a type adapter registered on NTConfig
  loads and validates as today (no evaluation of the read of the root, the adapter not called by C, the
  first assertion through the backstop), with one `ntconfig:assertion` warning at `$` naming the adapter
  (its save is tested in T050);
  an unversioned file whose `defaultVersion` equals the current version is evaluated without stopping on
  the version key (R27); a section built by a developer `ValueDeserializer` that violates a
  constraint, and a stopped read whose hooks recorded violations, give their violations at `$` with the
  class named (004 9a095ae7), and a hook violation of a stopped read that NTSchema already reported at the
  real path of its field is not reported again at `$` (R9); `count: 11.0` on a `@SerdeMax(10)` integer with
  a `CUSTOM` check that fails keeps the value (not a conversion error) and reports both; a context without evaluator falls back to the backstop, first assertion failure
  only (R3), through the test seam of T043 (the evaluator lookup given as `{ Optional.empty() }`, since
  NTConfig only builds default-engine contexts, which have a key description).
  **Expected red**: one assertion anomaly only (the backstop stops at the first `SerdeAssertException`), so
  the `out-of-range` of `AdaptedBounded` beside a failing assertion, the `CUSTOM` failure of `SameField` and
  the item failures of `SizedServers` are missing.
- [ ] T049 [US3] Run the evaluation of the read in `ConfigValidation.java` through `DeclaredConstraints`
  (`evaluateRead` on the filled tree where only the values night-config cannot convert are replaced, R9:
  conversion error when the type validator of T045 reports an error at the same path, run only when the
  full report holds an error; the probes of R8 in `ValueChecks.java` switch to the same test for "no
  conversion error at or above the path"), only when the model `evaluatesRead`, with the drop rules of R9 (replaced paths,
  the same rule at the same path, a held alternative, the schema category of an exported assertion, the
  classes under a replaced value for an empty path); when a type adapter registered on NTConfig claims the
  root model type, skip the evaluation of the read for the root and add the `ntconfig:assertion` warning at `$` naming the
  adapter, only when the plan holds an assertion or a constraint (R9), through a package-private lookup of
  `NTConfig.java` that returns the claiming adapter. **Done
  when**: `./gradlew :modules:core:test --tests 'AssertionReportTest' --tests 'AdapterAndBackstopTest'` and
  `./gradlew test`. **Commit (T048, T049)**: `feat(core): report every failed assertion and constraint of a
  read`.
- [ ] T050 [US3] Write `modules/core/src/test/kotlin/re/neotamia/config/validation/SaveViolationTest.kt`
  (FR-034, US3 scenario 10, R23, data-model.md "Save (phase 4)"): saving a `Bounded` with `port = 70000` and
  `ratio = 0.0`, in YAML, JSON and TOML, to a new path and over an existing file, throws
  `NTConfigValidationException` with two `out-of-range` errors, the existing file keeps its bytes, no backup
  file appears, no warning is delivered; saving an `Asserted` whose `SERIALIZING` `CUSTOM` check fails gives
  one `ntconfig:assertion`; a section object shared by two fields and violating a `@SerdeMax` gives one
  anomaly at each of the two paths (004 E11), constraints before assertions in the report; an object with a
  failed write assertion on one field and two violated constraints on later fields gives all three (the
  normal write of night-config would raise only part of them, 004 cd706e84, R23), and the same for a model
  whose root type is claimed by a type adapter registered on NTConfig (the write check still runs,
  `evaluatesWrite`, R9); a save into a loaded
  `FileConfig` that is refused leaves its entries unchanged; the first save of `MinAboveMax` (no load
  before) throws the `NTConfigException` of R15 and writes nothing, and `migrateAndLoad` of a missing file
  of that model throws the same and creates no file; an object whose write stops on a conversion
  error of a later field (an adapter that throws), after a violated constraint on an earlier field, gives
  the earlier `out-of-range` and one `ntconfig:deserialization` for the stopping error (R9 mapping by kind),
  nothing written; a valid object
  saves as before. **Expected red**: the save throws the
  `NTConfigException` wrapping the `SerdeConstraintException` of night-config.
- [ ] T051 [US3] Evaluate the write in the save paths of `NTConfig.java` before rendering, and map a
  `SerdeConstraintException` or `SerdeAssertException` of the rendering (R4, R23), only when the model
  `evaluatesWrite` (R9); `NTConfig.java` calls
  `DeclaredConstraints` for both (the evaluation and the mapping of the exception), so it imports nothing of
  the API of 004. **Done when**:
  `./gradlew :modules:core:test --tests 'SaveViolationTest'` and `./gradlew test`. **Commit (T050, T051)**:
  `feat(core): refuse to save an object that violates its constraints`.
- [ ] T052 Gate of phase 4 (see Conventions), plus:
  `grep -rlE "SerdeConstraints|FieldConstraints|SerdeEvaluator|SerdeEvaluationException|SerdeConstraintException|ConstraintValidator|ConstraintViolation|FieldViolation|AssertionFailure|ModelEvaluation" modules/core/src/main`
  prints only `modules/core/src/main/java/re/neotamia/config/DeclaredConstraints.java`.

---

## Phase 5 (PR `feature/002-config-validation-5`): Polish

**Purpose**: the budget, the documentation, the demo, the roadmap, the quickstart run.

**Reorder** (decision of the owner, 2027-01-01): phase 4 waits for a real release of night-config 004 (no
local override, no snapshot), so phase 5 is delivered **before** phase 4, on `feature/002-config-validation-5`
stacked on `feature/002-config-validation-3`. What needs the constraints waits for phase 4 and is done
there: the constraints section of T054 (the six kinds, exclusive bounds, allowed values, the assertions
exported, adapted fields, the save of an invalid object), T057 (C is delivered only with phase 4), the
constraint parts of T058 (quickstart steps on declared constraints), and the second budget case of research
R14 (constraints on 100 keys, measured and recorded, not asserted). Phase 4 will be stacked on
`feature/002-config-validation-5`. Each task below says what it leaves.

- [x] T053 Write `modules/core/src/test/kotlin/re/neotamia/config/validation/ValidationBudgetTest.kt`
  (SC-005, R14; accepted exception, plan Complexity Tracking: no red): a model of 1,000 keys (10 sections of
  90 keys, a list of 10 sections of 10 keys), its saved file loaded once (the first load, outside the
  budget), then loaded 20 more times with `load(Path, Class)`; for **each** of the 20 loads, the time spent
  in the validation (read through a package-private timing hook of `ConfigValidation`) is below 50 ms (R14).
  **Done when**: `./gradlew :modules:core:test --tests 'ValidationBudgetTest'` passes on first run; the 20
  validation times and the whole load times go in the PR description.
  **Commit**: `test(core): measure the validation of 1000 keys`.
- [x] T054 [P] (done in phase 5 before phase 4, see the reorder note; its constraints part, the night-config
  004 annotations, exclusive bounds, allowed values, exported assertions, adapted fields and the refused save,
  is left for phase 4) Document in `docs/configuration.md` a "Validation" section (contract report): the report and
  the filling of the absent keys with one `ntconfig:default-filled` warning each (R27: replace the sentence of
  the version key paragraph that says a plain `load` of a file without a key fails with \"Missing
  configuration entry\": a plain `load` now reads a version under a legacy variant, moves it and never
  reports it, and takes `defaultVersion()` only for a file without any version; a plain `load` of a path
  that does not exist throws instead of creating an empty file, and an existing empty file loads with every
  default, in every format registered by its module (a developer who registers `JsonFormat.fancyInstance()`
  through `registerJson(format)` keeps the parse error of an empty JSON file; a JSON file of whitespace
  only stays a parse error); a `NaN` or an infinity loads into a `double`, an infinity into a `float`),
  `NTConfigValidationException`, `validate`, the categories and their severity per mode, the explicit null
  and how to accept it, `BigInteger`/`BigDecimal` written as text and both forms read silently (former
  FR-013, R20), the JSON numbers beyond a `double` (plan open point 3), the constraints declared with
  night-config 004 (the six kinds, exclusive bounds, allowed values as an enumeration) and exported to the
  schema, the assertions `NOT_NULL` and `NOT_EMPTY` exported and `CUSTOM` checked at load only (R25), the
  constraints of adapted fields checked but not exported, with the generation warning (R26), a save of an
  invalid object refused before writing (R23), `Saveable` roots not validated (R18), migrations (R13); and
  update "Unknown keys", "Strict mode" and "Warnings" (`VALIDATION`, no `UNKNOWN_KEYS` on a load). **Done
  when**: `grep -n "NTConfigValidationException\|ntconfig:precision-loss\|BigDecimal" docs/configuration.md`
  shows the three. **Commit**: `docs(configuration): describe the validation report`.
- [x] T055 [P] Add a short "Validation" paragraph with the console example of contract report to
  `README.md`. **Done when**: `grep -c "is not a valid configuration" README.md` prints at least `1`.
  **Commit**: `docs: show the validation report in the README`.
- [x] T056 Extend the root demo `src/main/kotlin/Main.kt` (quickstart section 2): write `broken.yml` and
  `lenient.yml` under the demo directory only when they do not exist (a fix made by hand survives the next
  run), load both, print the message of the exception. **Done when**: after `rm -f build/demo/broken.yml`,
  `./gradlew runDemo` exits 0 and its output contains `is not a valid configuration: 3 error(s)`, and a
  second run after replacing `broken.yml` by a valid file prints no error.
  **Commit**: `feat(demo): show a refused file and a warning`.
- [ ] T057 [P] In `docs/roadmap.md`, mark C as delivered in its row (as the fix and D are) and add, under
  "Contract changes announced to NTConfig", nothing unless the NTSchema version changed during C. **Done
  when**: `grep -n "| C |" docs/roadmap.md` shows **delivered**. **Commit**: `docs(roadmap): mark spec C as
  delivered`.
- [ ] T058 (phase 5, before phase 4: sections 1, 2 and 4 are run, the ten files of section 3 and their console
  output are prepared under `build/demo/sc003/`, the check itself needs a participant who does not know the
  code and is the owner's to run; section 5 comes with phase 4) Run [quickstart.md](quickstart.md) sections 1 to 5; run the console check of section 3 (SC-003)
  on its ten files and record in the PR description how many were fixed on the first attempt. **Done
  when**: every expected outcome of the quickstart is observed, and at least 9 of the 10 files were fixed
  (otherwise improve the messages, R19, and run it again).
- [x] T059 Gate of phase 5 (see Conventions).

---

## Coverage

| Requirement | Tasks |
|---|---|
| FR-001 | T032, T033 |
| FR-002 | T018, T019, T030, T031 |
| FR-003 | T018, T024, T026, T035, T044, T048 |
| FR-004 | T009, T010, T018, T019, T026, T027 |
| FR-005 | T026 (interim), T042 to T045 (export), T048, T049 |
| FR-006 | T030, T031 |
| FR-007 | T009, T010, T020, T021 |
| FR-008 | T018 |
| FR-009 | T022, T023, T030, T031 |
| FR-010, FR-011, FR-014 | T024, T025 |
| FR-012 | T024, T035, T036 |
| FR-020 to FR-022 | T020, T021 |
| FR-030, FR-031 | T040 to T045, T048 (adapted fields) |
| FR-032 | T015, T016, T046, T047 |
| FR-033 | T042, T044, T045 |
| FR-034 | T050, T051 |
| FR-040, FR-041 | T035, T036 |
| FR-042 | T037 |
| FR-043 | T035 |
| FR-044 | T007, T008 |
| SC-001 | T018 |
| SC-002 | T044 |
| SC-003 | T058 |
| SC-004 | the existing suites at every gate, T022 (files with absent keys now load), T028 (the named exception), T044 (nullability where night-config accepts a null), T046 (fresh defaults only where used) |
| SC-005 | T015, T016 (cache), T053 |
| Edge cases | record root T032; root claimed by an adapter T048; missing or empty file T022, T032, T050; non-finite numbers T024; unreadable text type T024; inherited fields T005; kept declared-rule values T048; absent key filled T022 (fill source T022, T030; version key T022, T030, T048; keys never written T022; lazy source T022); model night-config cannot build T048; read that replaces a null T044; typo link T013, T022; single-precision T024; override merge T030; adapted constraint T044, T048; records T048; several conditions T042, T048; not located T042; absent key T005, T028; explicit null T028; precision T024; maps T005; `$schema` T037 (B allows it); adapter T026; assertions with constraints T048; save of an invalid object T050; migration T030; YAML 1.2 booleans T013; enumeration case T018, T035; BigInteger text T024; disagreeing night-config T026 |

## Dependencies & Execution Order

### Phases

| Phase (PR) | Tasks | Based on | Uses from below in the stack |
|---|---|---|---|
| 1 Foundations | T001 to T017 | `feat/001-editor-schema-7` or `dev` | B: `generateSchema`, `SchemaShapes`, NTSchema |
| 2 US1 + US2 | T018 to T034 | `feature/002-config-validation-1` | every foundation |
| 3 US4 | T035 to T038 | `feature/002-config-validation-2` | the pipeline, the receiver |
| 4 US3 | T039 to T052 | `feature/002-config-validation-5` (after the reorder) | B's contributor seam; night-config 003 and 004 released |
| 5 Polish | T053 to T059 | `feature/002-config-validation-3` (delivered before phase 4) | everything below; its constraint parts wait for phase 4 |

If night-config 004 is late, phase 5 may be rebased under phase 4 (`gh stack`), its documentation of the
constraints moved to phase 4. Applied: see the reorder note of phase 5.

### Within each phase

Resources and documents (`[P]`) first, then strict test then implementation pairs in number order, then the
gate. A commit never lands on a red state.

### Parallel opportunities

T002 (phase 1, before T005 which reads it); T054, T055, T057 (phase 5). Everything else is in
`modules/core`, one test source set: in order.

## Parallel Example: phase 5

```text
Agent A (documents): T054, T055, T057
Agent B (code, in order): T053 -> T056 -> T058 -> T059 (after A)
```

## Implementation Strategy

### MVP first (phases 1 and 2, User Stories 1 and 2)

1. Phase 1: the building blocks.
2. Phase 2: every load reports every error and sends its warnings. Stop and validate: the complete report is
   the request behind the work (US1 "Why this priority").

### Incremental delivery

1. Phase 3 (US4): strict mode for the implicit conversions.
2. Phase 4 (US3): once night-config 003 and 004 are released; its first task checks R3 against the release.
3. Phase 5: budget, documentation, demo, roadmap.

## Notes

- **Interim state between phases 2 and 4** (plan, Complexity Tracking): a failed assertion is reported
  through the backstop, first failure only, as night-config reports it today; T048 and T049 lift it.
- **Accepted exceptions to principle V**: T037 (`UnknownKeysDifferentialTest`), T039 (check of R3) and T053
  (`ValidationBudgetTest`) add no behaviour (plan, Complexity Tracking).
- Review at each gate: re-read the diff against the cited contracts, check that every "Expected red" was
  observed, that `SchemaShapes.java` is still the only reader of a finished shape and, from phase 4,
  `DeclaredConstraints.java` the only importer of the night-config 004 API.
