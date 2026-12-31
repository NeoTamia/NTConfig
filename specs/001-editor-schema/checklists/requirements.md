# Specification Quality Checklist: Configuration schema for the editor, per version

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

- Spec B of `docs/roadmap.md`. Depends on NTSchema 001 and on the unknown-keys fix.
- YAML, JSON, TOML, VS Code and yaml-language-server are the subject of the feature, not implementation choices.
- Iteration 1: all items pass.
- Iteration 2 (planning, `/speckit-analyze`): three clarifications that the plan needed, with no new requirement: the TOML directive depends on what the night-config writer can produce (US3 scenario 3, assumptions), the fields skipped on a condition stay in the schema (edge cases), and paths have no JSON Schema format (FR-002). All items still pass.
- Iteration 3 (review of the plan, decisions of the user on 2026-12-28): the TOML reference is a root `$schema` key now plus the `#:schema` directive once the fork can write it (US3 scenarios 3 and 4, FR-026, assumptions), restoring a requirement where iteration 2 had turned it into a deferral; the reference names the current version of the model writing the file (US2, FR-023, edge case, assumptions); the skipped-field edge case covers every conditional skip and keeps the default the default instance writes (FR-007). All items still pass.
- Iteration 4 (review of PR #59): FR-026 says what happens when the model itself declares a key named `$schema` (it owns the key, and cannot have a reference). All items still pass.
- Iteration 5 (review of PR #59, 2026-12-30): the input line names the release that last wrote the file (FR-023); FR-026 and US3 scenario 2 say how a `Saveable` relates to the reference key. All items still pass.
- Iteration 6 (review of PR #59, 2026-12-30): FR-007 states how the defaults of lists and dictionaries are given (the whole written collection on the key, fresh-instance defaults in the item shape). All items still pass.
- Iteration 7 (review of PR #59, 2026-12-30): FR-002 states the format rule for addresses without naming Java types; FR-007 states that a default JSON cannot express (not-a-number, infinite) is left out. All items still pass.
- Iteration 8 (decision of the user, 2027-01-01): a web address is strict by default, with an instance option and a field override in both directions (new FR-012, FR-002 updated, US1 scenarios 10 and 11, edge case of a default address the strict format refuses). All items still pass.
- Iteration 9 (decision of the user, 2027-01-01, revising iteration 8): a web address is always described as an absolute URI, the form the runtime reads back; no option and no field override; a default the URI form refuses keeps the form and its default and is warned about, the generation does not fail (FR-012, US1 scenarios 10 and 11, edge case). All items still pass.
