# Quickstart: validate the configuration report end to end

Runnable checks that prove spec C works, from the automated suites to a manual console check. The API is in
[contracts/java-api.md](contracts/java-api.md), the categories and the console text in
[contracts/report.md](contracts/report.md).

## Prerequisites

- JDK 21 (Gradle toolchains download it).
- Spec B in the branch (NTSchema 0.1.0 resolved from `repo.neotamia.re/releases`, the schema generation).
- For phase 4: the night-config release holding specs 003 and 004, resolved from `repo.neotamia.re`.

## 1. Automated suites

```bash
./gradlew spotlessApply
./gradlew build
```

Expected: every test passes, among them:

| Suite | Proves |
|---|---|
| `modules/core` `ReadTreeValuesTest`, `ModelValueWalkerTest` | the read tree as a JSON value, the paths paired with the fields (R5, R7) |
| `modules/core` `LoadReportTest` | several errors in one report, paths with indices, enumeration values, type capacity, nothing deserialized on error (US1, SC-001) |
| `modules/core` `ImplicitConversionTest` | `decimal-for-integer`, `ntconfig:precision-loss`, probes, no anomaly for `BigInteger` text (FR-010 to FR-014) |
| `modules/core` `AdapterAndBackstopTest`, `ExplicitNullTest`, `ValidateApiTest` | adapter errors, a refused deserialization at its path, the explicit null, `validate` (FR-001, FR-004, R4, R21) |
| `modules/core` `MigrationValidationTest` | the migrated content is validated, current paths, nothing written on error (US1-8) |
| `modules/core` `ValidationWarningTest` | one `VALIDATION` warning per load, none when clean, log lines, a failing receiver (US2) |
| `modules/core` `DefaultFillTest` | an absent key takes its default with one `ntconfig:default-filled` warning in both modes, the file and the caller's `FileConfig` unchanged, list items filled from their class, `missing-key` when no default exists (FR-009, R27) |
| `modules/core` `StrictValidationTest`, `UnknownKeysDifferentialTest` | strict severities, per-call override, list paths, suggestion, report and detector agree (US4) |
| `modules/core` `DeclaredConstraintsTest`, `ConstraintSchemaParityTest`, `ConstraintFirstUseTest`, `AssertionReportTest`, `SaveViolationTest` | constraints in the report and in the schema (exclusive bounds, allowed values, exported assertions), adapted fields warned, first-use refusals through night-config, every assertion, a save of an invalid object refused (US3, SC-002, FR-005, FR-034) |
| every module, the existing suites, and `ExplicitNullTest` | files that loaded before still load in normal mode, but the explicit null one (SC-004) |
| `modules/core` `ValidationBudgetTest` | on each of 20 loads after the first, validating 1,000 keys adds less than 50 ms (SC-005) |

## 2. The demo, by hand

The root demo (`src/main/kotlin/Main.kt`, task of phase 5) writes `build/demo/broken.yml`, only when it does
not exist yet (so a fix made by hand survives the next run), with three errors
and an unknown key, loads it, and prints the message of the exception:

```bash
./gradlew runDemo
```

Expected: the output holds `broken.yml is not a valid configuration: 3 error(s)` followed by three `ERROR`
lines with their paths, as in [contracts/report.md](contracts/report.md#console-text); a second file,
`build/demo/lenient.yml`, loads with two `WARNING` lines logged (`unknown-key`, `decimal-for-integer`).

## 3. Console check (SC-003)

Prepare ten independent broken files, each with errors of other kinds (wrong types, bounds, enumeration
values, an explicit null, a typo of a key, a list item), from `build/demo/broken.yml` and nine variants
under `build/demo/sc003/`. For each one, give the file and the console output of its load to someone who
does not know the code (an administrator), who fixes it from the output alone: the participant opens
neither the code nor the documentation (SC-003), and only the file and the console output are given; then
load it again (the demo
does not rewrite an existing `broken.yml`; delete it to start again). Record in the PR of phase 5 the
number of files fixed on the first attempt: SC-003 is met at 9 out of 10 or more. The ten files prepared in
phase 5 are committed under [sc003/](sc003/) (`01-broken.yml` to `10-several.yml`), with the console
output of their strict load in [sc003/outputs.txt](sc003/outputs.txt); copy them to
`build/demo/sc003/` to run the check.

## 4. Strict mode

Automated: `StrictValidationTest`. By hand: calling `setStrictMode(true)` on the `NTConfig` instance of the
demo (`ntconfig.setStrictMode(true)` in `src/main/kotlin/Main.kt`, where the instance is the variable
`ntconfig`; an instance method) makes `lenient.yml` fail with two `ERROR` lines;
`ntconfig.load(path, Class, Strictness.LENIENT)` loads it again.

## 5. Constraints (phase 4)

Automated: `ConstraintSchemaParityTest` (a `port` with `@SerdeMin(1) @SerdeMax(65535)`: `70000`
gives `out-of-range` at `$.port`, and the generated schema holds `"minimum": 1, "maximum": 65535` for
the same field) and `SaveViolationTest` (saving `port = 70000` throws with the report and writes nothing). By hand:
`./gradlew :modules:core:test --tests 'ConstraintSchemaParityTest'`, then open the golden file it pins,
`modules/core/src/test/resources/schema/constrained.draft-07.json` (T044): the `port` of `Bounded` holds
`"minimum": 1, "maximum": 65535`. The demo model declares no constraint, so its schema shows none.
