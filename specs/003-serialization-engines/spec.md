# Feature Specification: Integration of the Gson and Jackson serialization engines

**Feature Branch**: `docs/specs-roadmap` (spec only; the implementation will have its own branch)

**Created**: 2026-12-01

**Updated**: 2026-12-13 (split: the engines move to night-config `003-serde-engines`)

**Status**: Draft

**Input**: User description: split of the roadmap ([docs/roadmap.md](../../docs/roadmap.md), spec E). NTConfig is mostly used in the Minecraft ecosystem, where Gson is almost always present: allow using Gson (then Jackson) as the conversion engine between the configuration classes and the file, with the vocabulary that developers already know, without losing the NTConfig features. The engines themselves are provided by night-config (spec F); this spec only covers their integration in NTConfig.

## Dependencies

- **night-config `001-serde-seam-upstream-sync`, User Story 1** (spec D, delivered): extension point of the conversion engine in the fork.
- **night-config `003-serde-engines`** (spec F): the Gson conversion module (User Story 1), the metadata layer and the naming bridge (User Story 2), access to the keys written and read by an engine (User Story 3), then the Jackson module (User Story 4). This spec relies on its guarantees without redefining them: annotations and adapters of the engine respected, comments, default values and assertions of the fork applied identically with all the engines, no engine-specific object in a configuration, nulls, numbers and key order as with the default engine, enumerations with custom names, error at the path of the field for a type the engine cannot build, isolation of the dependencies.
- **NTConfig `001-editor-schema`** and **`002-config-validation`**: the schema and the validation must work with all the engines; if those specs are delivered first, their tests serve as regression tests here.

## Actors

- **Minecraft mod/plugin developer**: has Gson available, knows its annotations and its adapters.
- **Developer using Jackson**: same with Jackson.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Using Gson as the engine (Priority: P1)

A developer configures NTConfig to use Gson. They load, migrate and save their configurations as before, in all the formats, with the same keys as before; the NTConfig comments, default values, assertions and constraints work; the schema, the validation report, the unknown-key detection and the migrations follow the keys written by Gson. The conversion itself (Gson annotations and adapters, metadata, typed access) is the one of the Gson module of night-config.

**Why this priority**: Strong adoption value in the Minecraft ecosystem: a single serialization vocabulary instead of two.

**Independent Test**: Run the same load/save/migration test suite with the default engine then with Gson; compare the produced files for the common types.

**Acceptance Scenarios**:

1. **Given** NTConfig configured with Gson, **When** the developer loads, migrates and saves a configuration, **Then** the result is equivalent to the one of the default engine for the common types (scalars, enumerations, nested sections, records, lists, dictionaries), with the same calls as before.
2. **Given** a field carrying a Gson rename, **When** the configuration is saved and the schema generated, **Then** the name defined by Gson is used in the file and in the schema.
3. **Given** a configuration loaded by NTConfig with Gson, **When** the developer reads or writes a value in a typed way, **Then** the conversion goes through Gson.
4. **Given** NTConfig configured with Gson, **When** the developer registers an NTConfig type adapter, **Then** they get an explicit error indicating the Gson equivalent; **When** they change the NTConfig naming strategy, **Then** it applies to Gson, with no error.
5. **Given** a field carrying an NTConfig comment, default value, assertion or constraint, **When** the configuration is loaded and saved through Gson, **Then** they are applied as with the default engine.
6. **Given** a file where a value cannot be converted by Gson, **When** it is loaded, **Then** the anomaly appears in the validation report at the path of the field, like a conversion error of the default engine.
7. **Given** a project that does not use Gson, **When** it depends on NTConfig, **Then** Gson does not appear in its dependencies.
8. **Given** a file written by NTConfig with the default engine (default or chosen naming strategy), **When** the same model is loaded then saved with Gson without any other change, **Then** no key is reported as unknown and all the values are kept.
9. **Given** a field whose type is handled by an adapter registered on the Gson instance, **When** the file is loaded, **Then** its internal keys are not reported as unknown.

---

### User Story 2 - Using Jackson as the engine (Priority: P2)

Same journey as User Story 1, with Jackson and its vocabulary (annotations, modules).

**Why this priority**: Less common in the Minecraft ecosystem; comes after Gson and reuses the same integration. Depends on the Jackson module of night-config, delivered after the Gson module.

**Independent Test**: Same test suite as User Story 1, with Jackson.

**Acceptance Scenarios**:

1. **Given** NTConfig configured with Jackson, **When** the developer loads, migrates and saves a configuration, **Then** the result is equivalent to the one of the default engine for the common types.
2. **Given** a field carrying a Jackson rename, **When** the configuration is saved and the schema generated, **Then** the Jackson name is used in the file and in the schema.
3. **Given** a project that does not use Jackson, **When** it depends on NTConfig, **Then** Jackson does not appear in its dependencies.

---

### Edge Cases

- **Mixing**: a developer who registers both elements specific to the default engine (NTConfig type adapter, annotation that changes a key or the presence of a field such as `@SerdeKey` or `@SerdeSkip`) and the Gson engine gets an explicit error that names the Gson equivalent, or indicates that there is none, not a silent mixed behaviour. The error occurs at registration, or at the first load if the element was registered before the engine choice. The naming strategy is not affected: it applies to the chosen engine.
- **Engine change and key names**: by default NTConfig applies its naming strategy (kebab-case) to the chosen engine, through the night-config bridge; an existing file therefore keeps its keys, and an explicit rename declared through the engine wins. Only an explicit choice to let the engine name the keys itself (for example with a naming policy built into Gson, which writes `max-h-p` where NTConfig writes `max-hp`) changes the keys: the old keys of the file then become unknown (reported, backup, removed) and their values fall back to the default. The migration documentation (FR-011) points this out and shows how to write a rename migration.
- **Naming policy already set on the developer's Gson instance**: the NTConfig strategy replaces it, unless the developer explicitly chooses to let the engine name the keys (FR-012). The documentation (FR-011) says so.
- **Key absent**: the declared default values (`@SerdeDefault`) are applied by night-config the same way with all the engines; NTConfig fills the absent keys as with the default engine.
- **Enumerations with a custom serialized name**: the schema offers the written names, not the Java names (names provided by night-config).
- **Gson versions** provided by the environment (Minecraft ships its own version): NTConfig works with the version present in the environment, within the range supported by the Gson module of night-config.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: NTConfig MUST allow choosing the conversion engine (default, Gson, Jackson) without changing the load, migration and save API.
- **FR-002**: The wiring of each alternative engine MUST be delivered in an optional NTConfig module, which relies on the corresponding night-config module. Gson and Jackson MUST NOT become a transitive dependency of the NTConfig core, of its format modules, or of the projects that do not use that module. *(Refocused: the isolation of the conversion modules themselves moves to night-config `003-serde-engines`, FR-002 and FR-003.)*
- **FR-003**: The configurations loaded by NTConfig MUST carry the conversion context of the chosen engine, so that typed access to the values goes through that engine. *(Refocused: the typed conversion itself moves to night-config `003-serde-engines`, FR-005.)*
- **FR-004**: *Moved to night-config `003-serde-engines`* (FR-010: annotations and adapters of the engine respected on read and on write).
- **FR-005**: The NTConfig comments, default values, assertions and constraints MUST apply identically with all the engines. The comments, default values and assertions are applied by night-config (metadata layer of `003-serde-engines`, FR-040 and FR-041), which NTConfig uses without reimplementing them; the declarative constraints are the ones of `002-config-validation`.
- **FR-006**: Schema generation MUST use the key names actually produced by the chosen engine, for the fields, the record components and the enumeration constants, obtained through the key access of night-config (`003-serde-engines`, FR-020 to FR-022); see `001-editor-schema`.
- **FR-007**: The conversion errors of an alternative engine MUST appear in the validation report at the path of the field; see `002-config-validation`.
- **FR-008**: An operation specific to the default engine (NTConfig type adapter, or any other registration that only holds for it) called while an alternative engine is active MUST fail with an explicit message indicating the equivalent to use in that engine. The naming strategy is not one of them (FR-012).
- **FR-009**: Programmatic migrations MUST work identically with all the engines.
- **FR-010**: The Gson wiring MUST be delivered before the Jackson wiring (same order as the night-config modules).
- **FR-011**: The documentation MUST describe moving an existing configuration to the Gson engine: engine choice, equivalence of the annotations and adapters, keeping the existing key names, and the effect of an explicit choice to let the engine name the keys, including when the provided Gson instance already has its own naming policy.
- **FR-012**: By default NTConfig MUST apply its naming strategy to the chosen engine, through the naming bridge of night-config (`003-serde-engines`, FR-042), so that a file written with the default engine is read back and rewritten with Gson or Jackson with no unknown key and no lost value. Letting the engine name the keys itself MUST be an explicit choice.
- **FR-013**: The unknown-key detection, the reading and writing of the version key, and the migrations MUST obtain the written keys, the skipped fields and the section / opaque value distinction through the key access of night-config (`003-serde-engines`, FR-020 to FR-022), instead of reading `@SerdeKey`, `@SerdeSkip`, the naming strategy or the NTConfig type adapters themselves.

### Key Entities

- **Conversion engine**: component that converts between objects and the configuration tree (default, Gson, Jackson), provided by night-config and chosen in NTConfig.
- **NTConfig metadata**: comments, default values, assertions (applied by the metadata layer of night-config, whatever the engine) and constraints (applied by the NTConfig validation).
- **Key description**: keys written and read by the chosen engine for each field, skipped fields, types written as an opaque value, written name of each enumeration constant; NTConfig gets it from night-config for the schema, the report, the unknown-key detection, the version key and the migrations.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: The NTConfig load/save/migration test suite passes at 100% with each of the three engines.
- **SC-002**: For the common types, the files produced by NTConfig with the default engine and with Gson are equivalent (same keys, same values, same comments) on 100% of the test cases.
- **SC-003**: A project using neither Gson nor Jackson has exactly the same dependencies as before this feature.
- **SC-004**: A Minecraft developer migrates an existing configuration to the Gson engine in under 15 minutes from the documentation.
- **SC-005**: For 100% of the fields of the test models, the key offered by the schema is the one written in the file, with each of the three engines.
- **SC-006**: A file written with the default engine, then loaded and saved with Gson without any other change, gives 0 unknown keys and 100% of the values kept, on all the test models.

## Assumptions

- The Gson and Jackson engines, their conversion rules, the metadata layer, the naming bridge and the key access are provided by night-config `003-serde-engines`; NTConfig reimplements no conversion rule and no metadata annotation.
- Gson is provided by the runtime environment (Minecraft, server); neither night-config nor NTConfig ships it. The supported version range is the one of the Gson module of night-config.
- NTConfig does not read `@SerdeComment`, `@SerdeDefault` or `@SerdeAssert` itself: today, the default engine applies them during `serializeFields` / `deserializeFields`. With Gson or Jackson, it is the metadata layer of night-config that does it; that is what allows their identical behaviour. Today NTConfig reads `@SerdeKey`, `@SerdeSkip` and its naming strategy directly (unknown-key detection, version key, migrations): FR-013 replaces those reads with the key access.
- The current JSON module stays available; the Gson engine is a conversion choice, not a format.

### Out of scope

- The engines themselves: conversion, annotations and adapters, metadata layer, naming bridge, key access, rules on nulls, numbers, key order, enumerations and errors, isolation of the libraries (night-config `003-serde-engines`).
- Using Gson or Jackson as the parser of the JSON format (the format stays handled by night-config).
- Kotlinx.serialization, Moshi or other engines.
- Polymorphism (discriminated types).
