# Research: Configuration validation with path and reason, constraints and strict mode

Decisions taken while planning [spec.md](spec.md). Each entry gives the decision, why, and the
alternatives rejected. R1 holds the decisions of the user; R3 is the contract of night-config spec 004
C relies on, reconciled with its API (2026-12-29); the others are settled here.

Sources read: the constitution, `AGENTS.md`, `docs/roadmap.md`, the spec and the plan of `001-editor-schema`
(research R7, R8, R10, R12, R24 and the open points of its plan), NTSchema `dev` through GitHub
(`specs/001-schema-model-validation/contracts/java-api.md` and `report-format.md`,
`specs/002-json-schema-coverage/contracts/java-api.md`, `report-format.md` and `patterns.md`), the NTConfig
code of this branch (`NTConfig`, `NTConfigWarning`, `NTConfigWarningHandler`, `Warnings`, `Strictness`,
`UnknownKeyDetector`, `SerdeErrorFormatter`, the migration manager) and the night-config fork 3.12.0 JAR
(`SerdeContext`, `ObjectDeserializer`, `StandardDeserializers$RiskyNumberDeserializer`,
`ObjectSerializerBuilder`, `SerdeAssert`, `SerdeAssertException`). For the reconciliation: night-config
spec 004 on branch `spec/004-serde-constraints` at 3a7c54b1, then its reviewed evaluator at dfca1ec4, then
12498e49 (nested entries, open types, partial evaluations), then cd706e84 (the review of
NeoTamia/night-config#57: writes checked at the field hook, restore on write, located write defaults; no
change of the public API), then 0906377a (a uniform restore of a destination on a constraint error with the
three engines; the only new method, a `planWrite(source, destination)` overload of the metadata layer of
night-config spec 003, is for engine authors and not used by C), then 9a095ae7 and d8cfd95b (pushed: path-less
violations of developer-built sections and of a stopped read; the self-check of the walk runs on read
only, and on read a section whose fields were all skipped is checked like a developer-built one, its
violations not located, which the empty-path rule of R9 covers), then a3bc5fc6 (pushed, after the
CodeRabbit review of 004: on read the hook tests the assertions of a field before its constraints and
checks the constraints only when they pass; a section whose fields are all skipped on read is checked on
the values of the object, its violations without a path; a reload into a live object is also restored on
a declaration error; a Jackson-only divergence of M13 that C does not meet), then e725fe96 (pushed: in
that Jackson case `serializeFields` into an existing configuration may keep partial entries; C's save
renders into a fresh in-memory tree first, R23, so it is not concerned)
(`contracts/constraints-api.md` sections 1 to 10, rules E1 to E11, `contracts/constraint-annotations.md`, `contracts/pattern-subset.md`, `data-model.md` with 5b, its
research R8b and R19), before its final review: small adjustments remain possible.

## R1. Decisions of the user (2026-12-28)

- **Constraints declared by night-config.** The constraints (numeric bounds, text pattern, text length,
  collection size) are declared with new declarative annotations of the serde layer of night-config (spec
  004 of the night-config repository), checked by night-config itself, and readable by another library.
  NTConfig declares no constraint annotation of its own: it reads those declarations, exports them into the schema of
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
- **Absent keys** (2026-12-29, after the review of C): on every load path, a key of the model that the file
  lacks takes the default value of the model, and NTConfig warns for each filled key; a load does not
  modify the file (R27).

## R2. The pipeline of a load

- **Decision**: every load path (`load(Path, T)`, `load(Path, Class)`, `load(FileConfig, Class)`, their
  `Strictness` overloads, `migrateAndLoad`, `loadAndUpdate`) runs, for a model that is not a `Saveable`
  root (R18):

  ```text
  parse the file                                   -> unchanged (unreadable file: existing behaviour)
  migrate (migrateAndLoad, loadAndUpdate)           -> unchanged, in memory
  validation model of (class, format)               -> cache (R14); first use checks the model (R15)
  fill the absent keys, in a copy of the tree       -> DefaultFiller (R27): one warning per filled key
  filled tree -> JSON value                         -> ReadTreeValues (R5)
  NTSchema Validator on the schema of B             -> report, normal or strict options (R12)
  NTConfig checks on the values the report accepts  -> precision, conversion probes (R8)
  phase 4: evaluation of the read by night-config   -> assertions and constraints, on the filled tree
                                                       where only the values night-config cannot convert
                                                       are replaced by their default (R9)
  merge, severities of the mode, messages           -> one ValidationReport (R6, R12, R19)
  report has an error?
    yes -> throw NTConfigValidationException(file, report, LOAD): nothing deserialized, nothing written
    no  -> deserialize the filled tree; an exception of night-config becomes anomalies (R4)
  report has warnings? -> one VALIDATION warning to the receiver, with the file (R11)
  ```

  On a save that follows a load (`migrateAndLoad` with a change, `loadAndUpdate`), the save path is
  unchanged: render, unknown keys of `UnknownKeyDetector`, strict check, backup, report, write (R10),
  preceded from phase 4 by the write check of R23.
- **Rationale**: FR-002 (validation on every load, a tree with an error is not deserialized), FR-004,
  FR-006. Validating before deserializing makes a refused load leave the instance untouched in every mode,
  which the strict load of today obtains only through a scratch instance.
- **Alternatives considered**: validating the deserialized object (the Java value no longer carries what
  was in the file: `25565.0` and `25565` are the same `int`); validating the tree with its holes (the
  evaluation of night-config stops on a missing entry, 004 E10, and the deserialization fails on it, so
  every check after the first hole is lost).

## R3. The contract of night-config spec 004 that C relies on (reconciled)

C was first written against an assumed contract (A1 to A8, kept below with their outcome); this entry now
states what C uses of the API of 004 as written at 3a7c54b1. **Only one NTConfig class**,
`DeclaredConstraints`, imports that API (as `SchemaShapes` is the only reader of a finished shape in B): a
change of 004 during its review changes that class and its test, nothing else. C uses only the public API
of 004 (`SerdeConstraints`, `FieldConstraints` and its nested `Constraint` types, `ConstraintValidator`,
`ConstraintViolation`, `SerdeConstraintException`, `SerdeEvaluator`, `ModelEvaluation`, `FieldViolation`,
`AssertionFailure`, and the annotations in tests); never its package-private helpers (`ConstraintReader`,
`PortablePattern`, `ConstraintWalker`, `EvaluationScope`, `ConstraintCheck`), and nothing of the two
upstream files 004 touches beyond their published behaviour.

What C uses:

| Need | API of 004 | Used by |
|---|---|---|
| Read the declarations of a field | `SerdeConstraints.of(Field)` and `of(RecordComponent)` return one `FieldConstraints` (`NONE` when empty) with six optional kinds: `Minimum(value, exclusive)`, `Maximum(value, exclusive)` (`BigDecimal`, trailing zeros stripped), `Length(min, max)`, `Size(min, max)` (`max == UNBOUNDED` for no maximum), `Pattern` (`source()`), `AllowedValues(values)` | export (R16) |
| Refuse an inconsistent declaration | `ConstraintValidator.checkDeclarations(Type)` throws a `SerdeException` "Invalid constraint on field <Class>.<field>: <reason>" for the first one: type outside the family, two bounds on one side, a decimal bound not finite, an empty interval, an interval outside the type, a bad length or size range, a pattern outside the portable subset, bad allowed values | first use (R15) |
| Every violation of a write | not used by C: `ConstraintValidator.validate(Object)` gives the violations a write would raise without converting, which 004 guarantees only when no assertion fails and the skip predicates and default providers are deterministic; C uses `evaluateWrite` instead (row below), which runs the real write | none |
| Every assertion and violation of a read | `SerdeConstraints.evaluator(SerdeContext)` gives an `Optional<SerdeEvaluator>`; `evaluateRead(@NotNull source, type)` returns a `ModelEvaluation` whose `all()` lists `FieldViolation`s, on read the `AssertionFailure`s (post-order: the fields of a nested section before the field that holds it) then the `ConstraintViolation`s (pre-order), each with its path (`List<Object>` of keys and indices, empty for a failure whose instance is not located: an assertion failure (E7), or, since 004 c5849501, a constraint violation inside a section converted by an adapter of its own), its field, its value and its message. One `AssertionFailure(path, field, assertion, condition, phase, value, cause, message)` per failed condition of one `@SerdeAssert`. It raises neither `SerdeAssertException` nor `SerdeConstraintException`; another error stops it with a `SerdeEvaluationException` whose cause is that error and whose `getPartialEvaluation()` holds what was collected before (E10) | assertions and constraints on load (R9) |
| Every violation of a write, with assertions | `evaluateWrite(Object)`: constraints (pre-order) then assertions (pre-order); `null` gives an empty evaluation | first use (defaults, R15), save (R23) |
| Every violation in one exception | `SerdeConstraintException.getViolations()`, thrown by a read (after the conversion, C1) or a write (before anything is written, C2) | backstop (R4), save (R23) |
| A read into an existing object | restored on a constraint error (C7, 004 R8b) | R24 |

Outcome of the first assumptions:

| Id | Assumed | 004 | Consequence in C |
|---|---|---|---|
| A1 | four kinds, inclusive bounds, a list of constraints | six kinds (`AllowedValues` added), exclusive flags, one `FieldConstraints` | `AllowedValues` exported as `enum` (R16); `NumericBounds` carries the exclusive flags, a change of B's seam stated in R16 |
| A2 | code points, searched pattern, sizes of items and entries, bounds by value | as assumed (`UnmodifiableConfig` sections also sized) | none |
| A3 | a non-throwing assertion check | `SerdeEvaluator`, a collecting mode of the real conversion (004 R19) | every assertion reported (R9); FR-005 fully met |
| A4 | fields only | fields and record components | none |
| A5 | a portable pattern rule | the portable subset of ECMA-262 (`pattern-subset.md`), checked with the ECMA-262 meaning | R17 |
| A6 | the first violation thrown during the conversion | every violation, after the conversion, in one `SerdeConstraintException`; assertions still first during the conversion outside an evaluation (C5) | the backstop maps each violation (R4) |
| A7 | a fork release after 3.12.0 | not stated; 004 starts after night-config spec 003 is merged (key description), so the release holds both | phase 4 setup task |
| A8 | a constraint on an adapted field applies to the Java value | as assumed, and accepted by 004 | checked at run time, not exported, a generation warning (R26); C no longer refuses it |

- **The reviewed evaluator** (dfca1ec4, then 12498e49): one `AssertionFailure` per failed
  condition, carrying its `assertion` and its `condition` (the `List<SerdeAssert>` of 3a7c54b1 is gone);
  `SerdeEvaluationException.getPartialEvaluation()` for an evaluation stopped by another error; the real path
  of a nested section that carries only assertions, an empty path only for an instance night-config cannot
  locate (an object built by a deserializer of the developer, and, with the default engine, every assertion
  failure of a read that stopped early: the walk that locates them needs the result), with a message naming
  the class; whether a section given by a write `@SerdeDefault` provider is located is not settled in 004
  (its message says so since cd706e84, its rule E7 still gives an empty path), so C works either way: a
  real path is used, an empty one is anchored at `$` (R9); a shared instance checked and reported at each of its paths (E11). Since
  12498e49: the code of the developer that the engine runs during the evaluated conversion (default value
  providers, adapters, serializers, skip predicates, the value implied by `SkippedOnSave`) and that starts a
  conversion through a public entry point has the **assertion** failures of that conversion collected
  (E1), while its **constraints** behave as outside an evaluation: the nested entry raises
  `SerdeConstraintException`, which stops the evaluation (E4, E10); an inconsistent declaration found
  during the conversion (a class reached only through an open type) stops it too, with a
  `SerdeEvaluationException`, while one reachable from the declared types raises its `SerdeException`
  before any conversion; a partial evaluation holds, on read, the assertion failures collected so far and,
  since 004 9a095ae7, the constraint violations the hooks recorded before the error, all without a path
  (the walk that locates them needs the result), on write, only the
  failures found before the error (with the default engine, those of the fields converted before it, since
  004 checks a write field by field at the field hook, 9e221eab) (E10). Since cd706e84 (no API change):
  - a **normal write** checks the constraints of a field at the field hook of the default engine, on the
    value actually written (after the skip decision and the default), field by field, the constraints of a
    field before its assertions; at the first failed assertion it raises the violations found before it,
    if any, else the assertion error; with no failed assertion it raises every violation at the end. A
    normal write therefore reports **part** of the violations when an assertion fails: the complete list
    comes only from `evaluateWrite` (R23);
  - since 0906377a, with any of the three engines (default, Gson, Jackson), a read into an existing object
    or a write into an existing configuration that ends with a constraint error, or with an inconsistent
    declaration met late, leaves the destination as it was, nested objects and containers updated in place
    included;
  - 004 limits `ConstraintValidator.validate` to the case where no assertion fails and the skip predicates
    and default providers are deterministic; C does not use it, and `evaluateWrite` runs the engine. C keeps a limit of its own: an evaluation and a later conversion
    (the render of the first use, the write of a save) are two conversions, which agree only if the skip
    predicates and the default providers of the model are deterministic (R15, R23);
  - on read, the presence of a key follows the name actually in the file (alternate names), and the paths
    keep the written keys;
  - the error of a write default provider carries its cause.
  C reads all of it in `DeclaredConstraints` only (T042, T048).
- **Since c5849501** (no API change): the fields skipped on read (`IS_MISSING` with an absent key, a read
  skip whose predicate holds) are never checked by night-config, so never reported by the evaluation (C
  exports nothing for them either, R28, and fills no `IS_MISSING` key, R27); on write, a conversion error
  that is not a constraint wins over the violations and nothing is restored with the default engine (C's
  save renders into a fresh tree, so nothing of the caller's needs a restore, R23; the Gson and Jackson
  variant of 004 M13 does not concern C).
- **Outside an evaluation**: `@SerdeAssert` behaves as in 3.12.0, except that the error of a static
  `CUSTOM` check now carries the exception of the check in its cause chain (a fix of two upstream lines of
  `AnnotationProcessor`). C relies on nothing more: the backstop (R4) keeps the message of night-config.
- **Availability of the evaluator**: `evaluator(SerdeContext)` and `validator(SerdeContext)` are empty for
  a context without key description (spec 003 of night-config). The default engine NTConfig uses has one
  once the fork holds spec 003. If they are empty anyway (a custom engine), C falls back to the interim of
  R9 and says so in a test.
- **Decision**: the constraint phase of [tasks.md](tasks.md) (phase 4) stays the last code phase, after the
  report, the receiver and the strict mode; its first task checks this table against the released 004.
- **Rationale**: the user asked for the rest of C to be buildable first, and for every dependency on an API
  that is not fixed to be explicit.

## R4. The double check: validate first, catch as a backstop (decision of the user)

- **Decision**: NTConfig validates the read tree (R2) and deserializes only a tree whose report holds no
  error, so a check of night-config (constraint, assertion, adapter, type conversion) never fires first on
  a value the report refuses. When the deserialization still throws (the two checks disagree: a pattern
  NTSchema accepts and night-config refuses, a custom deserializer), the exception is caught and turned into
  anomalies. The backstop is a `catch (Exception)`, not only of a `SerdeException` (an `Error`, a
  `LinkageError` or an `AssertionError` included, propagates as it does today), as the probes of R8: the
  field loop of `DeserializerContext.deserializeFields`
  calls `findValueDeserializer` outside its `try`, so a null that reaches a primitive field (a `CUSTOM`
  read-skip predicate that does not skip it, R28) escapes as a raw `NullPointerException` (the gap 004 E10
  records), and today's `loadFromConfig` catches only `SerdeException` (`NTConfig.java`, the `catch` of
  `loadFromConfig`). The backstop wraps the `deserializeFields` call of the load (`loadFromConfig`,
  `loadFromMergedConfig`) and the scratch conversion of `validate` (R11) alike; the `Saveable` branches of
  `loadFromConfig` keep their behaviour (a `Saveable` is not validated, R18):
  - a `SerdeConstraintException`: **one anomaly per violation** of `getViolations()`, at its path, with the
    category of its kind (R6); 004 restores a destination before throwing it (R24);
  - a `SerdeAssertException`: one `ntconfig:assertion` anomaly;
  - any other exception (another `SerdeException`, a raw `RuntimeException` of the engine such as that
    `NullPointerException`): one `ntconfig:deserialization` anomaly. A raw exception escapes only for a
    **root** field: for a field of a nested section, the field loop of the outer conversion wraps it into a
    `SerdeException` naming the section field, so its path is the mapped path of that section
    (`$.section`). A raw exception of a root field carries no field chain, so its path is `$`; its message
    reads `java.lang.NullPointerException: null` and names no key, so C adds the hint "a value the file
    gives could not be converted, for example a null that reaches a primitive field; check the null values
    of the file" to it.
  The path: the path of a violation when night-config gives one (a `SerdeConstraintException`); else the
  Java field chain of the exception (the `field \`x\`` segments `SerdeErrorFormatter` reads) **mapped to
  keys** through the walk plan of the model (`ModelValueWalker`, keys of `ConfigKeys` and the naming
  strategy of the format), down to the first list, set, array or map on the chain: the message carries no
  index nor map key, so the path stops at that container (`$.server-list` for a failure in
  `serverList[2].port`), and the message keeps the Java chain; a chain that cannot be mapped gives `$`.
  `getConfigPath()` is not used: spec 003 of night-config leaves it empty for every error of the default
  engine (P1 of its `key-access-api.md`). The message is the one
  of night-config, prefixed with "The deserialization refused a value the validation accepted:". The load
  then fails with `NTConfigValidationException` carrying the report plus those anomalies.
- **Rationale**: FR-002, FR-004 (never a bare exception), the edge case "a check of night-config that fires
  although the report had no error". A disagreement is a bug of one side, and reporting it at the path of
  the field gives the administrator something to fix.
- **Alternatives considered** (presented to the user): a collecting mode of night-config 004 (now offered by
  004 as `SerdeEvaluator`, used in R9 before deserializing, not instead of the pre-validation); catching only
  (the first exception, against FR-002).

## R5. The read tree as a JSON value

- **Decision**: a package-private `ReadTreeValues.toJson(Object)` turns a parsed night-config tree into the
  generic value the NTSchema `Validator` reads: `Config` to a `LinkedHashMap` in the order of the file,
  `List` to a `List`, `NullObject` and `null` to `null`, `String`, `Boolean` and every number kept as read
  (`Integer`, `Long`, `BigInteger`, `Double`, `Float`, `BigDecimal`), `Character` to a one-character text,
  and the native temporals of TOML (`LocalDate`, `LocalTime`, `LocalDateTime`, `OffsetDateTime`) to their
  ISO text with the seconds always written (`DateTimeFormatter.ISO_LOCAL_DATE`, `ISO_LOCAL_TIME`,
  `ISO_LOCAL_DATE_TIME`, `ISO_OFFSET_DATE_TIME`): the formats of the schema of B check `LocalDate`,
  `LocalTime` and `LocalDateTime` (and `Instant`, written as a date-time text); B maps `OffsetDateTime` to a
  plain `string()`, and the fork reads no `OffsetDateTime` from a text, so a text there is the model error
  of R8, while a TOML native one (converted to its ISO text here) is the value the fork assigns as is. Any
  other object is kept: NTSchema reports it `wrong-type` (found `<full.name.of.the.Class>`, its rendering).
  A **non-finite number** (`.nan`, `.inf` in YAML, `nan`, `inf` in TOML) is kept as read: NTSchema reports
  `NaN` and infinities `wrong-type`, but the fork reads every non-finite number into a `double`/`Double`,
  and an infinity into a `float`/`Float`, today (SC-004); it refuses a `NaN` for a `float` (its lossy check,
  `StandardDeserializers` `RiskyNumberDeserializer`, compares `doubleValue()` with the float and `NaN` is
  never equal). So C drops that `wrong-type` anomaly exactly where the fork reads the value: a non-finite
  number at a `double`/`Double` field, an infinity at a `float`/`Float` field. A `NaN` at a `float` keeps its
  `wrong-type`, and so does a non-finite number at any other field (an integer, a text). A dropped
  `wrong-type` is not a conversion error, so it triggers no replacement (R9). A declared bound of such a
  field is checked by the evaluation with the rules of 004 (`Minimum` refuses `NaN` and `-Inf`, accepts
  `+Inf`). C converts loaded data with its own `ReadTreeValues`, never with B's `SchemaJsonValues`, so B's
  `SchemaJsonValues.NO_VALUE` sentinel for a non-finite value (B writes no `default` for it) never reaches
  the validation: the read `Double` goes to NTSchema as it is.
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
  | `ASSERTION` | `ntconfig:assertion` | ERROR | a failed `@SerdeAssert` that the schema does not express (R9, R25), or a `SerdeAssertException` of the backstop (R4) |
  | `ADAPTER` | `ntconfig:adapter` | ERROR | the type adapter of the field refuses the value (R8) |
  | `DESERIALIZATION` | `ntconfig:deserialization` | ERROR | the backstop (R4), a text for a type the fork cannot read from text (R8), the stopping error of an evaluation (R9, R23) |
  | `DEFAULT_FILLED` | `ntconfig:default-filled` | WARNING | a key of the model absent from the file, filled with its default (R27); a warning in strict mode too |

  The other anomalies are NTSchema categories: `wrong-type`, `missing-value`, `out-of-range` (type
  capacity, FR-008, and the declared bounds), `invalid-format` (the temporals and UUID through the formats
  of B, `Path`, `File`, `URI` and `URL` through the conversion probes of R8), `not-in-enum` (with the allowed values and the case suggestion), `pattern-mismatch`,
  `invalid-length`, `invalid-size`, `unknown-key` (with the suggestion, FR-043), `decimal-for-integer`,
  `no-alternative-matches` (a non-numeric text for a `BigInteger`/`BigDecimal`, through the `anyOf` of B).
  A constraint violation of night-config (evaluation, backstop, save) takes the NTSchema category of its
  kind, so the same rule gives the same category whichever side found it: `Minimum`, `Maximum` to
  `out-of-range`; `Length` to `invalid-length`; `Size` to `invalid-size`; `Pattern` to `pattern-mismatch`;
  `AllowedValues` to `not-in-enum`. Its `expected` is written as NTSchema writes it for the same keyword
  (`>= 1`, `> 0`, `length <= 16`, `size <= 5`, `match for <source>`, `one of: "a", "b"`), its `found` is
  `Anomaly.render` of the read value at that path (the Java value when the tree has none, a save).
- **Rationale**: FR-044 (stable codes, documented), constitution (NTSchema owns the report format; NTConfig
  only adds namespaced categories).
- **Alternatives considered**: an NTConfig enum of kinds wrapping the anomalies (redefines the report).

## R7. Pairing the read tree with the model

- **Decision**: a package-private `ModelValueWalker` walks the read tree guided by the declared types of
  the model: for a model class, each field not ignored by serde (`ConfigKeys.isIgnoredBySerde`), its own
  fields first and then those of its superclasses up to `Object`, the order of B's schema,
  under its key (`ConfigKeys.keyOf(field, strategy)`, the version key included as B); for a list, a set or
  an array, each item with its index; for a `Map<String, V>`, each value under its key. It visits
  `(Path, Field, Type declared, Object read value)` for every present value; an absent key is not visited.
  The type resolution is the one of B (generic arguments through the owner type). For a recursive
  generic model the walk follows B's definitions, keyed by the resolved type (`Node<String>` and
  `Node<Integer>` are two): a class met again on the descent under other type arguments is `any()` with an
  `UNRESOLVED_TYPE` warning in B's schema, so NTSchema checks nothing below it, and the walk visits its
  values with their declared types for the probes of R8 only where the type is resolved.
- **Rationale**: the NTConfig checks (R8, R9) need the declared type and the field at a path. The walker
  uses the same key source as the schema of B and as `UnknownKeyDetector`; a test pins that every path it
  visits on the rendered default tree of every test model is described by the schema (`SchemaShapes`).
- **Alternatives considered**: recording sites during the generation of B (the occurrence path of an item
  is the path of its list in B, so indices would be lost; and it would change B's generator).

## R8. The checks of NTConfig

Run on the values whose path, and every parent path, hold no **conversion** error of the NTSchema report
(NTSchema reports no cascade; neither does NTConfig). An ERROR at a path is a conversion error **when the
type validator reports an error at the same path** (an ERROR anomaly at that path, or an alternative it
holds at that path). The **type schema** is the schema B generates without C's declared-constraints
contributor, without the enumeration of allowed values and without the `NOT_NULLABLE` override of
`NOT_NULL` (it keeps B's own rules and the `NULLABLE` override of R28, since night-config converts a null
there); the validation model builds it beside the full one in phase 4 (R14; before phase 4 C adds no rule,
and the full schema is the type schema). The type validator runs only when the full report holds an
ERROR, on the same tree, so a valid file pays nothing (SC-005). It uses the normal options (only ERRORs
count, and `decimal-for-integer` is a warning there), whatever the mode of the call. A value whose error the type validator does
not report fails only declared rules (a declared bound, a length, a size, a pattern, allowed values, an
exported `NOT_EMPTY`/`NOT_NULL`): night-config converts it, so the checks go on at it and below it. Items
below a container whose only error is `invalid-size` are therefore still probed and evaluated; a list with
one wrong-typed item and an `invalid-size` keeps its other items (the comparison is per path, never "the
whole value validates alone").

- **Precision loss** (FR-011): an `Integer` or a `Long` value at a `double`/`Double` field is converted as
  the fork converts it (`Number.doubleValue()` in `RiskyNumberDeserializer`, which checks nothing for a
  `double`; a 64-bit integer is always finite as a `double`, so `new BigDecimal(converted)` cannot throw);
  when `new BigDecimal(value).compareTo(new BigDecimal(converted))` is not zero, a
  `ntconfig:precision-loss` anomaly (expected `number exactly representable as a double`, found the value,
  message with the value kept). Warning in normal mode, error in strict mode: the fork loads the converted
  value today.
- **A number the fork cannot read into a floating field**: `RiskyNumberDeserializer` is chosen only for an
  `Integer`, `Long`, `Double` or `Float` read value (`isNumberTypeSupported`, used by
  `ObjectDeserializerBuilder`), so a `BigInteger` read value at a `double`/`Double` or `float`/`Float`
  field gets no deserializer, and the load fails ("No suitable deserializer found"). Of the three formats,
  only **YAML** reads an integer beyond a signed 64-bit integer as a `BigInteger` (`9223372036854775808`,
  2^63, already is one; `18446744073709551617`, `10^400`). **JSON and TOML wrap it silently** (their parser
  reads `18446744073709551617` as the `Integer` `1` through `Utils.parseLong`), so such a file loads `1.0`
  with no anomaly: a known gap, a bug of the night-config parsers that C cannot see (an issue to be opened
  on night-config, once the owner decides; plan open point 6, no task in C). No parser of the three
  formats produces a `BigDecimal` (a long YAML decimal is a `Double`): a `BigDecimal` at a floating field
  arises only from a tree changed in memory (a migration step), and is reported the same way. C reports it
  with the probe of the floating fields (the `FLOATING` probe of the data model: `float` and `double`
  fields), as `ntconfig:precision-loss`, ERROR in every mode, the category the `float` row already uses
  for a number the fork refuses (expected `number a double can read (a signed 64-bit integer or a
  decimal)`, found the value rendered as NTSchema does). No `BigDecimal` of an infinity is ever built (the
  conversion is not attempted), so the non-finite-before-`BigDecimal` order is not needed there; it stays
  for nothing else, since a `Long` converts to a finite `double`.
- **Conversion probes**: for a field whose read value the schema cannot fully decide, NTConfig converts the
  value alone with `SerdeContext.deserialize(Object, Type)` of the serde context of the format, and turns
  **any exception** of that conversion (`catch (Exception)`) into an anomaly at the path: a standalone conversion is not wrapped
  by the field loop of night-config (`DeserializerContext.deserializeValue` has no try/catch, only the
  field loop wraps into a `SerdeException`), so a probe meets raw exceptions (`InvalidPathException` of
  `Paths.get`, the `IllegalArgumentException` of an adapter); an `Error` propagates:
  - a field with a type adapter (`NTConfig.hasTypeAdapter`): `ntconfig:adapter`, the message of the
    adapter (edge case "fields converted by an adapter");
  - a `float`/`Float` field: the value is converted alone; a conversion the fork refuses
    (`RiskyNumberDeserializer`, "the conversion would be lossy", or no deserializer for a `BigInteger`) is a
    `ntconfig:precision-loss` with severity ERROR in every mode, since the load cannot proceed; an integer
    the conversion accepts but that `(float)` does not keep exactly is a `ntconfig:precision-loss` WARNING
    (ERROR in strict mode), as for a `double`, expected `number exactly representable as a float`. A known
    behaviour of night-config, measured on 3.12.0: the fork treats a boxed and a primitive float
    differently. For a boxed `Float` it refuses a lossy `Integer` or `Long` (`16777217`); for a primitive
    `float` it returns the integer unchanged and `Field.set` widens it to `16777216.0`, so such a file loads
    today and is only warned (SC-004). A lossy `Double` (`0.1`, `NaN`) is refused for both, an infinity
    accepted for both;
  - a type the fork reads from text that the schema of B does not decide (`Path`, `File` and `URI`, which
    B writes as plain `string()`s, and `URL`: B describes it with the `uri` format, which matches the read
    of the fork, `new URI(value).toURL()`, so a malformed address such as an unencoded space is an
    `invalid-format` of the type schema and the probe does not run on it (a conversion error, above); the
    probe still catches an absolute URI that `java.net.URL` refuses, such as an unknown protocol
    `foo:bar`; the other text deserializers of
    `ObjectDeserializerBuilder` are the four temporals with a format, `UUID`, `BigInteger` and
    `BigDecimal`, which the schema decides): `invalid-format`, expected `<simple type name> text` (FR-014);
  - a **text for a declared type the fork cannot read from text** (no text deserializer and no type
    adapter: `OffsetDateTime`, `ZonedDateTime`, any other `Temporal`, a type of the developer): not a fault
    of the file, since no text could load. It is a model error: one `ntconfig:deserialization` anomaly,
    ERROR, at the path, expected `a value night-config can read as <type>`, message "the model declares
    <type>, which night-config cannot read from a text; register a type adapter for it". The walk plan
    knows these fields (R7), so the probe is the same; only the category and the message differ. A
    value of another form (a TOML native date for an `OffsetDateTime`) is converted by the fork as is.
  The probed Java value is never assigned to the instance.
- **Rationale**: FR-010 to FR-014; probing through the public conversion of the fork reproduces its rules
  instead of copying them. `decimal-for-integer` (FR-010) is the NTSchema category already.
- **Alternatives considered**: copying the conversion rules of the fork (they drift); probing every value
  (the schema already decides the common types, and a probe per value costs the 50 ms budget).

## R9. Assertions and constraints evaluated by night-config

- **Decision** (phase 4): after the NTSchema validation and the checks of R8, when the walk plan of the
  model holds an assertion (`@SerdeAssert`, `@SerdeConfig.asserts`, phase `DESERIALIZING` or `BOTH`) or a
  constraint, NTConfig asks night-config for the evaluation of the read:
  - the source is the **filled** tree (R27) in which a value is **replaced by its default value**, never
    removed, **only when night-config cannot convert it**: an error of the NTSchema report at its path that
    the type schema of R8 also gives (wrong type, explicit null, type capacity, format, enumeration of a
    Java enum, a non-numeric text for an arbitrary-precision number, `missing-key`), or an anomaly of the
    probes of R8 (adapter, float, text type, unreadable type). The evaluation runs the real conversion and
    stops at a conversion error (004 E10), so such a value must not reach it, and a removed key would stop
    it on a missing entry. A value whose only errors are **declared rules** (the type validator reports no
    error at its path: a declared bound, length, size, pattern or allowed values, an exported assertion)
    is **kept**: night-config
    converts it and its evaluation collects those violations without stopping (004 E4), so the `CUSTOM`
    assertions of the same field and the items of the same container are still evaluated (FR-005; the edge
    cases "several failed conditions on one field" and "assertions and constraints on the same field"). The
    replacement of a value at a path:
    - a field of a section: the value of that field in the fill source of the call (R27);
    - an item of a list, a set or an array: the rendered default of a fresh instance of the item class
      when it has one (R27), so the indices of the following items do not shift; otherwise the refused item
      is **left out** of the list the evaluation sees, and the indices of the paths night-config gives for
      the following items are mapped back to their indices in the file (an evaluation index `k` is the
      `k`-th item kept), so the other items are still evaluated and reported at their own paths;
    - a value of a map: the default of a fresh instance of the value class when it has one, otherwise the
      refused entry is left out of the map the evaluation sees (its key is in the path, nothing to remap);
    - a value below a replaced one: replaced with it;
    an anomaly of the evaluation at or below a replaced path is **dropped** (that path already holds its
    error, and the replacing value, from the fill source or a fresh instance, is not the value of the
    file), so a replacement never adds an anomaly, with one exception: a cause whose path is truncated at a container
    holding both replaced and kept items is kept (the rule of truncated paths below), so a replacement may
    appear to add that one ambiguous anomaly, at the container. At a kept path, an anomaly of the evaluation is dropped
    **only when the report already holds the same rule there**, found by NTSchema first: an anomaly at the
    same path with the same category, or one whose held alternatives (`Anomaly.alternatives()`) hold that
    category at that path (a `no-alternative-matches` of B's `anyOf` for a `BigInteger`, whose integer
    alternative holds the `out-of-range`, R28); and, for an `AssertionFailure` of an **exported** condition
    (R25), its schema category at that path (`NOT_EMPTY`: `invalid-length` or `invalid-size`; `NOT_NULL`:
    `missing-value`). Any other one (a `CUSTOM` assertion beside an `invalid-length`, a constraint the schema
    does not carry, the text form of a `BigInteger`) is reported. A failure with an **empty path** (anchored at `$`, its
    message naming its field and class) is dropped only when its field belongs to a class that a replaced
    value holds: the class of a replaced value, or a class reachable from it through sections (the walk plan
    of R7 knows the declared type at each replaced path). Any other empty-path failure (an unrelated
    `CUSTOM` assertion of another class, in a partial evaluation too) is independent of the replacements
    and **kept**;
  - `evaluateRead(replaced tree, model type)` of the evaluator of the serde context of the format;
  - each `AssertionFailure` gives one `ntconfig:assertion` anomaly at its path: expected
    `@SerdeAssert(<condition>)` (`@SerdeAssert(NOT_EMPTY)`, `@SerdeAssert(CUSTOM <check name>)`), found the
    value, the message of night-config, for a `CUSTOM` check that threw its cause in the message. **One
    anomaly per failed condition**, as night-config gives them: two failed conditions of one field (one
    annotation `{NOT_NULL, NOT_EMPTY}`, or two annotations) give two anomalies at the same path, never one
    grouped anomaly: each keeps its own `expected`, so a reader of the report (and a test) can tell which rule
    failed, and NTSchema reports two independent checks of one value the same way (a length and a pattern);
  - an **empty path** (an instance night-config cannot locate: an assertion failure, 004 E7; since 004
    c5849501, a constraint violation inside a section that an adapter of its own converts; since 9a095ae7,
    anything in or below a section a developer `ValueDeserializer` builds, and the constraint violations of
    a stopped read; `ConstraintViolation.path()` and `SerdeConstraintException.getConfigPath()` may then be
    empty) is anchored at the root `$`, for both kinds and in the backstop of R4 too, and dropped only by
    the rule of replaced classes above, or, for a `ConstraintViolation` of a stopped read, when the report
    already holds an anomaly of its category at a path whose field is the field of the violation
    (`FieldViolation.field()`, matched through the walk plan of R7): the hook recorded a violation NTSchema
    had already reported at its real path; the
    message of night-config already names the field and its declaring class (`<field> of <class> (not
    located)`), and C keeps it, so the administrator still gets the rule and the developer the class. The
    root is the only `JsonPath` that is true for any key; a guessed path would point at a value that may
    not be the one checked;
  - each `ConstraintViolation` gives one anomaly
    with the category of its kind (R6). The values that fail an exported constraint are kept and evaluated
    (above), so such a violation is the normal case: it is dropped by the rule above when NTSchema already
    holds the same rule at that path, and reported otherwise (a constraint the schema does not carry, R26,
    R28, or a disagreement of the two engines);
  - a `SerdeEvaluationException` (the evaluation stopped on another error): its `getPartialEvaluation()`
    is mapped as above and added to the report in every case (with the default engine its assertion
    failures have empty paths, so they are anchored at `$` with messages that name the class of each
    field; on read it holds the assertion failures and the constraint violations recorded by the hooks
    before the error, all without a path, anchored at `$` the same way; the violations the walk after the
    conversion would have found are lost, so a stopped read may miss violations of the constraints the
    schema does not carry, R26; the exported ones are checked by NTSchema); its cause is mapped by kind
    and **kept** unless it is attributable to a replacement: dropped only when its path (the path of a
    `SerdeConstraintException` violation, else the mapped path of R4) is at or below a replaced path; or
    when that path is **truncated** (R4 stops at the first list, set, array or map, `$.server-list` for a
    failure in `serverList[2].port`) and **every** item of that container that the file gives is
    replaced (the index is lost, so a cause of a container with a kept item may come from that item: it
    is **kept**, over-reporting rather than missing an independent failure);
    or, without a path, when its field or class sits under a replaced value (the rule of the empty paths
    above). The violations of a nested `SerdeConstraintException` (004 E4, a public entry point called by an
    adapter or a provider) carry paths relative to that nested conversion, not to the file: they are never
    compared with the replaced paths of the file; such a cause is attributed by the field of the outer
    conversion that started it, read from the wrapping message when it names that field between backticks
    (``field `x` ``, the form R4 maps), and reported at that path. The message of a failing default
    provider (`"Error in default value provider for field " + field`) names it without backticks and does
    not map: such a cause falls back to `$` (and is kept, since `$` is never under a replaced path).
    An independent cause (a nested conversion started by a default provider of another field that
    violates a constraint, an adapter error at a path the report did not refuse) is reported even when the
    report already holds errors:
    - a `SerdeConstraintException` (a nested entry point called by an adapter or a provider, 004 E4): one
      anomaly per violation, category of its kind (R6);
    - a `SerdeException` of an inconsistent declaration met through an open type (004 section 7, E10): one
      `ntconfig:deserialization` anomaly with the message of night-config (a bug of the model, reported
      at `$` since it has no path in the file);
    - any other cause (a conversion error the report did not foresee, a `RuntimeException` of the engine):
      one `ntconfig:deserialization` anomaly at the mapped path of R4, else `$`;
  - an inconsistent declaration reachable from the declared types raises its `SerdeException` before any
    conversion; the first use already ran `checkDeclarations` on them (R15), so it does not happen here;
  - **order**: the anomalies of the evaluation keep the order of `all()` (assertions post-order, then
    constraints pre-order), after the NTSchema anomalies and the checks of R8; a shared instance gives its
    anomalies at each of its paths (004 E11), as NTSchema does for a shared container;
  - a conversion that the code of the developer starts during the evaluation (004 E1): its assertion
    failures are collected and reported with the paths night-config gives them, an empty one anchored at
    the root as above; its constraint violations stop the evaluation (previous bullet).
  - **a root claimed by a type adapter or a provider**: `evaluateRead(tree, model type)` reads with the
    deserializer of the context (004 `constraints-api.md`, `SerdeEvaluator`), so the root goes through
    `findValueDeserializer`, and a type adapter or a general provider accepting the model type would be
    called, while a load runs `deserializeFields` and never calls it (a throwing one would fail a load that
    works today). When the root model type is claimed this way, the evaluation **of the read** is
    **skipped for the root** (`evaluatesRead` false): the load and `validate` behave as for a model without evaluator (the backstop,
    first assertion only), and, only when the plan holds an assertion or a constraint (as the "cannot
    build" warning of R11), the report of the load and of `validate` holds one `ntconfig:assertion`
    **warning** at `$` naming the claiming adapter and saying the assertions and constraints of the root
    were not evaluated. The **write check keeps running** for such a model (`evaluatesWrite` stays true,
    so the save of R23 still reports every violation): 004 `constraints-api.md` section 10, `evaluateWrite`,
    "Writes value with the serializer of the context into a scratch `Config.inMemory()`", that is the
    `ConfigSerializer.serializeFields(source, destination)` entry that writes the fields of the object into
    a given configuration, the entry the save of B also uses (`renderModel`); only `serialize(value,
    supplier)` looks up a value serializer for the root, and the contract does not name it. T039 (the check
    of R3 against the release) confirms this reading; if `evaluateWrite` turns out to look up the root, the
    skip applies to the write too: a save then delivers the same warning through the warning handler, and T050
    changes its expectation for that case. C detects the claim through `NTConfig.hasTypeAdapter(model type)` for the adapters
    registered on NTConfig, and names the adapter through a package-private lookup of `NTConfig` that returns
    the first registered adapter whose `canHandle` accepts the type (`typeAdapters` is private); a
    general provider registered directly on the deserializer builder of a custom serde context is not
    visible to NTConfig, so it is a documented limit (the developer who registers one for a model type
    keeps the evaluation off by not declaring assertions or constraints there, or registers it through
    NTConfig);
  - **models night-config cannot build**: `evaluateRead` builds a new instance of the model class. When the
    root class is neither a record whose canonical constructor is public nor a class with a declared
    no-argument constructor of any visibility (the rule of night-config, `ConfigToPojoDeserializer`, whose
    record path does not call `setAccessible`; R14 supports such a model, with the instance of
    its first load as defaults), the evaluation is skipped (`evaluatesRead` is false for it; the write check of a save does not build an instance and keeps running). Its checks are
    then made field by field, so that a constraint the schema cannot express (R28) is still checked, on
    `validate` as on a load: for each field that carries a non-exported constraint, its value, probed alone
    as in R8 (`SerdeContext.deserialize(Object, Type)`), is checked with `FieldConstraints.violatedBy` of
    night-config (through `DeclaredConstraints`), one anomaly per violated constraint with the category of
    its kind (R6). A field whose read replaces or skips the value of the file (a read-phase `@SerdeDefault`
    of a condition other than `IS_MISSING`, or a conditional read skip, the group of R28; an
    `@SerdeDefault(IS_MISSING)` alone does not exclude a field, since R27 leaves an absent key to its
    provider and a present value is checked as read) is **not** checked this way: night-config applies its provider or its
    predicate before the constraints, and C cannot run them outside a conversion, so checking the probed
    value would report a violation the load does not have (`@SerdeDefault(IS_EMPTY) @SerdeLength(min = 1)`
    with an empty text). On a load such a field is checked by night-config during the deserialization and
    reported through the backstop (R4); `validate` names it in its warning below; a `@SerdeAssert` cannot be checked without an instance (night-config evaluates them only
    during a conversion), so on a load the assertions surface through the backstop, first failure only, as
    in the interim below, and `validate` adds one `ntconfig:assertion` **warning** at `$` when the walk plan
    holds what it cannot check: a read-phase assertion, or a non-exported constraint on a field of that
    group. Its message names only what applies: "the assertions of <class> are not checked", "the
    constraints of <field>, read with a default or a skip, are not checked", or both, followed by
    "night-config cannot build it without a no-argument constructor"; with none of them there is no
    warning, so that a report cannot look complete when it is not, and does not warn for nothing. The constraints exported to the schema are checked by
    NTSchema as for any model. Documented, and tested in T048.
  Since 004 a3bc5fc6 the read hook tests the assertions of a field first and checks its constraints only
  when they pass: a field whose assertion fails has no constraint violation in the evaluation. The
  constraints the schema carries are still reported by NTSchema; a constraint the schema does not carry
  (R26, R28) on that field is reported once its assertion passes, on the next load. Documented in the
  report contract.
  Several fields, several anomalies; several failed conditions of one field, several anomalies. The
  result of the evaluation is not used: the deserialization of R2 fills the instance as today.
- **Limits stated by 004**: no component of a record is asserted on read (004 E9), so none is reported (a
  class nested inside a record is). C takes the path night-config gives as is (keys and indices to a
  `JsonPath`); a nested section that carries only assertions gets its real path (004 E7).
- **Interim** (phases 2 and 3, and a context without evaluator, R3): an assertion is checked by night-config
  during the deserialization only and surfaces through the backstop (R4) as one `ntconfig:assertion`
  anomaly, first failure only: documented in the PR of phase 2 and in the plan (Complexity Tracking).
- **Rationale**: FR-005 ("instead of interrupting the load at the first one"), US1 scenario 6; the collecting
  mode of 004 runs the real conversion, so the verdict is the one of the deserialization.
- **Alternatives considered**: evaluating the tree as read (stops at the first wrong type, so a file with a
  wrong type and two failed assertions would report the wrong type only); removing the refused values
  instead of replacing them (stops on the first missing entry, and shifts the indices of a list); NTConfig resolving `@SerdeAssert`
  itself (duplicate rules); using `ModelEvaluation.result()` instead of deserializing (saves one conversion
  for a load into a new instance, but a load into a given instance still needs the deserialization, and two
  paths would differ).

## R10. Unknown keys: from the report on load, from the detector on save

- **Decision**: on load, the unknown keys are the `unknown-key` anomalies of the report (closed sections of
  B, the version keys allowed, and the root key of the reference style of a root-key format, the key
  `RootKey.key()` registers (`$schema` for JSON and TOML, so written below), allowed when the model does not
  declare it; a model that declares that key owns it and its value is checked as its field, B R16), with the suggestion of NTSchema in the message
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
  - `NTConfig.validate(Path, Class<T>)`, `validate(Path, T defaults)` and their `Strictness` overloads
    return the
    `ValidationReport` of the file against the current model, with the severities of the mode, with no
    migration, no object of the caller filled, no write and no warning delivered (FR-001); it still
    converts values (the probes of R8, the evaluation of R9), so the adapters and custom checks of the
    model may run. When its report holds no error, it also **converts the filled tree into a scratch
    instance**, never the instance of `validate(Path, T)`, through the **same path as a load**:
    `deserializeFields(filled tree, scratch)` (never `deserialize(tree, type)` nor
    `deserializeToRecord`, which may pick a root type adapter or a general provider accepting the model
    type, while a load always runs `deserializeFields`). NTConfig builds the scratch itself with the
    constructor rule of `load(path, Class)`: `clazz.getDeclaredConstructor().newInstance()`, without
    `setAccessible` (as `NTConfig.load(FileConfig, Class, Strictness)` does). For `validate(Path, Class)`
    that is exactly the rule of the load it mirrors (the fill source already requires a public no-argument
    constructor, R27). For `validate(Path, T)` it is the class of the given instance, built the same way
    (the load `load(path, instance)` fills the given instance and builds nothing, so the scratch is a
    stand-in for it). With the backstop of R4, exactly as a load would, so every conversion error of a load
    is in its report: a `CUSTOM` read-skip predicate that lets a null into a primitive (R28), a custom
    deserializer that throws, the first failed assertion before phase 4. So `validate` never succeeds where
    the load fails for a reason of the conversion. Building the scratch **never throws**: any failure
    (`NoSuchMethodException`, `IllegalAccessException`, `InstantiationException`,
    `InvocationTargetException` of a constructor that throws, a singleton refusing a second instance) is
    caught (C does not reuse `NTConfig.newInstance`, which throws), and then, **only when the report holds
    no error** (the scratch would run only then; a report with errors already fails), `validate` adds one
    `ntconfig:deserialization` **warning** at `$`, "the conversion of <class> is not checked: NTConfig
    cannot build a scratch instance of it (<the exception>)", beside the assertion warning of R9. A class
    whose no-argument constructor is not public is such a case (night-config could build it, but
    `load(path, Class)` cannot, and the scratch follows the load).
    - **A record root** (not a `Saveable`, with components) is not a warning but an **error**, in both
      modes: no load can fill it (`load(path, Class)` needs a no-argument constructor; `deserializeFields`
      cannot set the final fields of a record), so `validate` reports one `ntconfig:deserialization`, ERROR,
      at `$`, "no load can fill a record root; use a class with a no-argument constructor". Its load
      already fails today, so nothing that loads today is refused (SC-004 holds); a load path for records
      is out of scope of C. The error is always added, whatever else the report holds. `validate(path,
      Rec::class.java)` throws the `NTConfigException` of R27 first when the record has no public
      no-argument constructor (its fill source needs one); `validate(path, recordInstance)`, or a record that
      declares a public no-argument constructor, reaches this rule. A record whose components are all
      skipped on read loads today as a no-op: it is not a record "with components" for this rule (no
      component is read), so it gets no error. A missing or unreadable file
    throws `NTConfigException`.
  - `NTConfigValidationException extends NTConfigException`: `file()`, `report()`, `operation()` (`LOAD` for
    a load or `validate`, `SAVE` for a refused object, R23); its message is one header line naming the file,
    the operation and the number of errors, then `report.format()` (FR-007). Existing callers that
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

- **Decision**: two `ValidationOptions` per validation model. Normal: `unknown-key -> WARNING` and
  `duplicate -> WARNING` (a set drops a duplicate item silently on load, SC-004; decision of the owner after
  the review of phase 2). Strict: the defaults (`unknown-key` and `duplicate` ERROR) plus
  `decimal-for-integer -> ERROR`. The NTConfig anomalies are built with
  their default severity, then the merged report gets, in strict mode,
  `withSeverity(NTConfigCategories.PRECISION_LOSS, ERROR)`. The mode of a call is the existing
  `isStrict(Strictness)`: the instance setting (`setStrictMode`), overridden by `STRICT` or `LENIENT`
  (FR-040, US4 scenario 3).
- **Rationale**: FR-012, FR-041, the NTSchema report-format contract ("strict mode of an integrator").
- **Alternatives considered**: a public severity setting per category (out of scope of the spec).

## R13. Migrations

- **Decision**: `migrateAndLoad` and `loadAndUpdate` run, in this order: the whole migration chain, the
  filling of the absent keys (R27, a copy of the migrated tree), the validation (R2) of the filled tree,
  then, without an error, the existing flow (merge with the template, load, save when changed, which
  reports and removes unknown keys after a backup). The keys removed or renamed by a migration are
  therefore not unknown, the paths are those of the current version (FR-006, US1 scenario 8), and the
  keys a migration does not provide are filled and warned once. With an error, the call throws
  `NTConfigValidationException` and **writes nothing** (the file keeps its old content; a backup the
  migration took stays). The fill source of a migrating call is the render of `currentTemplate` (R27), the
  same `templateConfig` the existing merge uses (`mergeWithDefaults` for the load, `mergeMissingOnly`
  before the save), so the values of the template are the ones filled, warned and saved. The fill works on
  a **copy**: the existing flow keeps its own tree, the unfilled migrated `fileConfig`, so
  `mergeMissingOnly(fileConfig, templateConfig)` still finds the absent keys and still decides `changed`
  (`mergedMissing`), and with `MERGE_MISSING_ONLY` the save writes the values of `currentTemplate` for them,
  as today. A file at the current version that lacks a key is therefore still rewritten once (`written`
  true), and its `ntconfig:default-filled` warning does not repeat on the next start. The version key is filled from the template too (R27), as
  `mergeWithDefaults` does today; the migration manager has read the version of the file before (its
  `getDefaultVersion` for an absent one, unchanged).
- **The template is checked before it is rendered**: the existing flow renders `currentTemplate` into
  `templateConfig` (`serializeToConfig`) before it reads the file, for every merge strategy; with 004 that
  render checks the constraints and the write assertions of the template (C2), and `serializeToConfig`
  would wrap a failure into a plain `NTConfigException`. So, from phase 4, a migrating call first evaluates
  the write of the template (`evaluateWrite(currentTemplate)`, R23): a non-empty evaluation throws
  `NTConfigValidationException(file, report, SAVE)`, one anomaly per failure, before the render, the
  migration and any write (the template is the object that would be written: with `OVERRIDE` as a whole,
  with `MERGE_MISSING_ONLY` for its filled keys). A `SerdeException` of the render itself is mapped the same
  way (R4), never thrown bare. Before phase 4, a render error keeps the existing `NTConfigException`.
- **`MergeStrategy.OVERRIDE`**: the existing flow loads the template and ignores the content of the file
  (`mergedForLoad = templateConfig`), then saves the template over it after a backup. C neither validates
  nor fills that content (a file that is not loaded is not refused) and delivers no `VALIDATION` warning
  for it. The template is not a file and is not validated as one (the first-use checks of R15 concern the
  default instance of the validation model, not `currentTemplate`); from phase 4, the save of the template
  goes through the write check of R23, so an invalid template object is refused before anything is
  written. The migration chain still runs (its hooks and backup unchanged).
- **Backstop on both paths**: `migrateAndLoad` deserializes through `loadFromMergedConfig`, the other loads
  through `loadFromConfig`; the backstop of R4 wraps both.
- **Rationale**: no data loss (constitution II): a migrated file that does not validate is not rewritten.

## R14. Cache and the 50 ms budget (SC-005)

- **Decision**: a package-private `ValidationModels` cache, per `NTConfig` instance, keyed by (model class,
  format class), holds the `SchemaDocument` generated by B, the two `Validator`s (normal, strict), from
  phase 4 the **type schema** and its `Validator` with the **normal** options (R8: B's generation run a
  second time with the declared rules off, the declared-constraints contributor returning only the
  `NULLABLE` override; normal options, so `decimal-for-integer` and `unknown-key` are warnings there and
  never make a value a conversion error: night-config converts `11.0` for an integer), and the walk plan of the model
  (fields, keys, adapters, assertions, probes). It is filled on the first validation
  of a key (R15) and **cleared** by every method that changes what the generation reads (B R24):
  `registerTypeAdapter`, both `setNamingStrategy`, `clearNamingStrategy`, both `registerFormat` (the
  reference style of a format). A `ConcurrentHashMap`, the values immutable; an entry is built **outside** the map
  (the build runs code of the developer: constructors, adapters, serializers, which may ask the cache for
  another model or change the state), then stored with `putIfAbsent`, unless a clear ran during the build
  (a generation counter bumped by every clear), so a build that straddles a clear is never kept.
- **Key and the state of B**: the plan of B (Performance Goals) states that the generation reads the state
  of the `NTConfig` instance (the naming strategy of the format, the type adapters, the reference style) as
  well as (model, defaults, format), and that a cache of C keys on that state or is dropped when it
  changes: C drops it. The default instance of the validation model is not in the key: it comes from the
  public no-argument constructor, or, for a class without one, from the instance of the first load
  (`load(Path, T)`). It gives the `default` metadata of the schema, the written form of an adapter (B
  R10), the nullability of a reference field with a null default (B R8) and the first-use checks (R15).
  For a class with a public no-argument constructor that instance never changes. For a class without one,
  two instances may give two schemas that **validate differently** (a field null in one is nullable, not in
  the other; an adapted field written in another form): the cache key then also holds the **validating
  signature** of the instance given to the call (for every reference field reachable through sections,
  whether its default is null, and for every adapted field, the kind of its written form), so an instance
  whose signature differs gets its own validation model, and instances with the same signature share one
  (only the `default` metadata may then differ, which changes no verdict). It is
  **never** the source of a fill or of a replacement: those come from the fill source of each call (R27)
  and from fresh instances, so a later `load(path, otherInstance)` fills from `otherInstance`. A schema reference does not change the
  schema (B R16: the root `$schema` is allowed whether a reference is set or not), so `setSchemaReference`
  does not clear the cache.
- **Budget**: SC-005 is measured on a warm cache (the spec says so since speckit-clarify): the first load of
  a model generates its schema, outside the budget. SC-005 is about the time validation **adds to a load**,
  for **every** load after the first, so `ValidationBudgetTest` measures that: it builds a model of 1,000
  keys (sections and lists), loads its saved file once (the first load, outside the budget), then loads it
  20 more times with `load(Path, Class)`, and for each of those loads reads the time spent in the
  validation of R2 (fill, NTSchema, checks, evaluation) through a package-private timing hook of
  `ConfigValidation` (`System.nanoTime` around the pipeline, read by the test, nothing logged); it asserts
  that **each** of the 20 is below 50 ms, and records the 20 values and the whole load times. A JIT warm-up
  is not excluded beyond the first load, since SC-005 does not exclude it. Expected well below (NTSchema validates in one pass, the
  checks touch only probed fields). The evaluation of R9 runs only for a model whose walk plan holds an
  assertion or a constraint (one more conversion of the file); the budget model has none, and a second
  budget case with constraints on 100 keys is measured and recorded, not asserted.
- **Rationale**: B R24 (the generation reads the state of the instance); clearing is simpler than keying on
  that state, and those methods are called at setup.
- **Alternatives considered**: a version stamp of the state in the key (more code for the same effect); no
  cache (a generation per load, against the budget).

## R15. First use of a model (FR-032)

- **What first use may refuse**: only what FR-032 names and what no file could ever load: an inconsistent
  declaration, and a default value **that NTConfig builds itself** which violates a night-config
  constraint (004 is new, so no model with such a constraint loaded before, and no file can make such a
  default valid). Everything else about a default value (a failed `@SerdeAssert`, which exists today; a
  shape the strict schema refuses, such as a default `URL` B's `uri` format refuses, which B reports with a
  `DEFAULT_REFUSED` warning and no `default` keyword; any value of an instance the caller passes)
  **never refuses the model**: a load whose file gives every key never uses the default, and it loads
  today (SC-004). Such a value is checked only where a load uses it, together with the file (R27). A null
  in a default is no such shape: B makes a list item or a section key nullable when the written default
  holds a null there (B R8), so the fill of that default is valid; only a default B could not render (an
  instance whose render fails, described with no rendered value) leaves such an item non-nullable.
- **Decision**: filling the cache entry of a model runs, before any file is read, in this order (B's
  generation renders the default instance, and that render already asserts on write, since `@SerdeAssert`
  defaults to the phase `BOTH`, and, with 004, checks the constraints of the write, C2; so the checks come
  before the render, and the render never throws bare):
  1. **phase 4**: `checkDeclarations(model class)` of the validator of the serde context: night-config
     refuses an inconsistent declaration itself (R3), and C reports its refusal as an `NTConfigException`
     naming the class and the field (the message of night-config). **Throws**;
  2. **phase 4**, for a default instance NTConfig builds itself (a public no-argument constructor), and for
     the fresh instance of every class a fill or a replacement builds (R27, R9: an item of a list, a set or
     an array, a value of a map, a section whose default is `null` or skipped, with a public no-argument
     constructor): `evaluateWrite(instance)`. Its **constraint violations throw** `NTConfigException`,
     whose message lists them with their paths (`$.port`, `$.servers[*].host` for a fresh item) (US3
     scenario 5); its assertion failures are ignored here. When the evaluation stops on another error (a
     `SerdeEvaluationException`, 004 E10), the constraint violations of its partial evaluation still
     refuse the model, and the cause is ignored here (the render of step 3 meets it again and falls back); `evaluateWrite` runs the real write of the
     engine (004), so its verdict is the one of a write; the limit is C's own: this evaluation and the
     render of step 3 are two conversions, so a model whose skip predicates or default providers are not
     deterministic (time, randomness) is checked on the values of this evaluation;
  3. B's generation, which renders the default instance (the one NTConfig built, or the instance the
     caller passed, R14): when that render throws (a write assertion, a value night-config refuses), the
     generation runs as for an occurrence with no rendered value (B R4: keys from `ConfigKeys`, no
     `default` metadata, an adapted field described permissively with B's `ADAPTER_FORM_UNKNOWN`
     warning). **Never throws** for a value;
  4. building the schema refuses what only C can refuse: a declared pattern of the portable subset that the
     NTSchema builder refuses (`InvalidSchemaException`, R17), with the field and the pattern; an empty
     `NumericBounds` intersection cannot happen for a declaration night-config accepted (it refuses an
     interval outside the type), so it is an internal error naming the field. **Throws**.
  No other check of the defaults runs at first use, and the cache holds nothing that depends on the values
  of one instance besides the schema of its validating signature (R14).
- **Where an invalid default surfaces**: a value of the fill source or of a fresh instance that a load
  uses (a fill, R27) is part of the filled tree, so the validation of R2 checks it with the file, per call
  (NTSchema, the checks of R8, the evaluation of R9). An anomaly at or below a filled key gets the hint of
  R19 naming the source: "(the value was filled from the template)", "(from the given instance)", "(from the
  defaults of Root)", "(from the defaults of Item)". A replacement of a refused value is dropped under its
  path (R9). So `Item(@SerdeAssert(NOT_EMPTY) host: String = "")` is a valid model; a file whose items all
  give `host` loads with no anomaly, and an item without `host` gives an error at `$.items[0].host` saying
  the value came from the defaults of `Item`.
- An error at steps 1, 2 or 4 throws `NTConfigException` naming the field (its path) and the violation; a
  failed check leaves no cache entry, so every use fails the same way.
- **Rationale**: US3 scenarios 4 and 5 and FR-032 ("before any file read") for what can never load; SC-004
  for the rest; checking the used values per call keeps the cache free of instance-specific results, so two
  instances of a class without a public no-argument constructor with the same signature never share a
  verdict on their values.

## R16. Exporting the declared constraints (FR-031, FR-033), and the changes to B's seam

- **Decision**: a second field contributor of B's seam (B R7, data-model "Rules" 6), `DeclaredConstraints`,
  after the type capacity, reads `SerdeConstraints.of(field)` (or of the record component):
  - `Minimum`, `Maximum` narrow `NumericBounds` (intersection with the type capacity: FR-033, US3
    scenario 6);
  - `Length`, `Pattern`, `AllowedValues`: a new package-private value
    `TextConstraints(minLength, maxLength, pattern, allowedValues)` for `String` and `CharSequence` fields;
    `maxLength` absent for `UNBOUNDED`;
  - `Size`: a new package-private value `SizeConstraints(min, max)`, applied once to `ArraySchema.Builder`
    (`minItems`/`maxItems`) for lists, sets and arrays, to `MapSchema.Builder` (`minEntries`/`maxEntries`,
    written `minProperties`/`maxProperties`) for maps; `max` absent for `UNBOUNDED`;
  - a field with a type adapter: nothing exported (R26).
  Each value is narrowed in contributor order and applied once, as `NumericBounds`. The schema then checks
  the file: the report gets `out-of-range`, `pattern-mismatch`, `invalid-length`, `invalid-size`,
  `not-in-enum`, with the expected of NTSchema.
- **Changes to B's seam** (C is stacked on B; spec 001 is not edited, its implementation is extended by
  the tasks of phase 4):
  1. **Exclusive bounds**: B's `NumericBounds(minimum, maximum)` is inclusive. C makes each side a bound
     value plus an `exclusive` flag (`NumericBounds(minimum, minimumExclusive, maximum, maximumExclusive)`).
     The intersection keeps, per side, the tighter bound; at equal values, the exclusive one. The type
     capacity of B stays inclusive. Written: on a `NumberSchema.Builder`, `exclusiveMinimum` /
     `exclusiveMaximum` for an exclusive side; on an `IntegerSchema.Builder`, every bound is turned into
     the equivalent inclusive integer bound (`> 0.5` and `>= 0.5` give `minimum: 1`, `> 1` gives
     `minimum: 2`; `< 9.5` gives `maximum: 9`), so integer shapes keep `minimum`/`maximum` only and accept
     exactly the same integers.
  2. **Allowed values**: `TextConstraints.allowedValues` turns the shape of a `String` field from B's
     `string()` into `enumOf(<values>)` with the metadata of the occurrence; length and pattern are not
     written then (night-config already refuses allowed values that its length or pattern refuses, so the
     enumeration implies them). This is the only contributor that changes the kind of a shape instead of
     narrowing a value: B's rule "later contributors may only narrow" is narrowed in turn, the set of
     accepted texts only shrinks.
  3. **Assertions exported** (R25): `NOT_NULL` changes B's nullability rule R8, `NOT_EMPTY` narrows the
     text and size values.
  4. **A new `SchemaWarning.Reason`**, `CONSTRAINT_NOT_EXPORTED` (R26).
- **Expected texts**: the `expected` of an anomaly mapped from night-config (R6) is the one NTSchema gives
  for the same keyword, so an administrator reads one wording: for bounds, every bound of the effective
  interval joined by ` and ` (NTSchema writes one `out-of-range` anomaly listing the whole interval); for a
  length or a size, the failing side only (NTSchema writes one anomaly per failing side). A test compares
  both on the same values (T042).
- **Rationale**: one declaration, read once, gives the schema and the check (FR-031, SC-002).
- **Alternatives considered**: writing `exclusiveMinimum` on integer shapes too (valid JSON Schema, but a
  decimal exclusive bound on an integer reads worse in an editor than its integer equivalent);
  `allOf: [string with pattern, enum]` for allowed values (redundant, the enumeration already decides).

## R17. Pattern dialect

- **Decision**: a `@SerdePattern` is written in the portable subset of ECMA-262 (004
  `pattern-subset.md`), with the ECMA-262 meaning in Unicode mode, searched, not anchored. C relies on
  three things only. (1) The pattern is written into the schema as declared (`Pattern.source()`). (2) It
  must be accepted by the NTSchema builder (0.1.0: the whitelist of NTSchema 001-R8; with the patterns phase
  of NTSchema 002, the full ECMA-262 contract `patterns.md`, a superset of the portable subset); a pattern
  NTSchema refuses is an FR-032 error at first use naming the field (R15). (3) The verdict reported is the
  one of NTSchema; night-config checks the same meaning, and a disagreement is reported by the evaluation
  (R9) or the backstop (R4).
- **Note**: 004 asks an ECMA-262 consumer to compile with the `u` flag; NTSchema does (Unicode mode,
  `patterns.md`). A stack overflow of night-config on a long text (004 section 6) is a `SerdeException` of
  the evaluation or the deserialization, reported as `ntconfig:deserialization` at its path.
- **Rationale**: the editor and the report give the same verdict (both are JSON Schema); night-config owns
  the declaration and its dialect.

## R18. `Saveable` roots

- **Decision**: a `Saveable` or `SaveableCommented` root is not validated on load (its schema is inferred
  permissively, B R21, and its keys are its own business, as the strict load of today). `validate` on such
  a model returns an empty report with no check. Documented in the Javadoc and `docs/configuration.md`.
  B passes the root key of the reference style to a `Saveable` on load (it no longer hides it, B R16). A
  `Saveable` owns that key when its **default instance** writes it (decided once per class and format from
  the save of the default instance, not from each save, B R16); an owning `Saveable` whose save omits the
  key gets the unknown-key report, the backup and the removal of the existing save. C relies on no hiding:
  it neither validates a `Saveable` nor reports its keys on load, and the save keeps `UnknownKeyDetector`
  with B's rule for the key (R10), which covers that omitted case; C adds nothing to it.

## R19. Messages

- **Decision**: a package-private `ReportMessages` rewrites the message of some anomalies (path, category,
  severity, expected and found unchanged, through `Anomaly.builder`):
  - `missing-value`: "... is null; remove the key to use the default value, or accept null with
    `@Nullable`" (true since R27: an absent key takes the default value, with a `ntconfig:default-filled`
    warning);
  - `wrong-type` with expected `boolean` and found `"yes"`, `"no"`, `"on"`, `"off"` (any case): "... YAML 1.2
    reads yes/no/on/off as text; write true or false" (edge case).
  - an anomaly of an exported assertion (R25): "(@SerdeAssert NOT_NULL)" or "(@SerdeAssert NOT_EMPTY)"
    appended;
  - **the typo link** (R27): for an `unknown-key` anomaly, NTConfig finds the closest **declared** key of
    its section (the keys of the model there, filled or not) with the condition NTSchema uses for its own
    suggestion (`internal/Suggestions` of NTSchema 0.1.0: the keys compared case-folded, a Levenshtein
    distance **at most two** and smaller than the length of the longer key, so `x` and `y` are not close,
    `timeout` is not a typo of `port`, and `PORT` is one), ties broken by the order of the model; the two anomalies are linked only
    when that closest key is one a `ntconfig:default-filled` anomaly of the same section filled. The unknown
    key then gets `did you mean "port"? if so, "port" took its default value 25565`, the filled key gets `"prot"
    may be a typo of it`. Since the link names the closest declared key, which is the key NTSchema suggests
    with the same rule, the message never carries two different "did you mean". The rule is computed on
    the paths and the keys of the model (never on the text of an NTSchema message), and kept simple: a pair
    it does not link still has both anomalies, each with its own message;
  - an anomaly at or below a filled key (R27): its source appended, "(the value was filled from the
    template)", "(from the given instance)", "(from the defaults of <class>)" for a default NTConfig built,
    a fresh instance of an item or section class included.
- **Rationale**: SC-003 (an administrator fixes the file from the console alone); messages are not
  contractual in NTSchema, the categories are.

## R20. Arbitrary-precision numbers (former FR-013)

- **Decision**: no anomaly for a numeric text or a number read for `BigInteger`/`BigDecimal`. The schema of
  B already accepts both (`anyOf`); NTConfig adds nothing. A non-numeric text gives NTSchema's
  `no-alternative-matches` with its alternatives. `docs/configuration.md` gets a paragraph: why these two
  types are written as text (a JSON number is read as a `double`, a TOML integer is limited to 64 bits), and
  that both forms load silently.

## R21. Explicit null

- **Decision**: the schema of B marks nullable exactly the fields of B R8, minus those with a read-phase
  `@SerdeAssert(NOT_NULL)` from phase 4 (R25), plus those whose read replaces or skips a null (a read-phase `@SerdeDefault(IS_NULL)`, a conditional read skip with the condition `IS_NULL`, or a `CUSTOM` read skip, R28; this wins over `NOT_NULL`); NTSchema reports
  `missing-value` for an explicit null elsewhere; the report is an error in every mode (no severity option
  for it), with the message of R19. SC-004 is tested on the corpus of the existing test fixtures
  (every fixture that loads today still loads), plus one fixture with an empty `port:` that now fails. A
  field whose read value night-config may replace or ignore is never type-checked at all, a null included
  (R28, the permissive fields of the validation schema).

## R22. Code layout

- **Decision**: public types `NTConfigValidationException` and `NTConfigCategories` in `re.neotamia.config`
  (beside `NTConfigException` and `NTConfigWarning`); the implementation package-private beside them:
  `ConfigValidation` (the pipeline of R2), `ValidationModels` (R14, R15), `DefaultFiller` (R27), `ReadTreeValues` (R5),
  `ModelValueWalker` (R7), `ValueChecks` (R8, R9), `DeserializationBackstop` (R4), `ReportMessages` (R19),
  and in phase 4 `DeclaredConstraints` (R3, R9, R15, R16, R23, R25, R26: the only importer of the API of
  004), `TextConstraints`, `SizeConstraints`. Tests in Kotlin,
  `modules/core/src/test/kotlin/re/neotamia/config/` for package-private classes and
  `.../config/validation/` for the public behaviour, test models in
  `.../config/validation/ValidationTestModels.kt`.
- **Rationale**: the convention of B (B R23): the implementation needs the private conversion of
  `NTConfig`.

## R23. The write check: a save reports every violation

- **Decision** (phase 4): night-config checks the constraints of a write itself, before anything is
  written (004 C2), and `evaluateWrite` runs the same write without throwing. A save of a model whose walk plan holds an assertion (phase `SERIALIZING` or `BOTH`) or a constraint
  first evaluates the write (`evaluateWrite(object)`): a non-empty `ModelEvaluation` throws
  `NTConfigValidationException(file, report, SAVE)`, one anomaly per `FieldViolation` (R6, R9), **before** the
  existing save steps (render, unknown keys, backup, write), so nothing is written and no backup is taken.
  A `SerdeConstraintException` or `SerdeAssertException` of the rendering itself (a disagreement) is mapped
  the same way (R4). A `SerdeEvaluationException` of the write evaluation (the write stopped on another
  error) makes the save fail too, with nothing written: its partial evaluation (the failures of the fields
  converted before the error) is mapped as in R9, and its cause **always** gives one anomaly, mapped by
  kind as in R9 (on load the cause is dropped when the report already has an error; on save it is the
  reason the remaining fields were not checked, so it is kept), and the message of the exception says
  that the fields after it were not checked. FR-034 is then met up to that error, which the write itself
  could not pass either. The report of a save keeps the order of the write: constraints pre-order,
  then assertions pre-order; an object shared by several fields of the saved object is reported at each of
  its paths (004 E11), so the report may hold more entries than distinct objects. An empty path (an object
  night-config cannot locate) is anchored at the root, as in R9, which covers a section given by a write
  `@SerdeDefault` provider whether 004 locates it or not. The evaluation and the render of the save are two
  conversions; with non-deterministic skip predicates or providers they may differ (R15). **Completeness**: since 004 cd706e84 a normal write that
  meets a failed assertion raises only the violations found before it, so the rendering alone can never
  give the complete list; FR-034 ("every violation") holds through `evaluateWrite`, run first. Without an
  evaluator (R3), the exception of the rendering is mapped, and the report may then be partial (stated in
  the Javadoc). The save renders into a fresh in-memory tree (B's `renderModel`) before writing into the
  file or the caller's `FileConfig`, so a refused save leaves both untouched, whatever the restore rules of
  night-config.
- **First use on a save**: a save builds the validation model of its class when it does not exist yet (it
  needs `evaluatesWrite`, R14), so a save runs the first-use checks of R15 and can throw their errors (an
  inconsistent declaration, a constraint violated by a default NTConfig builds, a pattern NTSchema refuses)
  before anything is written; `migrateAndLoad` of a missing file, which saves the template first, is such a
  first use.
- **Rationale**: spec FR-034 (added with the reconciliation): a save of an invalid object must not end with
  the first exception of night-config, and must not write.
- **Alternatives considered**: letting the save throw the `SerdeConstraintException` (a bare exception,
  against FR-004 by analogy); validating after rendering (night-config has already thrown).

## R24. A read into an existing object is restored on a constraint error

- **Decision**: C relies on 004 C7 (R8b): a read into an existing object that ends with a
  `SerdeConstraintException`, or with an inconsistent declaration met late (a reload into a live object
  included since 004 a3bc5fc6), leaves the destination as it
  was, with any of the three engines since 004 0906377a, nested objects and containers updated in place
  included. Hence,
  for the paths that deserialize into an object the caller holds (`load(Path, T)` and its overloads, the
  reload of a live configuration):
  - an error found by the validation of R2 (NTSchema, the checks of R8, the evaluation of R9): nothing is
    deserialized, the object is untouched;
  - a constraint disagreement found by the deserialization (backstop): the object is restored by
    night-config, so it is untouched too;
  - any other exception of the deserialization (an assertion outside an evaluation, a custom deserializer):
    the object may be partly assigned, as today; the Javadoc says so.
  `migrateAndLoad` and `loadAndUpdate` read into a new instance (`newInstance(class)`), so the restore does
  not concern them: on an error the caller gets the exception and keeps the object it already had.
- **Rationale**: the user of 004 chose atomicity for the constraints (004 R8b) precisely for a reload
  into a live object; C states what it can rely on instead of taking its own snapshot.
- **Tests**: C does not test the restore itself (004 tests its rule C7); C tests that a
  `SerdeConstraintException` of the deserialization becomes one anomaly per violation (T042), and that an
  error found by the validation leaves a given instance untouched (T018).

## R25. Assertions in the schema

- **Decision**: C exports the assertions that JSON Schema can express, for the read phase (`DESERIALIZING`
  or `BOTH`; a `SERIALIZING` assertion says nothing about a file):
  - `NOT_NULL`: the field is **not nullable**, whatever its default (B's rule R8 is extended: a reference
    field with a null default or a `@Nullable` annotation is nullable unless it carries `NOT_NULL`); an
    explicit null is then the NTSchema `missing-value` of the schema;
  - `NOT_EMPTY`: `minLength: 1` for a text, `minItems: 1` for a list, a set or an array,
    `minProperties: 1` (`minEntries`) for a `Map` or an `UnmodifiableConfig`, through `TextConstraints` and
    `SizeConstraints` (an intersection with the declared length or size: the larger minimum wins). **Not**
    for a model section: night-config's emptiness test (`Util.isEmpty`) falls back to an `isEmpty()` method
    found by reflection and answers "not empty" for a model class without one, so night-config accepts
    `inner: {}` (filled with defaults, R27) while a `minProperties: 1` would refuse it, against SC-004;
    a section is an `ObjectSchema` anyway, not a `MapSchema`. Such a `NOT_EMPTY` gives a
    `CONSTRAINT_NOT_EXPORTED` warning (R28) and stays checked by the evaluation;
  - `NOT_EMPTY` with allowed values that hold `""` (`@SerdeAllowedValues({"", "a"})`): the enumeration of
    R16 drops `minLength`, so `""` is removed from the written enumeration (night-config refuses it through
    `NOT_EMPTY`);
  - `CUSTOM`: not exported; checked at load only, through the evaluation (R9).
  An exported assertion is reported by its schema category (`missing-value`, `invalid-length`,
  `invalid-size`) when NTSchema finds it first; `ReportMessages` adds "(@SerdeAssert NOT_NULL)" or
  "(@SerdeAssert NOT_EMPTY)" to its message, so the administrator sees the rule of the model.
- **Rationale**: the editor underlines what the load refuses (SC-002), and constitution I (one
  declaration). The categories stay those of the schema, so the report agrees with any JSON Schema
  validator.
- **Alternatives considered**: exporting no assertion (an empty `name:` with `NOT_EMPTY` would load in the
  editor's eyes and fail at load); reporting them as `ntconfig:assertion` only (a second category for a
  keyword of the schema).

## R26. Constraints on adapted fields: checked at run time, not exported, a generation warning

- **Decision**: 004 accepts a constraint on a field converted by a type adapter and checks it on the Java
  value. C does not export it: the schema of such a field describes the written form (B R10), whose
  relation to the Java value is unknown. NTConfig does not refuse the declaration either; the evaluation of
  R9 reports its violations on load (category of its kind, R6), and the save of R23 on write. The
  generation of the schema adds a `SchemaWarning` with the new reason `CONSTRAINT_NOT_EXPORTED` at the path
  of the field (B R11: logged once by `GeneratedSchema.writeTo`, visible in `warnings()`), so the developer
  knows the editor will not show it.
- **Rationale**: the warning is a developer concern at generation time, the moment the developer can act;
  a `VALIDATION` warning of the receiver (the proposal) would reach the administrator on every first load
  of the model, who cannot change the model, and would mix a property of the model into the report of a
  file.
- **Alternatives considered**: a warning through the receiver at first use (proposal; trade-off above);
  refusing the declaration (the first plan of C; refuses what night-config accepts); exporting it on the
  written form (wrong when the adapter changes the shape, `Duration` written as `"PT5S"` with a
  `@SerdeMin` on the Java value).

## R27. Absent keys: filled with the default value, one warning per filled key (decision of the user)

- **Today**: a plain `load` deserializes the file as it is (`deserializeFields`, no merge), so a key of the
  model that the file lacks fails with "Missing configuration entry" of night-config, at the first one,
  unless a `@SerdeDefault(IS_MISSING)` applies; `docs/configuration.md` documents it (the version key
  paragraph). Only `migrateAndLoad` and `loadAndUpdate` merge with the template the caller passes
  (`mergeWithDefaults(templateConfig, fileConfig)`, their Javadoc: "merges missing values from the provided
  template"). The schema of B has no `required`, so the editor accepts such a file.
- **Decision** (user, 2026-12-29): on every load path (every `load` overload, `migrateAndLoad`,
  `loadAndUpdate`) and in `validate`, after the migrations and before the validation, a package-private
  `DefaultFiller` fills, **in a copy** of the read tree, every key of the model that the file lacks, from
  the **fill source of the call**.
- **Fill source of a call** (the object the values of the absent keys come from):
  | Call | Fill source |
  |---|---|
  | `migrateAndLoad`, `loadAndUpdate` | `currentTemplate`, through the `templateConfig` the existing flow already renders for `mergeWithDefaults` (a render of the template the caller passes, as today), so the values the caller passed are the ones filled, warned and, with `MERGE_MISSING_ONLY`, saved |
  | `load(Path, T instance)` and its `String` and `Strictness` overloads | the instance given to **this** call (an absent key keeps the value the instance holds, its default for a fresh instance), never the instance of an earlier call |
  | `load(Path, Class)`, `load(FileConfig, Class)` | the instance these overloads already create (`clazz.getDeclaredConstructor().newInstance()`), that is the defaults of the class |
  | `validate(Path, Class)` | the default instance of the validation model (public no-argument constructor); a class without one throws `NTConfigException` naming the class and pointing at `validate(Path, T)`, after the `Saveable` check of R18 (a `Saveable` root gives the empty report first) |
  | `validate(Path, T defaults)` | the instance given to this call, as `load(Path, T)`; for a model without a public no-argument constructor |
  An object fill source (every call but the migrating ones) is **never rendered as a whole**, and nothing is
  read from it before the file is read: rendering it would run the write checks of night-config (004 C2,
  the write assertions), so a live instance holding a write-invalid value would fail a load whose file
  gives every key. The filler reads it lazily, only for the keys the file lacks: the value of that field
  in the source object, converted alone with the serde context of the format (`SerdeContext.serialize`,
  the key from `ConfigKeys` as B R4 does); a load whose file gives every key reads nothing of it. A
  conversion error of such a value is one `missing-key` anomaly, ERROR, at that key, whose message names
  the source and the error of night-config (the file must give that key). The migrating calls keep the
  render of `currentTemplate` that the existing flow already makes before reading the file (unchanged
  behaviour). The default instance of the validation model (R14) still gives the
  `default` metadata of the schema and the first-use checks (R15), not the values of a fill.
- **A missing file**: a plain load and `validate` check that the file exists before building the
  `FileConfig` (whose default builder, `GenericBuilder`, uses `FileNotFoundAction.CREATE_EMPTY`): a missing
  file throws `NTConfigException` naming the path, and nothing is created. The check runs after the
  first-use checks of R15 (which read no file), so a refused model gives its own error first. Without that, a typo in a path
  would create an empty file and, with the fill, load the class defaults. A `load(FileConfig, Class)` keeps
  the `FileNotFoundAction` its caller chose. An existing empty file is a valid file with every key absent:
  every key is filled and warned. The migrating calls keep their existing handling of a missing file
  (save the template, which goes through the write check of R23 and the first use of R15).
- **Rules of the fill**:
  - "absent" means the key is not in its section (`contains`), never an explicit null (an explicit null
    stays the `missing-value` of R21, or is accepted where R28 makes the field nullable);
  - a field reachable from the root through sections takes the value of the fill source at its path; a
    whole absent section is one filled key, not one per child;
  - a key the fill source has no value for, inside a present section or item (an item of a list, a set or
    an array, a value of a map, or a section whose default in the fill source is `null` or skipped on
    write): the rendered default of a fresh instance of the class of that section, as B R4 does (a public
    no-argument constructor: NTConfig never opens another one); a key with no default this way (a class
    without such a constructor, a record) is not filled: one NTSchema `missing-key` anomaly, ERROR, at its
    path (the section cannot be built); a fresh default whose values a check refuses (a failed assertion, a
    shape the schema refuses) is filled all the same, and the validation reports it at that key with the
    hint naming the class it came from (R15, R19);
  - a field that a save omits by design is **left to night-config and not reported**: a field whose write
    skip applies to the value of the fill source (a conditional skip whose predicate holds, which
    night-config reads back as its implied value, `SkippedOnSave`, `docs/configuration.md`), and a field
    skipped on write `ALWAYS` but read: NTConfig never writes them, so their absence is the normal state of
    a file NTConfig saved, and a warning on every load would be noise;
  - a field with a read-phase `@SerdeDefault(IS_MISSING)` is not filled by NTConfig (the provider of
    night-config applies, as today), but is reported like a filled key;
  - **the version key** (models with an `@ConfigVersion` field only) is filled like any key, with the
    meaning the model already gives an absent version: on a migrating call, from the render of
    `currentTemplate`, as `mergeWithDefaults` does today (the migration manager has read the version of the
    file before, with `getDefaultVersion` for an absent one, and `moveLegacyVersion` has moved a legacy
    variant to the right key); on a plain load, first from a **legacy key variant** the tree holds (the
    version written under another naming strategy or the raw field name, `docs/configuration.md`,
    "The version key"): `VersionUtils.extractVersion(tree, class, strategy)` reads it, the filler moves it
    to the version key in the copy (as `moveLegacyVersion` does on a migrating call) and removes the
    variant there, so neither the version is downgraded nor the variant reported as unknown (the save
    already treats the variants as version keys, `NTConfig.versionKeys`, and drops them without a warning),
    with **no** `ntconfig:default-filled` warning (the file has a version); several variants holding
    different versions are the `NTConfigException` the migrating calls already throw, naming them; only
    when the tree holds no variant, with `@ConfigVersion.defaultVersion()` (default `"1"`, "the default
    version to use if the field is not present in the loaded configuration"), converted to the type of the
    field, never with the current version of the default instance, plus the usual `ntconfig:default-filled`
    warning. A later save writes
    that old default version, so a later `migrateAndLoad` still runs the migrations of the file. This also
    keeps the hole out of the evaluation of phase 4: an unversioned file whose `defaultVersion` equals the
    current version is returned unchanged by `migrateRaw`, and its filled version key lets the evaluation
    (R9) and the deserialization run;
  - each filled key gives one `ntconfig:default-filled` anomaly (R6): path of the key, expected
    `key "<name>"`, found `<absent>`, message `Key "port" is missing; the default value 25565 is used.`
    (the value of the fill source through `Anomaly.render`; a section: `the default section is used`). It
    is a **warning in strict mode too**: the file is valid (the schema of B has no `required`), and the
    strict mode refuses questionable content, not absent content. "One warning per filled key" is one
    anomaly per filled key in the `VALIDATION` warning of the load (R11: one receiver call per load,
    FR-020), which the default handler logs as one record per anomaly;
  - a filled value goes through the same validation as the file, per call; one that the validation refuses
    is reported at its path with the hint naming its source: "(the value was filled from the template)",
    "(from the given instance)", "(from the defaults of Root)", "(from the defaults of Item)" (R15, R19).
    This is the only place an invalid default surfaces: first use refuses only declarations and
    constraint violations of the defaults NTConfig builds (R15);
  - **unknown keys** are independent, but a typo is linked (R19): a typo (`prot` for `port`) gives an
    `unknown-key` warning and a `ntconfig:default-filled` warning for `port`, in the same `VALIDATION`
    warning, each message naming the other; the next save removes `prot` after a backup (existing policy)
    and writes `port`;
  - the file is **not modified** by a load, nor the `FileConfig` a caller gives (`load(FileConfig, Class)`):
    the copy is validated and deserialized, with the serde context of the format attached; `migrateAndLoad`
    with `MERGE_MISSING_ONLY` writes the filled keys on its save, as today, with the values of
    `currentTemplate`.
  Every later step sees the filled tree: the NTSchema validation, the checks of R8, the evaluation of R9,
  the deserialization and its backstop (R4). None of them sees a hole, but the keys left to night-config
  above, which night-config fills itself.
- **Rationale**: the decision of the user; the schema of B accepts a file without a key, the runtime must
  too (constitution I), and a hole that is filled silently would break constitution II. Filling from the
  template of a migrating call keeps the documented behaviour of `migrateAndLoad`.
- **Alternatives considered**: NTSchema `missing-key` errors for every absent key (refuses files the
  schema and the editor accept); filling silently (constitution II); writing the filled keys into the file
  on load (a load never writes, constitution II and the existing policy); one `NTConfigWarning` per filled
  key (several receiver calls for one load, against FR-020 and US2 scenario 1); filling every call from the
  cached default instance (ignores the template of `migrateAndLoad`, and, for a class without a no-argument
  constructor, fills one load with the values of another instance).

## R28. Where the schema would be stricter than night-config, or blind: not exported, warned

- **The validation schema is permissive where night-config decides** (decision of the owner after the
  re-check of phase 2): in the schema the validation uses (`NTConfig.validationSchema`, not the editor
  schema of `generateSchema`, which stays typed and advisory), a field whose read value night-config may
  replace or ignore is described as `any()`: a read skip (`@SerdeSkipDeserializingIf`) of any condition
  but `IS_MISSING` alone (`ALWAYS`, `CUSTOM`, `IS_EMPTY`, `IS_NULL`), a conditional `@SerdeSkip` (it
  applies on read too), a read-phase `@SerdeDefault` of any condition but `IS_MISSING` alone, standalone or
  in `@SerdeConfig` (`ReadOverrides`). Its value is neither type-checked nor probed (R8). The fill skips
  only a present value night-config may replace itself: a null under `IS_NULL`, an empty text, list or
  section under `IS_EMPTY`, any value under `ALWAYS` or `CUSTOM` (a provider of an empty section must still
  see it empty); a value it keeps (a non-empty section under `IS_NULL` or `IS_EMPTY`) is filled as usual
  (FR-009). Night-config's own read decides, and the backstop (R4) reports what it refuses, at the key of
  the value: when night-config's message names no field (a missing deserializer is raised outside its
  field loop), the backstop names the member of the section whose value, converted alone, fails the same
  way. It never converts a member night-config skips `ALWAYS`; a member under a `CUSTOM` read skip is
  converted (its predicate is unknown here), so it may be named when it comes first. On this failure path,
  the custom deserializers, adapters and constructors of the members before the culprit run once more,
  their results discarded. Before this, `v: auto` for an `int` skipped by a
  `CUSTOM` predicate, `""` for an `int` a default replaces when empty, or any value of a field skipped
  `ALWAYS`, were refused, although they load (SC-004). Phase 4 keeps this rule for the declared rules too:
  what night-config replaces is not checked by the schema.

- **Decision**: a constraint or a read-phase assertion is **not exported** when the schema cannot give the
  verdict of night-config; the generation then adds a `SchemaWarning` `CONSTRAINT_NOT_EXPORTED` at the
  path of the field (B R11), with a message naming the reason, and the evaluation of R9 keeps checking it
  at load (the report stays complete; only the editor misses it). The nullability of B R8 already follows
  the written default: a list item or a section key holding a null in the rendered default is nullable, so
  a null there is never refused by the schema. The cases:
  - **adapted fields** (R26): the written form is unknown;
  - **`BigInteger` and `BigDecimal`**: B writes `anyOf(integer() | number(), string().pattern(...))` (B
    type mapping), and no keyword bounds a numeric text. The bounds go on the numeric member only; the text
    member stays unbounded, with the warning "the text form is not bounded". A file holding `"70000"` for a
    `@SerdeMax(65535) BigInteger` passes the schema and is refused by the evaluation (`out-of-range`, the
    Java value);
  - **a read-phase `@SerdeDefault`** (`IS_NULL`, `IS_EMPTY`, or any condition other than a missing key,
    which R27 fills) **or a conditional read skip** (`@SerdeSkipDeserializingIf`, a conditional
    `@SerdeSkip`): night-config replaces or ignores the value of the file before it checks it, so a rule
    on that value would be stricter than the load: none of the constraints and read-phase assertions of the
    field are exported (`@SerdeDefault(IS_NULL)` with `NOT_NULL`, `@SerdeDefault(IS_EMPTY)` with
    `NOT_EMPTY` or `@SerdeLength(min = 1)`, `@SerdeSkipDeserializingIf(IS_EMPTY)` with a size);
  - **nullability** (narrower than the rule above, as night-config reads a null): the field is **nullable**
    in the schema whatever B R8 says (a primitive or a non-null default included) only when night-config
    accepts an explicit null there: a read-phase `@SerdeDefault(IS_NULL)`, a conditional read skip with the condition `IS_NULL`, or a `CUSTOM` read skip (its predicate is unknown, so C stays
    permissive). The schema stays permissive for the editor, but the verdict of a load is checked during the
    validation: a `CUSTOM` predicate may refuse to skip a null, and a null then reaches a field night-config
    cannot assign (a primitive). The deserialization of a load meets it (its backstop reports it, R4), and
    `validate` runs the same deserialization on a scratch instance (R11), so a `validate` that succeeds
    without the "conversion not checked" warning means the load converts the file; when NTConfig cannot
    build a scratch instance (`validate(Path, T)` of a class without a callable no-argument constructor), the
    report says so with that warning, and a `validate(path, instance)` cannot check it otherwise: the load
    of such a model, `load(path, instance)`, converts into the caller's object, which `validate` must not
    touch. For a `NULL_OBJECT`, `findDefaultValueSupplier` takes the `IS_NULL` branch only, never
    `IS_EMPTY`, and the `IS_EMPTY` and `IS_MISSING` skips do not skip a `NULL_OBJECT` (`v != null &&
    Util.isEmpty(v)`, `Objects::isNull`, `AnnotationProcessor`): those fields keep the nullability of B R8,
    and a primitive with `@SerdeSkipDeserializingIf(IS_EMPTY)` stays non-nullable (night-config would hit
    its `NullPointerException` gap, 004 E10). For a nullable field an explicit null is turned into the
    value of the provider or skipped, so the file loads today, and a `missing-value` error (R21) would break
    SC-004. `NULLABLE` **wins** over the `NOT_NULLABLE` of a `@SerdeAssert(NOT_NULL)` on the same field
    (night-config replaces or skips the null before it asserts). This is the nullability override of the
    seam (plan "Changes to spec B", items 0 and 3); its part for a read-phase `@SerdeDefault(IS_NULL)` and a
    `@SerdeSkipDeserializingIf(IS_NULL)` ships with phase 2, the rest with phase 4;
  - **`NOT_EMPTY` on a model section** (R25).
- **Rationale**: SC-004 (a file the load accepts must not be refused by the schema of the editor, and the
  report must not refuse what night-config accepts) and SC-002, whose exceptions are exactly these cases.
- **Alternatives considered** for arbitrary-precision numbers: dropping the text member (refuses the files
  NTConfig writes itself, R20); encoding the bounds in the pattern (unreadable, only for small ranges).
  For defaults and skips: exporting the constraint anyway (the editor would underline a value the load
  accepts); exporting a weakened constraint (no keyword expresses "or empty, which becomes the default").

