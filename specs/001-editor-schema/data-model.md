# Data model: Configuration schema for the editor, per version

The schema model itself (shapes, metadata, document, dialects) is defined by NTSchema and is not
redefined here (constitution). This file describes what NTConfig adds: the entities of the generation and
of the reference, the mapping of the Java types to NTSchema shapes, and the rules every generated schema
obeys. Decisions: [research.md](research.md).

## Entities

### Generation input

| Field | Type | Rule |
|---|---|---|
| model class | `Class<T>` | a class or a record; a `Saveable` root is inferred (R21) |
| default instance | `T` | given, or built through the public no-argument constructor; otherwise an `NTConfigException` naming the class |
| format | `ConfigFormat<?>` | gives the naming strategy, the serde context and the reference style of the format (R3, R14) |

### Field occurrence (internal)

One per key the generation describes, built during the descent.

| Field | Source |
|---|---|
| path | NTSchema `Path` from the root (`$.nested.count`); an item of a list and a value of a map have no key of their own and use the path of the list or of the map |
| key | the rendered tree when the occurrence has a rendered value, else `ConfigKeys.keyOf(field, strategy)` (R4) |
| declared type | `Field.getGenericType()`, type variables resolved through the owner type |
| rendered value | the value at that key in the rendered default tree, or none |
| comment | the rendered comment, else `@SerdeComment` / `@SerdeConfig(comments)` |
| nullable | rule R8 |
| adapter | `NTConfig.hasTypeAdapter(declared type)` |

### GeneratedSchema (public)

| Field | Type | Rule |
|---|---|---|
| document | NTSchema `SchemaDocument` | root is a closed `ObjectSchema`, no `$id`: `writeTo` adds it when the reference is absolute (R18) |
| version | `Optional<MigrationVersion>` | the version field of the default instance; empty when the model has none |
| warnings | `List<SchemaWarning>` | in descent order; empty when every key is precise |

Immutable; writing it is pure apart from the file `writeTo` creates.

### NumericBounds (internal)

| Field | Type | Rule |
|---|---|---|
| minimum | optional `BigDecimal` | inclusive; absent means unbounded below |
| maximum | optional `BigDecimal` | inclusive; absent means unbounded above |

`intersect(other)` keeps the larger minimum and the smaller maximum; an empty result (minimum above
maximum) is an error naming the field. Applied to `IntegerSchema.Builder` (values exact integers) or
`NumberSchema.Builder` once, after the last contributor (R7).

### SchemaWarning (public)

| Field | Type | Rule |
|---|---|---|
| path | NTSchema `Path` | JSONPath of the key described permissively (`$.resource`, `$.servers` for a list); inside a definition, the path where the definition was first found |
| javaType | `String` | the declared type as `Type.getTypeName()` |
| reason | `SchemaWarning.Reason` | `UNRESOLVED_TYPE`, `ABSTRACT_TYPE`, `NON_TEXT_MAP_KEY`, `ADAPTER_FORM_UNKNOWN`, `INFERRED_FROM_SAVEABLE`, `DEFAULT_REFUSED` (a written default its own shape refuses, R25 for addresses, or a fresh instance that cannot be rendered), `RUNTIME_SUBTYPE` (a subclass instance in a key of a concrete model class), `UNMAPPED_TYPE` (a type no row maps) |
| message | `String` | one English sentence with the path and the type; not contractual |

### SchemaReference (public)

| Field | Type | Rule |
|---|---|---|
| location | `String` | a relative path (`schemas`, `../schemas`, `/` separators, no scheme, no `\`) or an absolute URI (`https://example.org/schemas/`); trailing `/` optional; no query (`?`) and no fragment (`#`), since the file name is appended to its path |
| baseName | `String` | non-blank, made only of the unreserved characters of RFC 3986 (`A-Z`, `a-z`, `0-9`, `-`, `.`, `_`, `~`), so the file name is a valid URI path segment as is (no `#`, `?`, `%`, space, `/` or `\`) and a portable file name; not a device name Windows reserves even with an extension (`CON`, `PRN`, `AUX`, `NUL`, `COM0` to `COM9`, `LPT0` to `LPT9`, any letter case), since `NUL.schema.json` cannot be created there as a file; used as the start of the file name |

Derived: `fileName(version)` = `<baseName>-v<version>.schema.json`, or `<baseName>.schema.json` with no
version; `resolve(version)` = location and file name joined by exactly one `/`; with the rules above it needs no
encoding (the version text of `MigrationVersion` is digits and dots; leading zeros are kept, `007` gives `-v007`; a negative or invalid version, `-1` or `1.2`, makes `setSchemaReference` and `generateSchema` throw `NTConfigException` naming the model class). The version text is
`MigrationVersion.getVersion()` (`3`, `1.2.0`).

### SchemaReferenceStyle (public)

| Variant | Written as | Formats |
|---|---|---|
| header line with a prefix | first header comment line `<prefix><reference>` | YAML: prefix `yaml-language-server: $schema=` |
| root key | first root key `<key>` holding the reference | JSON and TOML: key `$schema` (R16, R17) |
| none | nothing | HOCON, formats registered without a style |

Registered per format class by the format modules (R14).

## Type mapping

Applied to the declared type of an occurrence, after the adapter check (an adapter wins, R10). "Bounds"
are the type capacity of FR-011 (R7). Every shape gets the metadata of the occurrence (see the next
section).

| Java type | NTSchema shape | Notes |
|---|---|---|
| `boolean`, `Boolean` | `bool()` | |
| `byte`, `short`, `int`, `long` and wrappers | `integer()` + bounds of the type | `int`: `[-2147483648, 2147483647]` |
| `float`, `Float` | `number()` + `[-Float.MAX_VALUE, Float.MAX_VALUE]` | default converted through `Float.toString` (no binary noise) |
| `double`, `Double` | `number()` | |
| `BigInteger` | `any().anyOf(integer(), string().pattern("^-?[0-9]+$"))` | written as text by the fork (R6) |
| `BigDecimal` | `any().anyOf(number(), string().pattern(<decimal>))` | idem |
| `char`, `Character` | `string().minLength(1).maxLength(1)` | R6; the render keeps a `Character`, which only YAML can save |
| `String`, `CharSequence` | `string()` | |
| enum | `enumOf(<constant names>)` | `Enum.name()`, as the fork writes it |
| `LocalDate` | `string().format(DATE)` | |
| `LocalTime` | `string().format(LOCAL_TIME)` | |
| `LocalDateTime` | `string().format(LOCAL_DATE_TIME)` | |
| `Instant` | `string().format(DATE_TIME)` | |
| other `Temporal` | `string()` | R6 |
| `UUID` | `string().format(UUID)` | |
| `URL` | `string().format(URI)`, always | also for the items of a collection and the values of a map; the fork reads it with `new URI(value).toURL()`, which refuses what the format refuses (R25); a default the format refuses keeps the format and leaves the `default` out (NTSchema refuses a default its shape refuses; for a collection or a map, the whole default of the key), with one `DEFAULT_REFUSED` warning at the path of the field |
| `URI` | `string()` | may be relative (`relative/path`), which `format: uri` (absolute, scheme mandatory) refuses; NTSchema 0.1.0 has no `uri-reference`. Deferred (R25): `string().format(URI_REFERENCE)` once NTSchema ships it (the fork's `URI.create` refuses an unencoded space too) |
| `Path`, `File` | `string()` | |
| `Set<E>` | `set(<E>)` | |
| `Collection<E>`, `Iterable<E>`, `E[]` | `list(<E>)` | primitive arrays included; a written null item makes the item shape nullable unless the element type carries a runtime `NonNull`/`NotNull` type-use annotation (then the default is refused, `DEFAULT_REFUSED`); a raw `List` has `any()` items, warning `UNRESOLVED_TYPE` (`List<Any>` warns `ABSTRACT_TYPE`, `List<*>` `UNRESOLVED_TYPE`) |
| `Map<String, V>` | `map(<V>)` | free keys; a written null value makes the value shape nullable, as for the items of a list; a raw `Map`, or an unresolved key type, is `any()` with `UNRESOLVED_TYPE` |
| `Map<K, V>`, `K` not `String` | `any()` | warning `NON_TEXT_MAP_KEY`; only reachable with an empty or null default: with entries the render fails ("Map keys must be strings"), and so does the generation |
| model class (`ConfigKeys.isModelType`) | closed `object()` with one property per field not ignored by serde (`ConfigKeys.isIgnoredBySerde`), the fields of the class and of its superclasses up to `Object`, the class first, as the serializer walks them (`SerializerContext.serializeFields`, `UnknownKeyDetector`) | inlined where the occurrence has its own rendered value; below that, a resolved type on the descent stack is a definition plus `ref` (R5); when the default instance holds an instance of another class (a subclass) there, `any()` with a `RUNTIME_SUBTYPE` warning naming both classes; a fresh instance that cannot be rendered gives no defaults, with a `DEFAULT_REFUSED` warning |
| interface, abstract class, `Object` | `any()` | warning `ABSTRACT_TYPE` |
| type variable or wildcard left unresolved | `any()` | warning `UNRESOLVED_TYPE` |
| type with an adapter | written form of the rendered default, or of the first written item or value for the elements of a collection or a map (R10) | warning `ADAPTER_FORM_UNKNOWN` when unknown (a null or skipped default, an empty collection) |
| any other type (a concrete class of the JDK or of Kotlin that is not a model class, `kotlin.Pair`) | `any()` | warning `UNMAPPED_TYPE` |

## Metadata of an occurrence

| Metadata | Value |
|---|---|
| `description` | the comment, line breaks kept (R9) |
| `markdownDescription` | the comment, CommonMark punctuation escaped, hard line breaks (R9) |
| `default` | the rendered value converted to a JSON value: `Config` to an ordered map, list to list, `NullObject` to `null`, `Byte`, `Short`, `Integer`, `Long`, `Double`, `Boolean` and `String` kept (NTSchema takes `Byte` and `Short` as integers), `Float` through `Float.toString`, `Character` to a one-character text; absent when the value is refused by its own shape (NTSchema refuses such a default; checked once at its own key, in a second pass against the shapes of a first pass, so a default that reaches a recursive definition is checked against the finished definition; an inlined section is not checked itself and leaves its default out, without a warning, when one of its keys was refused): an address the `uri` format refuses (a `URL`, or an element of a collection or of a map of `URL`, R25), a date beyond four-digit years, duplicate items in a set, a null item of an element type declared non-null; one `DEFAULT_REFUSED` warning naming the path, the first refused value and the reason; absent when the value holds a `NaN` or an infinite number anywhere (JSON has no such number and NTSchema refuses it as a default; the conversion returns the sentinel `SchemaJsonValues.NO_VALUE`, distinct from `null`, which is the real default of a null value); absent when the occurrence has no rendered value and no fresh instance (R4); for a list or a map, the whole written collection on the key, and fresh-instance defaults inside its item shape (FR-007, R4); inside the definition of a recursive class, the defaults of a fresh instance, as for any occurrence without a rendered value (R5) |
| `nullable` | rule R8; also a key of a section (inlined, item or definition) where any written value of that class (in the rendered default tree or in a fresh render) holds a null, unless its field is declared non-null; likewise the items or values, at any container depth, of a key whose written list or map holds a null elsewhere (a runtime `NonNull`/`NotNull`; `org.jetbrains.annotations.NotNull` has class retention and is never seen) |

No `required` anywhere (FR-004), no `const` and no `enum` on the version field (FR-005), no
`deprecated` (not in this spec).

## Rules every generated schema obeys

1. **Closed sections** (FR-003): every object built from a model class is closed. A schema is generated
   for one format and describes the files of that format only (R18). The root also allows
   the root key of the reference style of the format, if any, when the model does not declare that key
   (FR-026); a declared `$schema` is an ordinary property (R16).
2. **Key superset** (FR-008): every key path of the rendered default tree is a property path of the
   schema, a map value, or a list item path. Checked at the end of every generation through
   `SchemaShapes`; a violation throws `NTConfigException` with the path (R4).
3. **Skipped fields** (edge case): a field `ConfigKeys.isIgnoredBySerde` reports (static, synthetic,
   `transient`, `@SerdeSkip` with `ALWAYS`) is absent. A field skipped on a condition (`@SerdeSkip` with
   `IS_NULL`, `IS_EMPTY` or `CUSTOM`, or `@SerdeSkipSerializingIf` with any condition) is present: another
   instance may write it, and the load reads it. Its `default` follows FR-007: the rendered value when the
   default instance writes it, none when the default instance skips it.
4. **Termination** (FR-009): an occurrence with its own rendered value is inlined (the rendered tree is
   finite); an occurrence without one whose resolved type (class and type arguments) is already on the
   descent stack is referenced, never descended again; definitions are keyed by resolved type
   (`Node<String>` and `Node<Integer>` have one each), and a class already on the stack under another
   resolved type is referenced through its definition with unresolved type variables (R5). Every written key keeps its written default (R5), except a non-finite one, left out (FR-007).
5. **Determinism**: the same input gives the same document: properties in the rendered order, then the
   declared order for keys not rendered; definitions in discovery order.
6. **Bounds** (FR-011): the bounds of a numeric key are a `NumericBounds` value (below) that the field
   contributors narrow in order, starting from the type capacity; later contributors (spec C) may only
   narrow it; the generator writes the final value to the builder once.

## Reference on save: state of the file

```text
save(model, file)
  render model                       -> rendered tree (header = @ConfigHeader)
  find unknown keys                  -> root-key style, model not declaring "$schema": "$schema" is in
                                        ignoredKeys, beside the version keys, for the file tree and the
                                        in-memory target (R16)
  strict check, backup, report       -> unchanged
  copy the comments of the file      -> header and comments of the file win (existing behaviour)
  style of the format?
    header line:  if the model has a reference: drop every line that, trimmed, starts with the prefix,
                  from the header and from the comment of the first top-level key, then prepend
                  "<prefix><resolve(version)>"; else nothing (the header of the file, a hand-written
                  reference included, is written back unchanged)
    root key:     (model not declaring "$schema") put "$schema" first in the rendered tree, the
                  first of: resolve(version) if the model has a reference; the value of the file;
                  the value the caller's FileConfig target holds in memory; else nothing. Reported
                  (SCHEMA_REFERENCE_NOT_WRITTEN) only when the model has no reference and the file
                  holds a $schema different from the one the target holds; never when a reference
                  replaces it (FR-027)
    none:         nothing
  write tree                         -> "$schema" stays first, also into a loaded target (R16)
  write (existing atomic write)
```

A model **declares** `$schema` (more generally, the key of the root-key style of the format) when a root field that serde does not ignore has that key in the format, or,
for a `Saveable`, when the save of its default instance (given to `setSchemaReference`, else built through
the public no-argument constructor) writes that root key, whatever the current object writes: decided per
class and format, kept until the reference of the class changes; without a default instance, decided from
the render of the current object on each save (R16). `generateSchema` decides from the default instance
it is given.

`version` is the current version of the model, read once by `setSchemaReference` from the default instance
(R19). The file never holds more than one reference (FR-027, SC-004).
