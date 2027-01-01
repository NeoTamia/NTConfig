# Contract: the validation report of NTConfig

What a configuration report holds, per kind of anomaly, and how it reads in a console. The format of an
anomaly, a path and a line of `format()` is the NTSchema contract
([report-format.md](https://github.com/NeoTamia/NTSchema/blob/dev/specs/001-schema-model-validation/contracts/report-format.md));
this file only says which categories NTConfig produces, with which severity per mode, and what NTConfig
adds to the messages. Contractual: the category, the severity per mode, the path, `expected` and `found`.
Not contractual: the text of the messages. Decisions: [research.md](../research.md). A path is written as
NTSchema writes it (`$['server-port']` for a key with a hyphen), on a load and on a save alike.

## Categories and severities

| Situation (spec) | Category | Normal | Strict | `expected` (example) | `found` (example) |
|---|---|---|---|---|---|
| wrong type (US1-1) | `wrong-type` | ERROR | ERROR | `integer` | `"abc"` |
| explicit null on a non-nullable field (edge case, R21) | `missing-value` | ERROR | ERROR | `integer` | `null` |
| beyond the capacity of the type (FR-008, US1-7) | `out-of-range` | ERROR | ERROR | `>= -2147483648 and <= 2147483647` | `3000000000` |
| value outside the enumeration (US1-4) | `not-in-enum` | ERROR | ERROR | `one of: "EASY", "NORMAL", "HARD"` | `"easy"` |
| malformed date, time, instant, UUID (FR-014) | `invalid-format` | ERROR | ERROR | `date (RFC 3339 full-date)` | `"2026-13-01"` |
| malformed text for `Path`, `File`, `URI`, `URL` (FR-014, probe) | `invalid-format` | ERROR | ERROR | `Path text` | `"a\u0000b"` (a NUL the platform refuses) |
| malformed address at a `URL` field (FR-014, B's `uri` format in the type schema) | `invalid-format` | ERROR | ERROR | `uri` (the NTSchema format) | `"https://example.com/a b"` |
| text for a declared type the fork cannot read from text, with no adapter (`OffsetDateTime`): a model error (R8) | `ntconfig:deserialization` | ERROR | ERROR | `a value night-config can read as OffsetDateTime` | `"2026-12-30T10:00:00Z"` |
| `NaN` or infinity at a `double`/`Double`, infinity at a `float`/`Float` (R5) | none: loads as today | | | | |
| `NaN` at a `float`/`Float`, a non-finite number at any other field (R5) | `wrong-type` | ERROR | ERROR | `number` | `NaN` |
| non-numeric text for `BigInteger`/`BigDecimal` (R20) | `no-alternative-matches` | ERROR | ERROR | as NTSchema | `"abc"` |
| unknown key (US4-1, US4-2) | `unknown-key` | WARNING | ERROR | `one of: host, port` | `"prot"` |
| key of the model absent from the file, filled with its default (FR-009, R27) | `ntconfig:default-filled` | WARNING | WARNING | `key "port"` | `<absent>` |
| absent key with no default to fill (inside a list item whose class has no default instance) | `missing-key` | ERROR | ERROR | `key "host"` | `<absent>` |
| duplicate item of a set (`Set`, `HashSet`, `uniqueItems` of B): the load drops it silently | `duplicate` | WARNING | ERROR | `unique items` | `"a"` |
| whole decimal for an integer (FR-010) | `decimal-for-integer` | WARNING | ERROR | `integer` | `25565.0` |
| integer losing precision as a `double` (FR-011) | `ntconfig:precision-loss` | WARNING | ERROR | `number exactly representable as a double` | `9007199254740993` |
| YAML integer beyond a signed 64-bit integer (from `9223372036854775808`), or a big decimal from a tree changed in memory, at a `double`/`float` field: the fork has no conversion for it (FR-011, R8); JSON and TOML wrap such an integer silently, a known gap | `ntconfig:precision-loss` | ERROR | ERROR | `number a double can read (a signed 64-bit integer or a decimal)` | `18446744073709551617`, `<integer of 1329 bits>` |
| number the fork refuses for a `float`/`Float` (probe: a lossy integer for a boxed `Float`, a lossy decimal for either) | `ntconfig:precision-loss` | ERROR | ERROR | `number exactly representable as a float` | `16777217`, `0.1` |
| integer a primitive `float` takes rounded (the fork widens it silently, R8) | `ntconfig:precision-loss` | WARNING | ERROR | `number exactly representable as a float` | `16777217` |
| type adapter refuses the value (edge case) | `ntconfig:adapter` | ERROR | ERROR | `value accepted by <adapter type>` | the value |
| failed assertion the schema does not express (`CUSTOM`, or not yet found by NTSchema; FR-005, US1-6) | `ntconfig:assertion` | ERROR | ERROR | `@SerdeAssert(CUSTOM <check name>)`, `@SerdeAssert(NOT_EMPTY)` | the value |
| `validate` of a model night-config cannot build (no declared no-argument constructor, not a record with a public canonical constructor), when its plan holds a read-phase assertion or a non-exported constraint on a field read with a default or a skip: what applies is not checked (R9) | `ntconfig:assertion` | WARNING | WARNING | `assertions checked` | `<not checked>` |
| `validate` of a model NTConfig cannot build a scratch instance of (no no-argument constructor, one that is not public or that throws), when the report holds no error: its conversion is not checked (R11) | `ntconfig:deserialization` | WARNING | WARNING | `conversion checked` | `<not checked>` |
| `validate` of a record root (not a `Saveable`, with components): no load can fill it (R11) | `ntconfig:deserialization` | ERROR | ERROR | `a class with a no-argument constructor` | `<record>` |
| a root model type claimed by a type adapter, when the plan holds an assertion or a constraint: the evaluation of night-config is skipped for the root (R9), in a load and in `validate` | `ntconfig:assertion` | WARNING | WARNING | `root evaluated` | `<not evaluated>` |
| failed `@SerdeAssert(NOT_NULL)` (exported, R25) | `missing-value` | ERROR | ERROR | `integer` | `null` |
| failed `@SerdeAssert(NOT_EMPTY)` (exported, R25) | `invalid-length` or `invalid-size` | ERROR | ERROR | `length >= 1` | `""` |
| night-config refuses a value the report accepted (R4) | the category of the kind of each constraint violation, else `ntconfig:deserialization` or `ntconfig:assertion` | ERROR | ERROR | `value night-config accepts` | the value, or `<unknown>` |
| declared bound not met (US3-1, phase 4) | `out-of-range` | ERROR | ERROR | `>= 1 and <= 65535` | `70000` |
| a number over the declared bound of a `BigInteger`/`BigDecimal` (R28, B's `anyOf`) | `no-alternative-matches`, one anomaly, whose integer alternative holds the `out-of-range` | ERROR | ERROR | as NTSchema | `70000` |
| a numeric text over the declared bound of a `BigInteger`/`BigDecimal` (the text member is not bounded, R28) | `out-of-range`, from the evaluation | ERROR | ERROR | `>= 1 and <= 65535` | `"70000"` |
| declared exclusive bound not met (US3-9) | `out-of-range` | ERROR | ERROR | `> 0` | `0` |
| declared allowed values (US3-8) | `not-in-enum` | ERROR | ERROR | `one of: "survival", "creative"` | `"hardcore"` |
| declared constraint on an adapted field (R26) | the category of its kind, from the evaluation | ERROR | ERROR | as above | the value |
| save of an object that violates its constraints or assertions (FR-034, US3-10) | the category of the kind, or `ntconfig:assertion` | ERROR | ERROR | as above | the Java value |
| save whose write stops on another error (an adapter or a serializer that throws, R23) | `ntconfig:deserialization`, for the stopping error, after the failures found before it | ERROR | ERROR | `value night-config accepts` | the Java value; the message names the failure of the serialization (the category is shared with the read side) |
| declared pattern not matched (US3-2) | `pattern-mismatch` | ERROR | ERROR | `match for ^[a-z]+$` | `"Abc"` |
| declared text length not met | `invalid-length` | ERROR | ERROR | `length >= 1` | `""` |
| declared collection size not met (US3-3) | `invalid-size` | ERROR | ERROR | `size <= 5` | `list (6 items)` |

A numeric text or a number for `BigInteger`/`BigDecimal` gives no anomaly (former FR-013, withdrawn).

## Messages NTConfig rewrites

| Anomaly | Message adds |
|---|---|
| `missing-value` | `remove the key to use the default value, or accept null with @Nullable` |
| `wrong-type`, expected `boolean`, found `"yes"`, `"no"`, `"on"`, `"off"` (any case) | `YAML 1.2 reads yes/no/on/off as text; write true or false` |
| `missing-value` of a `@SerdeAssert(NOT_NULL)` field, `invalid-length` or `invalid-size` of a `@SerdeAssert(NOT_EMPTY)` minimum | `(@SerdeAssert NOT_NULL)` or `(@SerdeAssert NOT_EMPTY)` |
| `ntconfig:adapter`, `ntconfig:assertion`, `ntconfig:deserialization`, and every anomaly from a night-config violation | the message of night-config or of the adapter |
| `unknown-key` whose closest declared key of the section (NTSchema's suggestion rule: keys compared case-folded, a distance at most two and smaller than the longer key) is a key filled with its default | each names the other: `did you mean "port"? if so, "port" took its default value 25565` / `"prot" may be a typo of it` |
| an anomaly at or below a value filled from its source (R27) | `(the value was filled from the template)` / `(from the given instance)` / `(from the defaults of <class>)` |

The suggestions of `unknown-key` (`did you mean "port"?`) and of `not-in-enum` (case) come from NTSchema.

## Failures from night-config (phase 4)

- One anomaly per failed condition of a `@SerdeAssert`: two failed conditions of one field give two
  anomalies at the same path, with their own `expected` (`@SerdeAssert(NOT_NULL)`,
  `@SerdeAssert(NOT_EMPTY)`).
- A failure night-config cannot locate (an empty path: an assertion of an object built by a deserializer
  of the developer or of a load whose evaluation stopped early, a constraint violation inside a section
  converted by an adapter of its own or built by a developer `ValueDeserializer`, or a constraint violation
  of a load whose evaluation stopped early) is reported at `$`; its message names the field and its declaring
  class (`<field> of <class> (not located)`).
- On a load, night-config checks the constraints of a field only when its assertions pass: a field with a
  failed assertion reports the assertion, and those of its constraints the schema carries (from NTSchema);
  a constraint the schema does not carry on that field (an adapted field, the text form of a
  `BigInteger`) is reported once the assertion passes.
- Order: after the NTSchema anomalies and the checks of NTConfig, the failures of night-config in its order
  (load: assertions post-order, then constraints pre-order; save: constraints, then assertions, both
  pre-order). An instance shared by several paths is reported at each of them.

## Console text

The message of `NTConfigValidationException`, and what the default handler logs for a `VALIDATION` warning:

```text
config.yml is not a valid configuration: 3 error(s)
ERROR $.servers[2].port [wrong-type] Expected integer, found "abc".
ERROR $.difficulty [not-in-enum] Expected one of: "EASY", "NORMAL", "HARD", found "easy"; did you mean "EASY"?
ERROR $.port [missing-value] Expected integer, found null; remove the key to use the default value, or accept null with @Nullable.
```

```text
WARNING: config.yml: WARNING $.prot [unknown-key] Unknown key "prot"; did you mean "port"? if so, "port" took its default value 25565.
WARNING: config.yml: WARNING $.ratio [decimal-for-integer] Expected integer, found 2.0 (accepted as 2).
WARNING: config.yml: WARNING $.port [ntconfig:default-filled] Key "port" is missing; the default value 25565 is used; "prot" may be a typo of it.
```

The exact wording of the NTSchema messages is NTSchema's; the examples show the form.
