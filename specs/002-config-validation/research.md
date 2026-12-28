# Research: Configuration validation with path and reason, constraints and strict mode

Decisions taken while planning [spec.md](spec.md). Each entry gives the decision, why, and the
alternatives rejected. R1 holds the decisions of the user; R3 is the assumed reading contract of
night-config spec 004, to reconcile; the others are settled here.

Sources read: the constitution, `AGENTS.md`, `docs/roadmap.md`, the spec and the plan of `001-editor-schema`
(research R7, R8, R10, R12, R24 and the open points of its plan), NTSchema `dev` through GitHub
(`specs/001-schema-model-validation/contracts/java-api.md` and `report-format.md`,
`specs/002-json-schema-coverage/contracts/java-api.md`, `report-format.md` and `patterns.md`), the NTConfig
code of this branch (`NTConfig`, `NTConfigWarning`, `NTConfigWarningHandler`, `Warnings`, `Strictness`,
`UnknownKeyDetector`, `SerdeErrorFormatter`, the migration manager) and the night-config fork 3.12.0 JAR
(`SerdeContext`, `ObjectDeserializer`, `StandardDeserializers$RiskyNumberDeserializer`,
`ObjectSerializerBuilder`, `SerdeAssert`, `SerdeAssertException`). night-config spec 004 is not written
yet: its branch does not exist on GitHub at the time of this plan.

## R1. Decisions of the user (2026-12-28)

- **Constraints declared by night-config.** The constraints (numeric bounds, text pattern, text length,
  collection size) are declared with new declarative annotations of the serde layer of night-config (spec
  004 of the night-config repository), checked by night-config itself, and readable by another library.
  NTConfig declares no annotation of its own: it reads those declarations, exports them into the schema of
  spec B through its contributor seam (B R7), and reports their violations in the complete report.
- **Validate before deserializing** (the "double check"): see R4.
- **Arbitrary-precision numbers**: a numeric text is a normal form of `BigInteger` and `BigDecimal` (the fork
  writes them with `toString()`, `ObjectSerializerBuilder` routes both to `ToStringSerializer`, as the
  temporals, `File`, `Path`, `URL` and `URI`; every primitive and wrapper is written as a number). Former
  FR-013 and the category `ntconfig:text-as-number` are withdrawn; `docs/configuration.md` explains why
  (R20). The NTSchema report-format contract names `ntconfig:number-as-text` among the "examples planned by
  NTConfig": it is an example, not a contract, and NTConfig never registers it.
- **Explicit null** on a field that does not accept null: a `missing-value` error in every mode (R19);
  SC-004 names it as its only exception.

## R2. The pipeline of a load

- **Decision**: every load path (`load(Path, T)`, `load(Path, Class)`, `load(FileConfig, Class)`, their
  `Strictness` overloads, `migrateAndLoad`, `loadAndUpdate`) runs, for a model that is not a `Saveable`
  root (R18):

  ```text
  parse the file                                   -> unchanged (unreadable file: existing behaviour)
  migrate (migrateAndLoad, loadAndUpdate)           -> unchanged, in memory
  validation model of (class, format)               -> cache (R14); first use checks the model (R15)
  read tree -> JSON value                           -> ReadTreeValues (R5)
  NTSchema Validator on the schema of B             -> report, normal or strict options (R12)
  NTConfig checks on the values the report accepts  -> precision, conversion probes, assertions (R8, R9)
  merge, severities of the mode, messages           -> one ValidationReport (R6, R12, R19)
  report has an error?
    yes -> throw NTConfigValidationException(file, report): nothing deserialized, nothing written
    no  -> deserialize as today; an exception of night-config becomes an anomaly (R4)
  report has warnings? -> one VALIDATION warning to the receiver, with the file (R11)
  ```

  On a save that follows a load (`migrateAndLoad` with a change, `loadAndUpdate`), the save path is
  unchanged: render, unknown keys of `UnknownKeyDetector`, strict check, backup, report, write (R10).
- **Rationale**: FR-002 (validation on every load, a tree with an error is not deserialized), FR-004,
  FR-006. Validating before deserializing makes a refused load leave the instance untouched in every mode,
  which the strict load of today obtains only through a scratch instance.
- **Alternatives considered**: validating the deserialized object (the Java value no longer carries what
  was in the file: `25565.0` and `25565` are the same `int`); validating after the merge with the defaults
  (the merged keys are not in the file, and an absent key is never an anomaly).

## R3. The assumed reading contract of night-config spec 004 (to reconcile)

night-config spec 004 is planned in parallel. Until it is fixed, C is written against the minimal contract
below. **Only one NTConfig class**, `DeclaredConstraints`, touches it (as `SchemaShapes` is the only
reader of a finished shape in B): reconciling means changing that class and its test, nothing else.

| Id | Assumption | Used by | If 004 differs |
|---|---|---|---|
| A1 | For a reflected `Field` (record components included), night-config gives the declared constraints as values: a kind (`RANGE`, `PATTERN`, `LENGTH`, `SIZE`) and its values. RANGE: optional inclusive `minimum` and `maximum` as `BigDecimal`. PATTERN: the regular expression text. LENGTH, SIZE: optional `min` and `max` as non-negative `int`. Assumed form: `SerdeConstraints.of(Field)` returning a `List<SerdeConstraint>` (sealed: `Range`, `Pattern`, `Length`, `Size`) | `DeclaredConstraints` | If 004 only ships runtime-retained annotations, `DeclaredConstraints` reads the annotations itself; if it ships exclusive bounds, `NumericBounds` gains exclusive flags (written `exclusiveMinimum`/`exclusiveMaximum`) |
| A2 | Semantics: bounds inclusive and compared by value; a length counts **code points** (as NTSchema); a size counts the items of a collection or an array, the entries of a map; a pattern is **searched**, not anchored (`find()`, as JSON Schema and NTSchema) | the contributors (R16), SC-002 | A divergence (UTF-16 length, `matches()`) breaks SC-002: reconcile the night-config side (the declared meaning must be the one of the written schema) |
| A3 | night-config evaluates the existing assertions of a field (`@SerdeAssert`, `@SerdeConfig` asserts) on a Java value **without throwing**, for the deserialization phase: assumed `SerdeAsserts.check(Field, Object value)` returning the messages of the failed assertions (empty when all pass) | assertions (R9) | If 004 does not expose it, the assertions stay reported through the backstop (R4), first failure only (the interim behaviour of phases 1 to 3), and FR-005 stays partial: to bring to the user then |
| A4 | Constraints are declared on fields; a constraint on the items of a collection (type-use annotation) is not in 004 | out of scope of the spec | If 004 has them, a later spec of NTConfig maps them to the item shapes |
| A5 | The pattern dialect is decided by 004: a portable rule, so that `java.util.regex` (night-config) and ECMA-262 (NTSchema) agree on every accepted pattern | R17 | C relies only on what R17 states; nothing to change |
| A6 | night-config checks the constraints itself during the deserialization and throws a `SerdeException` (a subclass is fine) at the first violation, with the field in its message chain as today (`field \`port\``) | backstop (R4) | Any exception type works: the backstop catches `SerdeException` |
| A7 | 004 is released in a fork version after 3.12.0 (assumed `3.13.0`), resolved from `repo.neotamia.re` like 3.12.0 | phase 4 setup task | Only the version in `gradle/libs.versions.toml` changes |
| A8 | A constraint declared on a field converted by a type adapter applies to the Java value; NTConfig cannot write it into the schema of the written form (B R10) | R16 | If 004 applies it to the written form, the contributors apply it too |

- **Decision**: the constraint phase of [tasks.md](tasks.md) (phase 4) is the last code phase, after the
  report, the receiver and the strict mode; its first task checks the assumptions above against the
  released 004 and records the differences in the PR.
- **Rationale**: the user asked for the rest of C to be buildable first, and for every dependency on an API
  that is not fixed to be explicit.

## R4. The double check: validate first, catch as a backstop (decision of the user)

- **Decision**: NTConfig validates the read tree (R2) and deserializes only a tree whose report holds no
  error, so a check of night-config (constraint of 004, assertion, adapter, type conversion) never fires
  first on a value the report refuses. When the deserialization still throws a `SerdeException` (the two
  checks disagree: a pattern accepted by one engine only, an assertion NTConfig could not evaluate, a
  custom deserializer), the exception is caught and turned into **one** anomaly:
  - path: the field chain of the exception (the `field \`x\`` segments `SerdeErrorFormatter` already
    reads), joined from the root; `$` when the chain names no field;
  - category: `ntconfig:assertion` for a `SerdeAssertException`, `ntconfig:deserialization` otherwise;
  - message: the message of night-config, prefixed with "The deserialization refused a value the
    validation accepted:".
  The load then fails with `NTConfigValidationException` carrying the report plus that anomaly; the
  instance may be partly filled (the deserialization had started), which the Javadoc states.
- **Rationale**: FR-002, FR-004 (never a bare exception), the edge case "a check of night-config that fires
  although the report had no error". A disagreement is a bug of one side, and reporting it at the path of
  the field gives the administrator something to fix.
- **Alternatives considered** (presented to the user): a collecting mode of night-config 004 (asks more of
  a spec planned by someone else); catching only (the first exception, against FR-002).

## R5. The read tree as a JSON value

- **Decision**: a package-private `ReadTreeValues.toJson(Object)` turns a parsed night-config tree into the
  generic value the NTSchema `Validator` reads: `Config` to a `LinkedHashMap` in the order of the file,
  `List` to a `List`, `NullObject` and `null` to `null`, `String`, `Boolean` and every number kept as read
  (`Integer`, `Long`, `BigInteger`, `Double`, `Float`, `BigDecimal`), `Character` to a one-character text,
  and the native temporals of TOML (`LocalDate`, `LocalTime`, `LocalDateTime`, `OffsetDateTime`) to their
  ISO text with the seconds always written (`DateTimeFormatter.ISO_LOCAL_DATE`, `ISO_LOCAL_TIME`,
  `ISO_LOCAL_DATE_TIME`, `ISO_OFFSET_DATE_TIME`), so that the formats of the schema of B check them. Any
  other object is kept: NTSchema reports it `wrong-type` (found `<full.name.of.the.Class>`, its rendering).
- **Rationale**: NTSchema validates generic JSON values (contract java-api, `Validator.validate`); B's
  `SchemaJsonValues` converts a *rendered default* (Float through `Float.toString`), while a read value must
  keep what the file holds, `25565.0` included, for `decimal-for-integer`.
- **Alternatives considered**: reusing `SchemaJsonValues` (it rewrites floats and refuses unknown objects,
  both wrong for a file).

## R6. The categories of NTConfig

- **Decision**: a public final class `NTConfigCategories` holds the NTSchema categories NTConfig adds,
  through `Category.of(code, defaultSeverity)`:

  | Constant | Code | Default severity | When |
  |---|---|---|---|
  | `PRECISION_LOSS` | `ntconfig:precision-loss` | WARNING | an integer read for a `double`/`Double` that the conversion does not keep exactly (R8) |
  | `ASSERTION` | `ntconfig:assertion` | ERROR | a failed `@SerdeAssert` (R9), or a `SerdeAssertException` of the backstop (R4) |
  | `ADAPTER` | `ntconfig:adapter` | ERROR | the type adapter of the field refuses the value (R8) |
  | `DESERIALIZATION` | `ntconfig:deserialization` | ERROR | the backstop (R4) |

  The other anomalies are NTSchema categories: `wrong-type`, `missing-value`, `out-of-range` (type
  capacity, FR-008, and the declared bounds), `invalid-format` (temporals, UUID, URI, and the conversion
  probes of R8), `not-in-enum` (with the allowed values and the case suggestion), `pattern-mismatch`,
  `invalid-length`, `invalid-size`, `unknown-key` (with the suggestion, FR-043), `decimal-for-integer`,
  `no-alternative-matches` (a non-numeric text for a `BigInteger`/`BigDecimal`, through the `anyOf` of B).
- **Rationale**: FR-044 (stable codes, documented), constitution (NTSchema owns the report format; NTConfig
  only adds namespaced categories).
- **Alternatives considered**: an NTConfig enum of kinds wrapping the anomalies (redefines the report).

## R7. Pairing the read tree with the model

- **Decision**: a package-private `ModelValueWalker` walks the read tree guided by the declared types of
  the model: for a model class, each declared field not ignored by serde (`ConfigKeys.isIgnoredBySerde`)
  under its key (`ConfigKeys.keyOf(field, strategy)`, the version key included as B); for a list, a set or
  an array, each item with its index; for a `Map<String, V>`, each value under its key. It visits
  `(Path, Field, Type declared, Object read value)` for every present value; an absent key is not visited.
  The type resolution is the one of B (generic arguments through the owner type).
- **Rationale**: the NTConfig checks (R8, R9) need the declared type and the field at a path. The walker
  uses the same key source as the schema of B and as `UnknownKeyDetector`; a test pins that every path it
  visits on the rendered default tree of every test model is described by the schema (`SchemaShapes`).
- **Alternatives considered**: recording sites during the generation of B (the occurrence path of an item
  is the path of its list in B, so indices would be lost; and it would change B's generator).

## R8. The checks of NTConfig

Run on the values whose path, and every parent path, hold no ERROR anomaly of the NTSchema report (NTSchema
reports no cascade; neither does NTConfig).

- **Precision loss** (FR-011): an integer value (`Integer`, `Long`, `BigInteger`) at a `double`/`Double`
  field is converted as the fork converts it (`Number.doubleValue()`, `RiskyNumberDeserializer`); when
  `new BigDecimal(value).compareTo(new BigDecimal(converted))` is not zero, a `ntconfig:precision-loss`
  anomaly (expected `number exactly representable as a double`, found the value, message with the value
  kept). Warning in normal mode, error in strict mode.
- **Conversion probes**: for a field whose read value the schema cannot fully decide, NTConfig converts the
  value alone with `SerdeContext.deserialize(Object, Type)` of the serde context of the format, and turns a
  `SerdeException` into an anomaly at the path:
  - a field with a type adapter (`NTConfig.hasTypeAdapter`): `ntconfig:adapter`, the message of the
    adapter (edge case "fields converted by an adapter");
  - a `float`/`Float` field: the fork refuses a lossy conversion (`RiskyNumberDeserializer`, "the
    conversion would be lossy"); reported as `ntconfig:precision-loss` with severity ERROR in every mode,
    since the load cannot proceed;
  - a type read from text without a format in the schema of B (`Path`, `File`, `URL`, a `Temporal` other
    than the four with a format): `invalid-format`, expected `<simple type name> text` (FR-014).
  The probed Java value is kept for the assertions (R9), never assigned to the instance.
- **Rationale**: FR-010 to FR-014; probing through the public conversion of the fork reproduces its rules
  instead of copying them. `decimal-for-integer` (FR-010) is the NTSchema category already.
- **Alternatives considered**: copying the conversion rules of the fork (they drift); probing every value
  (the schema already decides the common types, and a probe per value costs the 50 ms budget).

## R9. Assertions

- **Decision**: for each present value of a field that carries assertions, NTConfig evaluates them on the
  probed Java value (R8, a probe is run for such a field whatever its type) through the evaluator of
  night-config 004 (R3, A3), and reports each failed assertion as `ntconfig:assertion` at the path of the
  field, with the message of the assertion. Several fields, several anomalies; several assertions of one
  field, several anomalies. Until phase 4 (004 released), an assertion is checked by night-config only and
  surfaces through the backstop (R4) as one `ntconfig:assertion` anomaly, first failure only: documented as
  the interim state in the PR of phase 2.
- **Rationale**: FR-005 ("instead of interrupting the load at the first one"), US1 scenario 6.
  `AnnotationProcessor.resolveAssertPredicate` is package-private in night-config, and the `CUSTOM`
  assertions resolve a method by name; copying that resolution into NTConfig would be a second
  implementation of a night-config feature.
- **Alternatives considered**: NTConfig resolving `@SerdeAssert` itself (duplicate rules, the custom check
  resolution in particular); deserializing field by field into a scratch instance (no public API for one
  field of an object).

## R10. Unknown keys: from the report on load, from the detector on save

- **Decision**: on load, the unknown keys are the `unknown-key` anomalies of the report (closed sections of
  B, the version keys allowed, and the root `$schema` of a root-key format allowed when the model does not
  declare it; a model that declares `$schema` owns it and its value is checked as its field, B R16), with the suggestion of NTSchema in the message
  (FR-043) and the index in the path of a list item. The load no longer emits an `UNKNOWN_KEYS` warning:
  the `VALIDATION` warning carries them (R11), and `MigrationResult.unknownKeys()` lists their paths. The
  save keeps `UnknownKeyDetector` (it compares two trees and drives the removal and the backup); its
  `UNKNOWN_KEYS` warning, with the backup path and `removing`, is unchanged. A differential test pins that,
  for every test model and a file with unknown keys at every depth, the paths of the report equal the
  paths of the detector, also for a JSON file holding a root `$schema` with a model that does not declare
  it (neither reports it) and with one that does (both treat it as a field).
- **Rationale**: spec, "this spec replaces its provisional unknown-key detection with the validation
  report"; the save is not a validation of a file but a write of a model, and FR-042 (no removal without a
  report and a backup) is already met by the detector.
- **Alternatives considered**: replacing the detector on save too (the save of a `Saveable` root and of an
  in-memory target needs the comparison of two trees, which the schema does not do).

## R11. Public API and the receiver

- **Decision** (contract [java-api.md](contracts/java-api.md)):
  - `NTConfig.validate(Path, Class<T>)` and `validate(Path, Class<T>, Strictness)` return the
    `ValidationReport` of the file against the current model, with the severities of the mode, with no
    migration, no deserialization, no write and no warning delivered (FR-001). A missing or unreadable file
    throws `NTConfigException`.
  - `NTConfigValidationException extends NTConfigException`: `file()`, `report()`; its message is one header
    line naming the file and the number of errors, then `report.format()` (FR-007). Existing callers that
    catch `NTConfigException` keep working.
  - `NTConfigWarning` gains a component `ValidationReport report` (empty for the other kinds) and
    `Kind.VALIDATION`: the warnings of one successful load, delivered **once** per load with the file
    (FR-020, US2 scenario 1), never when the report has no warning (scenario 2).
  - The default handler logs a `VALIDATION` warning as **one log record per anomaly** at `WARNING`,
    `<file>: <line of format()>` for each anomaly (FR-021, US2 scenario 3), through the existing
    `System.Logger` `re.neotamia.config`; a failing receiver is caught by the existing `Warnings.deliver`
    (FR-022).
  - Adding a record component is an API break: allowed in 0.x (constitution), the commit is marked `!`.
- **Rationale**: the spec extends the receiver and the strict mode of the fix instead of creating others.
  Writing the lines of `format()` to a log is not reading them (B's rule forbids parsing `format()`).
- **Alternatives considered**: a second receiver interface for reports (two channels for one need); one
  `NTConfigWarning` per anomaly (the receiver could not tell which belong to one load).

## R12. Strict mode as severity options

- **Decision**: two `ValidationOptions` per validation model. Normal: `unknown-key -> WARNING`. Strict: the
  defaults (`unknown-key` ERROR) plus `decimal-for-integer -> ERROR`. The NTConfig anomalies are built with
  their default severity, then the merged report gets, in strict mode,
  `withSeverity(NTConfigCategories.PRECISION_LOSS, ERROR)`. The mode of a call is the existing
  `isStrict(Strictness)`: the instance setting (`setStrictMode`), overridden by `STRICT` or `LENIENT`
  (FR-040, US4 scenario 3).
- **Rationale**: FR-012, FR-041, the NTSchema report-format contract ("strict mode of an integrator").
- **Alternatives considered**: a public severity setting per category (out of scope of the spec).

## R13. Migrations

- **Decision**: `migrateAndLoad` and `loadAndUpdate` validate the migrated tree, after the whole chain and
  before the merge with the defaults, so a key removed or renamed by a migration is not unknown and the
  paths are those of the current version (FR-006, US1 scenario 8). With an error, the call throws
  `NTConfigValidationException` and **writes nothing** (the file keeps its old content; a backup the
  migration took stays). Without an error, the flow is unchanged (merge, save when changed, which reports
  and removes unknown keys after a backup).
- **Rationale**: no data loss (constitution II): a migrated file that does not validate is not rewritten.

## R14. Cache and the 50 ms budget (SC-005)

- **Decision**: a package-private `ValidationModels` cache, per `NTConfig` instance, keyed by (model class,
  format class), holds the `SchemaDocument` generated by B, the two `Validator`s (normal, strict) and the
  walk plan of the model (fields, keys, adapters, assertions, probes). It is filled on the first validation
  of a key (R15) and **cleared** by every method that changes what the generation reads (B R24):
  `registerTypeAdapter`, both `setNamingStrategy`, `clearNamingStrategy`, both `registerFormat` (the
  reference style of a format). A `ConcurrentHashMap` with `computeIfAbsent`; the values are immutable.
- **Key and the state of B**: the plan of B (Performance Goals) states that the generation reads the state
  of the `NTConfig` instance (the naming strategy of the format, the type adapters, the reference style) as
  well as (model, defaults, format), and that a cache of C keys on that state or is dropped when it
  changes: C drops it. The defaults are not in the key: they come from the public no-argument constructor,
  or, for a class without one, from the instance of the first load (`load(Path, T)`); they change only the
  `default` metadata, the written form of an adapter (B R10) and the first-use check of the defaults (R15),
  and the same class keeps the same rules for every later load. A schema reference does not change the
  schema (B R16: the root `$schema` is allowed whether a reference is set or not), so `setSchemaReference`
  does not clear the cache.
- **Budget**: SC-005 is measured on a warm cache (the spec says so since speckit-clarify): the first load of
  a model generates its schema, outside the budget. `ValidationBudgetTest` builds a model of 1,000 keys
  (sections and lists), validates its saved file 5 times to warm the JIT, then takes the median of 20
  validations, and asserts it is below 50 ms. Expected well below (NTSchema validates in one pass, the
  checks touch only probed fields).
- **Rationale**: B R24 (the generation reads the state of the instance); clearing is simpler than keying on
  that state, and those methods are called at setup.
- **Alternatives considered**: a version stamp of the state in the key (more code for the same effect); no
  cache (a generation per load, against the budget).

## R15. First use of a model (FR-032)

- **Decision**: filling the cache entry of a model checks it before any file is read:
  - building the schema refuses an inconsistent constraint (`NumericBounds.intersect` empty: min above max;
    a pattern NTSchema refuses: `InvalidSchemaException`; a length or size constraint on a type that has no
    length or size; a negative length): `NTConfigException` naming the class, the field and the reason;
  - the rendered default tree is validated against the schema with the strict options: any error throws
    `NTConfigException` naming the field (its path) and the anomaly (US3 scenario 5).
  A failed check leaves no cache entry, so every use fails the same way.
- **Rationale**: US3 scenarios 4 and 5, "before any file read". The default is validated through the same
  validator as the file, so the rule cannot drift.

## R16. Exporting the declared constraints (FR-031, FR-033)

- **Decision**: a second field contributor of B's seam (B R7, data-model "Rules" 6), `DeclaredConstraints`,
  after the type capacity:
  - RANGE narrows `NumericBounds` (intersection: FR-033, US3 scenario 6); on a field that is not numeric it
    is refused (R15);
  - PATTERN, LENGTH: a new package-private value `TextConstraints(minLength, maxLength, pattern)`, applied
    once to `StringSchema.Builder`, only for `String` and `CharSequence` fields;
  - SIZE: a new package-private value `SizeConstraints(min, max)`, applied once to `ArraySchema.Builder`
    (`minItems`/`maxItems`) for lists, sets and arrays, to `MapSchema.Builder` (`minEntries`/`maxEntries`)
    for maps;
  - a constraint on a field with a type adapter is refused at first use (A8): the schema describes the
    written form (B R10).
  Each value is narrowed in contributor order and applied once, as `NumericBounds`. The schema then checks
  the file: the report gets `out-of-range`, `pattern-mismatch`, `invalid-length`, `invalid-size`, with the
  expected value of NTSchema.
- **Rationale**: one declaration, read once, gives the schema and the check (FR-031, SC-002); the seam keeps
  the type mapping of B unchanged.

## R17. Pattern dialect

- **Decision**: C relies on three things only. (1) A declared pattern is written into the schema as
  declared. (2) It must be accepted by the NTSchema builder (0.1.0: the whitelist of NTSchema 001-R8; with
  the patterns phase of NTSchema 002, the ECMA-262 contract `patterns.md`); a pattern NTSchema refuses is an
  FR-032 error at first use naming the field. (3) The verdict reported is the one of NTSchema; the portable
  rule of night-config 004 (A5) makes night-config agree, and a disagreement is caught by the backstop (R4).
- **Rationale**: the editor and the report give the same verdict (both are JSON Schema); night-config owns
  the declaration and its dialect.

## R18. `Saveable` roots

- **Decision**: a `Saveable` or `SaveableCommented` root is not validated on load (its schema is inferred
  permissively, B R21, and its keys are its own business, as the strict load of today). `validate` on such
  a model returns an empty report with no check. Documented in the Javadoc and `docs/configuration.md`.

## R19. Messages

- **Decision**: a package-private `ReportMessages` rewrites the message of some anomalies (path, category,
  severity, expected and found unchanged, through `Anomaly.builder`):
  - `missing-value`: "... is null; remove the key to use the default value, or accept null with
    `@Nullable`";
  - `wrong-type` with expected `boolean` and found `"yes"`, `"no"`, `"on"`, `"off"` (any case): "... YAML 1.2
    reads yes/no/on/off as text; write true or false" (edge case).
- **Rationale**: SC-003 (an administrator fixes the file from the console alone); messages are not
  contractual in NTSchema, the categories are.

## R20. Arbitrary-precision numbers (former FR-013)

- **Decision**: no anomaly for a numeric text or a number read for `BigInteger`/`BigDecimal`. The schema of
  B already accepts both (`anyOf`); NTConfig adds nothing. A non-numeric text gives NTSchema's
  `no-alternative-matches` with its alternatives. `docs/configuration.md` gets a paragraph: why these two
  types are written as text (a JSON number is read as a `double`, a TOML integer is limited to 64 bits), and
  that both forms load silently.

## R21. Explicit null

- **Decision**: the schema of B marks nullable exactly the fields of B R8; NTSchema reports
  `missing-value` for an explicit null elsewhere; the report is an error in every mode (no severity option
  for it), with the message of R19. SC-004 is tested on the corpus of the existing test fixtures
  (every fixture that loads today still loads), plus one fixture with an empty `port:` that now fails.

## R22. Code layout

- **Decision**: public types `NTConfigValidationException` and `NTConfigCategories` in `re.neotamia.config`
  (beside `NTConfigException` and `NTConfigWarning`); the implementation package-private beside them:
  `ConfigValidation` (the pipeline of R2), `ValidationModels` (R14, R15), `ReadTreeValues` (R5),
  `ModelValueWalker` (R7), `ValueChecks` (R8, R9), `DeserializationBackstop` (R4), `ReportMessages` (R19),
  and in phase 4 `DeclaredConstraints` (R3, R16), `TextConstraints`, `SizeConstraints`. Tests in Kotlin,
  `modules/core/src/test/kotlin/re/neotamia/config/` for package-private classes and
  `.../config/validation/` for the public behaviour, test models in
  `.../config/validation/ValidationTestModels.kt`.
- **Rationale**: the convention of B (B R23): the implementation needs the private conversion of
  `NTConfig`.
