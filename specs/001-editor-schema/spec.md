# Feature Specification: Configuration schema for the editor, per version

**Feature Branch**: `docs/specs-roadmap` (spec only; the implementation will have its own branch)

**Created**: 2026-12-01

**Status**: Draft

**Input**: User description: split of the roadmap ([docs/roadmap.md](../../docs/roadmap.md), spec B). From the NTConfig configuration model, produce a schema that gives the administrator autocompletion, hover documentation and diagnostics in VS Code (YAML first), and make each file point to the schema of the release that last wrote it (refined on 2026-12-28 by a decision of the user, FR-023: the original description said "the version of its content", but a file rewritten without migration holds the keys of the current model while its version field keeps the old number).

## Dependencies

- **NTSchema `001-schema-model-validation`**: schema model, dialects and writing. This spec translates the NTConfig configuration model to that model; it redefines neither the shape types nor the dialects.
- **Fix "unknown keys reported, backup, comments kept"** (outside spec-kit, see the roadmap): to be delivered first, so that rewriting the schema reference on save loses neither a key without warning nor a user comment.

## Actors

- **Mod/plugin developer**: declares their configuration in annotated classes or records and uses NTConfig.
- **Server administrator**: edits the produced files, typically in VS Code.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Autocompletion and diagnostics for YAML files (Priority: P1)

A developer gets, from their configuration model, a schema describing every key, its type, default values, comments and allowed values. The saved YAML file points to that schema: the administrator who opens it in VS Code (YAML extension) gets autocompletion, hover documentation and underlining of misspelled keys and values of the wrong type.

**Why this priority**: This is the most visible gain for the end user, and the request behind the work. The main target is YAML.

**Independent Test**: Generate the schema of the project's example model (simple types, enumeration, nested sections, lists, dictionaries, multi-line comments, field converted by an adapter), save the configuration as YAML, open the file in VS Code: autocompletion offers the keys, hover shows the comments, a typo in a key name is underlined.

**Acceptance Scenarios**:

1. **Given** a model annotated with comments, **When** the developer asks for the schema, **Then** each key carries the name actually written in the file (naming strategy and renames applied), its description and its default value, except a default JSON cannot express (a not-a-number or infinite value), which is left out (FR-007), and except a field the default instance skips on a condition, described without a default (edge case "Fields skipped at serialization").
2. **Given** an enumerated field, **When** the schema is generated, **Then** only the values of the enumeration are offered and accepted by the editor.
9. **Given** a 32-bit integer field, **When** the administrator enters `3000000000`, **Then** the editor underlines the value as out of bounds.
3. **Given** the schema reference enabled, **When** the configuration is saved as YAML, **Then** the first line of the file tells the editor where to find the schema, and the declared configuration header is kept below it.
4. **Given** a section matching a model object, **When** the administrator types a non-existent key in it, **Then** the editor reports it.
5. **Given** a primitive numeric field, **When** the administrator leaves the value empty, **Then** the editor reports the error; **Given** a field that accepts the absence of a value, **Then** an empty value is not reported.
6. **Given** a multi-line comment, **When** the administrator hovers over the key, **Then** the text is displayed with its line breaks.
7. **Given** a key absent from the file, **When** the administrator opens the file, **Then** the editor does not report it as missing (it will be filled with the default value on load).
8. **Given** a field converted by a type adapter (e.g. an identifier written as text), **When** the schema is generated, **Then** the field is described in the form written in the file, or permissively if that form cannot be determined, never in its Java form.
10. **Given** a web address field (alone, or in a list, a set, an array or the values of a dictionary), **When** the administrator enters `https://example.com/a b`, **Then** the editor underlines the value as an invalid address, as the load refuses it.
11. **Given** a model whose default web address holds an unencoded space, **When** the developer asks for the schema, **Then** the field is still described as an absolute URI, its default is left out (the schema model refuses a default its own description refuses), and the developer is warned with the field path and the value that this default cannot be loaded back, so a file saved from the defaults will be refused at load.

---

### User Story 2 - One schema per configuration version (Priority: P2)

Each version of the configuration model has its own schema. A file points to the schema of the release that last wrote it: a file left at an old version and never rewritten keeps the reference of that version and is not wrongly reported by the editor; once a release rewrites it (after a migration or not), it holds the keys of the current model and points to the schema of the current version. The developer can produce the schema file of the current version at each release in order to publish it.

**Why this priority**: Without it, the schema reference would make every legitimate file older than a migration red. Useful as soon as the migrations (already delivered) are used.

**Independent Test**: With a model at version 3 and a file at version 2 written with a v2 reference: check that the untouched file keeps its v2 reference, that after a load without migration and a save it references the v3 schema (the keys written are the ones of v3), and that after migration and save it references the v3 schema.

**Acceptance Scenarios**:

1. **Given** a configuration at version 3, **When** it is saved, **Then** its schema reference points to the schema of version 3.
2. **Given** a file at version 2 migrated to version 3, **When** it is saved, **Then** its reference is updated to version 3, without duplicating the reference line.
3. **Given** a developer preparing a release, **When** they ask for the schema to be written, **Then** they get a file whose name includes the version, ready to be published.
4. **Given** a model with no notion of version, **When** it is saved, **Then** the reference points to a schema with no version number.
5. **Given** a configured publication location (relative path or web address), **When** the configuration is saved, **Then** the reference points to that location with the versioned name.
6. **Given** a file at version 2 loaded without migration by a model at version 3, **When** it is saved, **Then** its reference points to the schema of version 3, which describes every key the save wrote, and the editor reports nothing on that file. (A plain `load` of an older file by a newer model succeeds only when the keys the newer model added can be skipped; filling the absent keys is `migrateAndLoad` or `loadAndUpdate`, and their validation is spec 002.)

---

### User Story 3 - JSON and TOML files (Priority: P3)

The same benefits are available, as far as possible, for JSON and TOML configurations.

**Why this priority**: NTConfig configurations are mostly YAML; JSON and TOML are a bonus.

**Independent Test**: Save the example model as JSON with the reference enabled, open it in VS Code: autocompletion and diagnostics work, the reference key is not reported as unknown.

**Acceptance Scenarios**:

1. **Given** a JSON configuration with the reference enabled, **When** it is saved, **Then** the file contains the schema reference key, and that key is not reported as unknown by the schema.
2. **Given** a JSON configuration read back by NTConfig, **When** it is loaded, **Then** the reference key is neither passed to the fields of the model nor reported as an unknown key (a `Saveable`, which reads the configuration by key, sees it as before).
3. **Given** a TOML configuration, **When** it is saved with the reference enabled, **Then** the file contains a root `$schema` key holding the reference, read by Taplo (Even Better TOML), allowed by the schema, and, as in JSON, neither passed to the fields of the model nor reported as an unknown key on load.
4. **Given** a TOML configuration, **When** the night-config TOML writer can write a `#:schema` directive verbatim (a change of the fork, through a spec of the night-config repository), **Then** the directive is written on the first line as well, for Tombi and the relative locations; until then the documentation explains the association in the editor settings for the tools that do not read `$schema`.

---

### Edge Cases

- **Recursive types**: generation terminates and produces a reference.
- **Unresolved generics, dictionaries with non-textual keys, polymorphism**: described permissively; the developer is warned at generation time, with the path of the field. A dictionary with non-textual keys can only be described when the default instance leaves it empty or null: with entries, the default instance cannot be saved (the serializer refuses non-textual keys), so generation fails with the message of the serializer, as the save does.
- **YAML 1.2 booleans**: `yes`/`on` are strings; the editor and the runtime agree; the trap is documented for users coming from Bukkit.
- **Decimal value for an integer** (`25565.0`): the editor underlines it while the runtime accepts it; documented, and reported at runtime by the spec `002-config-validation`.
- **Schema reference already present** (old version, edited by hand): replaced, never duplicated; the declared header is not altered.
- **Version field absent from the file** while the model declares one: handled as the default version, as today; the reference names the current version of the model, whatever the file holds.
- **Fields skipped at serialization**: a field serde ignores both ways (`transient`, `@SerdeSkip` with the `ALWAYS` condition) is absent from the schema; a field skipped on a condition (`@SerdeSkip` with `IS_NULL`, `IS_EMPTY` or `CUSTOM`, `@SerdeSkipSerializingIf`) can be written by another instance and is read on load, so it stays described, with the default the default instance writes, or none when that instance skips it.
- **Default web address refused by the URI form** (a default holding an unencoded space, alone or in a collection): the field keeps the URI form and its default, and the developer is warned at generation time with the path and the value; the runtime writes such a value but cannot read it back, so a file saved from the defaults is refused at load. The generation does not fail, since the first use of a model must not be refused because of its default (spec `002-config-validation`).
- **The schema of an earlier version has not been published**: the reference is written anyway; the editor reports a schema not found, with no impact on the runtime.

## Requirements *(mandatory)*

### Functional Requirements

**Generation**

- **FR-001**: NTConfig MUST produce, from a configuration model and its default instance, an NTSchema schema model describing each key with its name as written in the file, its type, its default value and its description taken from the comments.
- **FR-002**: Generation MUST cover: texts, integers, decimals, arbitrary-precision numbers, booleans, enumerations, dates and instants (NTSchema standard formats), date-times and times without a time-zone offset (NTSchema "local date-time" and "local time" formats), paths (described as texts, with no format) and addresses (web addresses described as absolute URIs, see FR-012; generic URIs, which may be relative, described as texts until NTSchema offers a URI-reference format), nested sections (classes and records), lists, sets, arrays, dictionaries with textual keys, and types converted by an adapter.
- **FR-003**: Sections matching model objects MUST be closed (unknown keys reported by the editor).
- **FR-004**: The absence of a value MUST be accepted only for the fields that accept it; a field MUST NOT be marked required.
- **FR-005**: The version field MUST NOT be constrained to a fixed value.
- **FR-006**: Comments MUST be exported as a text description and as a formatted description, line breaks kept.
- **FR-007**: Default values MUST be the ones actually written for the default instance, after applying the adapters and default-value providers. For a list or a dictionary, the default of the key is the whole collection the default instance writes, entries included; its items (or values) share one shape, whose per-key defaults are those of a fresh instance of the item class (none when the class cannot be built without arguments), since one shape cannot carry the different values of several entries. A default that JSON cannot express (a not-a-number or infinite value, alone or inside a section or a collection) is left out of the schema rather than written wrongly: the key is described without a default.
- **FR-008**: The schema key names MUST be identical to the ones written on save; an automated test MUST check that the schema keys are a superset of every key of the saved default instance.
- **FR-009**: Generation MUST terminate on recursive types and warn the developer, with the path, about each field described permissively (a type no row maps, a subclass instance in a concrete declared class, an unresolved or abstract type, an adapter of unknown form) and about each default left out because its own description refuses it.
- **FR-010**: The developer MUST be able to choose the dialect (draft-07 by default, 2020-12) among those of NTSchema.
- **FR-011**: Each numeric field MUST be bounded by the capacity of its Java type (8, 16, 32 or 64-bit integer; single-precision decimal), intersected with the declared bounds (spec `002-config-validation`).
- **FR-012**: A web address field MUST be described as an absolute URI (RFC 3986), the form the runtime can read back, for the items of a list, a set or an array and the values of a dictionary too, so a malformed address (an unencoded space, a missing scheme) is underlined by the editor as the load refuses it. A default web address that this form refuses MUST NOT change the description: the field keeps the URI form, the default is left out (the schema model refuses a default its own description refuses), and the generation MUST warn the developer with the field path and the first refused value, since the runtime could not load back the file it writes from that default.

**Schema reference and versions**

- **FR-020**: The developer MUST be able to write the schema to a file on demand.
- **FR-021**: The developer MUST be able to enable, per configuration model, the writing of a schema reference on save, specifying the publication location (path relative to the file or web address).
- **FR-022**: In YAML, the reference MUST be the first comment line of the file, in the format recognized by yaml-language-server, and the declared header MUST be kept.
- **FR-023**: The reference MUST point to the schema of the current version of the model that writes the file (the version of its default instance, the one of the schema file written for the release), after a migration as without one: the keys a save writes are always the ones of the current model.
- **FR-024**: The schema file name MUST include the version when the model declares one.
- **FR-025**: The schemas of earlier versions MUST be produced from the model as it was at that version (at release time), never rebuilt from the migrations.
- **FR-026**: In JSON and TOML, the reference key MUST be allowed by the schema, ignored on load by the model and never reported as an unknown key, unless the model declares a key of that name (a root field, or a `Saveable` whose default instance writes it): then the key belongs to the model (loaded, saved and described as any other) and the model cannot have a reference. A `Saveable` reads the configuration by key and sees the reference key on load as before.
- **FR-027**: An existing reference MUST be replaced, never duplicated.

### Key Entities

- **Configuration model**: annotated classes or records; single source of truth.
- **Schema model**: defined by NTSchema; produced here from the configuration model.
- **Schema reference**: header line (YAML) or root key (JSON, TOML) telling the editor which schema to apply; names the current version of the model that wrote the file.
- **Publication location**: path or address where the versioned schemas are published.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: For the project's example model opened in VS Code with the YAML extension, 100% of the keys are offered in autocompletion, 100% of the comments are displayed on hover, and a typo in a key name is underlined.
- **SC-002**: The key-superset test passes for 100% of the test models.
- **SC-003**: A file at an earlier version, not migrated, shows no editor diagnostic due to the version change.
- **SC-004**: After 10 load → migration → save cycles, the file contains exactly one schema reference line.
- **SC-005**: A developer enables the schema for an existing model in under 10 minutes from the documentation.

## Assumptions

- The priority target is VS Code with the YAML extension (yaml-language-server). JSON and TOML are supported through a root reference key (read by the JSON service of VS Code and by Taplo); the TOML `#:schema` directive follows once the night-config writer can produce it.
- draft-07 is the default dialect because the JSON service built into VS Code does not handle 2020-12 correctly.
- The default merge strategy (filling missing keys with the default values) is kept; that is why no field is required.
- NTConfig does not read the schema reference back: the version it names is the one of the model writing the file.
- Publishing the schemas (hosting, CI) is up to the developer; NTConfig produces the files.

### Out of scope

- Runtime validation, declarative constraints, unknown-key policy (spec `002-config-validation`).
- Gson/Jackson engines (night-config `003-serde-engines`, integrated by the spec `003-serialization-engines`).
- Build plugin or annotation processor generating the schemas at compile time.
- Polymorphism in the schema.
- HOCON.
