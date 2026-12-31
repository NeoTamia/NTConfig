# Contract: Java API of the editor schema

Public API added to `ntconfig-core` (and the registration overload the format modules call). The
signatures are normative (names, types, nullability); the bodies and every package-private class are
not. Conventions of NTConfig hold: `@NotNull` unless `@Nullable`, unmodifiable returned collections,
Javadoc on every public member. The NTSchema types (`SchemaDocument`, `Dialect`, and the `Path` written `JsonPath` here, see Types) are the ones of
[NTSchema 001 java-api](https://github.com/NeoTamia/NTSchema/blob/main/specs/001-schema-model-validation/contracts/java-api.md)
(a relative link would only work with NTSchema checked out next to NTConfig);
nothing of them is redefined. Decisions: [research.md](../research.md).

## Types

The signatures use simple names. `NTConfig` is the class of the package `re.neotamia.config`; the new
public types live in the package `re.neotamia.config.schema`, and the new annotation in
`re.neotamia.config.annotation`, beside `@ConfigHeader` and `@ConfigVersion`; `SchemaDocument`, `Dialect` and the shapes
come from NTSchema; `ConfigFormat` comes from night-config; `MigrationVersion` and `NTConfigException`
are NTConfig's own.

Two classes are named `Path`, so this contract tells them apart:

- `Path` is `java.nio.file.Path`, the path of a file or a directory (`writeTo`).
- `JsonPath` stands for NTSchema's `Path` of the package `re.neotamia.schema.validate`: a JSONPath
  (`$.servers[2].port`), the type of the paths of the reports of spec C. `JsonPath` is a name of this
  contract only, not a class: a source that needs both imports one and qualifies the other.

## NTConfig (additions)

```java
public class NTConfig {
    // Generation (FR-001 to FR-011)

    /** Generates the schema of {@code type} for {@code format}, from {@code defaults}. */
    public <T> @NotNull GeneratedSchema generateSchema(@NotNull Class<T> type, @NotNull T defaults,
                                                       @NotNull ConfigFormat<?> format);

    /** Same, with a default instance built through the public no-argument constructor of {@code type}. */
    public <T> @NotNull GeneratedSchema generateSchema(@NotNull Class<T> type, @NotNull ConfigFormat<?> format);

    // Reference on save (FR-021 to FR-027)

    /**
     * Enables ({@code reference} not null) or disables (null) the schema reference of a model. The version
     * the reference names is the current version of the model, read once here from a default instance
     * built through the public no-argument constructor of {@code type} (research R19).
     */
    public <T> void setSchemaReference(@NotNull Class<T> type, @Nullable SchemaReference reference);

    /** Same, with the default instance given, for a model without a public no-argument constructor. */
    public <T> void setSchemaReference(@NotNull Class<T> type, @NotNull T defaults, @Nullable SchemaReference reference);

    public @NotNull Optional<SchemaReference> getSchemaReference(@NotNull Class<?> type);

    // Address formats (FR-012, research R25)

    /**
     * Sets how the address types are described by the schemas this instance generates: {@code STRICT}
     * (the default) gives a {@code URL} the {@code uri} format, {@code LENIENT} a plain text. A field
     * annotated with {@code @ConfigAddressFormat} keeps its own choice. Read when a schema is generated:
     * set it before {@code generateSchema}, and before the loads spec C validates.
     */
    public void setAddressFormat(@NotNull AddressFormat format);

    /** The address format of this instance; {@code AddressFormat.STRICT} unless set. */
    public @NotNull AddressFormat getAddressFormat();

    // Format registration (R14)

    /** Registers a format, with the way a schema reference is written in its files. */
    public void registerFormat(@NotNull ConfigFormat<?> format, @NotNull SchemaReferenceStyle style,
                               @NotNull String... extensions);

    /** The reference style registered for the class of {@code format}; none() when there is none. */
    public @NotNull SchemaReferenceStyle getSchemaReferenceStyle(@NotNull ConfigFormat<?> format);

    // Existing: registerFormat(ConfigFormat, String...) registers with SchemaReferenceStyle.none().
}

public record NTConfigWarning(/* unchanged */) {
    public enum Kind {
        UNKNOWN_KEYS, UNREADABLE_FILE, MIGRATION_HOOK_FAILED,           // existing
        /**
         * The caller's configuration held in memory a root {@code $schema} that the save did not write,
         * because the model has no reference and the file holds another one (research R16). Never raised
         * when a reference replaces the value (FR-027). {@code unknownKeys} is empty, as for every
         * kind but {@code UNKNOWN_KEYS} (the record's rule); {@code removing} is false; the message gives the
         * JSONPath of the root key of the style ({@code $['$schema']} for JSON and TOML, {@code $['meta']}
         * for {@code rootKey("meta")}) and both values.
         */
        SCHEMA_REFERENCE_NOT_WRITTEN
    }
}
```

Errors:

- `generateSchema` throws `NTConfigException` when no default instance can be built, when the rendering
  fails (the message of the serializer, as `save` gives it: for instance a default map with non-text keys
  and entries, which the serializer refuses), and when the key-superset invariant fails (a
  bug of NTConfig, with the path). A model that declares a root key `$schema` is not refused: the schema
  describes that key like any other (research R16). A default holding a `NaN` or an infinite number is not
  an error either: its `default` keyword is left out (data-model "Metadata of an occurrence").
- `setSchemaReference(Class, SchemaReference)` with a non-null reference throws `NTConfigException` when
  the class has no public no-argument constructor (the message names the other overload).
- `setSchemaReference` with a non-null reference throws `NTConfigException` when a root field has, as its
  fixed key (`@SerdeKey`, `@SerdeConfig(key)`), the key of a root-key style registered on the instance at
  that time (`$schema` for JSON and TOML; `meta` for a format registered with `rootKey("meta")`), and serde
  does not ignore it (`ConfigKeys.isIgnoredBySerde`: static, synthetic, `transient`, `@SerdeSkip(ALWAYS)`):
  the model owns that key (research R16). A fixed key that no registered style uses is no collision (a
  `$schema` field when the only root-key style is `meta`), nor is an ignored field. A style registered
  after `setSchemaReference` is checked at the save (next item).
- A save with a reference into a root-key format fails with `NTConfigException`, nothing written, when the
  model declares the key of that style in a way `setSchemaReference` could not see: a naming strategy that
  turns a root field into it, a `Saveable` whose default instance writes it, or a style registered after
  `setSchemaReference` (research R16).
- A generated schema describes the files of the format it was generated for (research R18): publish, under
  a base name, the schema generated for the format of the files that reference that base name.

## Package `re.neotamia.config.schema`

```java
/** A schema generated from a configuration model. Immutable. */
public final class GeneratedSchema {
    public static @NotNull GeneratedSchema of(@NotNull SchemaDocument document,
                                              @Nullable MigrationVersion version,
                                              @NotNull List<SchemaWarning> warnings);
    public @NotNull SchemaDocument document();
    public @NotNull Optional<MigrationVersion> version();
    public @NotNull List<SchemaWarning> warnings();

    /** The schema as JSON text in the default dialect (draft-07): indented, LF, final line break. */
    public @NotNull String toJson();
    public @NotNull String toJson(@NotNull Dialect dialect);

    /**
     * Writes the schema to {@code directory}, under {@code reference.fileName(version())}, and returns
     * the file. When the reference is absolute, the written document gets
     * {@code reference.resolve(version())} as its {@code $id}. Creates the directory if needed; replaces
     * an existing file. Logs the warnings once per call through System.Logger "re.neotamia.config.schema" at
     * WARNING.
     */
    public @NotNull Path writeTo(@NotNull Path directory, @NotNull SchemaReference reference,
                                 @NotNull Dialect dialect) throws IOException;
    public @NotNull Path writeTo(@NotNull Path directory, @NotNull SchemaReference reference)
            throws IOException;                                                  // draft-07
}

/** Where the schemas of a model are published, and how their files are named. Immutable, value equality. */
public final class SchemaReference {
    /**
     * @param location a relative path ("schemas", "../schemas") or an absolute URI
     *                 ("https://example.org/schemas/"), with no query and no fragment
     * @param baseName the start of the file names, non-blank, made of RFC 3986 unreserved characters
     *                 only (A-Z a-z 0-9 - . _ ~), and not a device name Windows
     *                 reserves (CON, PRN, AUX, NUL, COM0-9, LPT0-9, any case)
     * @throws IllegalArgumentException on an invalid location or base name
     */
    public static @NotNull SchemaReference of(@NotNull String location, @NotNull String baseName);
    public @NotNull String location();
    public @NotNull String baseName();
    public boolean isAbsolute();
    /** "<baseName>-v<version>.schema.json", or "<baseName>.schema.json" when version is null. */
    public @NotNull String fileName(@Nullable MigrationVersion version);
    /** The location and the file name joined by exactly one '/'. */
    public @NotNull String resolve(@Nullable MigrationVersion version);
}

/** How a format carries a schema reference in its files. Immutable, value equality. */
public sealed interface SchemaReferenceStyle {
    static @NotNull SchemaReferenceStyle headerLine(@NotNull String prefix);  // YAML: "yaml-language-server: $schema="
    static @NotNull SchemaReferenceStyle rootKey(@NotNull String key);        // JSON: "$schema"
    static @NotNull SchemaReferenceStyle none();

    record HeaderLine(@NotNull String prefix) implements SchemaReferenceStyle {}
    record RootKey(@NotNull String key) implements SchemaReferenceStyle {}
    record None() implements SchemaReferenceStyle {}
}

/** A key the generation described permissively. */
public record SchemaWarning(@NotNull JsonPath path, @NotNull String javaType, @NotNull Reason reason,
                            @NotNull String message) {
    public enum Reason {
        UNRESOLVED_TYPE, ABSTRACT_TYPE, NON_TEXT_MAP_KEY, ADAPTER_FORM_UNKNOWN, INFERRED_FROM_SAVEABLE,
        /** {@code @ConfigAddressFormat} on a field that holds no address, or on an adapted field: no effect. */
        ADDRESS_FORMAT_NOT_APPLICABLE,
        /** The strict format refuses the default of the field, which is described leniently instead. */
        ADDRESS_DEFAULT_REFUSED
    }
}

/** How the address types are described (research R25). */
public enum AddressFormat {
    /** A {@code URL} is {@code string().format(URI)}; the default of an {@code NTConfig} instance. */
    STRICT,
    /** Every address type is a plain {@code string()}. */
    LENIENT
}
```

## Package `re.neotamia.config.annotation` (addition)

```java
/**
 * Chooses, for one field, how its addresses are described by the generated schema, whatever the address
 * format of the {@code NTConfig} instance (the annotation wins, in both directions). It reaches every
 * address of the declared type of the field: the items of a list, a set, an iterable or an array, the
 * values of a map, nested containers included, but not the fields of a model class. On a field that holds
 * no address, or on a field converted by a type adapter, it has no effect and the generation gives an
 * {@code ADDRESS_FORMAT_NOT_APPLICABLE} warning. On a {@code URI} field it is accepted and has no effect
 * yet: a {@code URI} has no address format until NTSchema offers {@code uri-reference}.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface ConfigAddressFormat {
    AddressFormat value();
}
```

`JsonPath` is NTSchema's `Path` (see Types), the type of the paths of the reports of spec C.

## Format modules

```java
// YamlModule.register(NTConfig, YamlFormat, String...)
config.registerFormat(format, SchemaReferenceStyle.headerLine("yaml-language-server: $schema="), extensions);
// JsonModule.register(NTConfig, JsonFormat<?>, String...)
config.registerFormat(format, SchemaReferenceStyle.rootKey("$schema"), extensions);
// TomlModule.register(NTConfig, TomlFormat, String...)
config.registerFormat(format, SchemaReferenceStyle.rootKey("$schema"), extensions);   // research R17
```

The Kotlin extensions (`registerYaml()`, `registerJson()`, `registerToml()`) call these methods and need
no change.

## Compatibility

No existing signature changes. One source break: the new `NTConfigWarning.Kind.SCHEMA_REFERENCE_NOT_WRITTEN`
makes an exhaustive `switch` expression over the three existing kinds stop compiling until it gets a
`case` or a `default`. Pre-1.0 this is allowed when marked (constitution, development flow): the commit of
T063 is `feat(core)!:` with a `BREAKING CHANGE:` footer naming the new kind and the migration (add a
`case SCHEMA_REFERENCE_NOT_WRITTEN` or a `default`), and the Javadoc of `Kind` asks for a `default` branch
from then on. A new value of `SchemaWarning.Reason` is a new enum too: its Javadoc asks for a `default`
branch from the start, since the enum is new in this spec. The address-format option
(`setAddressFormat`, `getAddressFormat`), the enum `AddressFormat` and the annotation `@ConfigAddressFormat`
are additions, not a break: no existing signature changes, and a caller that never uses them gets the
default (`STRICT`).

## Usage (non-normative)

```java
final NTConfig ntConfig = new NTConfig();
YamlModule.register(ntConfig);

final SchemaReference reference = SchemaReference.of("https://example.org/schemas", "myplugin");
ntConfig.setSchemaReference(MyConfig.class, reference);

// At release time: writes build/schemas/myplugin-v3.schema.json
final GeneratedSchema schema = ntConfig.generateSchema(MyConfig.class, YamlFormat.defaultInstance());
schema.writeTo(Path.of("build/schemas"), reference);

// At runtime: the first line of config.yml is
// # yaml-language-server: $schema=https://example.org/schemas/myplugin-v3.schema.json
ntConfig.save(Path.of("config.yml"), new MyConfig());
```
