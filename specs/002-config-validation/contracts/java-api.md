# Contract: Java API of the configuration validation

Public API added to or changed in `ntconfig-core`. The signatures are normative (names, types,
nullability); the bodies and every package-private class are not. Conventions of NTConfig hold: `@NotNull`
unless `@Nullable`, unmodifiable returned collections, Javadoc on every public member. The NTSchema types
(`ValidationReport`, `Anomaly`, `Category`, `Severity`, `Path`) are the ones of
[NTSchema 001 java-api](https://github.com/NeoTamia/NTSchema/blob/dev/specs/001-schema-model-validation/contracts/java-api.md);
nothing of them is redefined. Decisions: [research.md](../research.md). Categories, severities and messages:
[report.md](report.md).

## `re.neotamia.config.NTConfig` (additions and changed behaviour)

```java
public class NTConfig {
    // Validation without loading (FR-001)

    /**
     * Validates {@code path} against the current model {@code type}, in the strict mode of the instance,
     * without migrating, deserializing or writing anything, and without notifying the warning handler.
     *
     * @throws NTConfigException when the file does not exist or cannot be parsed, or when the model fails
     *                           its first-use checks (an inconsistent constraint, a default that
     *                           violates it)
     */
    public <T> @NotNull ValidationReport validate(@NotNull Path path, @NotNull Class<T> type);

    /** Same, with the strict mode of this call. */
    public <T> @NotNull ValidationReport validate(@NotNull Path path, @NotNull Class<T> type,
                                                  @NotNull Strictness strictness);
}
```

Changed behaviour of the existing load methods (`load` with a `String`, a `Path` or a `FileConfig`, with an
instance or a class, with or without `Strictness`; `migrateAndLoad`; `loadAndUpdate`), for a model that is
not a `Saveable` or `SaveableCommented` root:

- The read tree (after the migrations of a migrating call) is validated before it is deserialized
  ([data-model.md](../data-model.md#pipeline-of-a-load)).
- A report with an error throws `NTConfigValidationException`: nothing is deserialized into the given
  instance, nothing is written (a migrating call does not rewrite the file).
- A report with warnings only: the load proceeds, and the warning handler receives one
  `NTConfigWarning` of kind `VALIDATION` holding them, with the file.
- A `SerdeException` of the deserialization of a tree the report accepted throws
  `NTConfigValidationException` whose report holds one more anomaly (`ntconfig:assertion` or
  `ntconfig:deserialization`, research R4); the instance may then be partly filled.
- The load no longer emits `UNKNOWN_KEYS`: the unknown keys of the file are `unknown-key` anomalies of the
  `VALIDATION` warning (normal mode) or of the exception (strict mode). The save still emits
  `UNKNOWN_KEYS` when it removes them, after a backup.
- `MigrationResult.unknownKeys()` lists the paths of the `unknown-key` anomalies of the load.
- The first use of a model on an instance (per format) generates its schema and checks the model; an
  inconsistent constraint, or a default value that violates its own constraint, throws `NTConfigException`
  naming the class, the field and the reason, before the file is read.
- `registerTypeAdapter`, `setNamingStrategy` (both overloads), `clearNamingStrategy` and `registerFormat`
  (both overloads) drop the cached validation models of the instance.

## `re.neotamia.config.NTConfigValidationException` (new)

```java
/** A load or a validation refused a file: {@link #report()} holds every anomaly. */
public final class NTConfigValidationException extends NTConfigException {
    public NTConfigValidationException(@NotNull java.nio.file.Path file, @NotNull ValidationReport report);
    /** The refused file. */
    public @NotNull java.nio.file.Path file();
    /** The complete report; {@code isSuccess()} is false. */
    public @NotNull ValidationReport report();
    // getMessage(): "<file> is not a valid configuration: <n> error(s)" + "\n" + report.format()
}
```

`NTConfigException` is unchanged (`public class`, public constructors `(String)` and `(String, Throwable)`).

## `re.neotamia.config.NTConfigCategories` (new)

```java
/** The NTSchema categories NTConfig adds to the report. Codes and default severities are stable. */
public final class NTConfigCategories {
    public static final Category PRECISION_LOSS;   // "ntconfig:precision-loss", WARNING
    public static final Category ASSERTION;        // "ntconfig:assertion", ERROR
    public static final Category ADAPTER;          // "ntconfig:adapter", ERROR
    public static final Category DESERIALIZATION; // "ntconfig:deserialization", ERROR
    private NTConfigCategories() {}
}
```

## `re.neotamia.config.NTConfigWarning` (changed, break)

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

    public enum Kind {
        UNKNOWN_KEYS, UNREADABLE_FILE, MIGRATION_HOOK_FAILED,
        /** The warnings of one successful load, in {@link #report()}. */
        VALIDATION
    }
}
```

A null `report` given to the canonical constructor becomes `ValidationReport.empty()`. The commit that adds
the component is marked `!` (0.x, constitution). A `switch` over `Kind` needs a `default` branch (Javadoc).

## `NTConfigWarningHandler.logging()` (changed behaviour)

A `VALIDATION` warning is logged as one record per anomaly of its report, at `WARNING`, on the
`System.Logger` `re.neotamia.config`: `<file>: <the line of format() of that anomaly, without its LF>`. The
other kinds are logged as today.

## `Strictness` (Javadoc only)

Strict mode now also makes `decimal-for-integer` and `ntconfig:precision-loss` errors, on a load as on
`validate`. Signatures unchanged.

## Compatibility

- Break: the new component of `NTConfigWarning` (its canonical constructor and its `equals`); allowed in
  0.x, marked `!`.
- Behaviour: a load fails on every error of the file, with all of them, instead of the first; an explicit
  null on a non-nullable field fails (spec SC-004); `UNKNOWN_KEYS` is no longer emitted by a load.
- Additions: everything else.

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
