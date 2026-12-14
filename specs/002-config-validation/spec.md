# Feature Specification: Configuration validation with path and reason, constraints and strict mode

**Feature Branch**: `docs/specs-roadmap` (spec only; the implementation will have its own branch)

**Created**: 2026-12-01

**Status**: Draft

**Input**: User description: split of the roadmap ([docs/roadmap.md](../../docs/roadmap.md), spec C). When a configuration is invalid, say exactly where and why; allow declaring constraints (bounds, pattern, lengths) checked on load and exported to the schema; report unknown keys and implicit conversions, with a strict mode that refuses them.

## Dependencies

- **NTSchema `001-schema-model-validation`**: report format (anomaly, categories, severity, path) and generic data validator. This spec reuses that format as is: paths in JSONPath RFC 9535 (`$.servers[2].port`), categories identified by a stable text code, default severity aligned with JSON Schema and replaceable per category through the validation options. NTConfig adds its own categories, prefixed `ntconfig:`.
- **NTConfig `001-editor-schema`**: translation of the configuration model to a schema model; the constraints declared here are exported there.
- **Fix "unknown keys reported, backup, comments kept"** (outside spec-kit, delivered by the PRs #45 and #48): this spec replaces its provisional unknown-key detection with the validation report. The fix already provides the receiver (`NTConfigWarningHandler`, `System.Logger` log by default, receiver exception with no effect on the operation), the strict mode (`setStrictMode`, `Strictness` per call of `save`, `load`, `migrateAndLoad` or `loadAndUpdate`; the overloads taking a `String` path do not take it, and a strict load of a root `Saveable` model does not check unknown keys, only the following save refuses them) and the backup before any removal: FR-021, FR-022, FR-040 and FR-042 are therefore already satisfied. This spec extends those APIs instead of creating others: the receiver gets the validation report (FR-020) in addition to the current warnings (`UNKNOWN_KEYS`, `UNREADABLE_FILE`, `MIGRATION_HOOK_FAILED`), and the strict mode also applies to implicit conversions.

## Current behaviour (reference)

The current conversion is already strict on types: wrong type, capacity overflow (`3000000000` in a 32-bit integer) and unknown enumeration value (exact comparison, case-sensitive) make the load fail, **at the first error, with no path**. It accepts three conversions without reporting anything:

- a decimal with a zero fractional part to an integer (`25565.0` → `25565`);
- any number to a double-precision decimal, including a 64-bit integer too large to be represented exactly (loss of precision);
- an integer to a single-precision decimal when the value is exactly representable;
- to an arbitrary-precision number, any value whose text is a number, including a text (`"123"`) (`dev` branch of the fork).

The `dev` branch of the fork also reads dates, times and instants from text; a badly formed text makes the load fail.

This spec replaces the failure at the first error with a complete report, and makes those conversions visible.

## Actors

- **Mod/plugin developer**: declares constraints and mode, receives reports and warnings.
- **Server administrator**: reads the report in the console when their configuration is refused or doubtful. Often with no editor configured: the report is their only feedback.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Precise validation report (Priority: P1)

When the configuration file is invalid, the administrator gets a report listing all the errors, each with its full path (list index included), what was expected, what was found and a readable message. The developer can also validate a file without loading it.

**Why this priority**: Current errors stop at the first exception, with no usable path.

**Independent Test**: Prepare a file with several errors of different kinds, validate, check that each error is reported once with the right path and the right reason.

**Acceptance Scenarios**:

1. **Given** a file where `servers[2].port` is `"abc"`, **When** the configuration is validated, **Then** the report contains a "wrong type" error at the path `$.servers[2].port`, expected "integer", found `"abc"`.
2. **Given** a file with three independent errors, **When** it is validated, **Then** the report contains the three.
3. **Given** a valid file, **When** it is validated, **Then** the report is empty and indicates a success.
4. **Given** an unknown enumeration value, **When** the file is validated, **Then** the report lists the allowed values.
5. **Given** an invalid file, **When** the developer loads the configuration, **Then** the load fails with an error carrying the complete report; the developer can also get the report without triggering a failure.
6. **Given** a declared assertion on a field that fails, **When** the file is validated, **Then** the error carries the path of the field and the message of the assertion.
7. **Given** `3000000000` for a 32-bit integer field, **When** the file is validated, **Then** the report contains an "out of bounds" error indicating the bounds of the type.
8. **Given** a file at an old version, **When** it is loaded with migration, **Then** validation applies to the migrated content, and the reported paths are those of the current version.

---

### User Story 2 - Warnings received by the developer (Priority: P1)

Anomalies that do not block the load (implicit conversions, unknown keys) are passed to a receiver the developer registers, typically to write them to their mod's log. With no receiver registered, they are written to the standard log of the platform.

**Why this priority**: Without a channel for warnings, non-strict validation would be silent and typos would stay invisible.

**Independent Test**: Register a receiver, load a file containing an unknown key and `25565.0` for an integer: the receiver gets a report containing exactly those two warnings, and the load succeeds.

**Acceptance Scenarios**:

1. **Given** a registered receiver, **When** a load succeeds with warnings, **Then** the receiver gets the report of the warnings of that load once, with the file concerned.
2. **Given** a load with no warning, **When** it succeeds, **Then** the receiver is not called.
3. **Given** no receiver registered, **When** a load produces warnings, **Then** they are written to the standard log of the platform, one line per anomaly, at warning level.
4. **Given** a receiver that throws an error, **When** it is called, **Then** the load is not compromised and the error of the receiver is reported in the standard log.

---

### User Story 3 - Declarative constraints applied everywhere (Priority: P2)

The developer declares on a field numeric bounds, a text pattern or minimum and maximum lengths/sizes. Those constraints are checked on load and appear in the schema for the editor, from a single declaration.

**Why this priority**: A single source of truth prevents the schema and the runtime from diverging; that is what gives validation its value.

**Independent Test**: Annotate `port` with a 1–65535 bound; check that `70000` is rejected on load with the "out of bounds" reason and that the generated schema contains the same bound.

**Acceptance Scenarios**:

1. **Given** a field bounded between 1 and 65535, **When** the file contains `70000`, **Then** validation reports "out of bounds" at that path and the schema contains the same bound.
2. **Given** a text field subject to a pattern, **When** the value does not match, **Then** validation reports "pattern not matched" with the expected pattern.
3. **Given** a list of maximum size 5, **When** the file contains 6, **Then** validation reports a size error.
4. **Given** an inconsistent constraint (min > max, invalid pattern), **When** the model is used for the first time, **Then** NTConfig fails immediately with a message naming the field, before any file read.
5. **Given** a default value that violates its own constraint, **When** the model is used for the first time, **Then** NTConfig fails with a message naming the field.
6. **Given** a declared bound wider than the capacity of the type of the field, **When** the model is used, **Then** the effective bound is the intersection of the two.

---

### User Story 4 - Strict mode (Priority: P2)

The developer enables a strict mode, globally or for a given load. The anomalies that are warnings in normal mode (implicit conversions, unknown keys) become errors and make the load fail.

**Why this priority**: Lets demanding developers (and tests) refuse any doubtful file, without imposing that behaviour by default.

**Independent Test**: Load a file containing `prot: 25565` (typo for `port`) and `ratio: 2.0` for an integer, in normal mode then in strict mode.

**Acceptance Scenarios**:

1. **Given** normal mode (default), **When** the file contains an unknown key, **Then** the load succeeds, an "unknown key" warning is passed to the receiver, and the key is removed on save after a backup of the file.
2. **Given** strict mode, **When** the file contains unknown keys or implicit conversions, **Then** the load fails with a report listing each of them as an error.
3. **Given** strict mode enabled globally, **When** a precise load asks for normal mode, **Then** that load runs in normal mode (and the other way round).
4. **Given** an unknown key in a list item, **When** it is reported, **Then** its path includes the index.
5. **Given** any mode, **When** the configuration is saved, **Then** no key is removed without being reported nor backed up.
6. **Given** an unknown key that closely resembles a known key (`prot` / `port`), **When** it is reported, **Then** the message suggests the known key.

---

### Edge Cases

- **Key absent from the file**: never an anomaly (filled with the default value).
- **Explicit null value** for a field that does not accept it: "missing value" anomaly.
- **64-bit integer too large for a double-precision decimal**: "loss of precision" anomaly, warning in normal mode and error in strict mode, like the other implicit conversions.
- **Model dictionaries** (free keys): their keys are never "unknown".
- **Schema reference key in JSON**: never reported as unknown.
- **Fields converted by an adapter**: the conversion error of the adapter is reported as an anomaly at the path of the field, with the message of the adapter.
- **Assertions and constraints on the same field**: all violations are reported, not only the first.
- **Keys removed by a migration**: do not appear as unknown after migration.
- **YAML 1.2 booleans** (`yes`/`on` are strings): reported as "wrong type", with an indication in the message.
- **Enumerations**: case matters; a value that differs only by case is reported with a suggestion.

## Requirements *(mandatory)*

### Functional Requirements

**Validation**

- **FR-001**: NTConfig MUST allow validating a file against a configuration model without loading the configuration, and return a report in the NTSchema format.
- **FR-002**: Validation MUST be active on every load; it replaces the failure at the first error with a complete report.
- **FR-003**: The report MUST contain every detected anomaly (type, missing value, type capacity, format, enumeration, constraints, assertions, unknown keys, implicit conversions, adapter errors), each with full path, category, severity, expected, found and message.
- **FR-004**: Loading a file whose report contains at least one error MUST fail with an error carrying the complete report.
- **FR-005**: The assertions already declarable on fields MUST appear in the report with the path of the field, instead of interrupting the load at the first one.
- **FR-006**: On a load with migration, validation MUST apply to the migrated content.
- **FR-007**: The report MUST have a readable text representation, one line per anomaly, suited to a server console.
- **FR-008**: A value exceeding the capacity of the numeric type of the field MUST be an "out of bounds" error indicating the bounds of the type.

**Implicit conversions**

- **FR-010**: A decimal with a zero fractional part provided for an integer MUST produce an "integer expected, decimal found" anomaly.
- **FR-011**: An integer whose conversion to a decimal loses precision MUST produce a "loss of precision" anomaly.
- **FR-013**: A text converted to a number (arbitrary-precision numbers) MUST produce a "number expected, text found" anomaly.
- **FR-014**: A badly formed text for a date, a time, an instant or another type read from text MUST produce an "invalid format" error indicating the expected format.
- **FR-012**: Those anomalies MUST be warnings in normal mode and errors in strict mode. "Integer expected, decimal found" is an NTSchema category, warning by default, which NTConfig turns into an error in strict mode; "loss of precision" and "number expected, text found" are NTConfig categories (`ntconfig:precision-loss`, `ntconfig:text-as-number`).

**Warnings**

- **FR-020**: The developer MUST be able to register, on the NTConfig instance, a receiver that gets the report of the warnings of each successful load that produces some, with the file concerned.
- **FR-021**: With no receiver registered, the warnings MUST be written to the standard log of the platform, at warning level, with no additional dependency.
- **FR-022**: An error thrown by the receiver MUST NOT make the load fail.

**Constraints**

- **FR-030**: The developer MUST be able to declare on a field: numeric bounds, text pattern, minimum/maximum text length, minimum/maximum collection size.
- **FR-031**: Each constraint MUST be checked at validation and exported to the schema (spec `001-editor-schema`) from the same declaration.
- **FR-032**: Inconsistent constraints and default values that violate their constraints MUST be detected at the first use of the model, with the field at fault.
- **FR-033**: The effective bound of a numeric field MUST be the intersection of the declared bound and the capacity of its type.

**Strict mode and unknown keys**

- **FR-040**: Strict mode MUST be disabled by default, enableable globally on the NTConfig instance and changeable for a given load.
- **FR-041**: Unknown keys MUST produce the NTSchema "unknown key" anomaly (error by default): in normal mode, NTConfig turns it into a warning through the validation options; in strict mode, it stays an error.
- **FR-044**: Anomalies specific to NTConfig MUST use NTSchema categories prefixed `ntconfig:` (at least: loss of precision, number expected/text found, failed assertion, adapter error), with a stable, documented code.
- **FR-042**: No key MUST be removed without having been reported and without a prior backup of the file; in strict mode, nothing is written.
- **FR-043**: The message of an unknown key MUST suggest the closest known key when it is close enough.

### Key Entities

- **Validation report**: defined by NTSchema (JSONPath paths, open categories, replaceable default severities); enriched here with the `ntconfig:` categories (assertion, adapter, implicit conversions).
- **Constraint**: rule declared on a field, checked and exported.
- **Strict mode**: global setting, changeable per load, that turns warnings into errors.
- **Warning receiver**: registered on the NTConfig instance; by default, the standard log of the platform.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: For a file with N independent errors, the report contains exactly N, each with a path that locates the value with no other information.
- **SC-002**: Constraints are identical (same bounds, same pattern) in the schema and in the validation behaviour for 100% of the test cases.
- **SC-003**: In a user test, an administrator fixes an invalid file from the console report alone, without opening the code or the documentation, in 9 cases out of 10.
- **SC-004**: In normal mode, 100% of the files that the previous version loaded successfully still load (with warnings where applicable).
- **SC-005**: Validating a configuration of 1 000 keys adds less than 50 ms to the load.

## Assumptions

- The library is not yet used in production: the changes in error behaviour (complete report instead of the first exception) are acceptable.
- Line numbers do not appear in the report: the reading layer provides no positions. The full path is the location identifier.
- The messages are in English; the category and the values let a developer translate them.
- Validation relies on the configuration model and its generated schema, not on a JSON schema provided by a third party.
- The standard log of the platform is the JDK one; in a Minecraft environment, the developer registers a receiver that writes to their mod's log.

### Out of scope

- Keeping unknown keys in the file (ruled out, see the roadmap).
- Public severity setting per category on the NTConfig side: NTConfig uses the NTSchema option internally for strict mode; the receiver can filter by itself.
- Conditional constraints between fields ("if A then B") in this version.
- Line numbers.
- Validation through night-config's configuration specification (`ConfigSpec`).
