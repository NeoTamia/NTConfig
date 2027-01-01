# Research: Configuration schema for the editor, per version

Decisions taken while planning [spec.md](spec.md). Each entry gives the decision, why, and the
alternatives rejected. R1, R17, R19 and R25 are decisions of the user; the others are settled here.

Sources read: the constitution, `AGENTS.md`, `docs/roadmap.md`, the specs `001-editor-schema` and
`002-config-validation`, NTSchema (`specs/001-schema-model-validation`,
`specs/002-json-schema-coverage`, `modules/core`), the NTConfig code of `dev` and the night-config fork
`dev` (`ObjectSerializerBuilder`, `StandardSerializers`, `StandardDeserializers`, `TypeAdapter`,
`ConfigWriter`, `TomlWriter`, `YamlWriter`, the parsers).

## R1. How NTConfig gets NTSchema (decision of the user)

- **Decision**: NTConfig depends on a **published NTSchema 0.x release**, pinned in
  `gradle/libs.versions.toml` (`ntschema = "0.1.0"`, library `ntschemaCore` =
  `re.neotamia.schema:ntschema-core`: the `group` is overridden in `NTSchema/modules/core/build.gradle.kts`
  and the artifact id is the lowercased `mavenArtifactId`, as the NTSchema README states). For
  co-development, `settings.gradle.kts` adds an **opt-in composite build**: only when the Gradle property
  `ntschema.local` is set to the absolute path of an NTSchema checkout, the build includes that directory
  and substitutes `module("re.neotamia.schema:ntschema-core")` by its `:modules:core` project. CI never
  sets the property. While it is set, **every `publish*` task fails**: the POM would name
  `ntschema-core:0.1.0` while the classes were compiled against another NTSchema (its working tree), so
  nothing built that way may leave the machine.
- **Rationale**:
  - CI of NTConfig resolves `repo.neotamia.re` and Maven Central already; a pinned release needs no
    workflow change, and the build stays reproducible.
  - NTConfig is published itself: its POM must name an artifact a consumer can resolve. A composite
    build or a local path cannot be published.
  - Minecraft consumers: NTSchema core has no runtime dependency (checked by its
    `verifyNoRuntimeDependencies`), its packages (`re.neotamia.schema.*`) share nothing with NTConfig
    (`re.neotamia.config.*`), and its JAR carries `Automatic-Module-Name: re.neotamia.schema`. It is one
    more plain JAR to shade or to declare, with no Kotlin and nothing transitive.
  - The opt-in override keeps the NTSchema contract changes (`UnionSchema`, `VerdictSchema`) testable
    before they are released.
- **Release available**: NTSchema now has a `dev` branch (every NTSchema PR targets it, NTSchema
  constitution 1.3.0), and **0.1.0 is published** on `https://repo.neotamia.re/releases/` as
  `re.neotamia.schema:ntschema-core:0.1.0` (and `ntschema-kotlin:0.1.0`, which NTConfig does not use); the
  POM answers 200. It is not on Maven Central: the `neotamiaReleases` repository that `ntconfig-build`
  already declares resolves it, and a consumer of NTConfig already needs that repository for NTConfig
  itself. 0.1.0 holds spec 001 and phases 1 and 2 of spec 002 (#19, #21 and its follow-up #22: logic,
  `ConstSchema`, required keys, the keyword of held anomalies), the changes `docs/roadmap.md` announces: the
  sealed `Schema` has 13 permits; `UnionSchema`, `VerdictSchema` and the later phases come with later 0.x
  releases (R12).
- **Composite build**: the opt-in `-Pntschema.local` override is for working against NTSchema `dev`
  before a release; the catalog pins the release otherwise.
- **Snapshots**: NTConfig passes `publish: tag || workflow_dispatch` to the shared workflow, so a push to
  its `dev` publishes nothing. NTSchema passes no `publish` input, only `release:` (false outside a tag,
  which means a snapshot when the shared workflow publishes); whether it publishes one on every push
  depends on the default of `jvm-build-and-publish.yml` in `NeoTamia/actions`, not checked here. A
  snapshot may serve during development only; the catalog always pins a release.
- **Alternatives considered**: composite build only (CI cannot see a sibling checkout, NTConfig cannot
  be published); snapshot only (not reproducible, a release cannot depend on it); JitPack pinned on a
  commit (other coordinates to migrate later, one more repository for consumers, toolchain builds on
  JitPack are fragile); copying the NTSchema sources (forbidden: the constitution says NTConfig MUST NOT
  redefine the model, and two JARs would hold the same packages).

## R2. Where the NTSchema dependency goes

- **Decision**: `api(libs.ntschemaCore)` in `modules/core`. The format modules get it through `core`.
- **Rationale**: the public API of B returns NTSchema types (`SchemaDocument`, `Dialect`, `Path`), so it
  is `api`, not `implementation`. Spec C makes validation always active on every load, with the report in
  the NTSchema format: `core` needs NTSchema anyway, and a separate module now would be split again by C.
  The constitution (IV) asks for optional modules for optional integrations (Gson, Jackson, Kotlin);
  the schema model is not optional once C lands.
- **Alternatives considered**: a `modules/schema` module (rejected above); `compileOnly` (the schema is
  produced at runtime by the consumer, the classes must be there).

## R3. Inputs of the generation: model, default instance, format

- **Decision**: a schema is generated from a model class, its default instance and a **format**. The
  format gives the naming strategy (`NTConfig.getNamingStrategy(format)`) and the serde context
  (`getSerdeContext(format)`) the save uses. Without a default instance, NTConfig builds one through the
  public no-argument constructor, with the rule `load(Path, Class)` already applies.
- **Rationale**: NTConfig has one naming strategy per format (`setNamingStrategy(Class, NamingStrategy)`),
  so the keys depend on the format, and the schema does too. The values are rendered into
  `CommentedConfig.inMemory()` with the serde context of the format, so their written form does not depend
  on the format's `supportsType`; a value the format cannot hold (a `char` in JSON or TOML, a null in TOML)
  makes the save fail, before and after spec B.
- **Alternatives considered**: a format-agnostic schema with the default naming strategy (wrong keys as
  soon as a format has its own strategy).

## R4. Two sources: the declared types and the rendered default instance

- **Decision**: the shape of each key comes from the declared Java type (reflection on the fields of the
  class and of its superclasses up to `Object`, the class first, as the serializer walks them, with the
  generic arguments resolved through the owner type). The **key names, the default values and the
  comments come from the tree NTConfig renders for the default instance** (the same `renderModel` as the
  save, header included). Where an occurrence has no rendered value of its own (the items of a list and
  the values of a map, written or not, since one item shape describes every entry; a field skipped at
  serialization by a condition; a null default), the keys come from
  `ConfigKeys.keyOf`, the comments from `@SerdeComment` / `@SerdeConfig(comments)`, and the defaults from
  a rendered fresh instance of the class when it has a public no-argument constructor, none otherwise.
  Every generation ends with an **invariant check**: every key path of the rendered default tree is
  described by the schema (FR-008). A violation is a bug of NTConfig: generation throws
  `NTConfigException` with the path, instead of writing a schema that disagrees with the file.
- **Rationale**: constitution I requires the key names and the default values to be obtained by
  serializing the default instance, never recomputed. `ConfigKeys` is already the documented single
  source for the keys of fields (version key, unknown-key detection, renames), so the fallback agrees
  with the serializer; the invariant proves it on every model, not only on the test models.
- **Alternatives considered**: reflection only (recomputes defaults, forbidden); rendered tree only
  (loses the types, the enumerations and the bounds, and knows nothing about empty lists).

## R5. Nested sections: inlined wherever the default instance writes them, definitions below

- **Decision**: a model class reached through an occurrence that has its **own rendered value** (a field
  whose section the default instance writes) is **inlined** there, with the per-key defaults of that
  occurrence, recursive classes included: the rendered default tree is finite, so following it
  terminates, and two occurrences with different values keep their own defaults. Where an occurrence has
  no rendered value of its own (a null or skipped default, an item of a list, a value of a map, R4) and
  its type is already on the descent stack, it is a `RefSchema` to a **definition** of that type. Both
  the stack and the definitions are keyed by the **resolved type** (the class and its resolved type
  arguments), not by the class: `Node<String>` and `Node<Integer>` get two definitions, each with its own
  item and value types. A definition is named after the simple names of the class and of its arguments
  (`Node`, `Node_String`, `Node_Integer`; collisions get a numeric suffix in discovery order). A generic
  class whose arguments grow at each level (`Node<T>` holding a `Node<List<T>>`) would never repeat a
  resolved type, so when a class is already on the stack under another resolved type, the occurrence
  references the definition of the class with its type variables left unresolved (`any()` for them, with
  an `UNRESOLVED_TYPE` warning, R11): termination does not depend on the type arguments. This also covers
  a class nested in itself under other arguments (a `Node<String>` holding a `Node<Integer>`), whose inner
  level is then typed loosely. Every reference carries the description and the default of its occurrence,
  if any. A definition is
  built once per resolved type, as
  an occurrence without a rendered value: its child defaults are those of a fresh instance (R4: public
  no-argument constructor, none otherwise), and inside it every occurrence of a class on the descent
  stack is a reference.
- **FR-007**: every section the default instance writes through a field, at every depth, is inlined with
  the per-key defaults it is written with. The only exception is a default JSON cannot express (a `NaN` or infinite
  number), left out as FR-007 states (data-model `default` row). A list or a map is one key whose default is the whole written
  collection (its entries included, exact); its items share one shape, a reference to the definition when
  the class is recursive, whose per-key defaults come from a fresh instance (R4). FR-007 says so
  explicitly; no written value is lost or replaced.
- **Collections, decision**: the written entries of a list or a map are not given schemas of their own.
  The default of the whole key already holds them; per-entry schemas (`prefixItems`, or one property per
  written map key) would describe entries by position or by name, which the editors do not use to
  complete a new item, and which would turn the free keys of a map into fixed properties. This applies to
  every collection of model classes, recursive or not.
- **Rationale**: FR-007 asks for the defaults actually written, per key. NTSchema writes the metadata of
  a reference correctly in both dialects (`allOf: [{"$ref": ...}]` plus neighbours in draft-07). Recursion
  terminates (edge case): the inlining follows a finite tree, and the descent stack stops the rest.
- **Alternatives considered**: a definition per class (smaller file, wrong nested defaults); per-entry
  schemas for the written items of a collection (see "Collections, decision"); a definition
  for every occurrence of a recursive class with no defaults on its child keys (loses the per-key
  defaults of the written sections, against FR-007); inlining with a depth limit (arbitrary cut).

## R6. Mapping of the Java types

The full table is in [data-model.md](data-model.md#type-mapping). Choices that needed research:

- **Arbitrary-precision numbers**: the fork writes `BigInteger` and `BigDecimal` with `toString()` (text)
  and reads either a number or a text (`new BigInteger(value.toString())`). The schema accepts both:
  `any().anyOf(integer, string with pattern)` (resp. number / decimal pattern), default as written (a
  text). When `UnionSchema` is released (planned), the same rule can be written as a union; see R12.
- **Dates and times**: the fork writes every `Temporal` with `toString()` and reads `LocalDate`,
  `LocalTime`, `LocalDateTime` and `Instant` from text. `LocalDate` is `DATE`, `LocalTime` is
  `LOCAL_TIME`, `LocalDateTime` is `LOCAL_DATE_TIME`, `Instant` is `DATE_TIME` (`Instant.toString()`
  always writes the seconds). The NTSchema local patterns accept the missing seconds of `toString()`
  (NTSchema 001-R7). `OffsetDateTime`, `OffsetTime`, `ZonedDateTime` and the other temporals are plain
  texts with no format: their `toString()` omits zero seconds (refused by RFC 3339) or adds a zone id.
- **Paths and addresses**: `Path` and `File` are texts with no format (no JSON Schema format matches a
  file path). `URL` is always `string().format(URI)`, the form the fork can read back (R25, decision of
  the user). `URI` is a plain text in this release: a `java.net.URI` may be relative, NTSchema's `URI`
  format requires an absolute RFC 3986 URI, and NTSchema 0.1.0 has no `uri-reference` format (deferred,
  R25). `UUID` uses the `UUID` format.
- **`char`**: a one-character text. The fork turns a `char` into an integer only when the format of the
  destination does not support it (`ObjectSerializerBuilder`), and NTConfig always renders into
  `CommentedConfig.inMemory()`, whose format supports `Character`: the rendered value stays a
  `Character`. YAML writes it as a text; the JSON and TOML writers refuse it (`WritingException:
  Unsupported value type`), so a `char` model cannot be saved in those formats today. That is an existing
  limitation of the save, not of the schema; the schema describes the only form that is written.
- **Sets** are `set(...)` (`uniqueItems`), lists, arrays and other iterables are `list(...)`.
- **Dictionaries**: `Map` with `String` keys is `map(values)`; other key types are permissive (R11): the
  serializer refuses them at save.

## R7. Bounds of the numeric types, and the seam for spec C

- **Decision**: `byte`, `short`, `int`, `long` and their wrappers get `minimum`/`maximum` of their Java
  type; `float` gets `[-Float.MAX_VALUE, Float.MAX_VALUE]`; `double`, `BigInteger` and `BigDecimal` are
  unbounded. The generation runs per numeric field through an internal, ordered list of **field
  contributors** that refine a package-private value `NumericBounds(minimum, maximum)`, never a builder:
  NTSchema's `IntegerSchema.Builder` and `NumberSchema.Builder` have setters only, so reading back "what is
  there" would mean building the shape and inspecting it, which R12 forbids outside `SchemaShapes`. Each
  contributor receives the bounds of the previous one and returns them intersected with its own; the
  generator applies the final value to the builder once. B ships one contributor, the type capacity.
  Spec C adds the declared constraints as a second one (C FR-031, FR-033), from the same declaration that
  it checks at load; other constraints of C (pattern, lengths, sizes) get their own values the same way.
- **Rationale**: FR-011 and the settled roadmap choice ("each numeric field is bounded by the capacity of
  its Java type, in the schema as at validation"). The contributor seam keeps C from editing the type
  mapping.
- **Alternatives considered**: C post-processing the finished `SchemaDocument` (the model is immutable:
  it would rebuild every shape, and would need to walk it, see R12).

## R8. Which fields accept the absence of a value

- **Decision**: a primitive field never accepts `null`. A field of a reference type accepts it when its
  default value is `null`, or when the field or its type use carries a runtime-retained annotation whose
  simple name is `Nullable` (JSpecify, Jakarta, `javax.annotation`...). Every other field is not
  nullable. The rule lives in one place, so that spec C reports `missing-value` for exactly the fields the
  schema refuses `null` for.
- **Rationale**: FR-004 and US1 scenario 5. The `@Nullable` of `org.jetbrains.annotations` (used by the
  Java sources of NTConfig, and emitted by the Kotlin compiler) has class retention and is invisible at
  runtime; reading the Kotlin metadata would need `kotlinx-metadata-jvm`, a runtime dependency
  (constitution III and IV). The documentation tells Java developers to use JSpecify `@Nullable`
  (runtime retention) or a null default. Kotlin does not emit type-use annotations on fields unless
  `-Xemit-jvm-type-annotations` is set, so JSpecify's type-use `@Nullable` is not seen on a Kotlin
  model: a Kotlin field needs a null default, a runtime annotation targeting the field
  (`@field:Nullable`), or that compiler flag.
- **Written nulls** (review of phase 3, decision of the user): a key of a section, inlined, an item or a
  definition, also accepts a missing value when any written default value of that class holds a null there
  (`servers = listOf(Server(alias = null))` while a fresh `Server` writes `alias = "main"`), unless its
  field is declared non-null: the load accepts what the save writes, and spec C reports the same.
- **Alternatives considered**: every reference field nullable (an empty `port:` on an `Integer` would not
  be underlined); a dedicated NTConfig annotation (duplicates the standard ones).

## R9. Comments to descriptions

- **Decision**: the comment of a key is the one of the rendered tree (it includes `@SerdeComment` and
  `@SerdeConfig(comments)`, one line per annotation), or the annotations when there is no rendered value
  (R4). It is written as `description` (the text, line breaks kept) and as `markdownDescription` (the
  CommonMark punctuation escaped, each line break turned into a hard line break `\` + LF).
- **Rationale**: FR-006 and US1 scenario 6: yaml-language-server and VS Code show `markdownDescription`
  on hover, where a plain line break folds into a space and a `*` would start an emphasis.
- **Alternatives considered**: `description` only (the lines fold on hover).

## R10. Fields converted by a type adapter

- **Decision**: when `NTConfig.hasTypeAdapter(type)` is true, the field is described by the **written
  form of its rendered default** (for the items of a collection or the values of a map, the first written
  one): a text, an integer, a number, a boolean, a list of any value, or an open
  object. With no rendered value, or another form, it is permissive (`any`) and a warning is produced
  (R11). An adapter never gets the bounds of the Java type.
- **Rationale**: US1 scenario 8 ("the form written in the file, or permissively, never the Java form").
  `TypeAdapter<J, C>` erases `C` at runtime, so the written value is the only reliable source.
- **Alternatives considered**: reading the generic `C` of the adapter class (lost with lambdas and
  generic adapters).

## R11. Permissive descriptions and the warnings of the generation

- **Decision**: an unresolved type variable or wildcard, `Object`, an interface or abstract class, a map
  with non-text keys (empty or null by default: with entries the render fails first), an adapter of unknown form, and a `Saveable` root (R21) are described permissively
  (`any`, or the written form). Each one produces a `SchemaWarning` (JSONPath of the key, Java type,
  reason code, message) in the result of the generation. `GeneratedSchema.writeTo` also logs them, once per call,
  at warning level, through `System.Logger` (`re.neotamia.config.schema`).
- **Rationale**: FR-009 ("warn the developer at generation time, with the path"). The generation is an
  explicit developer action with no configuration file, while `NTConfigWarning` describes an operation on
  a file (`file` is mandatory). A test can assert that `warnings()` is empty.
- **Alternatives considered**: a new `NTConfigWarning.Kind` (no file to give); throwing (a permissive
  field is legitimate, the spec asks for a warning).
- **Refused defaults, subtypes, unmapped types** (review of phase 3, decisions of the user, 2027-01-01):
  `DEFAULT_REFUSED` for a written default its own shape refuses, left out since NTSchema refuses such a
  default (a `URL` the `uri` format refuses, R25, which the fork could not load back either; a date beyond
  four-digit years; duplicate items in a set; a null item of an element type declared non-null; a written
  null item or value of another element type makes the element shape nullable instead), and for a fresh
  instance that cannot be rendered (its keys get no default, R4); `RUNTIME_SUBTYPE` when the default
  instance holds a subclass instance in a key of a concrete model class (described as `any()`, its keys
  unknown to the declared class); `UNMAPPED_TYPE` for a type no row maps; the defaults are checked in a
  second pass, against the shapes and the finished definitions of a first pass (defaults do not change
  shapes), once per key, so a default that reaches a definition still being built is not accepted by
  mistake; the fresh instance of each class is built and rendered once per generation, so that both passes
  describe the same tree (a constructor may give another object each time), and a key the two passes
  disagree on gets no default (`DEFAULT_REFUSED`); the check document nests the recorded shapes by the
  digits of their index, so checking every default stays linear in the number of keys; the written nulls
  of fresh renders, and the null items and values of written lists and maps, are recorded as the keys'
  ones (R8); the items and values of a raw
  container, and an unresolved map key, are `UNRESOLVED_TYPE`. The elements of an adapted type take the
  written form of the first written item or value (R10).

## R12. The sealed `Schema` hierarchy: a contained change

- **Decision**:
  - The generator only **builds** shapes through `Schemas` and the builders; it never inspects a finished
    shape.
  - The only code that reads a finished shape is one internal walker, `SchemaShapes`, with **one
    exhaustive `switch`** over `Schema` (no `default` branch, so the compiler names this file and no
    other when a permit is added). It descends into `logic()` of every shape (an `any()` with `anyOf` is
    not "any value", R6). The key-superset invariant (R4) and the tests use it.
  - NTConfig never reads the text of `format()` (no report is produced by B; C reads `anomalies()`,
    `alternatives()`, `selection()`, `keyword()`).
- **Impact of the planned shapes**: `UnionSchema` and `VerdictSchema` add two branches to
  `SchemaShapes` (a union walks its members, a verdict has no keys). The generator keeps compiling; it may
  later write the arbitrary-precision numbers as a union (R6), a change limited to one mapping entry.
- **Alternatives considered**: a `default` branch (hides a new shape, so the invariant would silently
  skip its keys); a visitor in NTConfig (still one exhaustive dispatch, more code).

## R13. Dialect

- **Decision**: the model is dialect-independent; the dialect is chosen when the schema is written
  (`GeneratedSchema.toJson(Dialect)`, `writeTo(..., Dialect)`), draft-07 by default
  (`Dialect.defaultDialect()`). The generated models use no construct a dialect refuses, so
  `DialectException` is not expected; a test writes every test model in both dialects.
- **Rationale**: FR-010 and the settled roadmap choice (VS Code's JSON service and 2020-12).

## R14. The schema reference: one style per format, declared by the format modules

- **Decision**: `core` keeps, per format class, a `SchemaReferenceStyle`: a header comment line with a
  prefix (YAML), a root key (JSON and TOML), or none (HOCON, any format registered without a style). The
  format modules declare it when they register their format (`YamlModule.register`, `JsonModule.register`,
  `TomlModule.register`), through a new `NTConfig.registerFormat(ConfigFormat, SchemaReferenceStyle,
  String...)` overload. The schema of a root-key format allows that key at the root (FR-026).
- **Rationale**: `core` has no dependency on the format modules (constitution: plain Java core, formats in
  their own modules), and the style is a property of the format.
- **Alternatives considered**: `instanceof` checks on the format classes in `core` (needs the format
  libraries at compile time); a style chosen by the developer (one more setting that can only be wrong).

## R15. YAML: the first comment line

- **Decision**: the reference is the header line `yaml-language-server: $schema=<reference>`, which the
  YAML writer prints as `# yaml-language-server: $schema=<reference>` on the first line, above the
  declared header and the blank line that ends the header (`ConfigWriter.processHeaderComment`). On save,
  NTConfig removes every reference line from the header it is about to write (the header of the file wins
  over `@ConfigHeader`, `UserComments.copyTopLevel`) and from the comment of the first top-level key (a
  file whose blank line after the header was removed by hand reads the reference as that comment), then
  puts the current one first. A line is a reference line when, **trimmed**, it starts with the prefix
  (the parsers may keep or drop the space after `#`). When the model has no reference, the header of the
  file is left as it is (a reference written by hand survives).
- **Rationale**: FR-022, FR-027, US2 scenario 2, SC-004 (one reference line after 10 cycles).

## R16. JSON and TOML: the root `$schema` key

- **The key of the style**: `SchemaReferenceStyle.rootKey(key)` takes any key, and every rule below
  applies to the key the format registered, never to a literal: the reservation, the ignored key of the
  unknown-key detection, the collision with a declared field or a `Saveable`, `allowExtra`, the splice and
  the warning. `$schema` is the key JSON and TOML register, and the only one the format modules of NTConfig
  use, so the rules are written with it.
- **Decision**: in a root-key format (JSON, TOML), the reference is the root key `$schema`, written
  first (the TOML writer quotes it, `"$schema" = "..."`, since `$` is not allowed in a bare key, and writes
  the simple values of a table before its sub-tables). The root `$schema` key is reserved **unless the model
  declares it** (a root field that serde does not ignore, `ConfigKeys.isIgnoredBySerde`, and whose key is
  `$schema` in that format, through `@SerdeKey`, `@SerdeConfig(key)` or a naming strategy; a `transient` or
  `@SerdeSkip(ALWAYS)` field declares no key, whatever its annotations):
  - **A model that declares it** owns it, in every format and whether a reference is set or not: it is
    loaded into the field, written from it, and described by the schema like any other key (no
    `allowExtra`). Such a model cannot have a reference in the files of that format: a save with a
    reference into a root-key format whose key the model declares (a fixed key, a naming strategy, a
    `Saveable`) fails with nothing written. Only the format being saved counts (`setSchemaReference`,
    which does not know the format, checks no key: decision of the user at the review of phase 4), so the
    same model can have a reference in YAML.
  - **A `Saveable` or `SaveableCommented`** has no fields to read: it reads and writes the configuration
    by key, and `load` hands it the whole tree today (`fileConfig.unmodifiable()` or the commented view).
    It keeps that behaviour: on load it sees the root `$schema` like any other key, and reads it or not.
    It **owns** the key when the save of its **default instance** writes a root key of the style (the
    default instance given to `setSchemaReference`, else one built through the public no-argument
    constructor; rendered once per class and format, and kept until `setSchemaReference` changes the
    reference of the class; `generateSchema` decides from the default instance it is given). With a
    default instance, ownership does not depend on what the current object writes: an owning `Saveable` whose current save omits the key gets the existing
    behaviour of an omitted key (reported as an unknown key with its path, backed up, removed), and one
    that writes it has its value written, nothing spliced; a save with a reference fails with nothing
    written, as for a declared field. A `Saveable` whose default instance does not write the key never
    owns it: the key is reserved as for any model that does not declare it (the rules below), so a value
    its current save writes there is replaced by the reserved value. Without a default instance (no
    argument given and no public no-argument constructor), ownership is decided from the render of the
    current object on each save, and the documentation says so.
  - **On load**, when the model does not declare it, it is not passed to the fields of the model (the
    deserializer reads only the declared keys) and is not reported as unknown.
  - **On save**, the unknown-key detection runs before the comment copy and the reference splice
    (`NTConfig.save`: render, `findUnknownKeys`, strict check, backup, report, then `copyUserComments` and
    `writeTree`). So the key goes through the existing `ignoredKeys` of
    `UnknownKeyDetector.findUnknownPaths`, beside the version keys, for both the file tree and the
    in-memory target: a `$schema` in the file gives no `UNKNOWN_KEYS` warning, no backup, and does not
    fail a strict save. Then the key is put into the **rendered** tree, as its first entry, before
    `writeTree` (which removes the target keys the rendered tree lacks), taken in this order:
    1. the reference, when the model has one: replacing an existing value is the contract (FR-027), so a
       reference written by an earlier release or by hand is replaced without a report;
    2. else the value of the file, as read before the write: the file wins, as its comments and its header
       do (R15, `UserComments`), so a value the user edited by hand is never overwritten;
    3. else the value the caller's `FileConfig` target holds in memory (`save(FileConfig)`), when the file
       has none;
    4. else nothing.

    When the target holds in memory a value the save does not write (case 2 with a different value), it is
    reported through the warning handler, with the new kind `NTConfigWarning.Kind.SCHEMA_REFERENCE_NOT_WRITTEN`
    (`unknownKeys` empty, as for every kind but `UNKNOWN_KEYS`; `removing` false; the JSONPath of the
    key of the style, `$['$schema']` for JSON and TOML, and
    both values in the message), as the existing report does for
    the keys that only the caller's configuration holds in memory. The file loses nothing in any case, so no
    backup is needed. A `$schema` the caller or the user put there is therefore never dropped silently:
    without these rules, the ignore rule would hide it from the unknown-key report and `writeTree` would
    remove or replace it (constitution II). The file wins over the target because the save cannot tell
    which one is newer: a target loaded from the file holds the same value unless the caller changed it, and
    the file may have been edited since that load; keeping the file and reporting the other value loses
    nothing. `writeTree`
    keeps it first also when `save(FileConfig)` writes into a loaded target, whose existing keys keep their
    position in its map: when the key is new or not first, the target entries are re-set in the rendered
    order.
  - Why the model wins: constitution I makes the model the source of truth, and constitution II forbids
    silent behaviour. Hiding a declared key on every load would leave its field at its default, with no
    word, even for a model that never asked for a reference; refusing only the combination of a declared
    `$schema` and a reference keeps the field and the reference from fighting over one key.
- **Rationale**: FR-026, US3 scenarios 1 to 3. The key is the only reference channel JSON has (no
  comments), and the one Taplo reads in TOML (R17); a hand-written one must not be dropped silently
  (constitution II).

## R17. TOML: a root `$schema` key now, the `#:schema` directive later (decision of the user)

- **Decision** (user, 2026-12-28, option "both"): the TOML module registers `rootKey("$schema")` in this
  delivery (R16). A spec in the night-config repository makes the TOML writer able to write a header line
  that starts with `#` verbatim, as the YAML writer does, and its reader keep `#:schema`; then the TOML
  module also writes `#:schema <reference>` on the first line (US3 scenario 4). Until then, the
  documentation explains the association in the editor settings for the tools that do not read `$schema`.
- **Rationale**:
  - Taplo (Even Better TOML, the usual VS Code extension) assigns a schema, in priority order, from the
    environment (IDE setting), the `#:schema` directive, then "as an URL under the `$schema` key in the root
    of the document", then its configuration
    ([Taplo, Using Schemas](https://taplo.tamasfe.dev/configuration/using-schemas.html)); Netlify relies on
    that key for `netlify.toml`
    ([changelog](https://www.netlify.com/changelog/2026-11-04-json-schema-for-netlify-toml/)). Taplo says
    "URL": a relative location is not guaranteed to work through the key.
  - Tombi documents only `#:schema`, its configuration file and the JSON Schema Store
    ([Tombi, JSON Schema](https://tombi-toml.github.io/tombi/docs/json-schema)).
  - Both read `#:schema`, with the pattern `#:<name> <content>` and no space after `#`
    ([Taplo, directives](https://taplo.tamasfe.dev/configuration/directives.html);
    [Tombi, schema directive](https://tombi-toml.github.io/tombi/docs/comment-directive/schema-document-directive)).
    The TOML writer of the fork always writes `# ` before a header line (`TomlWriter.writeComment`), which
    gives `# :schema`, and its reader strips the space after `#`, so a `#:schema` written by hand comes back
    as `# :schema` after a save. That needs a change of the fork, which goes through a spec of the
    night-config repository (constitution).
- **Alternatives considered**: the key only (leaves Tombi and relative locations out for good); the
  directive only (no TOML reference until the fork changes); rewriting the bytes after the atomic save (a
  second write, breaks `REPLACE_ATOMIC`); wrapping the TOML format (the per-format naming strategy is keyed
  by the format class `TomlFormat`).

## R18. Enabling the reference: per model, at runtime; one published schema per format

- **Decision**: `NTConfig.setSchemaReference(Class<T>, SchemaReference)` (null to disable; the default
  instance comes from the public no-argument constructor), `setSchemaReference(Class<T>, T defaults,
  SchemaReference)` for a model without one, and `getSchemaReference(Class<?>)`. A `SchemaReference` holds
  a **location** (a relative path with `/` separators, resolved by the editor against the file, or an
  absolute URI) and a **base name**. The schema file name is `<base>-v<version>.schema.json`, or
  `<base>.schema.json` for a model with no version; the reference is the location and the file name joined
  by exactly one `/`. When the location is an absolute URI, the file written by `GeneratedSchema.writeTo`
  gets that reference as its `$id` (the generated document itself has none, so one generation can be
  written under several references).
- **One schema per format**: a schema depends on the format of its files (R3): the naming strategy of
  the format and the root `$schema` key allowed only in a root-key format.
  The file name does not carry the format, so **a published schema is generated for the format of the
  files that reference it**, and the contract says so. A model whose files use two formats needs two
  schemas, hence two base names: with one reference per model class, the developer uses two NTConfig
  instances, or one format per model (the demo saves `Config` as YAML and `ServerConfig` as JSON, each
  schema generated for its format). Documented.
- **Rationale**: FR-021, FR-024, US2 scenarios 4 and 5. Registration follows `registerMigrationSteps`
  (per model class, on the instance); the location often depends on where the plugin is deployed, which
  an annotation would freeze in the model.
- **Alternatives considered**: an annotation on the model class (location hard-coded at compile time);
  one global location (several models in one project need several base names); the format in the file
  name (every published name changes for the common single-format case).

## R19. Version of the reference (decision of the user)

- **Decision** (user, 2026-12-28): the reference names the **current version of the model that writes
  the file**: the version of its default instance, read once by `setSchemaReference` (the same as
  `generateSchema(...).version()`, so it names the file the release publishes). A model with no version
  field (a `Saveable` among others) gets the unversioned name. A file never rewritten keeps the reference
  an earlier release wrote.
- **Rationale**: a save renders the current model: a file at version 2 loaded without migration and saved
  holds every key of version 3, and only its version field says 2. Pointing it at the closed v2 schema
  would underline every key added in v3, against SC-003; the v3 schema describes every written key, and the
  version field has no `const` (FR-005), so `version: 2` is not underlined either. After a migration the
  content is the current version anyway (FR-023).
- **Alternatives considered**: the version held by the saved object (the spec before this decision; it
  breaks SC-003 for files rewritten without migration, see above).
- **Note, outside spec B**: a `load` then `save` without migration already writes the keys of the
  current model with the old version number, so the next `migrateAndLoad` runs the migration steps on a
  tree that already has the current shape. Existing behaviour, recorded as an open point of
  [plan.md](plan.md).

## R20. Schemas of earlier versions

- **Decision**: NTConfig only writes the schema of the model it is given. The developer writes it at each
  release (`generateSchema(...).writeTo(directory, reference, dialect)`, from a test or a `JavaExec`
  task) and publishes the files; earlier files are kept, never rebuilt from the migrations (FR-025).
- **Rationale**: the shared out of scope of the roadmap (no rebuilding from the migrations, no Gradle
  plugin).

## R21. `Saveable` models

- **Decision**: a `Saveable` or `SaveableCommented` root has no fields to read: its schema is inferred
  from the rendered default tree (texts, integers with no bound, numbers, booleans, closed sections),
  with one `SchemaWarning` at the root. The item shape of a list is the **merge of all its items**, not
  of the first one: sections merge into one closed section holding the union of their keys, each key
  merged the same way across the items that have it; two different kinds at one place (a text and a
  number, a section and a text) give `any()` there; an empty list gets `any()` items. So every written
  entry is described (the key-superset invariant holds for `[{"a": 1}, {"b": 2}]`).
- **Rationale**: the save of a `Saveable` already removes the keys it does not render (unknown keys), so
  closed sections match the runtime.

## R22. How the editor behaviour is verified

- **Decision**: three levels. (1) Golden files of the schema of the example model in draft-07 and 2020-12.
  (2) The NTSchema `Validator` run on YAML fixtures read by night-config, as a proxy of the editor: a key
  typo is `unknown-key`, `3000000000` in an `int` is out of bounds, an empty primitive is
  `missing-value`, an enumeration accepts only its values, a saved default file is valid (NTSchema checks
  its validator against the JSON-Schema-Test-Suite, so its verdict is the one of a conforming editor).
  (3) A manual check in VS Code, in [quickstart.md](quickstart.md), for SC-001 (hover, completion).
- **Rationale**: SC-001 needs an editor; the automated part covers what can be.

## R23. Code layout

- **Decision**: the public types are in a new package `re.neotamia.config.schema` (`GeneratedSchema`,
  `SchemaReference`, `SchemaReferenceStyle`, `SchemaWarning`). The implementation is package-private in
  `re.neotamia.config`, next to `UnknownKeyDetector` and `UserComments`, because it needs the private
  conversion of `NTConfig` (naming strategy and serde context of the format). Tests in Kotlin
  (`src/test/kotlin`). The generation, the reference splice and the editor proxy are tested in
  `modules/core`, which already reads YAML, JSON and TOML in its tests (night-config test dependencies) and
  registers the formats with an explicit style; the format modules only test that they register their
  style.
- **Rationale**: the existing convention of the module (helpers package-private beside `NTConfig`);
  no package shared between JARs.

## R24. What spec C finds ready, and a contradiction to settle there

- **Ready**: the `SchemaDocument` B generates is the one C validates against (same keys, closed sections,
  type capacity, nullability rule R8, root `$schema` allowed in JSON and TOML); the contributor seam (R7)
  for the declared constraints; the walker (R12). The generation is deterministic, but it is not a function
  of (model, defaults, format) alone: it also reads the state of the `NTConfig` instance (the naming
  strategy of the format, the registered type adapters, the reference style of the format). A cache of C
  for its 50 ms budget (C SC-005) must key on that state too, or be dropped when it changes.
- **Contradiction**: C FR-013 reports "number expected, text found" (`ntconfig:text-as-number`) for a text
  converted to an arbitrary-precision number, but NTConfig itself writes `BigInteger` and `BigDecimal` as
  text (R6), so every saved file would warn. C must settle it (accept the written form, or change what is
  written); B accepts both forms. Recorded as an open point of [plan.md](plan.md).

## R25. Addresses: `URL` with the `uri` format, strict only (decision of the user)

- **Decision** (user, 2027-01-01, revised the same day): a `URL` is always described as
  `string().format(URI)`, the items of a list, a set, an iterable or an array and the values of a map
  included, at every depth. There is no option and no annotation.
- **Rationale**: the fork reads a `URL` with `new URI(value).toURL()` (`StandardDeserializers.UrlDeserializer`,
  night-config `core/.../serde/StandardDeserializers.java`, the same on `dev`). That refuses what the
  `uri` format refuses (an unencoded space, a relative text) and more (an unknown protocol). It is true that
  `java.net.URL` accepts and writes characters RFC 3986 refuses (`new URL("https://example.com/a b")`
  keeps the space, and `toString()` writes it), but that is irrelevant: the fork cannot read such a value
  back. So `format: uri` describes what the load accepts almost exactly (only an unknown protocol passes the
  format and fails the load), and a lenient description would only let the editor accept what the load
  refuses anyway. Earlier versions of this research made `URL` a plain text on the class's leniency, then
  added a lenient option; both rested on the writer, not on the reader.
- **Refused default**: for each `URL` field, the generator checks the address its default instance writes
  (each element of a collection) with NTSchema's `Validator` against the `uri` shape (the validate API, not
  an inspection of the shape, R12). When one is refused, the field keeps `string().format(URI)` and its
  `default` is left out (the whole default of the key for a collection or a map): NTSchema 0.1.0 refuses to
  build a shape whose default its own shape refuses, format included, and the schema stays true to what the
  fork can read (that default could not be loaded back either). The generation adds one `SchemaWarning` with
  the reason `DEFAULT_REFUSED` (first named `ADDRESS_DEFAULT_REFUSED`, generalised to every refused default) at the path of the field, naming the first refused value, saying
  that the fork cannot load it back (`new URI(value).toURL()` refuses it), that a file saved from the
  defaults will be refused at load, and that the default is left out. One warning per field, however many
  elements are refused; a section that holds such a field leaves its own default out too, and the warning to
  the field (decision of the user, 2027-01-01, after the implementation met the NTSchema check; keeping the
  default was the first wording).
- **Alternatives considered**:
  - a plain text for `URL` (the first choice of this research, on the leniency of `java.net.URL`): lets the
    editor accept values the load refuses;
  - an instance option `setAddressFormat(STRICT | LENIENT)` and a field annotation
    `@ConfigAddressFormat` overriding it, with an `ADDRESS_FORMAT_NOT_APPLICABLE` warning (proposed the
    same day, rejected by the user): a lenient schema would accept what the load refuses;
  - failing the generation on a refused default (rejected by the user): spec C builds this schema at the
    first use of every model, and its R15 / SC-004 require that a default never refuses a model whose file
    gives every key (such a model loads today); a failure there would break it. The warning tells the
    developer, and the file holding a real value still loads;
  - dropping the format for a field whose default is refused: the schema would then accept what the load
    refuses, the very thing this decision avoids.
- **Deferred, not a task of this release**: a `URI` field becomes `string().format(URI_REFERENCE)`
  (`uri-reference`, which accepts relative references) once NTSchema ships that format (NTSchema spec 002,
  phase 3b, `StringFormat.URI_REFERENCE`, not released yet), with the same refused-default warning and no
  option. The fork reads a `URI` with `URI.create(value)` (`UriDeserializer`), which also refuses an
  unencoded space, so `uri-reference` will match the runtime the same way `uri` does for `URL`. That change
  is a bump of NTSchema plus one row of the type mapping and its tests.
