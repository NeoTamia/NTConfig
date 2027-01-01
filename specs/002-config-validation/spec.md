# Feature Specification: Configuration validation with path and reason, constraints and strict mode

**Feature Branch**: `plan/002-config-validation` (spec and plan; each phase of the implementation has its own branch)

**Created**: 2026-12-01

**Status**: Draft

**Input**: User description: split of the roadmap ([docs/roadmap.md](../../docs/roadmap.md), spec C). When a configuration is invalid, say exactly where and why; allow declaring constraints (bounds, pattern, lengths) checked on load and exported to the schema (declared with the serde constraint annotations of night-config, decision of the user of 2026-12-28); report unknown keys and implicit conversions, with a strict mode that refuses them.

## Dependencies

- **NTSchema `001-schema-model-validation`**: report format (anomaly, categories, severity, path) and generic data validator. This spec reuses that format as is: paths in JSONPath RFC 9535 (`$.servers[2].port`), categories identified by a stable text code, default severity aligned with JSON Schema and overridable per category through the validation options. NTConfig adds its own categories, prefixed `ntconfig:`.
- **NTConfig `001-editor-schema`**: translation of the configuration model to a schema model; the constraints read here are exported there, through its field contributors.
- **night-config `004-serde-constraints`** (night-config repository, planned, under review): the declarative constraint annotations of the serde layer (numeric bounds, inclusive or exclusive, text pattern in a portable subset of ECMA-262, text length, collection size, allowed text values), checked by night-config itself on read and on write with every violation collected, readable by another library, and an evaluator that reports every failed assertion and constraint of a read or a write without throwing. It requires night-config spec 003 (the key description of the engines). NTConfig does not declare constraints of its own: it reads those declarations, exports them into the schema and reports their violations. Only User Story 3 and the assertions of FR-005 depend on it; its release comes before the implementation of that story.
- **Fix "unknown keys reported, backup, comments kept"** (outside spec-kit, delivered by the PRs #45 and #48): this spec replaces its provisional unknown-key detection with the validation report. The fix already provides the receiver (`NTConfigWarningHandler`, `System.Logger` log by default, receiver exception with no effect on the operation), the strict mode (`setStrictMode`, `Strictness` per call of `save`, `load`, `migrateAndLoad` or `loadAndUpdate`; the overloads taking a `String` path do not take it, and a strict load of a root `Saveable` model does not check unknown keys, only the following save refuses them) and the backup before any removal: FR-021, FR-022, FR-040 and FR-042 are therefore already satisfied. This spec extends those APIs instead of creating others: the receiver gets the validation report (FR-020) in addition to the current warnings (`UNKNOWN_KEYS`, `UNREADABLE_FILE`, `MIGRATION_HOOK_FAILED`), and the strict mode also applies to implicit conversions.

## Current behaviour (reference)

The current conversion is already strict on types: wrong type, capacity overflow (`3000000000` in a 32-bit integer) and unknown enumeration value (exact comparison, case-sensitive) make the load fail, **at the first error, with no path**. It accepts four conversions without reporting anything:

- a decimal with a zero fractional part to an integer (`25565.0` → `25565`);
- any number to a double-precision decimal, including a 64-bit integer too large to be represented exactly (loss of precision);
- an integer to a single-precision decimal when the value is exactly representable;
- to an arbitrary-precision number (`BigInteger`, `BigDecimal`), any value whose text is a number, including a text (`"123"`). It is the form the fork writes them in (their `toString()`), so it is not an implicit conversion but one of their two normal forms, and stays silent (see Clarifications).

The `dev` branch of the fork also reads dates, times and instants from text; a malformed text makes the load fail.

A plain load of a file that lacks a key of the model fails with "Missing configuration entry", at the first missing key, unless a `@SerdeDefault(IS_MISSING)` applies; only the loads with migration merge the file with the defaults of the model.

This spec replaces the failure at the first error with a complete report, and makes the first three conversions visible.

## Clarifications

### Session 2026-12-28

- Q: Who declares the constraints (bounds, pattern, lengths, sizes)? → A: night-config, with new declarative annotations of its serde layer (night-config spec 004), checked by night-config itself; NTConfig reads them, exports them into the schema and reports their violations (decision of the user).
- Q: night-config throws at the first violation while deserializing; how does NTConfig report all of them? → A: NTConfig validates the read tree before deserializing it and deserializes only a tree whose report holds no error, so the check of night-config never fires first; if it fires anyway (a divergence between the two checks), its exception is caught and reported as an anomaly at the path of the field.
- Q: The fork writes `BigInteger` and `BigDecimal` as text; is a text read for them a "number expected, text found" warning? → A: No. A numeric text and a number are both normal forms for those two types: no anomaly, and the category `ntconfig:text-as-number` is dropped (former FR-013). The user documentation explains it. A text for any other numeric type stays a "wrong type" error.
- Q: A key of the model absent from the file makes a plain load fail today; what now? → A: On every load, the key takes the default value of the model, and NTConfig warns for each filled key; a load does not modify the file (decision of the user, 2026-12-29).
- Q: An explicit null (an empty `port:` in YAML) for a field that does not accept null loaded before; what now? → A: A "missing value" error in every mode, the same verdict as the schema of spec `001-editor-schema`; SC-004 names it as its only exception.

## Actors

- **Mod/plugin developer**: declares constraints and mode, receives reports and warnings.
- **Server administrator**: reads the report in the console when their configuration is refused or questionable. Often with no editor configured: the report is their only feedback.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Precise validation report (Priority: P1)

When the configuration file is invalid, the administrator gets a report listing all the errors, each with its full path (list index included), what was expected, what was found and a readable message. The developer can also validate a file without loading it.

**Why this priority**: Current errors stop at the first exception, with no usable path.

**Independent Test**: Prepare a file with several errors of different kinds, validate, check that each error is reported once with the right path and the right reason.

**Acceptance Scenarios**:

1. **Given** a file where `servers[2].port` is `"abc"`, **When** the configuration is validated, **Then** the report contains a "wrong type" error at the path `$.servers[2].port`, expected "integer", found `"abc"`.
2. **Given** a file with three independent errors, **When** it is validated, **Then** the report contains all three.
3. **Given** a valid file, **When** it is validated, **Then** the report is empty and indicates a success.
4. **Given** an unknown enumeration value, **When** the file is validated, **Then** the report lists the allowed values.
5. **Given** an invalid file, **When** the developer loads the configuration, **Then** the load fails with an error carrying the complete report; the developer can also get the report without triggering a failure.
6. **Given** a declared assertion on a field that fails, **When** the file is validated, **Then** the error carries the path of the field and the message of the assertion.
7. **Given** `3000000000` for a 32-bit integer field, **When** the file is validated, **Then** the report contains an "out of bounds" error indicating the bounds of the type.
8. **Given** a file at an old version, **When** it is loaded with migration, **Then** validation applies to the migrated content, and the reported paths are those of the current version.

---

### User Story 2 - Warnings received by the developer (Priority: P1)

Anomalies that do not block the load (implicit conversions, unknown keys, keys filled with their default value) are passed to a receiver the developer registers, typically to write them to their mod's log. With no receiver registered, they are written to the standard log of the platform.

**Why this priority**: Without a channel for warnings, non-strict validation would be silent and typos would stay invisible.

**Independent Test**: Register a receiver, load a file containing an unknown key and `25565.0` for an integer: the receiver gets a report containing exactly those two warnings, and the load succeeds.

**Acceptance Scenarios**:

1. **Given** a registered receiver, **When** a load succeeds with warnings, **Then** the receiver gets the report of the warnings of that load once, with the file concerned.
2. **Given** a load with no warning, **When** it succeeds, **Then** the receiver is not called.
3. **Given** no receiver registered, **When** a load produces warnings, **Then** they are written to the standard log of the platform, one line per anomaly, at warning level.
4. **Given** a receiver that throws an error, **When** it is called, **Then** the load is not compromised and the error of the receiver is reported in the standard log.
5. **Given** a file without the key `port` of the model, **When** it is loaded, in normal or in strict mode, **Then** the load succeeds with the default value of `port`, the receiver gets a "default value used" warning at `$.port`, and the file is unchanged.

---

### User Story 3 - Declarative constraints applied everywhere (Priority: P2)

The developer declares on a field, with the serde constraint annotations of night-config, numeric bounds, a text pattern or minimum and maximum lengths/sizes. NTConfig reads those declarations: every violation appears in the complete report on load, and the same constraints appear in the schema for the editor, from a single declaration.

**Why this priority**: A single source of truth prevents the schema and the runtime from diverging; that is what gives validation its value.

**Independent Test**: Annotate `port` with a 1 to 65535 bound of night-config; check that `70000` is rejected on load with the "out of bounds" reason, in a report that also holds the other errors of the file, and that the generated schema contains the same bound.

**Dependency**: night-config spec 004 released; the other stories are built before it.

**Acceptance Scenarios**:

1. **Given** a field bounded between 1 and 65535, **When** the file contains `70000`, **Then** validation reports "out of bounds" at that path and the schema contains the same bound.
2. **Given** a text field subject to a pattern, **When** the value does not match, **Then** validation reports "pattern not matched" with the expected pattern.
3. **Given** a list of maximum size 5, **When** the file contains 6, **Then** validation reports a size error.
4. **Given** an inconsistent constraint (min > max, invalid pattern), **When** the model is used for the first time, **Then** NTConfig fails immediately with a message naming the field, before any file read.
5. **Given** a default value that violates its own constraint, **When** the model is used for the first time, **Then** NTConfig fails with a message naming the field.
6. **Given** a declared bound wider than the capacity of the type of the field, **When** the model is used, **Then** the effective bound is the intersection of the two.
7. **Given** a file with two fields out of their declared bounds, **When** it is loaded, **Then** the report holds both violations, and the load fails with that report, not with the first exception of night-config.
8. **Given** a text field restricted to allowed values, **When** the file contains another text, **Then** validation reports "not in the enumeration" with the allowed values, and the schema lists them as an enumeration.
9. **Given** a field with an exclusive bound (greater than 0), **When** the file contains `0`, **Then** validation reports "out of bounds", and the schema holds the same exclusive bound.
10. **Given** an object that violates its declared constraints or assertions, **When** the developer saves it, **Then** the save fails with a report of every violation, and nothing is written.

---

### User Story 4 - Strict mode (Priority: P2)

The developer enables a strict mode, globally or for a given load. The anomalies that are warnings in normal mode (implicit conversions, unknown keys) become errors and make the load fail.

**Why this priority**: Lets demanding developers (and tests) refuse any questionable file, without imposing that behaviour by default.

**Independent Test**: Load a file that holds every key of the model, plus an unknown key `prot: 25565` and `ratio: 2.0` for an integer, in normal mode then in strict mode: two warnings in normal mode, two errors in strict mode. (A file where `prot` replaces `port` also gives the warning of `port` filled with its default, in both modes: see the edge case of a typo.)

**Acceptance Scenarios**:

1. **Given** normal mode (default), **When** the file contains an unknown key, **Then** the load succeeds, an "unknown key" warning is passed to the receiver, and the key is removed on save after a backup of the file.
2. **Given** strict mode, **When** the file contains unknown keys or implicit conversions, **Then** the load fails with a report listing each of them as an error.
3. **Given** strict mode enabled globally, **When** a specific load asks for normal mode, **Then** that load runs in normal mode (and vice versa).
4. **Given** an unknown key in a list item, **When** it is reported, **Then** its path includes the index.
5. **Given** any mode, **When** the configuration is saved, **Then** no key is removed without a report and a backup.
6. **Given** an unknown key that closely resembles a known key (`prot` / `port`), **When** it is reported, **Then** the message suggests the known key.

---

### Edge Cases

- **Key absent from the file**: filled with the default value of the model and reported as a warning, in normal and in strict mode; the load does not modify the file. A load with migration takes the values of the template it is given; a load into an existing object keeps the value that object holds. A key whose default cannot be built (inside a list item whose class has no default instance) is an error at its path. The version key, when absent, takes the template of a load with migration, and on a plain load the default version the model declares for an absent version (never the current version, so a later migration still runs).
- **A model that night-config cannot build** (neither a constructor without arguments nor a record with a public constructor): its constraints are still checked one field at a time, except on a field whose read replaces or skips the value of the file, which the load checks itself; its assertions are reported on load at the first failure only; a validation without loading says which assertions and constraints were not checked, and that the conversion of the file was not checked. A class whose constructor without arguments is not public, or throws, also gets that last warning (the load into a new object cannot build it either).
- **A root model claimed by a type adapter**: the night-config checks of the root are skipped, the load and the validation behave as without them, and the report warns that the root was not evaluated.
- **A load of a file that does not exist** (a plain load, not a load with migration, which creates the file from its template as today): fails with an error naming the path, and creates no file. A validation without loading of a missing file fails the same way and creates nothing.
- **An existing empty file**: loads with every default value and one warning per filled key.
- **A record as the root of a configuration**: no load can fill a record root whose components are read today (its load already fails, so nothing that loads today is refused; a record whose components are all skipped on read loads as a no-op and gets no error); a validation without loading reports it as an error saying to use a class with a constructor without arguments (a load path for records is out of scope).
- **Keys NTConfig never writes** (skipped on save by a condition, or always skipped on save but read): absent from the file, they are not reported and night-config gives them their usual value.
- **Explicit null on a field whose read replaces or skips a null** (a default value provider for null, a skip whose condition is null, or a custom skip): accepted, as today, even with a "not null" assertion; a default or a skip for empty values does not concern a null.
- **Explicit null value** for a field that does not accept it (a primitive, or a reference type that is neither `@Nullable` nor null by default, the rule of spec `001-editor-schema`): "missing value" error in every mode, with a message that tells to remove the key or to accept null.
- **Arbitrary-precision numbers** (`BigInteger`, `BigDecimal`): a numeric text and a number are both accepted with no anomaly; a text that is not a number is an error.
- **Non-finite numbers** (`.nan`, `.inf`): accepted as today for a double-precision field, and an infinity for a single-precision field; a NaN for a single-precision field, or a non-finite number for any other field, is a "wrong type" error (the fork refuses those today).
- **Constraint on a field converted by an adapter**: checked by night-config on the Java value and reported on load and save; not in the schema (the shape written in the file is unknown), and the schema generation warns the developer.
- **Assertions on records**: night-config asserts no component of a record on read; none is reported.
- **Several failed conditions on one field**: each is reported on its own, at the same path.
- **An assertion failure night-config cannot locate** (an object built by a custom deserializer, or an assertion of a load whose checks stopped on another error): reported at the root, with a message naming the field and its class.
- **A check of night-config that fires although the report had no error** (the two checks disagree): reported as an error at the path of the field when night-config names it, at the root otherwise, with the message of night-config, never as a bare exception.
- **64-bit integer too large for a double-precision decimal**: "loss of precision" anomaly, warning in normal mode and error in strict mode, like the other implicit conversions.
- **Integer beyond a signed 64-bit integer for a decimal field**: in YAML, "loss of precision" error in every mode, since the fork has no conversion for it; in JSON and TOML the parser wraps such an integer silently into another value, a known night-config gap that the report cannot see. A big decimal (only from a configuration changed in memory) is treated like the YAML integer.
- **Number a single-precision field cannot hold exactly** (`16777217` for a `float`): "loss of precision" error in every mode where the fork refuses the conversion (a boxed `Float`, a lossy decimal); a warning (an error in strict mode) where it takes the value rounded (an integer for a primitive `float`), as for a `double`.
- **Load with migration that replaces the file by the defaults** (merge strategy "override"): the content of the file is not loaded, so it is not validated; the file is replaced after a backup, as today.
- **Model dictionaries** (free keys): their keys are never "unknown".
- **Schema reference key in JSON**: never reported as unknown.
- **Fields converted by an adapter**: the conversion error of the adapter is reported as an anomaly at the path of the field, with the message of the adapter.
- **Assertions and constraints on the same field**: all violations are reported, not only the first.
- **Keys removed by a migration**: do not appear as unknown after migration.
- **YAML 1.2 booleans** (`yes`/`on` are strings): reported as "wrong type", with an indication in the message.
- **Enumerations**: case matters; a value that differs only by case is reported with a suggestion.
- **A typo of a key** (`prot` written for `port`): the unknown key and the key filled with its default are both reported, and each message names the other.
- **A value filled from the template or the object of the load that the validation refuses**: reported at its path, with a message saying where the value came from.

## Requirements *(mandatory)*

### Functional Requirements

**Validation**

- **FR-001**: NTConfig MUST allow validating a file against a configuration model without loading the configuration into any object of the caller, and return a report in the NTSchema format; the conversion of the file runs on a throwaway instance, so the report holds every error a load would meet.
- **FR-002**: Validation MUST be active on every load; it replaces the failure at the first error with a complete report. The read tree (after migration, if any) is validated before it is deserialized, and a tree whose report holds an error is not deserialized.
- **FR-003**: The report MUST contain every detected anomaly (type, missing value, type capacity, format, enumeration, constraints, assertions, unknown keys, implicit conversions, adapter errors), each with full path, category, severity, expected, found and message.
- **FR-004**: Loading a file whose report contains at least one error MUST fail with an error carrying the complete report. An exception of the deserialization that the report did not foresee (a check of night-config that disagrees with the report) MUST be reported as an anomaly at the path of the field when night-config names it, at the root otherwise.
- **FR-005**: The assertions already declarable on fields (`@SerdeAssert` of night-config) MUST appear in the report with the path of the field, every failed one, instead of interrupting the load at the first one. Those JSON Schema can express (not null, not empty) MUST also be exported to the schema, except where FR-031 leaves a constraint out of the schema.
- **FR-006**: On a load with migration, validation MUST apply to the migrated content.
- **FR-007**: The report MUST have a readable text representation, one line per anomaly, suited to a server console.
- **FR-008**: A value exceeding the capacity of the numeric type of the field MUST be an "out of bounds" error indicating the bounds of the type.
- **FR-009**: On every load, a key of the model absent from the file MUST take its default value (the template a load with migration is given, the object a load fills, the defaults of the model otherwise) and produce one warning per filled key (path and value), in normal and in strict mode, before the validation of the other anomalies; a load MUST NOT modify the file. The version key takes the default version the model declares for an absent version on a plain load (the template on a load with migration), and keys NTConfig never writes are left to night-config without a warning.

**Implicit conversions**

- **FR-010**: A decimal with a zero fractional part provided for an integer MUST produce an "integer expected, decimal found" anomaly.
- **FR-011**: An integer whose conversion to a decimal loses precision MUST produce a "loss of precision" anomaly.
- **FR-014**: A malformed text for a date, a time, an instant or another type read from text MUST produce an "invalid format" error indicating the expected format.
- **FR-012**: The anomalies of FR-010 and FR-011 MUST be warnings in normal mode and errors in strict mode, except a number that a single-precision field cannot hold exactly, which is an error in every mode (the load cannot convert it). "Integer expected, decimal found" is an NTSchema category, warning by default, which NTConfig turns into an error in strict mode; "loss of precision" is an NTConfig category (`ntconfig:precision-loss`). A numeric text read for an arbitrary-precision number is not an implicit conversion (the form the fork writes): no anomaly, and the documentation says so (former FR-013, withdrawn).

**Warnings**

- **FR-020**: The developer MUST be able to register, on the NTConfig instance, a receiver that gets the report of the warnings of each successful load that produces some, with the file concerned.
- **FR-021**: With no receiver registered, the warnings MUST be written to the standard log of the platform, at warning level, with no additional dependency.
- **FR-022**: An error thrown by the receiver MUST NOT make the load fail.

**Constraints**

- **FR-030**: NTConfig MUST read the constraints declared on a field with the serde constraint annotations of night-config (night-config spec 004): numeric bounds (inclusive or exclusive), text pattern, minimum/maximum text length, minimum/maximum collection size, allowed text values. NTConfig declares no constraint annotation of its own.
- **FR-031**: Each constraint MUST be checked at validation, reported in the complete report, and exported to the schema (spec `001-editor-schema`) from the same declaration that night-config checks, except where the schema cannot give the verdict of night-config (a field converted by a type adapter, the text form of an arbitrary-precision number, a field whose read replaces or skips the value of the file, a "not empty" assertion on a nested section): such a constraint is checked and reported but not exported, with a warning of the schema generation.
- **FR-032**: Inconsistent constraints and default values that violate their constraints MUST be detected at the first use of the model, with the field at fault. NTConfig relies on night-config to refuse an inconsistent declaration and reports that refusal; it refuses itself only a pattern the schema validator cannot check.
- **FR-033**: The effective bound of a numeric field MUST be the intersection of the declared bound and the capacity of its type.
- **FR-034**: Saving an object that violates its declared constraints or its assertions MUST fail with an error carrying a report of every violation, before anything is written.

**Strict mode and unknown keys**

- **FR-040**: Strict mode MUST be disabled by default, can be enabled globally on the NTConfig instance and overridden for a given load.
- **FR-041**: Unknown keys MUST produce the NTSchema "unknown key" anomaly (error by default): in normal mode, NTConfig turns it into a warning through the validation options; in strict mode, it stays an error.
- **FR-044**: Anomalies specific to NTConfig MUST use NTSchema categories prefixed `ntconfig:` (at least: loss of precision, failed assertion, adapter error, disagreement of the deserialization), with a stable, documented code.
- **FR-042**: A key MUST NOT be removed without having been reported and without a prior backup of the file; in strict mode, nothing is written.
- **FR-043**: The message of an unknown key MUST suggest the closest known key when it is close enough.

### Key Entities

- **Validation report**: defined by NTSchema (JSONPath paths, open categories, overridable default severities); enriched here with the `ntconfig:` categories (assertion, adapter, implicit conversions).
- **Constraint**: rule declared on a field with a serde constraint annotation of night-config, read by NTConfig, checked in the report and exported to the schema.
- **Strict mode**: global setting, changeable per load, that turns the warnings of questionable content (unknown keys, implicit conversions) into errors; a key filled with its default value stays a warning.
- **Warning receiver**: registered on the NTConfig instance; by default, the standard log of the platform.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: For a file with N independent errors, the report contains exactly N, each with a path that locates the value with no other information.
- **SC-002**: Constraints are identical (same bounds, same pattern) in the schema and in the validation behaviour for 100% of the test cases, except the constraints FR-031 leaves out of the schema, each of which has a warning of the schema generation.
- **SC-003**: In a user test, an administrator fixes an invalid file from the console report alone, without opening the code or the documentation, in 9 cases out of 10.
- **SC-004**: In normal mode, 100% of the files that the previous version loaded successfully still load (with warnings where applicable), except a file holding an explicit null for a field that does not accept it, which now fails with a "missing value" error (see Clarifications).
- **SC-005**: Validating a configuration of 1,000 keys adds less than 50 ms to every load of that configuration after the first one in the same application run.

## Assumptions

- The library is not yet used in production: the changes in error behaviour (complete report instead of the first exception) are acceptable.
- Line numbers do not appear in the report: the reading layer provides no positions. The full path is the location identifier.
- The messages are in English; the category and the values let a developer translate them.
- Validation relies on the configuration model and its generated schema, not on a JSON schema provided by a third party.
- The standard log of the platform is the JDK one; in a Minecraft environment, the developer registers a receiver that writes to their mod's log.
- night-config spec 004 exposes, to another library, what is declared on a field (kind of constraint and its values), a check of every violation of an object, and an evaluator of the reads and writes that reports every failed assertion and constraint without throwing (its API as planned on 2026-12-29); it may change slightly during its review.
- The pattern dialect is decided by night-config spec 004 (a portable subset of ECMA-262, with the ECMA-262 meaning); the report relies on the verdict of the NTSchema validator, and a pattern it cannot check is refused at the first use of the model.

### Out of scope

- Keeping unknown keys in the file (ruled out, see the roadmap).
- Public severity setting per category on the NTConfig side: NTConfig uses the NTSchema option internally for strict mode; the receiver can filter by itself.
- Conditional constraints between fields ("if A then B") in this version.
- Line numbers.
- Validation through night-config's configuration specification (`ConfigSpec`).
- Constraint annotations defined by NTConfig: the declarations belong to night-config (spec 004).
- Constraints on the items of a collection (type-use annotations): night-config spec 004 declares constraints on fields and record components only.
- A "number expected, text found" anomaly for arbitrary-precision numbers (withdrawn, see Clarifications).
