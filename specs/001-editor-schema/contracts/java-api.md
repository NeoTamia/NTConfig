# Contract: Java API of the editor schema

Public API added to `ntconfig-core` (and the registration overload the format modules call). The
signatures are normative (names, types, nullability); the bodies and every package-private class are
not. Conventions of NTConfig hold: `@NotNull` unless `@Nullable`, unmodifiable returned collections,
Javadoc on every public member. The NTSchema types (`SchemaDocument`, `Dialect`, `Path`) are the ones of
[NTSchema 001 java-api](https://github.com/NeoTamia/NTSchema/blob/main/specs/001-schema-model-validation/contracts/java-api.md)
(a relative link would only work with NTSchema checked out next to NTConfig);
nothing of them is redefined. Decisions: [research.md](../research.md).

## `re.neotamia.config.NTConfig` (additions)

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

    // Format registration (R14)

    /** Registers a format, with the way a schema reference is written in its files. */
    public void registerFormat(@NotNull ConfigFormat<?> format, @NotNull SchemaReferenceStyle style,
                               @NotNull String... extensions);

    /** The reference style registered for the class of {@code format}; none() when there is none. */
    public @NotNull SchemaReferenceStyle getSchemaReferenceStyle(@NotNull ConfigFormat<?> format);

    // Existing: registerFormat(ConfigFormat, String...) registers with SchemaReferenceStyle.none().
}
```

Errors:

- `generateSchema` throws `NTConfigException` when no default instance can be built, when the rendering
  fails (the message of the serializer, as `save` gives it), and when the key-superset invariant fails (a
  bug of NTConfig, with the path). A model that declares a root key `$schema` is not refused: the schema
  describes that key like any other (research R16).
- `setSchemaReference(Class, SchemaReference)` with a non-null reference throws `NTConfigException` when
  the class has no public no-argument constructor (the message names the other overload).
- `setSchemaReference` with a non-null reference throws `NTConfigException` when a root field has the fixed
  key `$schema` (`@SerdeKey`, `@SerdeConfig(key)`): the model owns that key (research R16).
- A save with a reference into a root-key format whose naming strategy turns a root field into `$schema`
  fails with `NTConfigException`, nothing written.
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
    public @NotNull java.nio.file.Path writeTo(@NotNull java.nio.file.Path directory,
                                               @NotNull SchemaReference reference,
                                               @NotNull Dialect dialect) throws IOException;
    public @NotNull java.nio.file.Path writeTo(@NotNull java.nio.file.Path directory,
                                               @NotNull SchemaReference reference) throws IOException;  // draft-07
}

/** Where the schemas of a model are published, and how their files are named. Immutable, value equality. */
public final class SchemaReference {
    /**
     * @param location a relative path ("schemas", "../schemas") or an absolute URI
     *                 ("https://example.org/schemas/")
     * @param baseName the start of the file names, non-blank, without '/' nor '\'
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
public record SchemaWarning(@NotNull Path path, @NotNull String javaType, @NotNull Reason reason,
                            @NotNull String message) {
    public enum Reason {
        UNRESOLVED_TYPE, ABSTRACT_TYPE, NON_TEXT_MAP_KEY, ADAPTER_FORM_UNKNOWN, INFERRED_FROM_SAVEABLE
    }
}
```

`Path` above is `re.neotamia.schema.validate.Path` (JSONPath), the type of the paths of the reports of
spec C.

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

All additions; no existing signature changes. Pre-1.0, an API break would be allowed with `!`
(constitution, development flow), none is needed. A new value of `SchemaWarning.Reason` is not a break for
the callers (a `switch` on it needs a `default` branch, documented in the Javadoc).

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
