package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.config.annotation.ConfigHeader;
import re.neotamia.config.migration.hook.MigrationHook;
import re.neotamia.config.migration.core.ConfigMigrationManager;
import re.neotamia.config.migration.core.ConfigTreeMerger;
import re.neotamia.config.migration.core.MergeStrategy;
import re.neotamia.config.migration.step.IConfigMigrationStep;
import re.neotamia.config.migration.version.VersionUtils;
import re.neotamia.config.registry.FormatRegistry;
import re.neotamia.config.saveable.Saveable;
import re.neotamia.config.saveable.SaveableCommented;
import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.file.FileConfig;
import re.neotamia.nightconfig.core.io.ParsingException;
import re.neotamia.nightconfig.core.io.WritingException;
import re.neotamia.nightconfig.core.io.WritingMode;
import re.neotamia.nightconfig.core.serde.*;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Main entry point for reading, writing, and migrating configuration files.
 */
public class NTConfig {
    private static final String UNKNOWN_KEYS_BACKUP_SUFFIX = "unknown-keys";
    private static final String UNREADABLE_BACKUP_SUFFIX = "unreadable";

    private final FormatRegistry formatRegistry = new FormatRegistry();
    private final List<TypeAdapter<?, ?>> typeAdapters = new CopyOnWriteArrayList<>();
    private final SerdeContext serdeContext;
    private final ConfigTreeMerger configTreeMerger = new ConfigTreeMerger();
    private ConfigMigrationManager migrationManager = new ConfigMigrationManager();
    private @NotNull NamingStrategy namingStrategy;
    private volatile NTConfigWarningHandler warningHandler = NTConfigWarningHandler.logging();
    private volatile boolean strictMode;

    /**
     * Constructs an NTConfig instance with standard object serializer and deserializer.
     */
    public NTConfig() {
        this(SerdeContext.builder().build());
    }

    /**
     * Constructs an NTConfig instance using the provided builders to create
     * the object serializer and deserializer.
     *
     * @param objectSerializerBuilder   the builder for the object serializer; must not be null
     * @param objectDeserializerBuilder the builder for the object deserializer; must not be null
     */
    public NTConfig(@NotNull ObjectSerializerBuilder objectSerializerBuilder, @NotNull ObjectDeserializerBuilder objectDeserializerBuilder) {
        this(new SerdeContext(objectSerializerBuilder.build(), objectDeserializerBuilder.build()));
    }

    /**
     * Constructs an NTConfig instance with the specified object serializer and deserializer.
     *
     * @param objectSerializer   the object serializer to use; must not be null
     * @param objectDeserializer the object deserializer to use; must not be null
     */
    public NTConfig(@NotNull ObjectSerializer objectSerializer, @NotNull ObjectDeserializer objectDeserializer) {
        this(new SerdeContext(objectSerializer, objectDeserializer));
    }

    /**
     * Constructs an NTConfig instance with the specified SerdeContext.
     *
     * @param serdeContext the serde context to use; must not be null
     */
    public NTConfig(@NotNull SerdeContext serdeContext) {
        this.serdeContext = serdeContext;
        setNamingStrategy(NamingStrategy.KEBAB_CASE);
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
        return save(path, config, null, null, isStrict(strictness)).fileConfig();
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
        return save(fileConfig, config, null, null, isStrict(strictness)).fileConfig();
    }

    private <T> @NotNull SaveOutcome save(@NotNull Path path, @NotNull T config, @Nullable Config existingTree,
                                          @Nullable Path existingBackup, boolean strict) throws RuntimeException {
        final FileConfig fileConfig = FileConfig.builder(path)
                .sync()
                .writingMode(WritingMode.REPLACE_ATOMIC)
                .build();
        try {
            return save(fileConfig, config, existingTree, existingBackup, strict);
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
     * @param <T>            the configuration type
     * @return the written file configuration, the unknown keys and the backup covering them
     */
    private <T> @NotNull SaveOutcome save(@NotNull FileConfig fileConfig, @NotNull T config, @Nullable Config existingTree,
                                          @Nullable Path existingBackup, boolean strict) throws RuntimeException {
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
            final Config rendered = renderModel(config);
            final UnknownKeys found = findUnknownKeys(fileTree, fileConfig, rendered, config);
            final List<String> unknownKeys = found.all();
            final boolean unreadable = fileTree == null && parseError != null;
            if (strict && !unknownKeys.isEmpty()) throw new NTConfigException(strictUnknownKeysMessage(path, unknownKeys));
            if (strict && unreadable) throw new NTConfigException(strictUnreadableMessage(path, parseError));

            Path backupPath = existingBackup;
            if (unreadable) {
                if (backupPath == null) backupPath = backup(path, UNREADABLE_BACKUP_SUFFIX, "the file overwritten by this save cannot be parsed");
                warn(new NTConfigWarning(path, NTConfigWarning.Kind.UNREADABLE_FILE, List.of(), backupPath, true,
                        describeUnreadableFile(path, parseError, backupPath), parseError));
            }
            if (!unknownKeys.isEmpty()) {
                // Only a file that loses keys is backed up: keys set in memory only were never in it.
                final boolean fileLosesKeys = !found.inFile().isEmpty();
                if (fileLosesKeys && backupPath == null) backupPath = backup(path, UNKNOWN_KEYS_BACKUP_SUFFIX, "removing unknown keys");
                // Reported before the write: the keys are announced, with their backup, before they
                // leave the file.
                warn(new NTConfigWarning(path, NTConfigWarning.Kind.UNKNOWN_KEYS, unknownKeys, fileLosesKeys ? backupPath : null,
                        fileLosesKeys, describeUnknownKeys(path, found.inFile(), found.inMemoryOnly(), backupPath), null));
            }
            if (fileTree != null) copyUserComments(fileTree, rendered);

            fileConfig.setSerdeContext(this.serdeContext);
            writeTree(rendered, fileConfig);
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
     * @return the unknown key paths of the file and of the memory only
     */
    private @NotNull UnknownKeys findUnknownKeys(@Nullable Config fileTree, @NotNull Config target, @NotNull Config rendered,
                                                 @NotNull Object config) {
        final Set<String> versionKeys = versionKeys(config, namingStrategy);
        final List<String> inFile = fileTree != null
                ? UnknownKeyDetector.findUnknownPaths(fileTree, rendered, versionKeys, config, namingStrategy, this::isAdapted)
                : List.of();
        final Set<String> inMemoryOnly = new LinkedHashSet<>();
        if (target != fileTree && !target.isEmpty())
            inMemoryOnly.addAll(UnknownKeyDetector.findUnknownPaths(target, rendered, versionKeys, config, namingStrategy, this::isAdapted));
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
     * Renders the model in memory, so that the comparison, the strict check and the backup happen
     * before anything is written. A {@link Saveable} fills that in-memory tree too: it never sees a
     * file configuration, so it cannot write the file behind NTConfig's back.
     *
     * @param config the configuration object to render
     * @param <T>    the configuration type
     * @return the rendered tree, in memory
     */
    private <T> @NotNull Config renderModel(@NotNull T config) {
        final CommentedConfig rendered = CommentedConfig.inMemory();
        writeModel(rendered, config);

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
    private static void writeTree(@NotNull Config source, @NotNull Config target) {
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
        for (String key : targetKeys) {
            final List<String> keyPath = Collections.singletonList(key);
            if (!source.contains(keyPath)) target.remove(keyPath);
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
     * @param <T>         the configuration type
     * @throws NTConfigException if the serialization fails
     */
    private <T> void writeModel(@NotNull CommentedConfig destination, @NotNull T config) throws NTConfigException {
        destination.setSerdeContext(this.serdeContext);
        if (config instanceof SaveableCommented saveableCommented) {
            saveableCommented.save(destination);
            return;
        }
        if (config instanceof Saveable saveable) {
            saveable.save(destination);
            return;
        }
        try {
            this.serdeContext.getSerializer().serializeFields(config, destination);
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
     * The keys of the file that the model does not know are reported to the warning handler, as
     * {@code UNKNOWN_KEYS} not removed: the file is left as it is and the next save removes them. In
     * strict mode they make the load fail with an {@link NTConfigException}. To know them, the load
     * renders the loaded model in memory with the serializer. A {@link Saveable} or
     * {@link SaveableCommented} model is not checked, since that would run its {@code save}: its
     * unknown keys are reported by the next save.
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
     * In strict mode the file is first checked on a scratch instance, created through the public
     * no-argument constructor of the class, so that a refused load leaves {@code instance} as it
     * was. A class without a public no-argument constructor is checked on {@code instance} itself,
     * which is then already filled when the exception is thrown: NTConfig never opens a private
     * constructor.
     *
     * @param <T>        the type of the configuration object
     * @param path       the path to the configuration file; must not be null
     * @param instance   the instance to populate with the deserialized configuration data; must not
     *                   be null
     * @param strictness the strict mode of this call, not null; {@link Strictness#DEFAULT} uses
     *                   the one of the instance, see {@link #setStrictMode(boolean)}
     * @return the provided instance populated with the deserialized configuration data
     * @throws NTConfigException in strict mode, when the file has unknown keys; the instance is then
     *                           left as it was when its class has a public no-argument
     *                           constructor
     * @throws RuntimeException  if any errors occur during the deserialization process
     */
    public <T> @Nullable T load(@NotNull Path path, @NotNull T instance, @NotNull Strictness strictness) throws RuntimeException {
        final boolean strict = isStrict(strictness);
        try (FileConfig fileConfig = FileConfig.builder(path).sync().build()) {
            fileConfig.load();
            if (strict && detectsOnLoad(instance)) {
                // Checked on a scratch instance first, so that a refused load leaves the instance as
                // it was. Without a public no-argument constructor the instance itself is checked.
                final Object scratch = tryNewInstance(instance.getClass());
                if (scratch != null) {
                    loadFromConfig(fileConfig, scratch);
                    reportUnknownKeysOnLoad(path, fileConfig, scratch, true);
                    loadFromConfig(fileConfig, instance);
                    return instance;
                }
            }
            loadFromConfig(fileConfig, instance);
            reportUnknownKeysOnLoad(path, fileConfig, instance, strict);
            return instance;
        }
    }

    /**
     * Loads and deserializes a configuration file into an instance of the specified class type.
     * This method creates a new instance of the given class, loads the configuration from the
     * provided file path, and deserializes the loaded data into the instance fields.
     * <p>
     * The keys of the file that the model does not know are reported to the warning handler, as
     * {@code UNKNOWN_KEYS} not removed: the file is left as it is and the next save removes them. In
     * strict mode they make the load fail with an {@link NTConfigException}. To know them, the load
     * renders the loaded model in memory with the serializer. A {@link Saveable} or
     * {@link SaveableCommented} model is not checked, since that would run its {@code save}: its
     * unknown keys are reported by the next save.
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
     * @throws NTConfigException in strict mode, when the file has unknown keys
     * @throws RuntimeException  if the instance of the class cannot be created, or any errors occur
     *                           during the deserialization process
     */
    public <T> @NotNull T load(@NotNull Path path, @NotNull Class<T> clazz, @NotNull Strictness strictness) throws RuntimeException {
        try (FileConfig fileConfig = FileConfig.builder(path).sync().build()) {
            return load(fileConfig, clazz, strictness);
        }
    }

    /**
     * Loads and deserializes a configuration file into an instance of the specified class type.
     * This method creates a new instance of the given class, loads the configuration from the
     * provided file configuration, and deserializes the loaded data into the instance fields.
     * <p>
     * The keys of the file that the model does not know are reported to the warning handler, as
     * {@code UNKNOWN_KEYS} not removed: the file is left as it is and the next save removes them. In
     * strict mode they make the load fail with an {@link NTConfigException}. To know them, the load
     * renders the loaded model in memory with the serializer. A {@link Saveable} or
     * {@link SaveableCommented} model is not checked, since that would run its {@code save}: its
     * unknown keys are reported by the next save.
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
     * @throws NTConfigException in strict mode, when the file has unknown keys
     * @throws RuntimeException  if the instance of the class cannot be created, or any errors occur
     *                           during the deserialization process
     */
    public <T> @NotNull T load(@NotNull FileConfig fileConfig, @NotNull Class<T> clazz, @NotNull Strictness strictness)
            throws RuntimeException {
        final boolean strict = isStrict(strictness);
        T instance;
        try {
            instance = clazz.getDeclaredConstructor().newInstance();
        } catch (Exception e) {
            throw new RuntimeException("Failed to create instance of class: " + clazz.getName(), e);
        }
        fileConfig.load();
        loadFromConfig(fileConfig, instance);
        reportUnknownKeysOnLoad(fileConfig.getNioPath(), fileConfig, instance, strict);
        return instance;
    }

    /**
     * Detects the keys of a loaded tree that the model does not know, and reports them without
     * touching the file: they are removed by the next save, after a backup. The model is rendered
     * from the loaded instance, so the comparison follows the same rules as a save.
     * <p>
     * A {@link Saveable} or {@link SaveableCommented} model is not checked: its keys are written by
     * its own {@code save}, which a load must not run. Its unknown keys are reported by the next
     * save.
     *
     * @param path   the loaded file
     * @param tree   the loaded tree, after the migrations if any
     * @param model  the instance the tree was loaded into
     * @param strict whether unknown keys make the load fail
     * @return the unknown key paths, empty if there is none
     * @throws NTConfigException in strict mode, when the tree has unknown keys
     */
    private @NotNull List<String> reportUnknownKeysOnLoad(@NotNull Path path, @NotNull Config tree, @NotNull Object model, boolean strict) {
        if (!detectsOnLoad(model)) return List.of();
        final List<String> unknownKeys =
                UnknownKeyDetector.findUnknownPaths(tree, renderModel(model), versionKeys(model, namingStrategy), model, namingStrategy, this::isAdapted);
        if (unknownKeys.isEmpty()) return unknownKeys;
        if (strict) throw new NTConfigException(strictUnknownKeysOnLoadMessage(path, unknownKeys));
        warn(new NTConfigWarning(path, NTConfigWarning.Kind.UNKNOWN_KEYS, unknownKeys, null, false,
                describeUnknownKeysOnLoad(path, unknownKeys), null));
        return unknownKeys;
    }

    /**
     * Loads configuration data from the specified {@link FileConfig} into the given instance.
     * The method determines the appropriate loading mechanism based on the type of the instance provided.
     *
     * @param fileConfig the configuration file object from which data will be loaded; must not be null
     * @param instance the instance into which the configuration data will be loaded; must not be null
     * @param <T> the type of the instance object
     */
    private <T> void loadFromConfig(@NotNull FileConfig fileConfig, @NotNull T instance) throws NTConfigException {
        fileConfig.setSerdeContext(this.serdeContext);
        if (instance instanceof SaveableCommented saveableCommented)
            saveableCommented.load(commentedView(fileConfig));
        else if (instance instanceof Saveable saveable)
            saveable.load(fileConfig.unmodifiable());
        else {
            try {
                this.serdeContext.getDeserializer().deserializeFields(fileConfig, instance);
            } catch (SerdeException e) {
                throw new NTConfigException(SerdeErrorFormatter.buildSerdeMessage("deserialize", instance.getClass().getName(), e), e);
            }
        }
    }

    /**
     * Returns a read-only commented view of a loaded tree for a {@link SaveableCommented}. A format
     * without comments is copied into a commented tree that carries the serde context.
     *
     * @param config the loaded tree, with the serde context attached
     * @return a read-only view of the tree
     */
    private @NotNull UnmodifiableCommentedConfig commentedView(@NotNull Config config) {
        if (config instanceof CommentedConfig commentedConfig) return commentedConfig.unmodifiable();
        final CommentedConfig copy = CommentedConfig.copy(config);
        copy.setSerdeContext(this.serdeContext);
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
     * of the type, unless an adapter registered here writes that type.
     *
     * @param <T>     the type of the object to serialize/deserialize
     * @param <R>     the type of the serialized form
     * @param adapter the type adapter to register; must not be null
     */
    public <T, R> void registerTypeAdapter(@NotNull TypeAdapter<T, R> adapter) {
        this.serdeContext.registerTypeAdapter(adapter);
        this.typeAdapters.add(adapter);
    }

    /**
     * Returns whether a type adapter registered with {@link #registerTypeAdapter(TypeAdapter)} writes
     * a type, so that the unknown key detection does not derive the keys of that type from its
     * fields.
     *
     * @param type the declared type
     * @return true if an adapter handles the type
     */
    private boolean isAdapted(@NotNull Type type) {
        for (TypeAdapter<?, ?> adapter : typeAdapters) {
            if (adapter.canHandle(type)) return true;
        }
        return false;
    }

    /**
     * Returns the SerdeContext used by this NTConfig.
     * <p>
     * The SerdeContext is automatically attached to configs during save/load
     * operations,
     * enabling typed operations like {@code config.setTyped()} and
     * {@code config.getTyped()}.
     *
     * @return the SerdeContext; never null
     */
    public @NotNull SerdeContext getSerdeContext() {
        return this.serdeContext;
    }

    /**
     * Registers a configuration format with its associated file extensions.
     *
     * @param form       The configuration format to register; must not be null.
     * @param extensions The file extensions associated with the format; at least one must be provided.
     * @throws IllegalArgumentException If no extensions are provided.
     */
    public void registerFormat(@NotNull ConfigFormat<?> form, @NotNull String... extensions) throws IllegalArgumentException {
        if (extensions.length == 0) throw new IllegalArgumentException("At least one extension must be provided");
        formatRegistry.register(form, extensions);
    }

    /**
     * Sets the naming strategy to be used by both the object serializer and object deserializer.
     *
     * @param strategy the naming strategy to apply; must not be null
     */
    public void setNamingStrategy(@NotNull NamingStrategy strategy) {
        this.serdeContext.getSerializer().setNamingStrategy(strategy);
        this.serdeContext.getDeserializer().setNamingStrategy(strategy);
        this.namingStrategy = strategy;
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
     * Writes replace the file atomically, as {@link #save(Path, Object)} does. The unknown keys of the
     * migrated tree are reported: removed by the write when the file is written, only reported (and
     * left in the file) otherwise, see {@link #load(Path, Class)}.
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
            try (var fileConfig = save(path, currentTemplate, null, null, strict).fileConfig()) {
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

            var rawResult = migrationManager.migrateRaw(path, fileConfig, clazz, currentTemplate, strategy, namingStrategy, this::warn);

            Config templateConfig = Config.inMemory();
            serializeToConfig(templateConfig, currentTemplate);

            Config mergedForLoad = strategy == MergeStrategy.OVERRIDE ? templateConfig : configTreeMerger.mergeWithDefaults(templateConfig, fileConfig);

            T instance = newInstance(clazz);
            loadFromMergedConfig(fileConfig, mergedForLoad, instance);

            boolean mergedMissing = false;
            if (strategy == MergeStrategy.MERGE_MISSING_ONLY) {
                var mergeResult = configTreeMerger.mergeMissingOnly(fileConfig, templateConfig);
                mergedMissing = mergeResult.wasMerged();
            }

            boolean changed = rawResult.wasMigrated() || mergedMissing || strategy == MergeStrategy.OVERRIDE;
            List<String> unknownKeys;
            Path backupPath = rawResult.backupPath();
            if (changed || alwaysSave) {
                // The migrated tree is what the file currently holds: unknown keys are detected on it,
                // after the whole migration chain, so that renamed keys are not reported.
                var saved = strategy == MergeStrategy.OVERRIDE
                        ? save(path, currentTemplate, fileConfig, backupPath, strict)
                        : save(path, instance, fileConfig, backupPath, strict);
                saved.fileConfig().close();
                unknownKeys = saved.unknownKeys();
                if (backupPath == null) backupPath = saved.backupPath();
            } else {
                unknownKeys = reportUnknownKeysOnLoad(path, fileConfig, instance, strict);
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
     * @return the new instance, or null when there is no such constructor or it fails
     */
    private static @Nullable Object tryNewInstance(@NotNull Class<?> clazz) {
        if (!Modifier.isPublic(clazz.getModifiers())) return null;
        try {
            final var constructor = clazz.getConstructor();
            return constructor.newInstance();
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

    private <T> void serializeToConfig(@NotNull Config target, @NotNull T template) throws NTConfigException {
        try {
            serdeContext.getSerializer().serializeFields(template, target);
        } catch (SerdeException e) {
            throw new NTConfigException(SerdeErrorFormatter.buildSerdeMessage("serialize", template.getClass().getName(), e), e);
        }
    }

    private <T> void loadFromMergedConfig(@NotNull FileConfig fileConfig, @NotNull Config mergedConfig, @NotNull T instance) throws NTConfigException {
        fileConfig.setSerdeContext(this.serdeContext);
        if (instance instanceof SaveableCommented saveableCommented) {
            saveableCommented.load(commentedView(fileConfig));
        } else if (instance instanceof Saveable saveable) {
            saveable.load(fileConfig.unmodifiable());
        } else {
            try {
                this.serdeContext.getDeserializer().deserializeFields(mergedConfig, instance);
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
     * A load cannot check the unknown keys of a root {@link Saveable} or {@link SaveableCommented}
     * model, since that would run its {@code save}: a strict load of such a model succeeds whatever
     * keys the file holds, and only the next save refuses them.
     * <p>
     * These methods have an overload taking a {@link Strictness} as last parameter, which changes
     * the strict mode for that call only: {@link #save(Path, Object, Strictness)},
     * {@link #save(FileConfig, Object, Strictness)}, {@link #load(Path, Object, Strictness)},
     * {@link #load(Path, Class, Strictness)}, {@link #load(FileConfig, Class, Strictness)},
     * {@link #migrateAndLoad(Path, Class, Object, MergeStrategy, Strictness)} and
     * {@link #loadAndUpdate(Path, Class, Object, MergeStrategy, Strictness)}. The other overloads,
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
     * Returns the top-level keys of the version field of a model that are never reported as unknown:
     * the key the serializer writes for it, and the raw field name, under which older versions of
     * NTConfig read the version and which {@link VersionUtils#extractVersion(Config, Class,
     * NamingStrategy)} still reads when the first one is missing.
     *
     * @param config         the configuration object
     * @param namingStrategy the naming strategy of the file
     * @return the version keys, empty when the model has no version field
     */
    private static @NotNull Set<String> versionKeys(@NotNull Object config, @NotNull NamingStrategy namingStrategy) {
        final var versionField = VersionUtils.findVersionField(config.getClass());
        if (versionField == null) return Set.of();
        return Set.copyOf(List.of(ConfigKeys.keyOf(versionField, namingStrategy), versionField.getName()));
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

    static @NotNull String describeUnknownKeysOnLoad(@NotNull Path configPath, @NotNull List<String> unknownPaths) {
        return "Unknown configuration key(s) in " + configPath + ": " + String.join(", ", unknownPaths)
                + ". They are not used and the file was left unchanged; the next save will remove them, after a backup of the file.";
    }

    private static @NotNull String strictUnknownKeysOnLoadMessage(@NotNull Path configPath, @NotNull List<String> unknownPaths) {
        return "Unknown configuration key(s) in " + configPath + ": " + String.join(", ", unknownPaths)
                + ". Strict mode is enabled, the configuration was not loaded.";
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
