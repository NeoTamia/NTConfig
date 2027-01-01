# Contract: Java API of the configuration validation

Public API added to or changed in `ntconfig-core`. The signatures are normative (names, types,
nullability); the bodies and every package-private class are not. Conventions of NTConfig hold: `@NotNull`
unless `@Nullable`, unmodifiable returned collections, Javadoc on every public member. The NTSchema types
(`ValidationReport`, `Anomaly`, `Category`, `Severity`, and the `Path` written `JsonPath` here, see Types) are the ones of
[NTSchema 001 java-api](https://github.com/NeoTamia/NTSchema/blob/dev/specs/001-schema-model-validation/contracts/java-api.md);
nothing of them is redefined. Decisions: [research.md](../research.md). Categories, severities and messages:
[report.md](report.md).

## Types

The signatures use simple names. `NTConfig`, `NTConfigException`, `NTConfigWarning`, `Strictness` and the
new public types live in the package `re.neotamia.config`; `ValidationReport`, `Anomaly`, `Category` and
`Severity` come from NTSchema; `FileConfig` and `SerdeException` from night-config.

Two classes are named `Path`, so this contract tells them apart, as the contract of spec B does:

- `Path` is the JDK path of a file (`java.nio.file.Path`).
- `JsonPath` stands for NTSchema's `Path` (package `re.neotamia.schema.validate`), the JSONPath of an
  anomaly. It is a name of this contract only, not a class.

## NTConfig (additions and changed behaviour)

```java
public class NTConfig {
    // Validation without loading (FR-001)

    /**
     * Validates {@code path} against the current model {@code type}, in the strict mode of the instance,
     * without migrating, without filling any object the caller holds, without writing anything, and
     * without notifying the warning handler. Validating converts values all the same (the conversion
     * probes, and from phase 4 the evaluation of the read by night-config, research R8 and R9): the type
     * adapters, custom deserializers, default providers and custom checks of the model may run. When the
     * report holds no error, {@code deserializeFields} of the filled tree also runs into a scratch
     * instance NTConfig builds as {@code load(Path, Class)} builds its instance (the no-argument
     * constructor through {@code getDeclaredConstructor().newInstance()}, no {@code setAccessible}; never
     * an object of the caller, never a root type adapter), as a load would, so a conversion a load cannot
     * do (a custom read-skip predicate letting a null into a primitive) is in the report; building the
     * scratch never throws: for a model that cannot get one (no no-argument constructor, a constructor
     * that is not public or that throws), a {@code ntconfig:deserialization} warning says the conversion
     * was not checked, only when the report holds no error; a record root, which no load can fill, is a
     * {@code ntconfig:deserialization} error at {@code $} (research R11). When a type adapter registered
     * on this instance claims the model type, the evaluation of night-config is skipped for the root and,
     * if the model declares assertions or constraints, a {@code ntconfig:assertion} warning at {@code $}
     * says so (research R9).
     * The absent keys are filled in memory from the defaults of {@code type}, as {@code load(Path, Class)}
     * fills them, and reported as {@code ntconfig:default-filled} warnings (research R27).
     * @throws NTConfigException when the file does not exist or cannot be parsed, when the model fails
     *                           its first-use checks (an inconsistent constraint, a default that
     *                           violates it), or when {@code type} has no public no-argument constructor
     *                           and is not a {@code Saveable} root (use {@link #validate(Path, Object)}
     *                           then)
     */
    public <T> @NotNull ValidationReport validate(@NotNull Path path, @NotNull Class<T> type);

    /** Same, with the strict mode of this call. */
    public <T> @NotNull ValidationReport validate(@NotNull Path path, @NotNull Class<T> type,
                                                  @NotNull Strictness strictness);

    /**
     * Validates {@code path} against the model of {@code defaults}, as {@link #validate(Path, Class)},
     * with the absent keys filled from {@code defaults}, as {@code load(Path, T)} fills them; for a model
     * without a public no-argument constructor. {@code defaults} is rendered, never modified; the
     * validation may create instances of the model class through its no-argument constructor (the scratch
     * conversion of research R11).
     */
    public <T> @NotNull ValidationReport validate(@NotNull Path path, @NotNull T defaults);

    /** Same, with the strict mode of this call. */
    public <T> @NotNull ValidationReport validate(@NotNull Path path, @NotNull T defaults,
                                                  @NotNull Strictness strictness);

    // Order of the checks of every validate overload: a Saveable or SaveableCommented root first gives the
    // empty report (research R18), whatever its constructors; then a validate(Path, Class) of a class
    // without a public no-argument constructor throws NTConfigException; then the file is read.
}
```

Changed behaviour of the existing load methods (`load` with a `String`, a `Path` or a `FileConfig`, with an
instance or a class, with or without `Strictness`; `migrateAndLoad`; `loadAndUpdate`), for a model that is
not a `Saveable` or `SaveableCommented` root:

- **A missing file** (research R27): a plain `load` (every overload but `migrateAndLoad` and
  `loadAndUpdate`) of a path that does not exist throws `NTConfigException` naming the path and creates
  nothing (before C the default `FileConfig` builder created an empty file), after the first-use checks,
  so a refused model gives its first-use error first; `validate` does the same; the JSON module now
  registers the empty-tolerant JSON format (same writer), so an empty JSON file is valid too; an
  existing empty file loads with every default and one `ntconfig:default-filled` warning per filled key.
  `migrateAndLoad` and `loadAndUpdate` keep creating the file from the template, through the save (R23).
- **Absent keys** (research R27): a key of the model that the file lacks takes the value of the fill
  source of the call (`migrateAndLoad`, `loadAndUpdate`: the `currentTemplate` passed, as their Javadoc
  already says; `load(Path, T)`: the instance passed to this call; `load(Path, Class)`,
  `load(FileConfig, Class)`: the defaults of the class; for a key inside a list item, a map value or a null
  section, a fresh instance of its class), and gives one `ntconfig:default-filled` warning at its path, in
  normal and in strict mode. The version key is filled the same way on a migrating call (from the
  template); on a plain load it takes the version a legacy key variant of the file holds, moved to the
  right key and never reported, else `@ConfigVersion.defaultVersion()`, never the current version. Keys NTConfig never writes (skipped on save) are left to night-config and not
  reported. Before C, a plain `load` failed with "Missing configuration entry". A load modifies
  neither the file nor a `FileConfig` the caller gives. A key that has no default this way gives a
  `missing-key` error.
- The read tree (after the migrations of a migrating call, filled with the defaults) is validated before it is deserialized
  ([data-model.md](../data-model.md#pipeline-of-a-load)).
- A report with an error throws `NTConfigValidationException`: nothing is deserialized into the given
  instance, nothing is written (a migrating call does not rewrite the file).
- A report with warnings only: the load proceeds, and the warning handler receives one
  `NTConfigWarning` of kind `VALIDATION` holding them, with the file.
- Any exception of the deserialization of a tree the report accepted (a `SerdeException`, or a raw
  `RuntimeException` of night-config such as the `NullPointerException` of a null that reaches a primitive;
  caught with `catch (Exception)`, an `Error` propagates; a raw exception escapes only for a root field and is
  reported at `$`) throws
  `NTConfigValidationException` whose report holds the anomalies of that exception (one per violation of a
  `SerdeConstraintException` of night-config, with the category of its kind; else one `ntconfig:assertion`
  or `ntconfig:deserialization`, research R4). After a constraint error night-config restores an instance
  the caller gave (research R24); after another exception the instance may be partly filled.
- From phase 4, for a model whose fields carry assertions or night-config constraints, the read is also
  evaluated by night-config (every failed `@SerdeAssert`, every constraint violation, research R9) before
  the deserialization, and those anomalies are part of the report.
- The root key of the reference style of a root-key format (`RootKey.key()`: `$schema` for JSON and TOML,
  written `$schema` below) follows spec B: when the model does not declare
  it, the schema allows it, so it is never `unknown-key`, and it is not passed to the model; when the model
  declares it (a root field whose key is `$schema` in that format), it is a key of the model, validated
  like any other.
- The load no longer emits `UNKNOWN_KEYS`: the unknown keys of the file are `unknown-key` anomalies of the
  `VALIDATION` warning (normal mode) or of the exception (strict mode). The save still emits
  `UNKNOWN_KEYS` when it removes them, after a backup.
- `MigrationResult.unknownKeys()` lists the paths of the `unknown-key` anomalies of the load.
- The first use of a model on an instance (per format) generates its schema and checks the model; an
  inconsistent constraint (refused by night-config, or a pattern NTSchema cannot check), or a default value
  that violates its own constraint, throws `NTConfigException` naming the class, the field and the reason,
  before the file is read.

Changed behaviour of the save methods (`save` with a `String`, a `Path` or a `FileConfig`, with or without
`Strictness`, and the saves of `migrateAndLoad` and `loadAndUpdate`), from phase 4, for a model whose
fields carry assertions or night-config constraints: the write is evaluated first; an object that violates
them throws `NTConfigValidationException` (the target file, a report of every violation) and nothing is
written, no backup taken (FR-034, research R23). A save is also a first use of its class when no load came
before (research R15, R23): it can throw the first-use `NTConfigException` (an inconsistent declaration, a
constraint violated by a default NTConfig builds, a pattern NTSchema refuses) before anything is written.
- `registerTypeAdapter`, `setNamingStrategy` (both overloads), `clearNamingStrategy` and `registerFormat`
  (both overloads) drop the cached validation models of the instance.

## NTConfigValidationException (new)

```java
/**
 * A load or a validation refused a file, or a save refused the object to write: {@link #report()} holds
 * every anomaly, and {@link #operation()} tells which.
 */
public final class NTConfigValidationException extends NTConfigException {
    /** What was refused. */
    public enum Operation {
        /** A load or a validate refused the content of the file. */
        LOAD,
        /** A save refused the object to write; the file was not written. */
        SAVE
    }
    public NTConfigValidationException(@NotNull Path file, @NotNull ValidationReport report,
                                       @NotNull Operation operation);
    /** The refused file (LOAD), or the file the refused object was to be written to (SAVE). */
    public @NotNull Path file();
    /** The complete report; {@code isSuccess()} is false. */
    public @NotNull ValidationReport report();
    public @NotNull Operation operation();
    // getMessage(), LOAD: "<file> is not a valid configuration: <n> error(s)" + "\n" + report.format()
    // getMessage(), SAVE: "The object to save to <file> is not valid: <n> error(s); nothing was written"
    //                     + "\n" + report.format()
    // Not serializable (its report is not): serializing it throws NotSerializableException.
}
```

`NTConfigException` is unchanged (`public class`, public constructors `(String)` and `(String, Throwable)`).

## NTConfigCategories (new)

```java
/** The NTSchema categories NTConfig adds to the report. Codes and default severities are stable. */
public final class NTConfigCategories {
    public static final Category PRECISION_LOSS;   // "ntconfig:precision-loss", WARNING
    public static final Category ASSERTION;        // "ntconfig:assertion", ERROR
    public static final Category ADAPTER;          // "ntconfig:adapter", ERROR
    public static final Category DESERIALIZATION; // "ntconfig:deserialization", ERROR
    public static final Category DEFAULT_FILLED;  // "ntconfig:default-filled", WARNING (strict mode too)
    private NTConfigCategories() {}
}
```

## NTConfigWarning (changed, break)

```java
public record NTConfigWarning(
        @NotNull Path file,
        @NotNull Kind kind,
        @NotNull List<String> unknownKeys,
        @Nullable Path backupPath,
        boolean removing,
        @NotNull String message,
        @Nullable Throwable cause,
        @NotNull ValidationReport report) {            // new: empty unless kind is VALIDATION
    // canonical constructor: the parameter report is @Nullable, a null becomes ValidationReport.empty(),
    // so the component is never null

    public enum Kind {
        UNKNOWN_KEYS, UNREADABLE_FILE, MIGRATION_HOOK_FAILED,
        SCHEMA_REFERENCE_NOT_WRITTEN,                  // added by spec B (#59), unchanged by C
        /** The warnings of one successful load, in {@link #report()}. */
        VALIDATION
    }
}
```

A null `report` given to the canonical constructor becomes `ValidationReport.empty()`. The commit that adds
the component is marked `!` (0.x, constitution). A `switch` over `Kind` needs a `default` branch (Javadoc):
B adds `SCHEMA_REFERENCE_NOT_WRITTEN` (its own source break, with an empty `unknownKeys`) and C adds
`VALIDATION`; C's own code (`Warnings.logLines`, the default handler) switches with a `default` branch and
reads `unknownKeys` and `report` without assuming they are filled for a kind it does not know.

## `NTConfigWarningHandler.logging()` (changed behaviour)

A `VALIDATION` warning is logged as one record per anomaly of its report, at `WARNING`, on the
`System.Logger` `re.neotamia.config`: `<file>: <the line of format() of that anomaly, without its LF>`. The
other kinds are logged as today.

## `Strictness` (Javadoc only)

Strict mode now also makes `decimal-for-integer` and `ntconfig:precision-loss` errors, on a load as on
`validate`. Signatures unchanged.

## Changes to the API of spec B (from phase 4)

- `SchemaWarning.Reason` gains `CONSTRAINT_NOT_EXPORTED`: a field converted by a type adapter carries a
  night-config constraint that the schema does not express (research R26). Additive: a `switch` on the
  reason already needs a `default` branch (B contract).
- The schema of a field changes with its declarations (research R16, R25): exclusive bounds, an
  enumeration for allowed values, not nullable for `@SerdeAssert(NOT_NULL)`, a minimum of 1 for
  `@SerdeAssert(NOT_EMPTY)`. The signatures of B do not change.

## Compatibility

- Break: the new component of `NTConfigWarning` (its canonical constructor and its `equals`); allowed in
  0.x, marked `!`. The 7-argument constructor is gone, a source and binary break: a caller that builds an
  `NTConfigWarning` passes the report, or `null` for the empty one; a record pattern deconstructing the 7
  components no longer compiles; `equals` and `hashCode` include the report. The commit that made it
  (`feat(core)!: give the warnings a validation report`) carries no `BREAKING CHANGE:` footer, so the PR of
  phase 1 states the break in its body (release-please reads the `!`).
- Behaviour: a load fills the keys of the model absent from the file with their default value and warns,
  instead of failing with "Missing configuration entry"; a load fails on every error of the file, with all of them, instead of the first; an explicit
  null on a non-nullable field fails (spec SC-004); `UNKNOWN_KEYS` is no longer emitted by a load; a save
  of an object that violates its constraints or assertions throws `NTConfigValidationException` instead of
  the `SerdeException` of night-config.
- Break (phase 2, `feat(core)!: send the warnings of a load to the receiver as one report`, a commit with
  the `!` and no `BREAKING CHANGE:` footer, so the PR of phase 2 states it): a load no longer emits
  `UNKNOWN_KEYS`; its unknown keys are `unknown-key` anomalies of one `VALIDATION` warning, and a handler
  that reacted to `UNKNOWN_KEYS` on a load must read `VALIDATION`. The strict load into an instance no
  longer goes through a scratch instance.
- Behaviour (phase 2, stated only in the body of `feat(core)!: fill the absent keys with their default
  value and warn`): a plain load of an existing file that cannot be parsed throws an `NTConfigException`
  naming the file (the message `migrateAndLoad` already gave), where it threw the night-config
  `ParsingException`; the parsing error is its cause. A `Saveable` root keeps the old behaviour.
- Notation: the unknown-key paths use the notation of the paths of NTSchema on a load (the report) and on
  a save (`UNKNOWN_KEYS`, `UnknownKeyDetector`), one string per key: a key with a hyphen takes the
  brackets, `$['server-port']`, where a save wrote `$.server-port` before C (a decision of the parent,
  2027-01-01; 0.x).
- Additions: everything else, `NTConfigValidationException.Operation`, `NTConfigCategories.DEFAULT_FILLED`
  and the `validate(Path, T)` overloads included.

## Usage (non-normative)

```java
final NTConfig ntConfig = new NTConfig();
YamlModule.register(ntConfig);
ntConfig.setWarningHandler(warning -> myLogger.warn(warning.message()));

try {
    final MyConfig config = ntConfig.load(Path.of("config.yml"), MyConfig.class);
} catch (NTConfigValidationException e) {
    for (Anomaly anomaly : e.report().errors())
        myLogger.error(anomaly.path() + ": " + anomaly.message());
}

final ValidationReport report = ntConfig.validate(Path.of("config.yml"), MyConfig.class, Strictness.STRICT);
```
