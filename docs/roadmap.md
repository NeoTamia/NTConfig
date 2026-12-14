# Roadmap: schemas, validation and serialization engines

Index of the specs that come out of the NTConfig / BoostedYAML / night-config fork comparison.
Each spec lives in the repository whose code it changes. This document contains no requirement:
it links the specs, sets the order and the shared scope.

## Specs

| Id | Spec | Repository | Content | Depends on |
|---|---|---|---|---|
| — | Unknown keys reported, backup, comments kept | NTConfig | Fix, outside spec-kit (see below); **delivered** (#45, #48) | — |
| A | [`001-schema-model-validation`](../../NTSchema/specs/001-schema-model-validation/spec.md) | NTSchema | Schema model, draft-07 / 2020-12 writing, generic validator, **report format**, Kotlin API | — |
| B | [`001-editor-schema`](../specs/001-editor-schema/spec.md) | NTConfig | Schema for the editor (YAML first), schema reference on save, schemas per version | A, fix |
| C | [`002-config-validation`](../specs/002-config-validation/spec.md) | NTConfig | Report with path and reason, declarative constraints, strict mode, warning receiver | A, B, fix |
| D | [`001-serde-seam-upstream-sync`](../../night-config/specs/001-serde-seam-upstream-sync/spec.md) | night-config | Extension point of the conversion engine, YAML safety, records / TOML 1.1 ported from upstream, sync registry; **delivered** (in `dev`) | — |
| F | [`003-serde-engines`](../../night-config/specs/003-serde-engines/spec.md) | night-config | Gson then Jackson engines in separate modules, metadata layer and naming bridge common to all the engines, access to the keys written and read by an engine | D (US1) |
| E | [`003-serialization-engines`](../specs/003-serialization-engines/spec.md) | NTConfig | Integration of the Gson then Jackson engines: engine choice, NTConfig naming strategy applied to the engine, schema, report, unknown keys and migrations with the keys of the engine | F (US1 to US3 for Gson, US4 for Jackson), ideally B and C |

The relative links assume the three repositories side by side in the same parent folder.

## Branches

- NTConfig: everything starts from `dev`. The `feature/migration-from-files` branch is a POC (migration
  files `ntconfig-migration/v1`), kept locally as a reference; no spec depends on it.
- night-config: everything starts from `dev` (10 commits ahead of `main`, including new types in the
  conversion).
- NTSchema: `main` (no `dev` branch).

## Order

1. **Unknown-keys fix**: delivered (#45, then #48 for the deviations from this roadmap).
2. **D**: delivered (in `dev` of night-config).
3. **A** and **F** in parallel, starting now: A depends on nothing, F depends only on D, and they do not overlap.
4. **B**, then **C** (C exports its constraints into the schema of B).
5. **E**, after F, and ideally after B and C.

## Shared contract

The schema model and the validation report format (anomaly: path, category, severity,
expected, found, message) are defined **only** in spec A. B and C refer to it. Any
change to the contract goes through a modification of spec A.

## Fix outside spec-kit: unknown keys and comments lost on save

Before the fix, `save(Path, T)` built an empty configuration then serialized the POJO into it: every key of the
file absent from the model disappeared without a word, and every comment written by the user
too. It is a bug with a clear test criterion, it does not justify a spec.

- Branches `fix/unknown-keys-warn-backup` (#45) then `fix/spec-gaps` (#48), from `dev`. The first approach, which kept the
  unknown keys in the file (`fix/preserve-unknown-keys`), is dropped: too much fragile code, and
  the keys in the lists were still lost.
- Unknown keys: detected after the whole migration chain (JSONPath path, list index
  included), reported, then removed after a backup of the file. In strict mode: error, nothing is
  written.
- Backups: names with date and content hash, no more overwriting.
- Comments: the ones of the file are kept on save and on migration, including the end-of-line
  comments, the footer comments and the list item comments, and the empty lines (night-config 3.11.0
  reads them in YAML as in TOML); the comment of the file wins over `@SerdeComment`, a
  migration can reset it (`resetComment`).
- With no existing file, the behaviour is unchanged.
- Delivered by #45 and #48. #45 brings the reporting, the global strict mode, the backup before the
  removal of unknown keys or the overwriting of an unreadable file, and the keeping of the comments.
  #48 replaces `UnknownKeyHandler` with the `NTConfigWarningHandler` receiver (unknown keys,
  unreadable file, failed migration hook; an exception of the receiver no longer makes the
  operation fail), renames the strict mode to `setStrictMode` and adds `Strictness` per call, reports
  the unknown keys on load too, takes the backup even when `BackupManager` is disabled,
  and makes `migrateAndLoad` and `loadAndUpdate` refuse a file that does not parse (exception,
  nothing is written) instead of overwriting it.

## Technical choices already settled

- **NTSchema: Java core, Kotlin API in a separate module.** A Kotlin core would impose
  `kotlin-stdlib` at runtime (the build declares the stdlib in `compileOnly`, so the dependency would be
  hidden on the consumer side), which contradicts the "zero dependency" requirement. In the Minecraft
  ecosystem, the Kotlin stdlib is not guaranteed (Fabric goes through `fabric-language-kotlin`). The core
  of NTConfig is also in Java.
- **Default dialect draft-07**, 2020-12 as an option: the JSON service built into VS Code does not handle
  2020-12 correctly, yaml-language-server handles both.
- **No `required`, no `const` on the version** in the schemas: a missing key is filled in with its default value,
  a file at an old version is valid.
- **Unknown keys: reported then removed after backup**, never silently. Warning in normal
  mode, error with no write in strict mode. Keeping them in the file was ruled out (fragile
  code, lists not covered).
- **Validation always active, strict mode disabled by default** (global, changeable per load).
  The implicit conversions (whole decimal → integer, loss of precision towards double) are
  warnings, errors in strict mode.
- **Warnings through a receiver** registered on the NTConfig instance; by default the JDK logger.
- **Type bounds**: each numeric field is bounded by the capacity of its Java type, in the schema
  as at validation.
- **`deprecated`**: `deprecationMessage` (VS Code extension) in draft-07.
- **NTConfig: Java first, Kotlin optional.** The `registerJson()`/`registerToml()`/
  `registerYaml()` extensions stay in the `src/main/kotlin` of their format module, stdlib in `compileOnly`
  (no package shared between JARs, no breaking change). Explicit convention plugins:
  `ntconfig-build` (Java), `ntconfig-kotlin` (optional extensions), `ntconfig-kotlin-tests`
  (Kotlin in tests only, enforced on `check`), `ntconfig-publish` (opt-in publication).
- **No fat JAR for the libraries** (Shadow removed). Publication is opt-in through a plugin; a
  `publish` task with no publishable module fails instead of succeeding with nothing. Same rule in java-template,
  kotlin-template and plugin-template (where only the plugin JAR, relocated, is shaded).

## Shared out of scope

- Improving or exposing the `ConfigSpec` of night-config (duplicate model, upstream code).
- Reading or interpreting a third-party JSON Schema; dedicated schema description language.
- Rebuilding the historical schemas from the migrations.
- Polymorphism (discriminated types).
- Gradle plugin or annotation processor to generate the schemas.
- Line numbers in the reports (night-config exposes no positions).
- HOCON.
- Going back to the original package names of the fork, or changing its version numbering (separate decisions).
