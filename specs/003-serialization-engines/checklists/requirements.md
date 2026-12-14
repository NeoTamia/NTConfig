# Specification Quality Checklist: Integration of the Gson and Jackson serialization engines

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

- Spec E of `docs/roadmap.md`. Depends on night-config 001 (User Story 1, delivered) and on night-config `003-serde-engines` (spec F).
- Gson and Jackson are the very subject of the feature (requested engines), not implementation choices.
- The supported Gson version range is the one of the Gson module of night-config, fixed in its plan.
- Iteration 1: all items pass.
- Iteration 2 (2026-12-13, split): the engines themselves move to night-config `003-serde-engines`. FR-004 is moved; FR-002 and FR-003 are refocused on what NTConfig does (optional modules, context attached to the configurations); FR-006 refers to the name access of night-config; FR-008 also covers the naming strategy; FR-011 (migration documentation, tied to SC-004) and SC-005 (schema keys = written keys) are added. The identifiers of the requirements that stayed in NTConfig are unchanged. All items pass.
- Iteration 3 (2026-12-13, after review): NTConfig does not read `@SerdeComment`, `@SerdeDefault` or `@SerdeAssert` itself; FR-005 and the assumptions now rely on the metadata layer of night-config. The NTConfig naming strategy applies to the chosen engine through the night-config bridge (FR-012): FR-008, scenario 4 of User Story 1 and the "Mixing" case no longer treat it as an error, and the engine change case only keeps the key change for an explicit choice. Added: scenarios 8 (file of the default engine read back with Gson with no unknown key) and 9 (adapter of the Gson instance) of User Story 1, FR-013 (unknown keys, version key and migrations through the key access), SC-006. Scenario 2 of User Story 1 covers the file and the schema again. All items pass.
