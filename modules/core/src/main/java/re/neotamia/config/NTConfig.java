package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.config.annotation.ConfigHeader;
import re.neotamia.config.migration.hook.MigrationHook;
import re.neotamia.config.migration.core.ConfigMigrationManager;
import re.neotamia.config.migration.core.ConfigTreeMerger;
import re.neotamia.config.migration.core.MergeStrategy;
import re.neotamia.config.migration.step.IConfigMigrationStep;
import re.neotamia.config.migration.version.MigrationVersion;
import re.neotamia.config.migration.version.VersionUtils;
import re.neotamia.config.registry.FormatRegistry;
import re.neotamia.config.schema.GeneratedSchema;
import re.neotamia.config.schema.SchemaReference;
import re.neotamia.config.schema.SchemaReferenceStyle;
import re.neotamia.config.saveable.Saveable;
import re.neotamia.config.saveable.SaveableCommented;
import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.file.FileConfig;
import re.neotamia.nightconfig.core.file.FormatDetector;
import re.neotamia.nightconfig.core.io.ParsingException;
import re.neotamia.nightconfig.core.io.WritingException;
import re.neotamia.nightconfig.core.io.WritingMode;
import re.neotamia.nightconfig.core.serde.*;
import re.neotamia.schema.SchemaDocument;
import re.neotamia.schema.validate.Anomaly;
import re.neotamia.schema.validate.Severity;
import re.neotamia.schema.validate.ValidationReport;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Main entry point for reading, writing, and migrating configuration files.
 */
public class NTConfig {
    private static final String UNKNOWN_KEYS_BACKUP_SUFFIX = "unknown-keys";
    private static final String UNREADABLE_BACKUP_SUFFIX = "unreadable";

    private final FormatRegistry formatRegistry = new FormatRegistry();
    private final List<TypeAdapter<?, ?>> typeAdapters = new CopyOnWriteArrayList<>();
    private final SerdeContexts serdeContexts;
    private final ConfigTreeMerger configTreeMerger = new ConfigTreeMerger();
    private ConfigMigrationManager migrationManager = new ConfigMigrationManager();
    private volatile @NotNull NamingStrategy namingStrategy = NamingStrategy.KEBAB_CASE;
    /** The naming strategies set per format type, in the order they were set. */
    private volatile @NotNull Map<Class<?>, NamingStrategy> formatNamingStrategies = Map.of();
    /** The schema reference style of each format class (research R14), replaced whole on each change. */
    private volatile @NotNull Map<Class<?>, SchemaReferenceStyle> formatReferenceStyles = Map.of();
    /** The schema reference of each model class, with its default instance, replaced whole on each change. */
    private volatile @NotNull Map<Class<?>, SchemaReferenceSetting> schemaReferences = Map.of();
    /** Whether a Saveable class owns a root key, decided once from its default instance (research R16). */
    private final Map<List<Object>, Boolean> saveableRootKeys = new ConcurrentHashMap<>();
    /** The Saveable classes with no default instance to decide their root keys from. */
    private final Set<Class<?>> noDefaultInstance = ConcurrentHashMap.newKeySet();
    private volatile NTConfigWarningHandler warningHandler = NTConfigWarningHandler.logging();
    /** The validation models of this instance, dropped when the state the generation reads changes (spec 002, R14). */
    private final ValidationModels validationModels = new ValidationModels(this);
    /** The validation of the read trees of this instance (spec 002, research R2). */
    private final ConfigValidation validation = new ConfigValidation(this);
    private volatile boolean strictMode;

    /**
     * Constructs an NTConfig instance with standard object serializer and deserializer.
     * <p>
     * Each naming strategy in use gets its own serializer and deserializer, so that a naming
     * strategy can be set per format, see {@link #setNamingStrategy(Class, NamingStrategy)}.
     */
    public NTConfig() {
        this(ObjectSerializer.builder(), ObjectDeserializer.builder());
    }

    /**
     * Constructs an NTConfig instance using the provided builders to create
     * the object serializer and deserializer.
     * <p>
     * The builders are kept: each naming strategy in use gets its own serializer and deserializer,
     * built from them with that strategy, so that a naming strategy can be set per format, see
     * {@link #setNamingStrategy(Class, NamingStrategy)}. The naming strategy set on the builders is
     * replaced. Do not change the builders once they are given to NTConfig.
     *
     * @param objectSerializerBuilder   the builder for the object serializer; must not be null
     * @param objectDeserializerBuilder the builder for the object deserializer; must not be null
     */
    public NTConfig(@NotNull ObjectSerializerBuilder objectSerializerBuilder, @NotNull ObjectDeserializerBuilder objectDeserializerBuilder) {
        this(new SerdeContexts.Derived(
                Objects.requireNonNull(objectSerializerBuilder, "objectSerializerBuilder"),
                Objects.requireNonNull(objectDeserializerBuilder, "objectDeserializerBuilder")));
    }

    /**
     * Constructs an NTConfig instance with the specified object serializer and deserializer.
     * <p>
     * They are used as they are for every file, with the default naming strategy, which NTConfig
     * sets on them (see {@link #setNamingStrategy(NamingStrategy)}): an instance cannot be copied
     * with another strategy, so a naming strategy per format that differs from the default is
     * refused. Use {@link #NTConfig(ObjectSerializerBuilder, ObjectDeserializerBuilder)} for that.
     *
     * @param objectSerializer   the object serializer to use; must not be null
     * @param objectDeserializer the object deserializer to use; must not be null
     */
    public NTConfig(@NotNull ObjectSerializer objectSerializer, @NotNull ObjectDeserializer objectDeserializer) {
        this(new SerdeContext(objectSerializer, objectDeserializer));
    }

    /**
     * Constructs an NTConfig instance with the specified SerdeContext.
     * <p>
     * The context is used as it is for every file, with the default naming strategy, which NTConfig
     * sets on it (see {@link #setNamingStrategy(NamingStrategy)}): a context cannot be copied with
     * another strategy, so a naming strategy per format that differs from the default is refused.
     * Use {@link #NTConfig(ObjectSerializerBuilder, ObjectDeserializerBuilder)} for that.
     *
     * @param serdeContext the serde context to use; must not be null
     */
    public NTConfig(@NotNull SerdeContext serdeContext) {
        this(new SerdeContexts.Fixed(Objects.requireNonNull(serdeContext, "serdeContext")));
    }

    private NTConfig(@NotNull SerdeContexts serdeContexts) {
        this.serdeContexts = serdeContexts;
        serdeContexts.defaultNamingStrategyChanged(this.namingStrategy);
    }

    /**
     * The naming strategy and the conversion context of one operation, resolved once from the
     * format of the file, so that the whole operation converts the same way.
     *
     * @param namingStrategy the effective naming strategy
     * @param serdeContext   the context that converts with it
     */
    private record Conversion(@NotNull NamingStrategy namingStrategy, @NotNull SerdeContext serdeContext) {}

    private @NotNull Conversion conversion(@Nullable ConfigFormat<?> format) {
        final NamingStrategy strategy = getNamingStrategy(format);
        return new Conversion(strategy, serdeContexts.contextFor(strategy));
    }

    /**
     * Serializes the provided configuration object and saves it to a file at the specified path.
     * This method creates a file configuration for the given path, serializes the fields of
     * the provided configuration object into it, and then saves the configuration to the file,
     * atomically, as {@link #save(Path, Object)} does.
     *
     * @param <T>    the type of the configuration object
     * @param path   the path to the configuration file; must not be null
     * @param config the configuration object to serialize and save; must not be null
     * @return the file configuration used for saving; never null
     * @throws RuntimeException if any errors occur during the serialization or saving process
     */
    public <T> @NotNull FileConfig save(@NotNull String path, @NotNull T config) throws RuntimeException {
        return save(Path.of(path), config);
    }

    /**
     * Serializes the provided configuration object and saves it to a file at the specified path.
     * This method creates a file configuration for the given path, serializes the fields of
     * the provided configuration object into it, and then saves the configuration to the file.
     * <p>
     * When the file already exists, its unknown keys are reported and dropped (see
     * {@link #setWarningHandler(NTConfigWarningHandler)}) and its user comments are carried over to
     * the written file.
     * <p>
     * The file is replaced atomically, with {@code WritingMode.REPLACE_ATOMIC}: the content is
     * written to a temporary file next to it, which is then renamed over it, so a crash never leaves
     * a truncated file. The replaced file keeps its POSIX permissions, a read-only file is refused,
     * and a symbolic link is followed: the file it points to is replaced and the link is kept. The
     * returned configuration writes the same way on later saves.
     *
     * @param <T>    the type of the configuration object
     * @param path   the path to the configuration file; must not be null
     * @param config the configuration object to serialize and save; must not be null
     * @return the file configuration used for saving; never null
     * @throws NTConfigException if the file cannot be written, a read-only file or a cycle of
     *                           symbolic links for instance: the cause tells why
     * @throws RuntimeException  if any other error occurs during the serialization or saving process
     */
    public <T> @NotNull FileConfig save(@NotNull Path path, @NotNull T config) throws RuntimeException {
        return save(path, config, Strictness.DEFAULT);
    }

    /**
     * Serializes the provided configuration object and saves it to a file at the specified path, as
     * {@link #save(Path, Object)} does, with the strict mode chosen for this call.
     *
     * @param <T>        the type of the configuration object
     * @param path       the path to the configuration file; must not be null
     * @param config     the configuration object to serialize and save; must not be null
     * @param strictness the strict mode of this call, not null; {@link Strictness#DEFAULT} uses
     *                   the one of the instance, see {@link #setStrictMode(boolean)}
     * @return the file configuration used for saving; never null
     * @throws NTConfigException in strict mode, when the file has unknown keys or cannot be parsed;
     *                           or if the file cannot be written
     * @throws RuntimeException  if any other error occurs during the serialization or saving process
     */
    public <T> @NotNull FileConfig save(@NotNull Path path, @NotNull T config, @NotNull Strictness strictness) throws RuntimeException {
        return save(path, config, null, null, isStrict(strictness), null).fileConfig();
    }

    /**
     * Serializes the provided configuration object and saves it to the specified file configuration.
     * This method serializes the fields of the given configuration object into the provided
     * file configuration and then saves the configuration to the file.
     * <p>
     * When the target file already exists, its unknown keys are reported and dropped (see
     * {@link #setWarningHandler(NTConfigWarningHandler)}) and its user comments are carried over to
     * the written file. The keys the caller put in memory on {@code fileConfig} that the model does
     * not know are unknown keys too: they are reported and removed the same way, and strict mode
     * refuses them.
     * <p>
     * The file is written with the settings of {@code fileConfig}, its {@code WritingMode} included:
     * unlike {@link #save(Path, Object)}, this method does not make the write atomic. Build the
     * configuration with {@code writingMode(WritingMode.REPLACE_ATOMIC)} for that: it then writes
     * with the same guarantees.
     *
     * @param <T>        the type of the configuration object
     * @param fileConfig the file configuration to save to; must not be null
     * @param config     the configuration object to serialize and save; must not be null
     * @return the provided file configuration after saving; never null
     * @throws NTConfigException if the file cannot be written: the cause tells why
     * @throws RuntimeException  if any other error occurs during the serialization or saving process
     */
    public <T> @NotNull FileConfig save(@NotNull FileConfig fileConfig, @NotNull T config) throws RuntimeException {
        return save(fileConfig, config, Strictness.DEFAULT);
    }

    /**
     * Serializes the provided configuration object and saves it to the specified file configuration,
     * as {@link #save(FileConfig, Object)} does, with the strict mode chosen for this call.
     *
     * @param <T>        the type of the configuration object
     * @param fileConfig the file configuration to save to; must not be null
     * @param config     the configuration object to serialize and save; must not be null
     * @param strictness the strict mode of this call, not null; {@link Strictness#DEFAULT} uses
     *                   the one of the instance, see {@link #setStrictMode(boolean)}
     * @return the provided file configuration after saving; never null
     * @throws NTConfigException in strict mode, when the file has unknown keys or cannot be parsed;
     *                           or if the file cannot be written
     * @throws RuntimeException  if any other error occurs during the serialization or saving process
     */
    public <T> @NotNull FileConfig save(@NotNull FileConfig fileConfig, @NotNull T config, @NotNull Strictness strictness)
            throws RuntimeException {
        return save(fileConfig, config, null, null, isStrict(strictness), conversion(fileConfig.configFormat())).fileConfig();
    }

    private <T> @NotNull SaveOutcome save(@NotNull Path path, @NotNull T config, @Nullable Config existingTree,
                                          @Nullable Path existingBackup, boolean strict, @Nullable Conversion conversion)
            throws RuntimeException {
        final FileConfig fileConfig = FileConfig.builder(path)
                .sync()
                .writingMode(WritingMode.REPLACE_ATOMIC)
                .build();
        try {
            final Conversion resolved = conversion != null ? conversion : conversion(fileConfig.configFormat());
            return save(fileConfig, config, existingTree, existingBackup, strict, resolved);
        } catch (RuntimeException e) {
            // On success the caller owns the configuration and closes it.
            fileConfig.close();
            throw e;
        }
    }

    /**
     * Writes {@code config} to {@code fileConfig} in six steps: read the existing file, render the
     * model in memory, detect the unknown keys (and apply the strict mode), back the file up, report
     * the keys being removed, then copy the rendered tree into {@code fileConfig} and write it.
     * <p>
     * Nothing touches {@code fileConfig} before the strict check, so a rejected write leaves the
     * caller's configuration untouched.
     *
     * @param fileConfig     the file configuration to write to
     * @param config         the configuration object to serialize
     * @param existingTree   the tree to compare with, typically the file content already loaded and
     *                       migrated; when null the file on disk is read, when the file does not
     *                       exist no comparison happens
     * @param existingBackup a backup that already covers this write, if any
     * @param strict         whether unknown keys and an unreadable file make the save fail
     * @param conversion     the naming strategy and the context of the format of the file
     * @param <T>            the configuration type
     * @return the written file configuration, the unknown keys and the backup covering them
     */
    private <T> @NotNull SaveOutcome save(@NotNull FileConfig fileConfig, @NotNull T config, @Nullable Config existingTree,
                                          @Nullable Path existingBackup, boolean strict, @NotNull Conversion conversion)
            throws RuntimeException {
        Path path = fileConfig.getNioPath();
        FileConfig parsedFile = null;
        Config fileTree = existingTree;
        RuntimeException parseError = null;
        if (fileTree == null && Files.exists(path)) {
            try {
                parsedFile = FileConfig.builder(path, fileConfig.configFormat()).sync().build();
                parsedFile.load();
                fileTree = parsedFile;
            } catch (RuntimeException e) {
                parseError = e;
                if (parsedFile != null) {
                    parsedFile.close();
                    parsedFile = null;
                }
            }
        }

        try {
            final SchemaReferenceSetting referenceSetting = schemaReferences.get(config.getClass());
            final SchemaReferenceStyle style = getSchemaReferenceStyle(fileConfig.configFormat());
            final Config rendered = renderModel(config, conversion);
            final String reservedKey = reservedRootKey(fileConfig.configFormat(), config, conversion, rendered, null);
            if (style instanceof SchemaReferenceStyle.RootKey rootKey && reservedKey == null && referenceSetting != null)
                throw new NTConfigException("Cannot save " + config.getClass().getName() + " to " + path + " with a schema reference: the model"
                        + " declares the root key \"" + rootKey.key() + "\" that the format uses for the reference, so it owns that key."
                        + " Nothing was written.");
            final UnknownKeys found = findUnknownKeys(fileTree, fileConfig, rendered, config, conversion.namingStrategy(), reservedKey);
            final List<String> unknownKeys = found.all();
            final boolean unreadable = fileTree == null && parseError != null;
            if (strict && !unknownKeys.isEmpty()) throw new NTConfigException(strictUnknownKeysMessage(path, unknownKeys));
            if (strict && unreadable) throw new NTConfigException(strictUnreadableMessage(path, parseError));

            Path backupPath = existingBackup;
            if (unreadable) {
                if (backupPath == null) backupPath = backup(path, UNREADABLE_BACKUP_SUFFIX, "the file overwritten by this save cannot be parsed");
                warn(new NTConfigWarning(path, NTConfigWarning.Kind.UNREADABLE_FILE, List.of(), backupPath, true,
                        describeUnreadableFile(path, parseError, backupPath), parseError, ValidationReport.empty()));
            }
            if (!unknownKeys.isEmpty()) {
                // Only a file that loses keys is backed up: keys set in memory only were never in it.
                final boolean fileLosesKeys = !found.inFile().isEmpty();
                if (fileLosesKeys && backupPath == null) backupPath = backup(path, UNKNOWN_KEYS_BACKUP_SUFFIX, "removing unknown keys");
                // Reported before the write: the keys are announced, with their backup, before they
                // leave the file.
                warn(new NTConfigWarning(path, NTConfigWarning.Kind.UNKNOWN_KEYS, unknownKeys, fileLosesKeys ? backupPath : null,
                        fileLosesKeys, describeUnknownKeys(path, found.inFile(), found.inMemoryOnly(), backupPath), null,
                        ValidationReport.empty()));
            }
            // The comments the model gives its top-level keys, before the comments of the file replace them.
            final Map<String, String> modelComments = topLevelComments(rendered);
            if (fileTree != null) copyUserComments(fileTree, rendered);
            final String reference = referenceSetting == null ? null : referenceSetting.resolve();
            if (style instanceof SchemaReferenceStyle.RootKey) {
                if (reservedKey != null) {
                    final List<String> keyPath = Collections.singletonList(reservedKey);
                    final Object inMemory = fileConfig != fileTree && fileConfig.contains(keyPath) ? fileConfig.getRaw(keyPath) : NO_ROOT_VALUE;
                    final SchemaReferences.NotWritten notWritten = SchemaReferences.spliceRootKey(rendered, reservedKey, reference, fileTree,
                            inMemory == NO_ROOT_VALUE ? null : inMemory, inMemory != NO_ROOT_VALUE);
                    if (notWritten != null)
                        warn(new NTConfigWarning(path, NTConfigWarning.Kind.SCHEMA_REFERENCE_NOT_WRITTEN, List.of(), null, false,
                                "The schema reference " + bracketPath(reservedKey) + " set in memory for "
                                        + path + " (" + notWritten.inMemory() + ") is not written: the file holds another one ("
                                        + notWritten.written() + "), which the save keeps.", null, ValidationReport.empty()));
                }
            } else {
                SchemaReferences.splice(rendered, style, reference, fileTree, declaredHeader(config), modelComments);
            }

            fileConfig.setSerdeContext(conversion.serdeContext());
            writeTree(rendered, fileConfig, reservedKey);
            try {
                fileConfig.save();
            } catch (WritingException e) {
                throw new NTConfigException("Failed to write " + path, e);
            }
            return new SaveOutcome(fileConfig, unknownKeys, backupPath);
        } finally {
            if (parsedFile != null) parsedFile.close();
        }
    }

    /**
     * Collects the unknown keys a save drops: the keys of the file, and the keys that the caller put
     * in memory on the target configuration, that the model does not know. A path found on both
     * sides counts as a key of the file.
     *
     * @param fileTree the tree read from the existing file, may be null
     * @param target   the configuration about to be written, with what the caller put in it
     * @param rendered the tree rendered from the model
     * @param config   the configuration object
     * @param namingStrategy the naming strategy of the file
     * @return the unknown key paths of the file and of the memory only
     */
    private @NotNull UnknownKeys findUnknownKeys(@Nullable Config fileTree, @NotNull Config target, @NotNull Config rendered,
                                                 @NotNull Object config, @NotNull NamingStrategy namingStrategy, @Nullable String reservedKey) {
        final List<String> inFile = fileTree != null
                ? UnknownKeyDetector.findUnknownPaths(fileTree, rendered, ignoredKeys(config, namingStrategy, fileTree, reservedKey), config,
                        namingStrategy, this::hasTypeAdapter)
                : List.of();
        final Set<String> inMemoryOnly = new LinkedHashSet<>();
        if (target != fileTree && !target.isEmpty())
            inMemoryOnly.addAll(UnknownKeyDetector.findUnknownPaths(target, rendered, ignoredKeys(config, namingStrategy, target, reservedKey), config,
                    namingStrategy, this::hasTypeAdapter));
        inFile.forEach(inMemoryOnly::remove);
        return new UnknownKeys(List.copyOf(inFile), List.copyOf(inMemoryOnly));
    }

    /**
     * The unknown keys of a save.
     *
     * @param inFile       the keys the file holds, which the write removes from it
     * @param inMemoryOnly the keys only the caller's configuration holds in memory, which are not
     *                     written
     */
    private record UnknownKeys(@NotNull List<String> inFile, @NotNull List<String> inMemoryOnly) {
        @NotNull List<String> all() {
            final List<String> all = new ArrayList<>(inFile);
            all.addAll(inMemoryOnly);
            return List.copyOf(all);
        }
    }

    /**
     * Generates the schema of {@code type} for the files of {@code format}, from {@code defaults}: the
     * shapes come from the declared Java types, the keys, the defaults and the comments from the tree a
     * save renders for {@code defaults} with the naming strategy of {@code format}. A schema describes
     * the files of the format it is generated for (research R18 of spec 001).
     *
     * @param <T>      the model type
     * @param type     the model class
     * @param defaults the default instance
     * @param format   the format of the files the schema describes
     * @return the generated schema
     * @throws NTConfigException when the rendering of {@code defaults} fails, as a save would, or when the
     *                           version of {@code defaults} is invalid or negative. The version of the
     *                           schema is the one of {@code defaults}: generate it with the default instance
     *                           given to {@link #setSchemaReference(Class, Object, SchemaReference)}, so that
     *                           the file it writes is the one the reference names
     */
    public <T> @NotNull GeneratedSchema generateSchema(@NotNull Class<T> type, @NotNull T defaults, @NotNull ConfigFormat<?> format) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(defaults, "defaults");
        Objects.requireNonNull(format, "format");
        final Conversion conversion = conversion(format);
        // The root key of a reference is allowed at the root, unless the model declares it (research R16).
        // Rendered once: the ownership of a root key and the generation read the same tree.
        final Config rendered = renderModel(defaults, conversion);
        final String reservedKey = reservedRootKey(format, defaults, conversion, rendered, defaults);
        return new SchemaGenerator(conversion.namingStrategy(), model -> renderModel(model, conversion), this::hasTypeAdapter, reservedKey)
                .generate(type, defaults, rendered);
    }

    /**
     * Generates the schema of {@code type} for the files of {@code format}, as
     * {@link #generateSchema(Class, Object, ConfigFormat)} does, with a default instance built through
     * the public no-argument constructor of {@code type}.
     *
     * @param <T>    the model type
     * @param type   the model class
     * @param format the format of the files the schema describes
     * @return the generated schema
     * @throws NTConfigException when {@code type} has no public no-argument constructor, or when the
     *                           rendering of the default instance fails
     */
    public <T> @NotNull GeneratedSchema generateSchema(@NotNull Class<T> type, @NotNull ConfigFormat<?> format) {
        Objects.requireNonNull(type, "type");
        final Object defaults = tryNewInstance(type);
        if (defaults == null)
            throw new NTConfigException("Cannot build a default instance of " + type.getName()
                    + ": it has no public no-argument constructor. Pass one to generateSchema(Class, Object, ConfigFormat).");
        return generateSchema(type, type.cast(defaults), format);
    }

    /**
     * The schema of the validation of {@code type} (research R15 of spec 002): the schema of
     * {@link #generateSchema(Class, Object, ConfigFormat)}, except that a default instance whose render fails
     * (a write assertion, a value night-config refuses) never refuses the model: the generation then runs as
     * for an occurrence with no rendered value, with no {@code default} metadata. The version of the model is
     * not read: it only names the schema files, so a version that names no schema ({@code "1.0"}) is never
     * refused here, only by {@link #generateSchema(Class, Object, ConfigFormat)} and the schema references.
     *
     * <p>
     * Never called for a {@code Saveable} or {@code SaveableCommented} root, which is not validated: the
     * reserved root key decided here from a render that failed follows the declared fields, as for any model
     * that is not a {@code Saveable}.
     *
     * @param type     the model class, not a {@code Saveable} root
     * @param defaults the default instance
     * @param format   the format of the files
     * @return the schema document
     */
    @NotNull SchemaDocument validationSchema(@NotNull Class<?> type, @NotNull Object defaults, @NotNull ConfigFormat<?> format) {
        final Conversion conversion = conversion(format);
        Config rendered;
        try {
            rendered = renderModel(defaults, conversion);
        } catch (NTConfigException e) {
            rendered = CommentedConfig.inMemory();
        }
        final String reservedKey = reservedRootKey(format, defaults, conversion, rendered, defaults);
        // Without a version: it names the schema files, never what the validation checks.
        return new SchemaGenerator(conversion.namingStrategy(), model -> renderModel(model, conversion), this::hasTypeAdapter, reservedKey)
                .permissiveOnRead().document(type, defaults, rendered);
    }

    /**
     * The walker of the read trees of a format (research R7 of spec 002), with its naming strategy and the
     * type adapters of this instance.
     *
     * @param format the format of the file
     * @return the walker
     */
    @NotNull ModelValueWalker walker(@NotNull ConfigFormat<?> format) {
        return new ModelValueWalker(getNamingStrategy(format), this::hasTypeAdapter);
    }

    /**
     * The validation models of this instance.
     *
     * @return the cache
     */
    @NotNull ValidationModels validationModels() {
        return validationModels;
    }

    /**
     * The validation of the read trees of this instance, for its timing hook in tests.
     *
     * @return the validation
     */
    @NotNull ConfigValidation configValidation() {
        return validation;
    }

    /**
     * The version a schema of {@code defaults} names: the version of the default instance, as the file
     * name and the reference write it (leading zeros kept).
     *
     * @param defaults the default instance
     * @return the version, null for a model without a version field
     * @throws NTConfigException when the version is neither an integer nor {@code major.minor.patch}, or
     *                           is negative, naming the model class
     */
    static @Nullable MigrationVersion schemaVersion(@NotNull Object defaults) {
        final MigrationVersion version;
        try {
            version = VersionUtils.extractVersion(defaults);
        } catch (IllegalArgumentException e) {
            throw new NTConfigException("The version of " + defaults.getClass().getName() + " cannot name a schema: " + e.getMessage(), e);
        }
        if (version != null && version.getVersion().startsWith("-"))
            throw new NTConfigException("The version of " + defaults.getClass().getName() + " cannot name a schema: it is negative ("
                    + version.getVersion() + ")");
        return version;
    }

    /** The JSONPath of a root key in the bracket notation ({@code $['$schema']}). */
    private static @NotNull String bracketPath(@NotNull String key) {
        return "$['" + key.replace("\\", "\\\\").replace("'", "\\'") + "']";
    }

    /** The value of a root key the target does not hold. */
    private static final Object NO_ROOT_VALUE = new Object();

    /**
     * The root key the save and the load reserve for the schema reference (research R16): the key of the
     * root-key style of the format, unless the model declares it; null for another style.
     *
     * @param format   the format of the file
     * @param model    the model saved, loaded or described
     * @param rendered the render of {@code model}, when the caller has it
     * @param defaults the default instance to decide from, or null for the one of the reference setting,
     *                 else one built through the public no-argument constructor
     */
    private @Nullable String reservedRootKey(@NotNull ConfigFormat<?> format, @NotNull Object model, @NotNull Conversion conversion,
                                             @Nullable Config rendered, @Nullable Object defaults) {
        if (!(getSchemaReferenceStyle(format) instanceof SchemaReferenceStyle.RootKey rootKey)) return null;
        return declaresRootKey(format, model, conversion, rootKey.key(), rendered, defaults) ? null : rootKey.key();
    }

    /**
     * Whether a model declares a root key: a root field serde does not ignore has that key in the format,
     * or, for a {@code Saveable}, the save of its default instance writes it (the default instance given,
     * else the one given to {@link #setSchemaReference(Class, Object, SchemaReference)}, else one built
     * through the public no-argument constructor, else the current object). For a {@code Saveable}, the
     * answer from a default instance is kept per class, format and key, until its reference changes.
     */
    private boolean declaresRootKey(@NotNull ConfigFormat<?> format, @NotNull Object model, @NotNull Conversion conversion, @NotNull String key,
                                    @Nullable Config rendered, @Nullable Object defaults) {
        if (model instanceof Saveable || model instanceof SaveableCommented) {
            final List<String> keyPath = Collections.singletonList(key);
            if (defaults != null) return (defaults == model && rendered != null ? rendered : renderModel(defaults, conversion)).contains(keyPath);
            final Class<?> type = model.getClass();
            final List<Object> cacheKey = List.of(type, format.getClass(), key);
            final Boolean known = saveableRootKeys.get(cacheKey);
            if (known != null) return known;
            final SchemaReferenceSetting setting = schemaReferences.get(type);
            final Object instance = setting != null ? setting.defaults() : noDefaultInstance.contains(type) ? null : tryNewInstance(type);
            if (instance == null) {
                // Without a default instance the current save decides, each time, from its own render.
                noDefaultInstance.add(type);
                return (rendered != null ? rendered : renderModel(model, conversion)).contains(keyPath);
            }
            final boolean declares = renderModel(instance, conversion).contains(keyPath);
            saveableRootKeys.put(cacheKey, declares);
            return declares;
        }
        for (Class<?> owner = model.getClass(); owner != null && owner != Object.class; owner = owner.getSuperclass()) {
            for (final Field field : owner.getDeclaredFields()) {
                if (!ConfigKeys.isIgnoredBySerde(field) && key.equals(ConfigKeys.keyOf(field, conversion.namingStrategy()))) return true;
            }
        }
        return false;
    }

    /** Forgets what was decided from the default instance of a Saveable, whose reference changes. */
    private void forgetRootKeyOwnership(@NotNull Class<?> type) {
        saveableRootKeys.keySet().removeIf(cacheKey -> cacheKey.getFirst() == type);
        noDefaultInstance.remove(type);
    }

    /** The root keys the unknown-key detection never reports: the version keys, and the reserved key. */
    private static @NotNull Set<String> ignoredKeys(@NotNull Object config, @NotNull NamingStrategy namingStrategy, @NotNull Config tree,
                                                    @Nullable String reservedKey) {
        final Set<String> keys = versionKeys(config, namingStrategy, tree);
        if (reservedKey == null) return keys;
        final Set<String> all = new LinkedHashSet<>(keys);
        all.add(reservedKey);
        return all;
    }

    /** The comments of the top-level keys of a rendered tree. */
    private static @NotNull Map<String, String> topLevelComments(@NotNull Config rendered) {
        final Map<String, String> comments = new LinkedHashMap<>();
        if (rendered instanceof UnmodifiableCommentedConfig commented) {
            for (final UnmodifiableCommentedConfig.Entry entry : commented.entrySet())
                if (entry.getComment() != null) comments.put(entry.getKey(), entry.getComment());
        }
        return comments;
    }

    /** The header the model declares ({@code @ConfigHeader}), or null. */
    private static @Nullable String declaredHeader(@NotNull Object config) {
        final ConfigHeader header = config.getClass().getAnnotation(ConfigHeader.class);
        return header == null || header.value().isEmpty() ? null : header.value();
    }

    /**
     * Renders the model in memory, so that the comparison, the strict check and the backup happen
     * before anything is written. A {@link Saveable} fills that in-memory tree too: it never sees a
     * file configuration, so it cannot write the file behind NTConfig's back.
     *
     * @param config     the configuration object to render
     * @param conversion the naming strategy and the context of the format of the file
     * @param <T>        the configuration type
     * @return the rendered tree, in memory
     */
    private <T> @NotNull Config renderModel(@NotNull T config, @NotNull Conversion conversion) {
        final CommentedConfig rendered = CommentedConfig.inMemory();
        writeModel(rendered, config, conversion);

        final ConfigHeader header = config.getClass().getAnnotation(ConfigHeader.class);
        if (header != null && !header.value().isEmpty()) rendered.setHeaderComment(header.value());
        return rendered;
    }

    /**
     * Copies the rendered tree into the target configuration, comments included. The comments the
     * target held are dropped first: they come from an earlier load or save, and the rendered tree
     * already carries the comments of the file as it is now. The top level keys of the target that
     * the model does not produce are removed, whether they came from the file or were set in memory
     * by the caller (they were reported as unknown keys), and the values of the rendered tree replace
     * the sections and the lists wholesale, so the unknown keys they contain disappear with them.
     *
     * @param source the rendered tree
     * @param target the configuration to write
     */
    private static void writeTree(@NotNull Config source, @NotNull Config target, @Nullable String firstKey) {
        if (target instanceof CommentedConfig commentedTarget) {
            // The rendered tree already holds the comments of the file and of the model: what the
            // target kept from an earlier load or save is stale, a comment the user deleted since
            // would come back.
            commentedTarget.removeHeaderComment();
            commentedTarget.clearComments();
            final CommentLayout layout = commentedTarget.getCommentLayout();
            if (layout != null) layout.clear();
        }
        final List<String> targetKeys = new ArrayList<>();
        for (UnmodifiableConfig.Entry entry : target.entrySet()) targetKeys.add(entry.getKey());
        // The root key of a reference stays first in a loaded target, whose keys keep their place when set
        // again: when it is new there or not first, the entries are set again in the rendered order.
        final boolean reorder = firstKey != null && source.contains(Collections.singletonList(firstKey)) && !targetKeys.isEmpty()
                && !firstKey.equals(targetKeys.getFirst());
        for (String key : targetKeys) {
            final List<String> keyPath = Collections.singletonList(key);
            if (reorder || !source.contains(keyPath)) target.remove(keyPath);
        }
        for (UnmodifiableConfig.Entry entry : source.entrySet()) {
            target.set(Collections.singletonList(entry.getKey()), entry.getRawValue());
        }
        if (source instanceof UnmodifiableCommentedConfig commentedSource && target instanceof CommentedConfig commentedTarget)
            UserComments.copyTopLevel(commentedSource, commentedTarget);
    }

    private static void copyUserComments(@NotNull Config fileTree, @NotNull Config rendered) {
        if (fileTree instanceof UnmodifiableCommentedConfig commentedFileTree && rendered instanceof CommentedConfig commentedRendered)
            UserComments.copy(commentedFileTree, commentedRendered);
    }

    /**
     * Backs the file up before a write removes content from it. The backup is made even when the
     * backup manager is disabled: it is the only copy left of the removed content.
     *
     * @param path   the file to back up
     * @param suffix the suffix of the backup name
     * @param reason why the backup is made, for the error message
     * @return the backup, or null if the file does not exist
     */
    private @Nullable Path backup(@NotNull Path path, @NotNull String suffix, @NotNull String reason) {
        try {
            return migrationManager.getBackupManager().createSafetyBackup(path, suffix);
        } catch (IOException e) {
            throw new NTConfigException("Failed to back up " + path + " before " + reason, e);
        }
    }

    /**
     * Writes the model into the in-memory destination tree. {@link SaveableCommented} and
     * {@link Saveable} objects fill it themselves, everything else is serialized field by field.
     *
     * @param destination the in-memory tree to fill
     * @param config      the configuration object to render
     * @param conversion  the naming strategy and the context of the format of the file
     * @param <T>         the configuration type
     * @throws NTConfigException if the serialization fails
     */
    private <T> void writeModel(@NotNull CommentedConfig destination, @NotNull T config, @NotNull Conversion conversion)
            throws NTConfigException {
        destination.setSerdeContext(conversion.serdeContext());
        if (config instanceof SaveableCommented saveableCommented) {
            saveableCommented.save(destination);
            return;
        }
        if (config instanceof Saveable saveable) {
            saveable.save(destination);
            return;
        }
        try {
            conversion.serdeContext().getSerializer().serializeFields(config, destination);
        } catch (SerdeException e) {
            throw new NTConfigException(SerdeErrorFormatter.buildSerdeMessage("serialize", config.getClass().getName(), e), e);
        }
    }

    /**
     * Loads and deserializes a configuration file into the provided instance.
     * This method loads the configuration from the specified file path and
     * deserializes the loaded data into the fields of the given instance.
     *
     * @param <T>      the type of the configuration object
     * @param path     the path to the configuration file; must not be null
     * @param instance the instance to populate with the deserialized configuration data; must not be null
     * @return the provided instance populated with the deserialized configuration data; never null
     * @throws RuntimeException if any errors occur during the deserialization process
     */
    public <T> @Nullable T load(@NotNull String path, @NotNull T instance) throws RuntimeException {
        return load(Path.of(path), instance);
    }

    /**
     * Loads and deserializes a configuration file into the provided instance.
     * This method loads the configuration from the specified file path and
     * deserializes the loaded data into the fields of the given instance.
     * <p>
     * The file is validated against the schema of the model before anything is deserialized (spec 002):
     * a report with an error throws an {@link NTConfigValidationException} holding every anomaly, and
     * nothing is deserialized. The warnings of the report (the keys the model does not know, which the next
     * save removes after a backup, and the implicit conversions) reach the warning handler once, as one
     * {@code VALIDATION} warning; the file is left as it is. In strict mode the unknown keys are errors. A
     * {@link Saveable} or {@link SaveableCommented} model is not validated: its unknown keys are reported
     * by the next save.
     * <p>
     * A key of the model that the file lacks takes its default value (the value of the instance given, or
     * the defaults of the class), in memory only, and is reported as one {@code ntconfig:default-filled}
     * warning; a file of a path that does not exist is refused with an {@link NTConfigException}, never
     * created, and an existing file that cannot be parsed too.
     *
     * @param <T>      the type of the configuration object
     * @param path     the path to the configuration file; must not be null
     * @param instance the instance to populate with the deserialized configuration data; must not be null
     * @return the provided instance populated with the deserialized configuration data; never null
     * @throws RuntimeException if any errors occur during the deserialization process
     */
    public <T> @Nullable T load(@NotNull Path path, @NotNull T instance) throws RuntimeException {
        return load(path, instance, Strictness.DEFAULT);
    }

    /**
     * Loads and deserializes a configuration file into the provided instance, as
     * {@link #load(Path, Object)} does, with the strict mode chosen for this call.
     * <p>
     * The file is validated before anything is deserialized, so a load the validation refuses leaves
     * {@code instance} as it was, in every mode. When night-config refuses a tree the validation accepted
     * (an {@link NTConfigValidationException} from its deserialization), the instance may be partly filled.
     *
     * @param <T>        the type of the configuration object
     * @param path       the path to the configuration file; must not be null
     * @param instance   the instance to populate with the deserialized configuration data; must not
     *                   be null
     * @param strictness the strict mode of this call, not null; {@link Strictness#DEFAULT} uses
     *                   the one of the instance, see {@link #setStrictMode(boolean)}
     * @return the provided instance populated with the deserialized configuration data
     * @throws NTConfigValidationException when the report of the file holds an error (in strict mode, an
     *                                     unknown key), the instance then left as it was; or when
     *                                     night-config refuses the validated tree, the instance then
     *                                     possibly partly filled
     * @throws RuntimeException  if any errors occur during the deserialization process
     */
    public <T> @Nullable T load(@NotNull Path path, @NotNull T instance, @NotNull Strictness strictness) throws RuntimeException {
        final boolean strict = isStrict(strictness);
        if (detectsOnLoad(instance)) requireFile(path, instance.getClass(), instance);
        try (FileConfig fileConfig = openFile(path, detectsOnLoad(instance))) {
            final Conversion conversion = conversion(fileConfig.configFormat());
            if (!detectsOnLoad(instance)) {
                fileConfig.load();
                loadFromConfig(fileConfig, instance, conversion);
                return instance;
            }
            readFile(fileConfig);
            // Validated before anything is deserialized: a refused load leaves the instance as it was. The
            // absent keys keep the values of the instance (research R27 of spec 002).
            final ConfigValidation.Outcome outcome = validation.check(path, fileConfig, instance.getClass(), fileConfig.configFormat(),
                    DefaultFiller.Source.instance(instance), instance, strict, false);
            validation.deserialize(path, outcome, instance, conversion.serdeContext());
            warnValidation(path, outcome.report(), false);
            return instance;
        }
    }

    /**
     * Validates {@code path} against the current model {@code type}, in the strict mode of the instance,
     * without migrating, without filling any object the caller holds, without writing anything, and without
     * notifying the warning handler (spec 002). The absent keys are filled in memory from the defaults of
     * {@code type}, as {@link #load(Path, Class)} fills them, and reported as {@code ntconfig:default-filled}
     * warnings.
     * <p>
     * Validating converts values all the same: the type adapters, custom deserializers, default providers and
     * custom checks of the model may run. When the report holds no error, the filled tree is also deserialized
     * into a scratch instance NTConfig builds as {@link #load(Path, Class)} builds its instance (the
     * no-argument constructor, never opened with {@code setAccessible}), so a conversion a load cannot do is in
     * the report; a model that cannot get one gets a {@code ntconfig:deserialization} warning at {@code $}
     * saying its conversion was not checked. A record root, which no load can fill, is a
     * {@code ntconfig:deserialization} error at {@code $}. A {@link Saveable} or {@link SaveableCommented}
     * root is not validated: its report is empty.
     *
     * @param <T>  the model type
     * @param path the file to validate
     * @param type the model class
     * @return the report of the file
     * @throws NTConfigException when the file does not exist or cannot be parsed, when the model fails its
     *                           first-use checks, or when {@code type} has no public no-argument constructor
     *                           and is not a {@code Saveable} root (use {@link #validate(Path, Object)} then)
     */
    public <T> @NotNull ValidationReport validate(@NotNull Path path, @NotNull Class<T> type) {
        return validate(path, type, Strictness.DEFAULT);
    }

    /**
     * Validates {@code path} against the current model {@code type}, as {@link #validate(Path, Class)} does,
     * with the strict mode of this call.
     *
     * @param <T>        the model type
     * @param path       the file to validate
     * @param type       the model class
     * @param strictness the strict mode of this call; {@link Strictness#DEFAULT} uses the one of the instance
     * @return the report of the file
     * @throws NTConfigException as {@link #validate(Path, Class)}
     */
    public <T> @NotNull ValidationReport validate(@NotNull Path path, @NotNull Class<T> type, @NotNull Strictness strictness) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(type, "type");
        final boolean strict = isStrict(strictness);
        if (Saveable.class.isAssignableFrom(type) || SaveableCommented.class.isAssignableFrom(type)) return ValidationReport.empty();
        if (!ValidationModels.hasPublicNoArgumentConstructor(type))
            throw new NTConfigException("Cannot validate " + path + " against " + type.getName() + ": it has no public no-argument constructor"
                    + " to take the defaults from. Use validate(Path, T) with an instance of the model.");
        final Object defaults = tryNewInstance(type);
        if (defaults == null)
            throw new NTConfigException("Cannot validate " + path + " against " + type.getName() + ": its public no-argument constructor"
                    + " fails. Use validate(Path, T) with an instance of the model.");
        return validateFile(path, type, defaults, DefaultFiller.Source.defaultsOf(defaults), strict);
    }

    /**
     * Validates {@code path} against the model of {@code defaults}, as {@link #validate(Path, Class)} does,
     * with the absent keys filled from {@code defaults}, as {@link #load(Path, Object)} fills them; for a model
     * without a public no-argument constructor. {@code defaults} is read, never modified; the validation may
     * create instances of the model class through its no-argument constructor (the scratch conversion).
     *
     * @param <T>      the model type
     * @param path     the file to validate
     * @param defaults an instance of the model, the source of the absent keys
     * @return the report of the file
     * @throws NTConfigException when the file does not exist or cannot be parsed, or when the model fails its
     *                           first-use checks
     */
    public <T> @NotNull ValidationReport validate(@NotNull Path path, @NotNull T defaults) {
        return validate(path, defaults, Strictness.DEFAULT);
    }

    /**
     * Validates {@code path} against the model of {@code defaults}, as {@link #validate(Path, Object)} does,
     * with the strict mode of this call.
     *
     * @param <T>        the model type
     * @param path       the file to validate
     * @param defaults   an instance of the model, the source of the absent keys
     * @param strictness the strict mode of this call; {@link Strictness#DEFAULT} uses the one of the instance
     * @return the report of the file
     * @throws NTConfigException as {@link #validate(Path, Object)}
     */
    public <T> @NotNull ValidationReport validate(@NotNull Path path, @NotNull T defaults, @NotNull Strictness strictness) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(defaults, "defaults");
        final boolean strict = isStrict(strictness);
        if (!detectsOnLoad(defaults)) return ValidationReport.empty();
        return validateFile(path, defaults.getClass(), defaults, DefaultFiller.Source.instance(defaults), strict);
    }

    /**
     * The steps of every {@code validate}: the first use of the model, the existence of the file, the fill and
     * the validation, then the record rule or the scratch conversion (research R11 of spec 002).
     */
    private @NotNull ValidationReport validateFile(@NotNull Path path, @NotNull Class<?> type, @NotNull Object instance,
                                                   @NotNull DefaultFiller.Source source, boolean strict) {
        requireFile(path, type, instance);
        try (FileConfig fileConfig = openFile(path, true)) {
            final Conversion conversion = conversion(fileConfig.configFormat());
            readFile(fileConfig);
            final ConfigValidation.Outcome outcome = validation.validate(fileConfig, type, fileConfig.configFormat(), source, instance, strict, false);
            final List<Anomaly> anomalies = new ArrayList<>(outcome.report().anomalies());
            if (type.isRecord() && !outcome.validation().plan().walker().members(type).isEmpty()) {
                anomalies.add(Anomaly.builder(re.neotamia.schema.validate.Path.root(), NTConfigCategories.DESERIALIZATION)
                        .expected("a class with a no-argument constructor").found("<record>")
                        .message("No load can fill a record root (" + type.getName() + "); use a class with a no-argument constructor.").build());
                return ValidationReport.of(anomalies);
            }
            if (!outcome.report().isSuccess()) return outcome.report();
            final Object scratch;
            try {
                scratch = type.getDeclaredConstructor().newInstance();
            } catch (Exception | LinkageError e) {
                anomalies.add(Anomaly.builder(re.neotamia.schema.validate.Path.root(), NTConfigCategories.DESERIALIZATION).severity(Severity.WARNING)
                        .expected("conversion checked").found("<not checked>")
                        .message("The conversion of " + type.getName() + " is not checked: NTConfig cannot build a scratch instance of it ("
                                + (e instanceof java.lang.reflect.InvocationTargetException invocation && invocation.getCause() != null
                                        ? invocation.getCause() : e) + ").").build());
                return ValidationReport.of(anomalies);
            }
            try {
                validation.deserialize(path, outcome, scratch, conversion.serdeContext());
            } catch (NTConfigValidationException e) {
                return e.report();
            }
            return outcome.report();
        }
    }

    /**
     * The checks a plain load makes before it reads a file (research R15, R27 of spec 002): the first use of
     * the model, so that a refused model gives its own error first, then the existence of the file, which a
     * plain load never creates.
     *
     * @param path     the file
     * @param model    the model class, not a {@code Saveable} root
     * @param instance the instance of the call, or the one the load builds
     * @throws NTConfigException when the file does not exist
     */
    private void requireFile(@NotNull Path path, @NotNull Class<?> model, @NotNull Object instance) {
        final ConfigFormat<?> format = FormatDetector.detect(path);
        if (format != null) validationModels.get(model, format, instance);
        if (!Files.exists(path)) throw missingFile(path, null);
    }

    private static @NotNull NTConfigException missingFile(@NotNull Path path, @Nullable Throwable cause) {
        return new NTConfigException("The configuration file " + path + " does not exist: a load never creates it. Create it, or use"
                + " migrateAndLoad, which writes the template when the file is missing.", cause);
    }

    /**
     * The file configuration of a plain load or a {@code validate}. A validated one never creates a missing
     * file, even one deleted after the existence check ({@link #requireFile(Path, Class, Object)}): its read
     * then fails, see {@link #readFile(FileConfig)}. A {@code Saveable} root keeps the default of night-config.
     *
     * @param path      the file
     * @param validated whether the model is validated (not a {@code Saveable} root)
     * @return the file configuration, not read yet
     */
    static @NotNull FileConfig openFile(@NotNull Path path, boolean validated) {
        final var builder = FileConfig.builder(path).sync();
        if (validated) builder.onFileNotFound(re.neotamia.nightconfig.core.file.FileNotFoundAction.THROW_ERROR);
        return builder.build();
    }

    /**
     * Reads a file to load; a file that cannot be parsed is refused with an {@link NTConfigException}
     * naming it, and nothing is written.
     *
     * @param fileConfig the file configuration to read
     */
    static void readFile(@NotNull FileConfig fileConfig) {
        try {
            fileConfig.load();
        } catch (ParsingException e) {
            throw new NTConfigException(unparseableOnLoadMessage(fileConfig.getNioPath(), e), e);
        } catch (RuntimeException e) {
            // The file was deleted between the existence check and the read: it is not created.
            if (!Files.exists(fileConfig.getNioPath())) throw missingFile(fileConfig.getNioPath(), e);
            throw e;
        }
    }

    /**
     * Loads and deserializes a configuration file into an instance of the specified class type.
     * This method creates a new instance of the given class, loads the configuration from the
     * provided file path, and deserializes the loaded data into the instance fields.
     * <p>
     * The file is validated against the schema of the model before anything is deserialized (spec 002):
     * a report with an error throws an {@link NTConfigValidationException} holding every anomaly, and
     * nothing is deserialized. The warnings of the report (the keys the model does not know, which the next
     * save removes after a backup, and the implicit conversions) reach the warning handler once, as one
     * {@code VALIDATION} warning; the file is left as it is. In strict mode the unknown keys are errors. A
     * {@link Saveable} or {@link SaveableCommented} model is not validated: its unknown keys are reported
     * by the next save.
     * <p>
     * A key of the model that the file lacks takes its default value (the value of the instance given, or
     * the defaults of the class), in memory only, and is reported as one {@code ntconfig:default-filled}
     * warning; a file of a path that does not exist is refused with an {@link NTConfigException}, never
     * created, and an existing file that cannot be parsed too.
     *
     * @param <T>   the type of the configuration object
     * @param path  the path to the configuration file; must not be null
     * @param clazz the class of the type that the configuration will be deserialized into; must not be null
     * @return an instance of the specified class populated with the deserialized configuration data; never null
     * @throws RuntimeException if the instance of the class cannot be created, or any errors occur during the deserialization process
     */
    public <T> @NotNull T load(@NotNull Path path, @NotNull Class<T> clazz) throws RuntimeException {
        return load(path, clazz, Strictness.DEFAULT);
    }

    /**
     * Loads and deserializes a configuration file into an instance of the specified class type, as
     * {@link #load(Path, Class)} does, with the strict mode chosen for this call.
     *
     * @param <T>        the type of the configuration object
     * @param path       the path to the configuration file; must not be null
     * @param clazz      the class of the type that the configuration will be deserialized into
     * @param strictness the strict mode of this call, not null; {@link Strictness#DEFAULT} uses
     *                   the one of the instance, see {@link #setStrictMode(boolean)}
     * @return an instance of the specified class populated with the deserialized configuration data
     * @throws NTConfigValidationException when the report of the file holds an error (in strict mode, an
     *                                     unknown key)
     * @throws RuntimeException  if the instance of the class cannot be created, or any errors occur
     *                           during the deserialization process
     */
    public <T> @NotNull T load(@NotNull Path path, @NotNull Class<T> clazz, @NotNull Strictness strictness) throws RuntimeException {
        // A Saveable root is told by its class, so its constructor runs once, in load(FileConfig, Class).
        final boolean validated = !Saveable.class.isAssignableFrom(clazz) && !SaveableCommented.class.isAssignableFrom(clazz);
        if (validated && !Files.exists(path)) requireFile(path, clazz, instantiate(clazz));
        try (FileConfig fileConfig = openFile(path, validated)) {
            return load(fileConfig, clazz, strictness);
        }
    }

    /**
     * Loads and deserializes a configuration file into an instance of the specified class type.
     * This method creates a new instance of the given class, loads the configuration from the
     * provided file configuration, and deserializes the loaded data into the instance fields.
     * <p>
     * The file is validated against the schema of the model before anything is deserialized (spec 002):
     * a report with an error throws an {@link NTConfigValidationException} holding every anomaly, and
     * nothing is deserialized. The warnings of the report (the keys the model does not know, which the next
     * save removes after a backup, and the implicit conversions) reach the warning handler once, as one
     * {@code VALIDATION} warning; the file is left as it is. In strict mode the unknown keys are errors. A
     * {@link Saveable} or {@link SaveableCommented} model is not validated: its unknown keys are reported
     * by the next save.
     * <p>
     * A key of the model that the file lacks takes its default value (the value of the instance given, or
     * the defaults of the class), in memory only, and is reported as one {@code ntconfig:default-filled}
     * warning; a file of a path that does not exist is refused with an {@link NTConfigException}, never
     * created, and an existing file that cannot be parsed too.
     *
     * @param <T>        the type of the configuration object
     * @param fileConfig the file configuration to load; must not be null
     * @param clazz      the class of the type that the configuration will be deserialized into; must not be null
     * @return an instance of the specified class populated with the deserialized configuration data; never null
     * @throws RuntimeException if the instance of the class cannot be created, or any errors occur during the deserialization process
     */
    public <T> @NotNull T load(@NotNull FileConfig fileConfig, @NotNull Class<T> clazz) throws RuntimeException {
        return load(fileConfig, clazz, Strictness.DEFAULT);
    }

    /**
     * Loads and deserializes a configuration file into an instance of the specified class type, as
     * {@link #load(FileConfig, Class)} does, with the strict mode chosen for this call.
     *
     * @param <T>        the type of the configuration object
     * @param fileConfig the file configuration to load; must not be null
     * @param clazz      the class of the type that the configuration will be deserialized into
     * @param strictness the strict mode of this call, not null; {@link Strictness#DEFAULT} uses
     *                   the one of the instance, see {@link #setStrictMode(boolean)}
     * @return an instance of the specified class populated with the deserialized configuration data
     * @throws NTConfigValidationException when the report of the file holds an error (in strict mode, an
     *                                     unknown key)
     * @throws RuntimeException  if the instance of the class cannot be created, or any errors occur
     *                           during the deserialization process
     */
    public <T> @NotNull T load(@NotNull FileConfig fileConfig, @NotNull Class<T> clazz, @NotNull Strictness strictness)
            throws RuntimeException {
        final boolean strict = isStrict(strictness);
        final T instance = instantiate(clazz);
        final Conversion conversion = conversion(fileConfig.configFormat());
        if (!detectsOnLoad(instance)) {
            fileConfig.load();
            loadFromConfig(fileConfig, instance, conversion);
            return instance;
        }
        // The first use of the model comes before the file is read (research R15 of spec 002).
        validationModels.get(clazz, fileConfig.configFormat(), instance);
        readFile(fileConfig);
        final ConfigValidation.Outcome outcome = validation.check(fileConfig.getNioPath(), fileConfig, clazz, fileConfig.configFormat(),
                DefaultFiller.Source.defaultsOf(instance), instance, strict, false);
        validation.deserialize(fileConfig.getNioPath(), outcome, instance, conversion.serdeContext());
        warnValidation(fileConfig.getNioPath(), outcome.report(), false);
        return instance;
    }

    /**
     * Creates the instance {@code load(Path, Class)} fills, through the no-argument constructor.
     *
     * @param clazz the model class
     * @return the new instance
     */
    private static <T> @NotNull T instantiate(@NotNull Class<T> clazz) {
        try {
            return clazz.getDeclaredConstructor().newInstance();
        } catch (Exception e) {
            throw new RuntimeException("Failed to create instance of class: " + clazz.getName(), e);
        }
    }

    /**
     * Loads configuration data from the specified {@link FileConfig} into the given instance.
     * The method determines the appropriate loading mechanism based on the type of the instance provided.
     *
     * @param fileConfig the configuration file object from which data will be loaded; must not be null
     * @param instance   the instance into which the configuration data will be loaded; must not be null
     * @param conversion the naming strategy and the context of the format of the file
     * @param <T>        the type of the instance object
     */
    private <T> void loadFromConfig(@NotNull FileConfig fileConfig, @NotNull T instance, @NotNull Conversion conversion)
            throws NTConfigException {
        fileConfig.setSerdeContext(conversion.serdeContext());
        if (instance instanceof SaveableCommented saveableCommented)
            saveableCommented.load(commentedView(fileConfig, conversion));
        else if (instance instanceof Saveable saveable)
            saveable.load(fileConfig.unmodifiable());
        else {
            try {
                conversion.serdeContext().getDeserializer().deserializeFields(fileConfig, instance);
            } catch (SerdeException e) {
                throw new NTConfigException(SerdeErrorFormatter.buildSerdeMessage("deserialize", instance.getClass().getName(), e), e);
            }
        }
    }

    /**
     * Returns a read-only commented view of a loaded tree for a {@link SaveableCommented}. A format
     * without comments is copied into a commented tree that carries the serde context.
     *
     * @param config     the loaded tree, with the serde context attached
     * @param conversion the naming strategy and the context of the format of the file
     * @return a read-only view of the tree
     */
    private static @NotNull UnmodifiableCommentedConfig commentedView(@NotNull Config config, @NotNull Conversion conversion) {
        if (config instanceof CommentedConfig commentedConfig) return commentedConfig.unmodifiable();
        final CommentedConfig copy = CommentedConfig.copy(config);
        copy.setSerdeContext(conversion.serdeContext());
        return copy.unmodifiable();
    }

    /**
     * Registers a type adapter for serialization and deserialization.
     * This method allows the specifying of custom behavior for handling specific data types
     * during the serialization and deserialization process.
     * <p>
     * Register the adapters here rather than on the {@link SerdeContext} or the serializer builders:
     * the unknown key detection only knows the adapters registered through this method. For a type
     * that the render omits (a skipped field, an emptied list), it derives the keys from the fields
     * of the type, unless an adapter registered here writes that type. The adapter applies to every
     * format, whatever its naming strategy. Register the adapters before the instance is used.
     *
     * @param <T>     the type of the object to serialize/deserialize
     * @param <R>     the type of the serialized form
     * @param adapter the type adapter to register; must not be null
     */
    public <T, R> void registerTypeAdapter(@NotNull TypeAdapter<T, R> adapter) {
        this.serdeContexts.registerTypeAdapter(adapter);
        this.typeAdapters.add(adapter);
        validationModels.clear();
    }

    /**
     * Returns whether a type adapter registered with {@link #registerTypeAdapter(TypeAdapter)} writes
     * a type: the keys of its value are the ones the adapter writes, not those of its fields. The
     * unknown key detection does not derive the keys of such a type from its fields, and
     * {@code ConfigMigrationHelpers.renameKeys} takes this method as predicate to leave its values
     * untouched.
     *
     * @param type the declared type
     * @return true if an adapter handles the type
     */
    public boolean hasTypeAdapter(@NotNull Type type) {
        return typeAdapterFor(type) != null;
    }

    /**
     * The first type adapter registered with {@link #registerTypeAdapter(TypeAdapter)} that handles a type,
     * to name it in a report (spec 002).
     *
     * @param type the declared type
     * @return the adapter, or null when none handles the type
     */
    @Nullable TypeAdapter<?, ?> typeAdapterFor(@NotNull Type type) {
        for (TypeAdapter<?, ?> adapter : typeAdapters) {
            if (adapter.canHandle(type)) return adapter;
        }
        return null;
    }

    /**
     * Returns the SerdeContext of the default naming strategy, see {@link #getNamingStrategy()}.
     * <p>
     * The SerdeContext of the format of the file is automatically attached to configs during
     * save/load operations, enabling typed operations like {@code config.setTyped()} and
     * {@code config.getTyped()}.
     *
     * @return the SerdeContext; never null
     */
    public @NotNull SerdeContext getSerdeContext() {
        return serdeContexts.contextFor(namingStrategy);
    }

    /**
     * Returns the SerdeContext used for the files of a format: the one of its effective naming
     * strategy, see {@link #getNamingStrategy(ConfigFormat)}.
     *
     * @param format the format, or null for the default naming strategy
     * @return the SerdeContext; never null
     */
    public @NotNull SerdeContext getSerdeContext(@Nullable ConfigFormat<?> format) {
        return conversion(format).serdeContext();
    }

    /**
     * Registers a configuration format with its associated file extensions. A schema reference style
     * already registered for its class (see {@link #registerFormat(ConfigFormat, SchemaReferenceStyle, String...)})
     * is kept; otherwise its files carry no reference ({@link SchemaReferenceStyle#none()}).
     *
     * @param form       The configuration format to register; must not be null.
     * @param extensions The file extensions associated with the format; at least one must be provided.
     * @throws IllegalArgumentException If no extensions are provided.
     */
    public synchronized void registerFormat(@NotNull ConfigFormat<?> form, @NotNull String... extensions) throws IllegalArgumentException {
        Objects.requireNonNull(form, "form");
        if (extensions.length == 0) throw new IllegalArgumentException("At least one extension must be provided");
        formatRegistry.register(form, extensions);
        validationModels.clear();
    }

    /**
     * Registers a configuration format with its file extensions and the way a schema reference is written
     * in its files (research R14 of spec 001). The style is kept per format class (an anonymous class, as
     * night-config gives its JSON instances, counts as its superclass, unless that is {@code Object}), and
     * found for the subclasses too: a format registered again with a style replaces it.
     *
     * @param format     the configuration format to register; must not be null
     * @param style      how its files carry a schema reference; {@link SchemaReferenceStyle#none()} for none
     * @param extensions the file extensions associated with the format; at least one must be provided
     * @throws IllegalArgumentException if no extensions are provided
     */
    public synchronized void registerFormat(@NotNull ConfigFormat<?> format, @NotNull SchemaReferenceStyle style, @NotNull String... extensions)
            throws IllegalArgumentException {
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(style, "style");
        if (extensions.length == 0) throw new IllegalArgumentException("At least one extension must be provided");
        formatRegistry.register(format, extensions);
        final Map<Class<?>, SchemaReferenceStyle> updated = new LinkedHashMap<>(formatReferenceStyles);
        updated.put(styleClass(format), style);
        this.formatReferenceStyles = Collections.unmodifiableMap(updated);
        validationModels.clear();
    }

    /**
     * Returns how the files of a format carry a schema reference: the style registered for the class of
     * {@code format}.
     *
     * @param format the format
     * @return the style registered for the class of the format, or for its nearest superclass;
     *         {@link SchemaReferenceStyle#none()} when there is none
     */
    public @NotNull SchemaReferenceStyle getSchemaReferenceStyle(@NotNull ConfigFormat<?> format) {
        Objects.requireNonNull(format, "format");
        final Map<Class<?>, SchemaReferenceStyle> styles = formatReferenceStyles;
        if (styles.isEmpty()) return SchemaReferenceStyle.none();
        // The class, then its superclasses, never Object: a style is always registered under a class.
        for (Class<?> type = format.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            final SchemaReferenceStyle style = styles.get(type);
            if (style != null) return style;
        }
        return SchemaReferenceStyle.none();
    }

    /**
     * The class a style is registered under: the class of the format, or the superclass of an anonymous
     * one (night-config's JSON instances), but never {@code Object}: an anonymous class that implements
     * {@code ConfigFormat} directly keeps its own class.
     */
    private static @NotNull Class<?> styleClass(@NotNull ConfigFormat<?> format) {
        Class<?> type = format.getClass();
        while (type.isAnonymousClass() && type.getSuperclass() != null && type.getSuperclass() != Object.class) type = type.getSuperclass();
        return type;
    }

    /**
     * Enables ({@code reference} not null) or disables (null) the schema reference a save writes into the
     * files of a model (spec 001, FR-021). The version the reference names is the current version of the
     * model, read once here from a default instance built through the public no-argument constructor of
     * {@code type} (research R19).
     *
     * @param <T>       the model type
     * @param type      the model class
     * @param reference where the schemas of the model are published, or null to disable
     * @throws NTConfigException with a non-null reference, when {@code type} has no public no-argument
     *                           constructor (use {@link #setSchemaReference(Class, Object, SchemaReference)}), or
     *                           when the version of the model is invalid or negative (the key of a root-key
     *                           style the model declares is checked by the save, for the format of the file)
     */
    public <T> void setSchemaReference(@NotNull Class<T> type, @Nullable SchemaReference reference) {
        Objects.requireNonNull(type, "type");
        if (reference == null) {
            removeSchemaReference(type);
            return;
        }
        final Object defaults = tryNewInstance(type);
        if (defaults == null)
            throw new NTConfigException("Cannot build a default instance of " + type.getName() + ": it has no public no-argument constructor. "
                    + "Use setSchemaReference(Class, Object, SchemaReference) with a default instance.");
        setSchemaReference(type, type.cast(defaults), reference);
    }

    /**
     * Enables ({@code reference} not null) or disables (null) the schema reference of a model, as
     * {@link #setSchemaReference(Class, SchemaReference)} does, with the default instance given, for a model
     * without a public no-argument constructor. The reference applies to the saves of objects whose class
     * is exactly {@code type}. Its version is read once, here, from {@code defaults}: a later change of the
     * version field of that object is not followed. Generate the published schema with the same default
     * instance, so that the reference names the file {@code writeTo} writes.
     *
     * @param <T>       the model type
     * @param type      the model class
     * @param defaults  the default instance, whose version the reference names; an instance of {@code type}
     * @param reference where the schemas of the model are published, or null to disable (which
     *                  {@link #setSchemaReference(Class, SchemaReference)} does without a default instance)
     * @throws IllegalArgumentException when {@code defaults} is not an instance of {@code type}
     * @throws NTConfigException        with a non-null reference, when the version of the model is invalid or
     *                                  negative
     */
    public synchronized <T> void setSchemaReference(@NotNull Class<T> type, @NotNull T defaults, @Nullable SchemaReference reference) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(defaults, "defaults");
        if (!type.isInstance(defaults))
            throw new IllegalArgumentException("The default instance is a " + defaults.getClass().getName() + ", not a " + type.getName());
        if (reference == null) {
            removeSchemaReference(type);
            return;
        }
        final Map<Class<?>, SchemaReferenceSetting> updated = new LinkedHashMap<>(schemaReferences);
        // The current version of the model, read once: every file a release writes names its schema (R19).
        updated.put(type, new SchemaReferenceSetting(reference, defaults, schemaVersion(defaults)));
        this.schemaReferences = Collections.unmodifiableMap(updated);
        // After the new setting is published, so that a concurrent save cannot cache the old answer.
        forgetRootKeyOwnership(type);
    }

    private synchronized void removeSchemaReference(@NotNull Class<?> type) {
        final Map<Class<?>, SchemaReferenceSetting> updated = new LinkedHashMap<>(schemaReferences);
        updated.remove(type);
        this.schemaReferences = Collections.unmodifiableMap(updated);
        forgetRootKeyOwnership(type);
    }

    /**
     * Returns the schema reference of a model.
     *
     * @param type the model class
     * @return the reference set with {@link #setSchemaReference(Class, SchemaReference)}, empty when none
     */
    public @NotNull Optional<SchemaReference> getSchemaReference(@NotNull Class<?> type) {
        Objects.requireNonNull(type, "type");
        final SchemaReferenceSetting setting = schemaReferences.get(type);
        return setting == null ? Optional.empty() : Optional.of(setting.reference());
    }

    /**
     * The schema reference of a model, the default instance it was set with, and the current version of
     * the model read from it.
     *
     * @param reference where the schemas of the model are published
     * @param defaults  the default instance
     * @param version   the version of the default instance, null for a model without a version
     */
    private record SchemaReferenceSetting(@NotNull SchemaReference reference, @NotNull Object defaults, @Nullable MigrationVersion version) {
        /** The reference a saved file carries: the schema of the current version of the model. */
        @NotNull String resolve() {
            return reference.resolve(version);
        }
    }

    /**
     * Sets the default naming strategy, which turns the field names into configuration keys for the
     * formats without a naming strategy of their own (see
     * {@link #setNamingStrategy(Class, NamingStrategy)}). It is {@link NamingStrategy#KEBAB_CASE}
     * by default.
     * <p>
     * The key of a field annotated with {@code @SerdeKey} or {@code @SerdeConfig} does not depend on
     * the naming strategy. Set the naming strategies before the instance is used: an operation
     * already running keeps the strategy it started with.
     *
     * @param strategy the naming strategy to apply; must not be null
     * @throws IllegalStateException when this instance uses a single serde context, given to its
     *                               constructor, and a format has another naming strategy
     */
    public synchronized void setNamingStrategy(@NotNull NamingStrategy strategy) {
        Objects.requireNonNull(strategy, "strategy");
        if (!serdeContexts.derivesPerStrategy()) {
            for (final var entry : formatNamingStrategies.entrySet()) {
                if (!entry.getValue().equals(strategy)) throw fixedContextRefusal(entry.getKey(), entry.getValue(), strategy);
            }
        }
        serdeContexts.defaultNamingStrategyChanged(strategy);
        this.namingStrategy = strategy;
        validationModels.clear();
    }

    /**
     * Sets the naming strategy of the files of one format, instead of the default one (see
     * {@link #setNamingStrategy(NamingStrategy)}): for instance {@link NamingStrategy#IDENTITY}, the
     * field names as they are, for camelCase JSON while YAML stays in
     * {@link NamingStrategy#KEBAB_CASE}. {@code IDENTITY} is the strategy that never changes a key;
     * {@link NamingStrategy#CAMEL_CASE} keeps a name that is already camelCase ({@code serverURL},
     * {@code useSSL}), but it rewrites a name written with separators or in capitals
     * ({@code max_players} becomes {@code maxPlayers}).
     * <p>
     * The format is given by its type, such as {@code JsonFormat.class} or {@code YamlFormat.class},
     * and applies to every format instance of that type: the JSON fancy and minimal formats, or the
     * YAML format of any thread. The format of a file is the one registered for its extension (see
     * {@link #registerFormat(ConfigFormat, String...)}), or the one of the {@link FileConfig} given
     * to {@link #save(FileConfig, Object)} and {@link #load(FileConfig, Class)}. When several types
     * set match a format, its most specific class wins, then the interfaces in the order they were
     * set.
     * <p>
     * The strategy is used everywhere the file is converted: save, load, migration (the version key
     * and {@link ConfigMigrationManager#migrateRaw}), the unknown key detection and the template.
     * Each naming strategy has its own serializer and deserializer, so files of different formats
     * can be converted at the same time by several threads.
     *
     * @param formatType the type of the format; must not be null
     * @param strategy   the naming strategy of its files; must not be null
     * @throws IllegalStateException when this instance uses a single serde context, given to its
     *                               constructor, and {@code strategy} differs from the default one:
     *                               that context cannot be copied with another strategy
     */
    @SuppressWarnings("rawtypes")
    public synchronized void setNamingStrategy(@NotNull Class<? extends ConfigFormat> formatType, @NotNull NamingStrategy strategy) {
        Objects.requireNonNull(formatType, "formatType");
        Objects.requireNonNull(strategy, "strategy");
        if (!serdeContexts.derivesPerStrategy() && !strategy.equals(namingStrategy))
            throw fixedContextRefusal(formatType, strategy, namingStrategy);
        final Map<Class<?>, NamingStrategy> updated = new LinkedHashMap<>(formatNamingStrategies);
        updated.put(formatType, strategy);
        this.formatNamingStrategies = Collections.unmodifiableMap(updated);
        validationModels.clear();
    }

    /**
     * Removes the naming strategy set for a format type with
     * {@link #setNamingStrategy(Class, NamingStrategy)}: its files use the default one again.
     *
     * @param formatType the type of the format; must not be null
     * @return true if a naming strategy was set for that type
     */
    @SuppressWarnings("rawtypes")
    public synchronized boolean clearNamingStrategy(@NotNull Class<? extends ConfigFormat> formatType) {
        Objects.requireNonNull(formatType, "formatType");
        if (!formatNamingStrategies.containsKey(formatType)) return false;
        final Map<Class<?>, NamingStrategy> updated = new LinkedHashMap<>(formatNamingStrategies);
        updated.remove(formatType);
        this.formatNamingStrategies = Collections.unmodifiableMap(updated);
        validationModels.clear();
        return true;
    }

    /**
     * Returns the default naming strategy, used by the formats without a naming strategy of their
     * own.
     *
     * @return the default naming strategy; never null
     */
    public @NotNull NamingStrategy getNamingStrategy() {
        return namingStrategy;
    }

    /**
     * Returns the naming strategy the files of a format use: the one set for its type (see
     * {@link #setNamingStrategy(Class, NamingStrategy)}), else the default one.
     *
     * @param format the format, or null for the default naming strategy
     * @return the effective naming strategy; never null
     */
    public @NotNull NamingStrategy getNamingStrategy(@Nullable ConfigFormat<?> format) {
        final NamingStrategy fallback = namingStrategy;
        if (format == null) return fallback;
        final Map<Class<?>, NamingStrategy> strategies = formatNamingStrategies;
        if (strategies.isEmpty()) return fallback;
        for (Class<?> type = format.getClass(); type != null; type = type.getSuperclass()) {
            final NamingStrategy strategy = strategies.get(type);
            if (strategy != null) return strategy;
        }
        for (final var entry : strategies.entrySet()) {
            if (entry.getKey().isInterface() && entry.getKey().isInstance(format)) return entry.getValue();
        }
        return fallback;
    }

    private static @NotNull IllegalStateException fixedContextRefusal(@NotNull Class<?> formatType, @NotNull NamingStrategy formatStrategy,
                                                                       @NotNull NamingStrategy defaultStrategy) {
        return new IllegalStateException("This NTConfig uses the single serde context given to its constructor, which cannot be copied with"
                + " another naming strategy: " + formatType.getName() + " cannot use " + formatStrategy + " while the default is "
                + defaultStrategy + ". Build NTConfig from an ObjectSerializerBuilder and an ObjectDeserializerBuilder instead.");
    }

    /**
     * Registers migration steps for the given configuration class.
     *
     * @param clazz the configuration class
     * @param steps the migration steps
     * @param <T>   the configuration type
     */
    public <T> void registerMigrationSteps(@NotNull Class<T> clazz, @NotNull IConfigMigrationStep... steps) {
        migrationManager.registerMigrationSteps(clazz, steps);
    }

    /**
     * Loads a configuration with raw migration and default-merge support.
     * <p>
     * The method loads the raw {@link FileConfig}, applies registered raw migration steps,
     * merges missing values from the provided template, and then deserializes into the target class.
     * <p>
     * Writes replace the file atomically, as {@link #save(Path, Object)} does. The migrated tree is
     * validated before anything is deserialized or written (spec 002): its absent keys are filled from
     * {@code currentTemplate} and warned, and a report with an error throws an
     * {@link NTConfigValidationException} and leaves the file as it was. The warnings of the load reach the
     * warning handler as one {@code VALIDATION} warning; the unknown keys are then removed by the write when
     * the file is written, after a backup, and reported again as {@code UNKNOWN_KEYS}. With
     * {@link MergeStrategy#OVERRIDE} the content of the file is replaced by the template: it is not
     * validated.
     * <p>
     * An existing file that cannot be parsed is never replaced: in strict and lenient mode alike, an
     * {@link NTConfigException} naming the file, with the parsing error as its cause, is thrown and
     * nothing is written, backed up or reported. {@link #loadAndUpdate(Path, Class, Object,
     * MergeStrategy)} does the same. Only {@link #save(Path, Object)} overwrites an unreadable file,
     * after a backup.
     *
     * @param path            the configuration file path
     * @param clazz           the configuration class
     * @param currentTemplate the current configuration template with defaults
     * @param strategy        the merge strategy (null to use default)
     * @param <T>             the configuration type
     * @return the migration result containing the loaded/migrated configuration
     */
    public <T> ConfigMigrationManager.MigrationResult<T> migrateAndLoad(@NotNull Path path, @NotNull Class<T> clazz, @NotNull T currentTemplate,
                                                                        @Nullable MergeStrategy strategy) {
        return migrateAndLoad(path, clazz, currentTemplate, strategy, Strictness.DEFAULT);
    }

    /**
     * Loads a configuration with raw migration and default-merge support, as
     * {@link #migrateAndLoad(Path, Class, Object, MergeStrategy)} does, with the strict mode chosen
     * for this call.
     *
     * @param path            the configuration file path
     * @param clazz           the configuration class
     * @param currentTemplate the current configuration template with defaults
     * @param strategy        the merge strategy (null to use default)
     * @param strictness      the strict mode of this call, not null; {@link Strictness#DEFAULT}
     *                        uses the one of the instance, see {@link #setStrictMode(boolean)}
     * @param <T>             the configuration type
     * @return the migration result containing the loaded/migrated configuration
     * @throws NTConfigException when the existing file cannot be parsed, in any mode, or in strict
     *                           mode when the migrated file has unknown keys; the file is then
     *                           left as it was
     */
    public <T> ConfigMigrationManager.MigrationResult<T> migrateAndLoad(@NotNull Path path, @NotNull Class<T> clazz, @NotNull T currentTemplate,
                                                                        @Nullable MergeStrategy strategy, @NotNull Strictness strictness) {
        return migrateAndLoad(path, clazz, currentTemplate, strategy, isStrict(strictness), false);
    }

    /**
     * Loads, migrates and merges a configuration, then writes it when something changed or when
     * {@code alwaysSave} is set. The unknown keys are detected once, on the migrated tree: by the
     * save when the file is written, by the load otherwise.
     *
     * @param path            the configuration file path
     * @param clazz           the configuration class
     * @param currentTemplate the current configuration template with defaults
     * @param strategy        the merge strategy (null to use default)
     * @param strict          whether unknown keys make the operation fail; an unreadable file
     *                        always does
     * @param alwaysSave      whether to write the file even when nothing changed
     * @param <T>             the configuration type
     * @return the migration result containing the loaded/migrated configuration
     */
    private <T> ConfigMigrationManager.MigrationResult<T> migrateAndLoad(@NotNull Path path, @NotNull Class<T> clazz, @NotNull T currentTemplate,
                                                                         @Nullable MergeStrategy strategy, boolean strict, boolean alwaysSave) {
        if (!Files.exists(path)) {
            try (var fileConfig = save(path, currentTemplate, null, null, strict, null).fileConfig()) {
                return new ConfigMigrationManager.MigrationResult<>(currentTemplate, false, null,
                        VersionUtils.extractVersion(currentTemplate), null, List.of(), true);
            }
        }

        if (strategy == null) strategy = migrationManager.getDefaultMergeStrategy();

        FileConfig fileConfig = FileConfig.builder(path).sync().build();
        try {
            try {
                fileConfig.load();
            } catch (ParsingException e) {
                // A load never resets a configuration it cannot read, in any mode: the user fixes
                // the file. Nothing is written, backed up or reported.
                throw new NTConfigException(unparseableOnLoadMessage(path, e), e);
            }

            final Conversion conversion = conversion(fileConfig.configFormat());
            var rawResult = migrationManager.migrateRaw(path, fileConfig, clazz, currentTemplate, strategy, conversion.namingStrategy(), this::warn);
            moveLegacyVersion(fileConfig, clazz, conversion.namingStrategy());

            Config templateConfig = Config.inMemory();
            serializeToConfig(templateConfig, currentTemplate, conversion);

            // The migrated content is validated before anything is deserialized or written (research R13 of
            // spec 002), its absent keys filled from the template in a copy: the flow below keeps the unfilled
            // tree, so the merge still finds them. An override replaces the content: it is not validated.
            final boolean validated = strategy != MergeStrategy.OVERRIDE && !Saveable.class.isAssignableFrom(clazz)
                    && !SaveableCommented.class.isAssignableFrom(clazz);
            final ConfigValidation.Outcome outcome = validated
                    ? validation.check(path, fileConfig, clazz, fileConfig.configFormat(), DefaultFiller.Source.template(templateConfig),
                            currentTemplate, strict, true)
                    : null;

            Config mergedForLoad = strategy == MergeStrategy.OVERRIDE ? templateConfig : configTreeMerger.mergeWithDefaults(templateConfig, fileConfig);

            T instance = newInstance(clazz);
            if (outcome != null) {
                // The tree the validation saw: the merge does not fill inside list items and map values.
                validation.deserialize(path, outcome, instance, conversion.serdeContext());
            } else {
                loadFromMergedConfig(fileConfig, mergedForLoad, instance, conversion);
            }

            boolean mergedMissing = false;
            if (strategy == MergeStrategy.MERGE_MISSING_ONLY) {
                var mergeResult = configTreeMerger.mergeMissingOnly(fileConfig, templateConfig);
                mergedMissing = mergeResult.wasMerged();
            }

            boolean changed = rawResult.wasMigrated() || mergedMissing || strategy == MergeStrategy.OVERRIDE;
            // The warnings of the load, once, before the save that may report and remove its unknown keys.
            if (outcome != null) warnValidation(path, outcome.report(), changed || alwaysSave);
            List<String> unknownKeys;
            Path backupPath = rawResult.backupPath();
            if (changed || alwaysSave) {
                // The migrated tree is what the file currently holds: unknown keys are detected on it,
                // after the whole migration chain, so that renamed keys are not reported.
                var saved = strategy == MergeStrategy.OVERRIDE
                        ? save(path, currentTemplate, fileConfig, backupPath, strict, conversion)
                        : save(path, instance, fileConfig, backupPath, strict, conversion);
                saved.fileConfig().close();
                unknownKeys = outcome != null ? ConfigValidation.unknownKeys(outcome.report()) : saved.unknownKeys();
                if (backupPath == null) backupPath = saved.backupPath();
            } else {
                // The unknown keys of the load are those of its report (research R10 of spec 002).
                unknownKeys = outcome != null ? ConfigValidation.unknownKeys(outcome.report()) : List.of();
            }

            return new ConfigMigrationManager.MigrationResult<>(instance, changed, rawResult.oldVersion(), rawResult.newVersion(),
                    backupPath, unknownKeys, changed || alwaysSave);
        } finally {
            fileConfig.close();
        }
    }

    /**
     * Loads a configuration with raw migration support using the default merge strategy.
     *
     * @param path            the configuration file path
     * @param clazz           the configuration class
     * @param currentTemplate the current configuration template with defaults
     * @param <T>             the configuration type
     * @return the migration result containing the loaded/migrated configuration
     */
    public <T> ConfigMigrationManager.MigrationResult<T> migrateAndLoad(@NotNull Path path, @NotNull Class<T> clazz, @NotNull T currentTemplate) {
        return migrateAndLoad(path, clazz, currentTemplate, null);
    }

    /**
     * Loads and updates a configuration, always saving the result.
     * This is useful for ensuring configuration files are up to date with current templates.
     * <p>
     * Writes replace the file atomically, as {@link #save(Path, Object)} does.
     *
     * @param path            the configuration file path
     * @param clazz           the configuration class
     * @param currentTemplate the current configuration template with defaults
     * @param strategy        the merge strategy (null for default)
     * @param <T>             the configuration type
     * @return the migration result containing the loaded/migrated configuration
     */
    public <T> ConfigMigrationManager.MigrationResult<T> loadAndUpdate(@NotNull Path path, @NotNull Class<T> clazz, @NotNull T currentTemplate, MergeStrategy strategy) {
        return loadAndUpdate(path, clazz, currentTemplate, strategy, Strictness.DEFAULT);
    }

    /**
     * Loads and updates a configuration, always saving the result, as
     * {@link #loadAndUpdate(Path, Class, Object, MergeStrategy)} does, with the strict mode chosen
     * for this call.
     *
     * @param path            the configuration file path
     * @param clazz           the configuration class
     * @param currentTemplate the current configuration template with defaults
     * @param strategy        the merge strategy (null for default)
     * @param strictness      the strict mode of this call, not null; {@link Strictness#DEFAULT}
     *                        uses the one of the instance, see {@link #setStrictMode(boolean)}
     * @param <T>             the configuration type
     * @return the migration result containing the loaded/migrated configuration
     * @throws NTConfigException when the existing file cannot be parsed, in any mode, or in strict
     *                           mode when the migrated file has unknown keys; the file is then
     *                           left as it was
     */
    public <T> ConfigMigrationManager.MigrationResult<T> loadAndUpdate(@NotNull Path path, @NotNull Class<T> clazz, @NotNull T currentTemplate,
                                                                       @Nullable MergeStrategy strategy, @NotNull Strictness strictness) {
        // Always save to ensure a file is up to date (comments, formatting, etc.)
        return migrateAndLoad(path, clazz, currentTemplate, strategy, isStrict(strictness), true);
    }

    /**
     * Loads and updates a configuration using the default merge strategy.
     *
     * @param path            the configuration file path
     * @param clazz           the configuration class
     * @param currentTemplate the current configuration template with defaults
     * @param <T>             the configuration type
     * @return the migration result containing the loaded/migrated configuration
     */
    public <T> ConfigMigrationManager.MigrationResult<T> loadAndUpdate(@NotNull Path path, @NotNull Class<T> clazz, @NotNull T currentTemplate) {
        return loadAndUpdate(path, clazz, currentTemplate, null);
    }

    /**
     * Gets the migration manager, creating it if necessary.
     *
     * @return the migration manager
     */
    public ConfigMigrationManager getMigrationManager() {
        return migrationManager;
    }

    /**
     * Sets a custom migration manager.
     *
     * @param migrationManager the migration manager to use
     */
    public void setMigrationManager(ConfigMigrationManager migrationManager) {
        this.migrationManager = migrationManager;
    }

    /**
     * Adds a migration hook.
     *
     * @param hook the hook to add
     */
    public void addMigrationHook(MigrationHook hook) {
        migrationManager.addHook(hook);
    }

    /**
     * Sets the default merge strategy for migrations.
     *
     * @param strategy the strategy to use
     */
    public void setDefaultMergeStrategy(MergeStrategy strategy) {
        migrationManager.setDefaultMergeStrategy(strategy);
    }

    /**
     * Gets the default merge strategy for migrations.
     *
     * @return the default merge strategy
     */
    public MergeStrategy getDefaultMergeStrategy() {
        return migrationManager.getDefaultMergeStrategy();
    }

    /**
     * Returns whether a load checks the unknown keys against this model. The keys of a
     * {@link Saveable} or a {@link SaveableCommented} are written by its own {@code save}, which only
     * a save may run, so they are checked by the save only.
     *
     * @param model the model being loaded
     * @return true if the load checks its unknown keys
     */
    private static boolean detectsOnLoad(@NotNull Object model) {
        return !(model instanceof Saveable) && !(model instanceof SaveableCommented);
    }

    /**
     * Creates a scratch instance through a public no-argument constructor of a public class. A
     * constructor that is not public is never opened with {@code setAccessible}: the caller then
     * works without a scratch instance.
     *
     * @param clazz the class to instantiate
     * @return the new instance, or null when there is no such constructor or it fails with an exception
     * @throws Error the error of a constructor that fails with one (an endless reentry, a linkage error): it is
     *               never taken for a missing constructor
     */
    static @Nullable Object tryNewInstance(@NotNull Class<?> clazz) {
        if (!Modifier.isPublic(clazz.getModifiers())) return null;
        try {
            final var constructor = clazz.getConstructor();
            return constructor.newInstance();
        } catch (java.lang.reflect.InvocationTargetException e) {
            if (e.getCause() instanceof Error error) throw error;
            return null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private <T> @NotNull T newInstance(@NotNull Class<T> clazz) {
        try {
            return clazz.getDeclaredConstructor().newInstance();
        } catch (Exception e) {
            throw new RuntimeException("Failed to create instance of class: " + clazz.getName(), e);
        }
    }

    /**
     * Moves a version still held by a variant of its key, when no migration wrote it, to the key of
     * the serializer, before the merge adds that key from the template: the variant is then neither
     * reported as unknown nor taken over by the default version.
     *
     * @param tree           the migrated tree
     * @param clazz          the configuration class
     * @param namingStrategy the naming strategy of the file
     */
    private static void moveLegacyVersion(@NotNull Config tree, @NotNull Class<?> clazz, @NotNull NamingStrategy namingStrategy) {
        if (VersionUtils.legacyVersionKeys(tree, clazz, namingStrategy).isEmpty()) return;
        VersionUtils.setVersion(tree, clazz, namingStrategy, VersionUtils.extractVersion(tree, clazz, namingStrategy));
    }

    private <T> void serializeToConfig(@NotNull Config target, @NotNull T template, @NotNull Conversion conversion) throws NTConfigException {
        try {
            conversion.serdeContext().getSerializer().serializeFields(template, target);
        } catch (SerdeException e) {
            throw new NTConfigException(SerdeErrorFormatter.buildSerdeMessage("serialize", template.getClass().getName(), e), e);
        }
    }

    private <T> void loadFromMergedConfig(@NotNull FileConfig fileConfig, @NotNull Config mergedConfig, @NotNull T instance,
                                          @NotNull Conversion conversion) throws NTConfigException {
        fileConfig.setSerdeContext(conversion.serdeContext());
        if (instance instanceof SaveableCommented saveableCommented) {
            saveableCommented.load(commentedView(fileConfig, conversion));
        } else if (instance instanceof Saveable saveable) {
            saveable.load(fileConfig.unmodifiable());
        } else {
            try {
                conversion.serdeContext().getDeserializer().deserializeFields(mergedConfig, instance);
            } catch (SerdeException e) {
                throw new NTConfigException(SerdeErrorFormatter.buildSerdeMessage("deserialize", instance.getClass().getName(), e), e);
            }
        }
    }

    /**
     * Returns the handler that receives the warnings of this instance.
     *
     * @return the current handler; never null
     */
    public @NotNull NTConfigWarningHandler getWarningHandler() {
        return warningHandler;
    }

    /**
     * Sets the handler that receives the warnings of this instance: the unknown keys of a file, an
     * unreadable file overwritten by a save, a migration hook that failed. Each warning names the
     * file concerned.
     * <p>
     * The default handler logs every warning with {@link System.Logger} at {@code WARNING}, so a
     * plugin can route them to its own logger instead. An exception thrown by the handler is caught
     * and logged: it never makes a save, a load or a migration fail.
     *
     * @param warningHandler the handler to use, or null to restore the default logging handler
     */
    public void setWarningHandler(@Nullable NTConfigWarningHandler warningHandler) {
        this.warningHandler = warningHandler != null ? warningHandler : NTConfigWarningHandler.logging();
    }

    /**
     * Delivers a warning to the handler of this instance; a failing handler is logged, never
     * propagated.
     *
     * @param warning the warning to deliver
     */
    private void warn(@NotNull NTConfigWarning warning) {
        Warnings.deliver(warningHandler, warning);
    }

    /**
     * Delivers the warnings of a successful load, once, as one {@code VALIDATION} warning; nothing when the
     * report holds no warning.
     *
     * @param file      the loaded file
     * @param report    the report of the load
     * @param migrating whether the call writes the file afterwards (a migrating call that saves)
     */
    private void warnValidation(@NotNull Path file, @NotNull ValidationReport report, boolean migrating) {
        final NTConfigWarning warning = ConfigValidation.warningOf(file, report, migrating);
        if (warning != null) warn(warning);
    }

    /**
     * Returns whether this instance runs in strict mode by default. A call made with
     * {@link Strictness#STRICT} or {@link Strictness#LENIENT} overrides it.
     *
     * @return true if strict mode is enabled
     */
    public boolean isStrictMode() {
        return strictMode;
    }

    /**
     * Sets whether this instance runs in strict mode by default. Strict mode is off by default.
     * <p>
     * In strict mode, the cases that are otherwise warnings make the operation fail with an
     * {@link NTConfigException}, and nothing is written: unknown keys, on a save as on a load, and an
     * existing file that cannot be parsed and that a save would overwrite. The file is left
     * untouched. When the same operation also migrated the file, the backup taken by the migration
     * is kept.
     * <p>
     * On a load and on {@code validate} (spec 002), strict mode also makes the implicit conversions errors
     * of the report: a whole decimal for an integer ({@code decimal-for-integer}) and a number a
     * floating-point field does not hold exactly ({@code ntconfig:precision-loss}), and a duplicate item of a
     * set ({@code duplicate}). The load then throws an
     * {@link NTConfigValidationException} with every error, and the instance is left as it was. A key the
     * file lacks stays a warning ({@code ntconfig:default-filled}) in strict mode too.
     * <p>
     * A load cannot check the unknown keys of a root {@link Saveable} or {@link SaveableCommented}
     * model, since that would run its {@code save}: a strict load of such a model succeeds whatever
     * keys the file holds, and only the next save refuses them.
     * <p>
     * These methods have an overload taking a {@link Strictness} as last parameter, which changes
     * the strict mode for that call only: {@link #save(Path, Object, Strictness)},
     * {@link #save(FileConfig, Object, Strictness)}, {@link #load(Path, Object, Strictness)},
     * {@link #load(Path, Class, Strictness)}, {@link #load(FileConfig, Class, Strictness)},
     * {@link #migrateAndLoad(Path, Class, Object, MergeStrategy, Strictness)},
     * {@link #loadAndUpdate(Path, Class, Object, MergeStrategy, Strictness)},
     * {@link #validate(Path, Class, Strictness)} and {@link #validate(Path, Object, Strictness)}. The other overloads,
     * the ones taking a {@code String} path and the ones of {@code migrateAndLoad} and
     * {@code loadAndUpdate} without a merge strategy, always use the setting of the instance.
     *
     * @param strictMode true to fail instead of warning, false (the default) to warn
     */
    public void setStrictMode(boolean strictMode) {
        this.strictMode = strictMode;
    }

    /**
     * Resolves the strict mode of one call.
     *
     * @param strictness the strictness of the call
     * @return whether the call runs in strict mode
     * @throws NullPointerException if {@code strictness} is null: {@link Strictness#DEFAULT} is the
     *                              way to use the setting of the instance
     */
    private boolean isStrict(@NotNull Strictness strictness) {
        Objects.requireNonNull(strictness, "strictness");
        if (strictness == Strictness.DEFAULT) return strictMode;
        return strictness == Strictness.STRICT;
    }

    /**
     * Returns the top-level keys of a tree that hold the version of a model and are never reported
     * as unknown: the key the serializer writes for the version field and, when the tree lacks it,
     * the variants of the field name the tree actually holds (see
     * {@link VersionUtils#legacyVersionKeys(Config, Class, NamingStrategy)}), which are read as the
     * version and moved to the key of the serializer by the next write. Variants holding different
     * versions are not the version: they are reported.
     *
     * @param config         the configuration object
     * @param namingStrategy the naming strategy of the file
     * @param tree           the tree whose keys are checked
     * @return the version keys, empty when the model has no version field
     */
    private static @NotNull Set<String> versionKeys(@NotNull Object config, @NotNull NamingStrategy namingStrategy, @NotNull Config tree) {
        final String key = VersionUtils.versionKey(config.getClass(), namingStrategy);
        if (key == null) return Set.of();
        final Set<String> keys = new LinkedHashSet<>();
        keys.add(key);
        try {
            keys.addAll(VersionUtils.legacyVersionKeys(tree, config.getClass(), namingStrategy));
        } catch (RuntimeException e) {
            // Conflicting or unreadable variants are not the version.
        }
        return keys;
    }

    static @NotNull String describeUnknownKeys(@NotNull Path configPath, @NotNull List<String> fileKeys, @NotNull List<String> memoryKeys,
                                               @Nullable Path backupPath) {
        final StringBuilder message = new StringBuilder();
        if (!fileKeys.isEmpty()) {
            message.append("Unknown configuration key(s) in ").append(configPath).append(": ").append(String.join(", ", fileKeys))
                    .append(". They are being removed from the file. ")
                    .append(backupPath != null
                            ? "A backup of the original file is available at " + backupPath + "."
                            : "The file no longer exists, so there was nothing to back up.");
        }
        if (!memoryKeys.isEmpty()) {
            if (!message.isEmpty()) message.append(' ');
            message.append("Unknown configuration key(s) set in memory for ").append(configPath).append(": ")
                    .append(String.join(", ", memoryKeys))
                    .append(". They are not in the file and are not written to it.");
        }
        return message.toString();
    }

    private static @NotNull String strictUnknownKeysMessage(@NotNull Path configPath, @NotNull List<String> unknownPaths) {
        return "Unknown configuration key(s) in " + configPath + ": " + String.join(", ", unknownPaths)
                + ". Strict mode is enabled, the file was left unchanged.";
    }

    static @NotNull String describeUnreadableFile(@NotNull Path configPath, @NotNull Exception error, @Nullable Path backupPath) {
        return "The existing configuration file " + configPath + " cannot be parsed (" + rootMessage(error)
                + "), it is being overwritten. "
                + (backupPath != null
                        ? "A backup of the original file is available at " + backupPath + "."
                        : "The file no longer exists, so there was nothing to back up.");
    }

    private static @NotNull String unparseableOnLoadMessage(@NotNull Path configPath, @NotNull Exception error) {
        return "The existing configuration file " + configPath + " cannot be parsed (" + rootMessage(error)
                + "). It was left unchanged and nothing was loaded: fix or remove the file.";
    }

    private static @NotNull String strictUnreadableMessage(@NotNull Path configPath, @NotNull Exception error) {
        return "The existing configuration file " + configPath + " cannot be parsed (" + rootMessage(error)
                + "). Strict mode is enabled, the file was left unchanged.";
    }

    private static @NotNull String rootMessage(@NotNull Throwable error) {
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String message = root.getMessage();
        return message != null ? message : root.getClass().getSimpleName();
    }

    private record SaveOutcome(@NotNull FileConfig fileConfig, @NotNull List<String> unknownKeys, @Nullable Path backupPath) {}
}
