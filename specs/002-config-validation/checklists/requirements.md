# Specification Quality Checklist: Configuration validation with path and reason, constraints and unknown-key policy

**Purpose**: Validate specification completeness and quality before proceeding to planning
**Created**: 2026-12-01
**Feature**: [spec.md](../spec.md)

## Content Quality

- [x] No implementation details (languages, frameworks, APIs)
- [x] Focused on user value and business needs
- [x] Written for non-technical stakeholders
- [x] All mandatory sections completed

## Requirement Completeness

- [x] No [NEEDS CLARIFICATION] markers remain
- [x] Requirements are testable and unambiguous
- [x] Success criteria are measurable
- [x] Success criteria are technology-agnostic (no implementation details)
- [x] All acceptance scenarios are defined
- [x] Edge cases are identified
- [x] Scope is clearly bounded
- [x] Dependencies and assumptions identified

## Feature Readiness

- [x] All functional requirements have clear acceptance criteria
- [x] User scenarios cover primary flows
- [x] Feature meets measurable outcomes defined in Success Criteria
- [x] No implementation details leak into specification

## Notes

- Spec C of `docs/roadmap.md`. Reuses the report format of NTSchema 001 without redefining it.
- SC-003 assumes a small user test (server administrators); failing that, read it as a manual review criterion.
- Iteration 1: all items pass.
- Iteration 2 (2026-12-28, speckit-clarify): the constraints are declared with the serde constraint annotations of
  night-config (spec 004, decision of the user), validation runs before deserialization, FR-013 is withdrawn, an
  explicit null on a non-nullable field is an error (SC-004 names it). All items still pass; naming night-config 004
  is a dependency, not an implementation detail.
- Iteration 3 (2026-12-29, reconciliation with night-config 004 at 3a7c54b1): six kinds of constraints
  (exclusive bounds, allowed values), every failed assertion through the evaluator of 004, not null and not
  empty exported, adapted fields checked but not exported, inconsistent declarations refused by night-config,
  FR-034 (a save of an invalid object). All items still pass.
- Iteration 4 (2026-12-29, after the Opus review and night-config 004 at cd706e84): absent keys filled with
  their default value and warned (FR-009, decision of the user), FR-012 scoped to FR-010 and FR-011 with the
  float exception, FR-031 and SC-002 name what the schema leaves out, the override merge and the
  single-precision edge cases. All items still pass.
- Iteration 5 (2026-12-29, after the verify of the review): FR-009 names the fill source of each call, the
  version key and the keys NTConfig never writes; edge cases for those and for a read that replaces a null.
  All items still pass.
- Iteration 6 (2026-12-29, after the second verify): the version key filled from the template or the
  declared default version, invalid defaults of fresh instances reported only where used, nullability
  only where night-config accepts a null, `validate(Path, T)`. All items still pass.
- Iteration 7 (2026-12-30, review of PR #61): SC-005 reworded as a user-facing outcome (every load after the
  first one in the same run), so "Success criteria are technology-agnostic" holds; FR-005 keeps the
  exceptions of FR-031; edge cases for a model night-config cannot build, a typo of a key and a refused
  filled value. All items pass.
- Iteration 8 (2027-01-01, spec 001 makes `URL` strict, B R25): a malformed `URL` at load is an
  `invalid-format` of the type schema (B's `uri` format, which matches the read of the fork,
  `new URI(value).toURL()`), the `TEXT_TYPE` probe keeps the absolute URIs `java.net.URL` refuses (an
  unknown protocol); a default `URL` B's format refuses never refuses the model (R15), B warns with
  `ADDRESS_DEFAULT_REFUSED`, so B's reasons are six. All items pass.
- Iteration 9 (2027-01-01, CodeRabbit on PR #61): the SC-003 procedure says participants open neither the code
  nor the documentation; the strict-mode check calls the instance method; the manual schema check points at
  the bounded fixture. Rules: an integer beyond a `double` is a precision loss tested before the
  `BigDecimal` (R8); an independent cause of a stopped evaluation is kept (R9); the no-constructor fallback
  skips fields read with a default or a skip (R9); `validate` deserializes into a scratch instance so a
  custom skip predicate cannot make it succeed where the load fails (R11, R28). All items pass.
- Iteration 10 (2027-01-01, Fable on 780ef6c): the backstop catches every exception (a raw
  `NullPointerException` of a null into a primitive included), a `BigInteger` or `BigDecimal` at a
  floating field is a precision-loss error in every mode (the fork has no conversion for it), the
  null-into-primitive case moves to phase 4, the cause of a stopped evaluation is kept unless attributable
  to a replacement (truncated paths and nested conversions stated), the no-constructor fallback and its
  warning are scoped, the scratch of `validate` is built by night-config; FR-001 and two edge cases
  updated. All items pass.
- Iteration 11 (2027-01-01, Fable re-check of 04c46b2 against the night-config 3.12.0 jars): the backstop is
  a `catch (Exception)` around `deserializeFields` only; a raw exception reaches `$` for a root field, the
  section path otherwise, with a hint; the integer-beyond-64-bits rule is YAML only, the JSON and TOML wrap
  recorded as a known gap, a big decimal arises only in memory; a buildable model is a declared no-argument
  constructor or a record with a public canonical constructor, and the scratch takes the load's
  `deserializeFields` path; the default-provider cause falls back to `$`; FR-004 and an edge case aligned.
  All items pass.
- Iteration 12 (2027-01-01, Fable re-check of 9a8b213): the scratch of `validate` runs `deserializeFields`
  only, into an instance NTConfig builds with the constructor rule of `load(path, Class)` (no
  `setAccessible`), so it never succeeds where the load fails and never calls a root type adapter; a record
  root gets the "conversion not checked" warning, and the spec states that no load fills a record root
  today (out of scope); the night-config issue for the JSON and TOML wrap is "to be opened" (plan open
  point 6); the T026 provider case states its preconditions; T024 names its known-gap test. All items pass.
- Iteration 13 (2027-01-01, Fable re-check of 84d4062): the claim of iteration 12 that `validate` never calls a
  root type adapter holds for its scratch conversion only; the evaluation of phase 4 would, so a root
  claimed by a type adapter skips the evaluation, with a warning; building the scratch never throws (a
  constructor that throws or is not public gives the "conversion not checked" warning); a record root is a
  `ntconfig:deserialization` error of `validate` (no load can fill it, SC-004 holds); the `validate(Path, T)`
  Javadoc says it may create instances. All items pass.
- Iteration 14 (2027-01-01, nits of the Fable re-check of 289fe67): the warning of a root claimed by a
  type adapter only when the plan holds an assertion or a constraint, in a load and in `validate`, and the
  lookup that names the adapter (R9, report.md, T049); the record-root error always added, reached also by a
  record with a public no-argument constructor, and not raised for a record whose components are all
  skipped on read; a record section in T048; the `validate` Javadoc mentions the skipped root evaluation;
  the two `@throws` blocks merged. All items pass.
- Iteration 15 (2027-01-01, CodeRabbit on 41418ee): two gates, `evaluatesRead` (skipped for a root claimed by
  a type adapter) and `evaluatesWrite` (kept: `evaluateWrite` writes into a scratch `Config.inMemory()`
  through `serializeFields`, no root lookup, checked by T039); a truncated cause is dropped only when every
  item of its container is replaced, else kept at the container; the record-root edge case excludes a
  record whose components are all skipped on read; `AssertedModel` uses a `CUSTOM` assertion so the
  backstop cases of T026 and T032 survive the export of `NOT_EMPTY`. All items pass.
- Iteration 16 (2027-01-01, Fable re-check of fdc77f4 and a CodeRabbit follow-up): the save case of a
  root claimed by a type adapter moves from T048 to T050 (it needs the write check of T051, which now
  names `evaluatesWrite`); the Kotlin form of the `CUSTOM` assertion in T002; a one-item list in the
  truncated-path case; the guarantee of a successful `validate` stated without the "conversion not
  checked" warning, which `validate(path, instance)` of a model NTConfig cannot build carries instead. All
  items pass.
