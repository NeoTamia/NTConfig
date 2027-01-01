# Implementation Plan: Configuration validation with path and reason, constraints and strict mode

**Branch**: `plan/002-config-validation` (plan only; each phase of [tasks.md](tasks.md) is one branch and one
PR, stacked with `gh stack` and merged into `dev` in order, on top of the stack of spec B) | **Date**:
2026-12-28 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/002-config-validation/spec.md`

## Summary

Every load first fills, in a copy of the read tree, the keys of the model the file lacks, with their default
value and one warning each (a decision of the user after the review: a plain load used to fail on them).
It then validates the filled tree (after migration) against the schema spec B generates for the model and
the format, through the NTSchema `Validator`, then runs the checks the schema cannot decide (precision loss,
conversions through the fork, assertions), and merges them into one NTSchema `ValidationReport`. A report
with an error makes the load fail with `NTConfigValidationException` before anything is deserialized or
written; a report with warnings only reaches the `NTConfigWarningHandler` once, as a `VALIDATION` warning.
Strict mode is a set of severity options. The constraints are declared with the serde constraint annotations
of night-config spec 004 and read by one NTConfig class, which exports them into the schema through B's
contributor seam (extended with exclusive bounds, an enumeration for allowed values and the assertions
JSON Schema expresses), so the editor and the report apply the same rule; night-config's evaluator reports
every failed assertion and every constraint the schema does not carry, and a save of an invalid object
fails with every violation before writing. Decisions of the user
([research.md](research.md) R1): constraints from night-config; validate before deserializing, with a
backstop for a disagreeing night-config check (R4); a numeric text is a normal form of
`BigInteger`/`BigDecimal` (former FR-013 withdrawn); an explicit null on a non-nullable field is an error.

## Technical Context

**Language/Version**: Java 21 (Gradle toolchains); tests in Kotlin (`src/test/kotlin`).

**Primary Dependencies**: night-config fork `re.neotamia.night-config` 3.12.0, then the release holding
spec 004 (and night-config spec 003, which 004 requires; version not fixed yet, R3) for phase 4; NTSchema core `re.neotamia.schema:ntschema-core` 0.1.0 (added
by B, `api` of `modules/core`): `Validator`, `ValidationOptions`, `ValidationReport`, `Anomaly`, `Category`,
`Path`. Nothing new in the catalog before phase 4.

**Storage**: files (the existing atomic write); C writes nothing new.

**Testing**: JUnit Platform, Kotlin tests in `modules/core` (YAML, JSON and TOML fixtures read through the
night-config test dependencies), the NTSchema report asserted through `anomalies()` (`path()`, `category()`,
`severity()`, `expected()`), never the text of `format()`; a differential test of the unknown keys (R10); a
budget test (R14); a manual console check ([quickstart.md](quickstart.md), SC-003).

**Target Platform**: any JVM 21 (Minecraft servers, plain Java applications); no Kotlin at runtime.

**Project Type**: library (multi-module Gradle).

**Performance Goals**: SC-005, validation of 1,000 keys below 50 ms on a warm cache (R14).

**Constraints**: no exhaustive `switch` over `Schema` outside `SchemaShapes` (B R12); never parse
`format()`; only `DeclaredConstraints` touches the API of night-config 004 (R3); the save order of B
unchanged; no Kotlin stdlib in a POM.

**Scale/Scope**: about 10 package-private classes and 2 public types in `modules/core`, changes to
`NTConfig`, `NTConfigWarning`, `Warnings`; `docs/configuration.md`, `README.md`, the demo.

## Constitution Check

*GATE: checked before Phase 0, checked again after Phase 1 (below).*

| Principle | Check | Status |
|---|---|---|
| I. The model is the only source of truth | The report validates against the schema derived from the model by B; the constraints come from the declaration on the field, read once for the schema and the check (R16); the walk uses `ConfigKeys` as B (R7) | pass |
| II. No data loss, no silent behaviour | Every anomaly reported with path, expected and found; no cascade but no masking of independent errors; a refused load writes nothing, a migrated file that fails is not rewritten (R13); unknown keys still removed only after a report and a backup (R10); a disagreeing night-config check is reported, not thrown bare (R4) | pass |
| III. Java first, Kotlin optional | All API in Java in `core`; no Kotlin extension needed | pass |
| IV. Minimal and optional dependencies | No new dependency (NTSchema comes with B); phase 4 bumps the existing night-config fork | pass |
| V. Tests first | Every task of [tasks.md](tasks.md) starts with a failing test and ends with a "Done when" command; `./gradlew build` closes each phase | pass |
| Technical constraints | Spotless, LF, `final`, Javadoc, typed accessors; night-config changes go through night-config spec 004 | pass |
| Development flow | Branches from `dev` (stacked), conventional commits, `!` for the `NTConfigWarning` break (R11), documents in English, NTSchema owns the report format: NTConfig only adds `ntconfig:` categories | pass |

Complexity Tracking lists the accepted exceptions to the letter of principle V, and one interim
deviation from principle II (assertions, phases 2 to 4) with its justification.

## Project Structure

### Documentation (this feature)

```text
specs/002-config-validation/
├── spec.md
├── plan.md              # this file
├── research.md          # R1 to R28, the contract of night-config 004 C relies on (R3)
├── data-model.md        # entities, pipeline, rules
├── quickstart.md        # validation guide
├── contracts/
│   ├── java-api.md          # public Java API
│   └── report.md            # categories, severities per mode, messages, the console text
├── checklists/requirements.md
└── tasks.md             # /speckit-tasks
```

### Source Code (repository root)

```text
gradle/libs.versions.toml                     # phase 4: nightConfig bumped to the release of spec 004
modules/core/src/main/java/re/neotamia/config/
├── NTConfig.java                             # + validate, validation in every load path, cache clearing
├── NTConfigWarning.java                      # + report component, Kind.VALIDATION (break, R11)
├── NTConfigValidationException.java          # public: file, report
├── NTConfigCategories.java                   # public: ntconfig: categories (R6)
├── Warnings.java                             # one log record per anomaly of a VALIDATION warning
├── ConfigValidation.java                     # the pipeline (R2)
├── ValidationModels.java                     # cache, first-use checks (R14, R15)
├── DefaultFiller.java                        # absent keys filled with their default, warned (R27)
├── ReadTreeValues.java                       # read tree -> JSON value (R5)
├── ModelValueWalker.java                     # tree paths paired with declared fields (R7)
├── ValueChecks.java                          # precision, conversion probes, assertions (R8, R9)
├── DeserializationBackstop.java              # night-config exception -> anomaly (R4)
├── ReportMessages.java                       # message hints (R19)
├── DeclaredConstraints.java                  # phase 4: the only importer of night-config 004 (R3, R9, R16, R23, R25, R26)
├── TextConstraints.java                      # phase 4: length, pattern, allowed values (R16)
├── SizeConstraints.java                      # phase 4: size value (R16)
├── NumericBounds.java                        # phase 4, from B: + exclusive flags (R16)
├── SchemaNullability.java                    # phase 4, from B: + @SerdeAssert(NOT_NULL) (R25)
├── SchemaTypeShapes.java                     # phase 4, from B: enumeration for allowed values (R16)
├── SchemaFieldContributors.java              # phase 4, from B: + the declared-constraints contributor
└── schema/SchemaWarning.java                 # phase 4, from B: + Reason.CONSTRAINT_NOT_EXPORTED (R26)
modules/core/src/test/kotlin/re/neotamia/config/              # unit tests of the package-private classes
modules/core/src/test/kotlin/re/neotamia/config/validation/   # load, validate, receiver, strict, constraints
modules/core/src/test/resources/validation/                   # fixtures (YAML, JSON, TOML)
src/main/kotlin/Main.kt                        # demo: a refused file, a warning
docs/configuration.md, README.md               # user documentation
```

**Structure Decision**: everything in `modules/core`, package-private beside `NTConfig` as B (R22); the
format modules change nothing (their reference style already comes from B).

## Phases of delivery

Each phase is one PR, stacked with `gh stack` and merged into `dev` in order; [tasks.md](tasks.md) gives the
tasks and their "Done when" commands. Phase 1 is based on the last branch of B's stack
(`feature/001-editor-schema-7`) while B is open, on `dev` once B is merged. B's phases 3, 4 and 5 ship in one
release (no release of B between its phase 3 and its phase 5); C's phases come after B's last phase and
assume no release of B in between.

| Phase | PR content | Needs |
|---|---|---|
| 1. Foundations | read-tree bridge, walker, categories, exception, warning report component, cache with first-use check, message hints | B merged or below in the stack |
| 2. US1 + US2 report and receiver | absent keys filled and warned, validation in every load path and `validate`, precision loss, probes, backstop, explicit null, migrations, `VALIDATION` warning, logging per anomaly, unknown keys from the report | 1 |
| 3. US4 strict mode | strict severities for the implicit conversions, per-call override, list paths, suggestion, differential test of the unknown keys | 2 |
| 4. US3 constraints | night-config bump, check of R3 against the release, `DeclaredConstraints`, exclusive bounds and allowed values in B's seam, assertions exported, first use through night-config, evaluation of the read, write check on save, adapted fields, SC-002; after the reorder, also the constraint parts of phase 5 (documentation, roadmap, quickstart, the second budget case) | 5 (stacked on it after the reorder) and night-config specs 003 and 004 released |
| 5. Polish | budget test (SC-005), documentation (former FR-013 included), demo, roadmap, quickstart run | 3 (delivered before phase 4, see below) |

If night-config 004 is late, phase 5 can be rebased below phase 4 (it touches no constraint code but its
documentation section on constraints, which then waits for phase 4). **Applied** (decision of the owner,
2027-01-01): phase 4 waits for a real release of night-config 004 (no local override, no snapshot), and
phase 5 comes before it, on `feature/002-config-validation-5` stacked on phase 3, see [tasks.md](tasks.md).

## Post-design Constitution Check

Re-checked against [data-model.md](data-model.md) and [contracts/](contracts/): unchanged, all pass. The
design adds no module and no dependency, keeps `core` free of production Kotlin, refers to the NTSchema
report without redefining it, and isolates the API of night-config 004 in one class.

## Open points

1. **night-config spec 004** (R3): reconciled with its API at 3a7c54b1 and its reviewed evaluator at
   dfca1ec4 (one `AssertionFailure` per failed condition, `SerdeEvaluationException` with its partial
   evaluation, real paths for sections that carry only assertions, an empty path for an instance that cannot
   be located, shared instances reported per path). **C depends on that final evaluator**; it is getting a
   last verify pass, and any change of it changes `DeclaredConstraints` and its tests only (T042, T048). The
   first task of phase 4 checks R3 against the release. The release version is not fixed (004 needs
   night-config spec 003 first).
2. **Interim assertions** (R9): from phase 2 to phase 4, a failed assertion is reported through the
   backstop, first failure only. Recorded in the PR of phase 2. Lifted in phase 4 by the evaluator of 004;
   stays for a serde context without key description (R3), tested.
3. **Double precision of JSON numbers** (R20): a JSON number with more digits than a `double` holds is
   already rounded by the parser before NTConfig sees it; NTConfig cannot report it. Documented.
4. **`validate` and migrations** (R11): `validate` checks the file as it is against the current model; a
   file at an older version reports the keys its migration would rename. `migrateAndLoad` gives the report
   of the migrated content. Revisit if a migrating `validate` is asked for.
5. **Save without migration** (B plan, open point 7): unchanged by C.
6. **Huge integers in JSON and TOML** (R8): their parsers wrap an integer beyond a signed 64-bit integer
   silently (`18446744073709551617` becomes `1`, `9223372036854775808` becomes `Long.MIN_VALUE`): reported
   as NeoTamia/night-config#67; C pins the behaviour in T024 and has no task for the fix.
7. **Record roots** (R11): no load fills a record root today (`load(path, Class)` needs a no-argument
   constructor, `deserializeFields` cannot set the final fields of a record); `validate` reports such a
   root as an error (decision of the parent, to confirm with the owner). A load path for records is out of
   scope of C.

## Changes to spec B

C is stacked on B (PR #59) and does not edit spec 001; its phase 4 extends B's implementation. Where C now
says something else than B:

0. **The contributor seam changes signature and scope** (R16, R25, R28): B's seam runs **per numeric field**
   and each contributor takes and returns a `NumericBounds` (B R7, B T015). C needs it **for every field
   occurrence**, and a contributor then takes and returns a package-private `FieldShapeConstraints`
   bundle: the `NumericBounds`, the `TextConstraints`, the `SizeConstraints`, a nullability override
   (`NOT_NULLABLE` for the `NOT_NULL` of R25; `NULLABLE` for a read-phase `@SerdeDefault(IS_NULL)`, a conditional read skip with the condition `IS_NULL`, or a `CUSTOM` read skip, R28; `NULLABLE` wins
   over `NOT_NULLABLE`; applied after B's rule R8) and the `SchemaWarning`s of the field (R26, R28). B's
   type-capacity contributor fills only the bounds of that bundle. The generator then applies, once per
   occurrence, after the last contributor: the bounds to the integer and number builders (as B), the text
   values to the string builder (or `enumOf` for allowed values), the size values to the array, set and map
   builders, the nullability override to the result of R8. The warnings are emitted by the generator into
   the `warnings()` of the `GeneratedSchema`, at the path of the occurrence, in descent order with B's own
   warnings (B R11); `writeTo` logs them as B does.
1. **`NumericBounds` gets exclusive bounds** (R16): B's value is inclusive only (B R7, data-model
   `NumericBounds`); C adds an exclusive flag per side, writes `exclusiveMinimum`/`exclusiveMaximum` on
   number shapes and the equivalent inclusive bounds on integer shapes.
2. **A contributor may change the kind of a shape** (R16): allowed values turn B's `string()` of a `String`
   field (B type mapping) into `enumOf(values)`; B's rule "later contributors may only narrow" (B data-model
   "Rules" 6) holds for the accepted values, not for the kind of the builder.
3. **Nullability** (R25, R28): B R8 makes a reference field with a null default or `@Nullable` nullable,
   and every other field (primitives included) not nullable. C overrides it both ways: a field with a
   read-phase `@SerdeAssert(NOT_NULL)` is not nullable whatever its default; a field with a read-phase `@SerdeDefault(IS_NULL)`, a conditional read skip with the condition `IS_NULL`, or a `CUSTOM` read skip is nullable, a primitive included, since night-config
   accepts an explicit null there (only those: an `IS_EMPTY` default or skip does not touch a null, R28);
   when both apply, nullable wins. The `NULLABLE` side for a read-phase `@SerdeDefault(whenValue = IS_NULL)`
   and a `@SerdeSkipDeserializingIf(IS_NULL)` is brought forward to phase 2 (review of phase 2: an explicit
   null there loads before C, SC-004), in `SchemaNullability` (B's single place of the rule), so the schema
   of `generateSchema` marks them nullable too; the `CUSTOM` read skip, the `NOT_NULLABLE` of `NOT_NULL` and
   the "nullable wins" rule stay in phase 4 (T045).
4. **`NOT_EMPTY` exported** (R25): a minimum length, item count or entry count of 1, which B never writes.
5. **`SchemaWarning.Reason.CONSTRAINT_NOT_EXPORTED`** (R26, R28): a new reason beside B's six, for adapted
   fields, the text form of `BigInteger`/`BigDecimal`, read-phase defaults and conditional read skips, and
   `NOT_EMPTY` on a model section.
6. **Adapted fields** (R26): B R10 describes them by their written form with no bound; C keeps that and
   warns when a night-config constraint is left out.
7. **Arbitrary-precision numbers** (R28): the bounds go on the numeric member of B's `anyOf` only, the text
   member stays as B writes it.
8. **Absent keys** (R27): B's schema has no `required` (B FR-004), which C keeps; C makes the load agree
   with it by filling the absent keys, instead of failing.
9. **A second generation, the type schema** (R8, R14): C runs B's generation a second time for the
   validation model, without C's declared-constraints contributor, without the enumeration of allowed
   values and without the `NOT_NULLABLE` override (B's own contributor kept, and C's declared-constraints
   contributor returning only the `NULLABLE` override, so the type schema accepts a null where night-config
   converts one).
   B ships one contributor list and no such mode, so C's implementation of B's seam takes a flag "declared
   rules on/off" that the generator passes to the contributors and to the text and nullability overrides;
   B's public `generateSchema` always uses "on". Only C's validation uses "off".
10. **Golden files**: unchanged, since B's example model declares no constraint and no assertion; a
   constrained model gets its own golden file in phase 4.

## Complexity Tracking

One temporary deviation from principle II, lifted by phase 4 (last row), and accepted exceptions to the
letter of principle V, because they add no behaviour:

| Exception | Why Needed | Simpler Alternative Rejected Because |
|-----------|------------|-------------------------------------|
| `UnknownKeysDifferentialTest` (phase 3) has no red state | It pins that the report and `UnknownKeyDetector` agree, after both exist | There is no behaviour to make red: both already exist when it is written |
| `ValidationBudgetTest` (phase 5) has no red state | It measures SC-005 once the pipeline and the cache exist | A red budget would need a slowed implementation |
| The first task of phase 4 (R3) is a review, not a test | It compares the released 004 with R3 | Its outcome is the next tasks' tests |
| Principle II ("a report lists all the anomalies"), between phases 2 and 4: failed assertions are reported first failure only, through the backstop (R9) | Every assertion needs the evaluator of night-config 004 (`SerdeEvaluator`, R3), not released before phase 4 | Copying the assertion resolution of night-config into NTConfig (R9) duplicates a night-config feature; the interim is no worse than today (the first exception) and is lifted by T048 and T049 |
