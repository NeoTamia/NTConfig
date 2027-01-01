package re.neotamia.config.migration.core;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.config.NTConfigWarning;
import re.neotamia.config.NTConfigWarningHandler;
import re.neotamia.config.backup.BackupManager;
import re.neotamia.config.migration.hook.MigrationHook;
import re.neotamia.config.migration.step.IConfigMigrationStep;
import re.neotamia.config.migration.version.MigrationVersion;
import re.neotamia.config.migration.version.VersionUtils;
import re.neotamia.config.registry.ConfigMigrationRegistry;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.serde.NamingStrategy;
import re.neotamia.schema.validate.ValidationReport;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Main manager for raw configuration migration operations.
 * Coordinates version detection, backup creation, and callbacks.
 */
public class ConfigMigrationManager {
    private static final System.Logger LOGGER = System.getLogger("re.neotamia.config");
    private final BackupManager backupManager;
    private final @NotNull ConfigMigrationRegistry migrationRegistry;
    private final @NotNull List<MigrationHook> hooks;
    private MergeStrategy defaultMergeStrategy = MergeStrategy.MERGE_MISSING_ONLY;
    private MissingStepPolicy missingStepPolicy = MissingStepPolicy.FAIL;

    /**
     * Creates a migration manager with a custom backup manager.
     *
     * @param backupManager the backup manager to use
     */
    public ConfigMigrationManager(@NotNull BackupManager backupManager) {
        this.backupManager = backupManager;
        this.migrationRegistry = new ConfigMigrationRegistry();
        this.hooks = new ArrayList<>();
    }

    /**
     * Creates a migration manager using the default backup directory.
     */
    public ConfigMigrationManager() {
        this(new BackupManager(Path.of("config-backups")));
    }

    /**
     * Registers migration steps for the given configuration class.
     *
     * @param clazz the configuration class
     * @param steps the migration steps
     * @param <T>   the configuration type
     */
    public <T> void registerMigrationSteps(@NotNull Class<T> clazz, @NotNull IConfigMigrationStep... steps) {
        migrationRegistry.register(clazz, steps);
    }

    /**
     * Returns the migration registry.
     *
     * @return the registry
     */
    public @NotNull ConfigMigrationRegistry getMigrationRegistry() {
        return migrationRegistry;
    }

    /**
     * Adds a migration hook.
     *
     * @param hook the hook to add
     */
    public void addHook(@Nullable MigrationHook hook) {
        if (hook != null)
            hooks.add(hook);
    }

    /**
     * Removes a migration hook.
     *
     * @param hook the hook to remove
     */
    public void removeHook(MigrationHook hook) {
        hooks.remove(hook);
    }

    /**
     * Clears all registered hooks.
     */
    public void clearHooks() {
        hooks.clear();
    }

    /**
     * Returns the default merge strategy.
     *
     * @return the default merge strategy
     */
    public @NotNull MergeStrategy getDefaultMergeStrategy() {
        return defaultMergeStrategy;
    }

    /**
     * Sets the default merge strategy.
     *
     * @param defaultMergeStrategy the strategy to use
     */
    public void setDefaultMergeStrategy(@Nullable MergeStrategy defaultMergeStrategy) {
        this.defaultMergeStrategy = defaultMergeStrategy != null ? defaultMergeStrategy : MergeStrategy.MERGE_MISSING_ONLY;
    }

    /**
     * Returns the missing step policy.
     *
     * @return the missing step policy
     */
    public @NotNull MissingStepPolicy getMissingStepPolicy() {
        return missingStepPolicy;
    }

    /**
     * Sets the missing step policy.
     *
     * @param missingStepPolicy the policy to use
     */
    public void setMissingStepPolicy(@Nullable MissingStepPolicy missingStepPolicy) {
        this.missingStepPolicy = missingStepPolicy != null ? missingStepPolicy : MissingStepPolicy.FAIL;
    }

    /**
     * Returns the backup manager.
     *
     * @return the backup manager
     */
    public BackupManager getBackupManager() {
        return backupManager;
    }

    /**
     * Performs migration of a raw NightConfig tree using registered migration steps.
     *
     * @param configPath     the path to the configuration file
     * @param rawConfig      the raw config to mutate
     * @param configClass    the configuration class
     * @param currentTemplate the current configuration template
     * @param strategy       the merge strategy (for hooks and backup context)
     * @param namingStrategy the naming strategy used for serialization (nullable)
     * @param <T>            the configuration type
     * @return the raw migration result
     */
    public <T> @NotNull RawMigrationResult migrateRaw(@NotNull Path configPath, @NotNull Config rawConfig, @NotNull Class<T> configClass,
                                                      @NotNull T currentTemplate, @Nullable MergeStrategy strategy, @Nullable NamingStrategy namingStrategy) {
        return migrateRaw(configPath, rawConfig, configClass, currentTemplate, strategy, namingStrategy, null);
    }

    /**
     * Performs migration of a raw NightConfig tree using registered migration steps, reporting the
     * failures of the migration hooks to the given handler.
     * <p>
     * A hook that throws never fails the migration: the failure is reported as a
     * {@link NTConfigWarning.Kind#MIGRATION_HOOK_FAILED} warning, and the migration goes on. A handler
     * that throws in turn is logged with {@link System.Logger}: it never fails the migration either.
     * {@link re.neotamia.config.NTConfig} passes its own warning handler here.
     *
     * @param configPath      the path to the configuration file
     * @param rawConfig       the raw config to mutate
     * @param configClass     the configuration class
     * @param currentTemplate the current configuration template
     * @param strategy        the merge strategy (for hooks and backup context)
     * @param namingStrategy  the naming strategy used for serialization (nullable)
     * @param warningHandler  the handler receiving the failures of the hooks, or null to log them
     *                        with {@link System.Logger}
     * @param <T>             the configuration type
     * @return the raw migration result
     */
    public <T> @NotNull RawMigrationResult migrateRaw(@NotNull Path configPath, @NotNull Config rawConfig, @NotNull Class<T> configClass,
                                                      @NotNull T currentTemplate, @Nullable MergeStrategy strategy, @Nullable NamingStrategy namingStrategy,
                                                      @Nullable NTConfigWarningHandler warningHandler) {
        final HookRunner hookRunner = new HookRunner(configPath, warningHandler != null ? warningHandler : NTConfigWarningHandler.logging());
        if (strategy == null) {
            strategy = defaultMergeStrategy;
        }

        MigrationVersion loadedVersion = VersionUtils.extractVersion(rawConfig, configClass, namingStrategy);
        MigrationVersion currentVersion = VersionUtils.extractVersion(currentTemplate);
        if (currentVersion == null) {
            currentVersion = VersionUtils.getDefaultVersion(configClass);
        }

        if (loadedVersion == null) {
            loadedVersion = VersionUtils.getDefaultVersion(configClass);
        }

        if (loadedVersion == null && currentVersion == null) {
            hookRunner.call(h -> h.onNoMigrationNeeded(configPath, null));
            return new RawMigrationResult(rawConfig, false, null, null, null);
        }

        if (loadedVersion == null && currentVersion != null) {
            loadedVersion = new MigrationVersion("1");
        }

        if (currentVersion != null && loadedVersion != null && loadedVersion.isEqualTo(currentVersion)) {
            final MigrationVersion finalCurrentVersion = currentVersion;
            hookRunner.call(h -> h.onNoMigrationNeeded(configPath, finalCurrentVersion));
            return new RawMigrationResult(rawConfig, false, loadedVersion, currentVersion, null);
        }

        if (currentVersion == null || loadedVersion == null) {
            hookRunner.call(h -> h.onNoMigrationNeeded(configPath, null));
            return new RawMigrationResult(rawConfig, false, loadedVersion, currentVersion, null);
        }

        List<IConfigMigrationStep> steps = migrationRegistry.getSteps(configClass);
        if (steps.isEmpty()) {
            if (loadedVersion.isEqualTo(currentVersion)) {
                final MigrationVersion finalCurrentVersion = currentVersion;
                hookRunner.call(h -> h.onNoMigrationNeeded(configPath, finalCurrentVersion));
                return new RawMigrationResult(rawConfig, false, loadedVersion, currentVersion, null);
            }
            final MigrationVersion finalLoadedVersion = loadedVersion;
            final MigrationVersion finalCurrentVersion = currentVersion;
            final MergeStrategy finalStrategy = strategy;
            try {
                hookRunner.call(h -> h.beforeMigration(configPath, finalLoadedVersion, finalCurrentVersion, finalStrategy));
                Path backupPath = null;
                if (backupManager.enabled())
                    backupPath = backupManager.createBackup(configPath, loadedVersion);
                final Path finalBackupPath = backupPath;
                hookRunner.call(h -> h.afterBackup(configPath, finalBackupPath, finalLoadedVersion, finalCurrentVersion));
                VersionUtils.setVersion(rawConfig, configClass, namingStrategy, currentVersion);
                hookRunner.call(h -> h.afterMigration(configPath, finalBackupPath, finalLoadedVersion, finalCurrentVersion, finalStrategy));
                return new RawMigrationResult(rawConfig, true, loadedVersion, currentVersion, backupPath);
            } catch (Exception e) {
                hookRunner.call(h -> h.onMigrationFailed(configPath, finalLoadedVersion, finalCurrentVersion, finalStrategy, e));
                throw new RuntimeException("Migration failed for " + configPath, e);
            }
        }

        MigrationPlan plan = buildPlan(steps, loadedVersion, currentVersion);
        if (!plan.reachedTarget() && missingStepPolicy == MissingStepPolicy.FAIL) {
            throw new RuntimeException("Missing migration step for version " + plan.finalVersion() + " -> " + currentVersion);
        }
        if (plan.steps().isEmpty()) {
            if (missingStepPolicy == MissingStepPolicy.FAIL) {
                throw new RuntimeException("Missing migration step for version " + loadedVersion + " -> " + currentVersion);
            }
            final MigrationVersion finalLoadedVersion = loadedVersion;
            hookRunner.call(h -> h.onNoMigrationNeeded(configPath, finalLoadedVersion));
            return new RawMigrationResult(rawConfig, false, loadedVersion, loadedVersion, null);
        }

        final MigrationVersion finalLoadedVersion = loadedVersion;
        final MigrationVersion finalCurrentVersion = currentVersion;
        final MergeStrategy finalStrategy = strategy;

        try {
            hookRunner.call(h -> h.beforeMigration(configPath, finalLoadedVersion, finalCurrentVersion, finalStrategy));

            Path backupPath = null;
            if (backupManager.enabled())
                backupPath = backupManager.createBackup(configPath, loadedVersion);

            final Path finalBackupPath = backupPath;
            hookRunner.call(h -> h.afterBackup(configPath, finalBackupPath, finalLoadedVersion, finalCurrentVersion));

            MigrationVersion versionCursor = loadedVersion;
            boolean migrated = false;
            for (IConfigMigrationStep step : plan.steps()) {
                step.migrate(rawConfig);
                migrated = true;
                versionCursor = step.toVersion();
            }

            MigrationVersion resultVersion = versionCursor;
            if (plan.reachedTarget()) {
                VersionUtils.setVersion(rawConfig, configClass, namingStrategy, currentVersion);
                resultVersion = currentVersion;
            }

            hookRunner.call(h -> h.afterMigration(configPath, finalBackupPath, finalLoadedVersion, finalCurrentVersion, finalStrategy));
            return new RawMigrationResult(rawConfig, migrated, loadedVersion, resultVersion, backupPath);

        } catch (Exception e) {
            hookRunner.call(h -> h.onMigrationFailed(configPath, finalLoadedVersion, finalCurrentVersion, finalStrategy, e));
            throw new RuntimeException("Migration failed for " + configPath, e);
        }
    }

    /**
     * Calls the hooks of one migration. A hook that throws is reported to the warning handler of the
     * migration and never fails it.
     */
    private final class HookRunner {
        private final @NotNull Path configPath;
        private final @NotNull NTConfigWarningHandler warningHandler;

        private HookRunner(@NotNull Path configPath, @NotNull NTConfigWarningHandler warningHandler) {
            this.configPath = configPath;
            this.warningHandler = warningHandler;
        }

        /**
         * Reports a hook failure. The handler NTConfig passes is already guarded; a handler given
         * directly to {@code migrateRaw} is guarded here, so that it never fails the migration.
         */
        private void report(@NotNull NTConfigWarning warning) {
            try {
                warningHandler.onWarning(warning);
            } catch (VirtualMachineError e) {
                throw e;
            } catch (Throwable e) {
                LOGGER.log(System.Logger.Level.WARNING, "The warning handler failed on: " + warning.message(), e);
            }
        }

        private void call(@NotNull HookConsumer consumer) {
            for (MigrationHook hook : hooks) {
                try {
                    consumer.accept(hook);
                } catch (Exception e) {
                    final String message = "Migration hook " + hook.getClass().getName() + " failed for " + configPath + ": "
                            + e + ". The migration goes on.";
                    report(new NTConfigWarning(configPath, NTConfigWarning.Kind.MIGRATION_HOOK_FAILED, List.of(), null, false, message, e,
                            ValidationReport.empty()));
                }
            }
        }
    }

    @FunctionalInterface
    private interface HookConsumer {
        void accept(MigrationHook hook);
    }

    private @NotNull MigrationPlan buildPlan(@NotNull List<IConfigMigrationStep> steps, @NotNull MigrationVersion from, @NotNull MigrationVersion target) {
        if (from.isNewerThan(target)) {
            throw new IllegalArgumentException("Cannot migrate from newer version " + from + " to older version " + target);
        }
        Map<MigrationVersion, IConfigMigrationStep> byFrom = new HashMap<>();
        for (IConfigMigrationStep step : steps) {
            IConfigMigrationStep existing = byFrom.put(step.fromVersion(), step);
            if (existing != null) {
                throw new IllegalArgumentException("Duplicate migration step for version " + step.fromVersion());
            }
        }
        List<IConfigMigrationStep> plan = new ArrayList<>();
        MigrationVersion cursor = from;
        boolean reachedTarget = cursor.isEqualTo(target);
        while (!reachedTarget) {
            IConfigMigrationStep step = byFrom.get(cursor);
            if (step == null) break;
            if (!step.toVersion().isNewerThan(cursor)) {
                throw new IllegalArgumentException("Migration step " + step.description() + " does not advance version");
            }
            plan.add(step);
            cursor = step.toVersion();
            reachedTarget = cursor.isEqualTo(target);
        }
        return new MigrationPlan(plan, cursor, reachedTarget);
    }

    private record MigrationPlan(@NotNull List<IConfigMigrationStep> steps, @NotNull MigrationVersion finalVersion, boolean reachedTarget) {}

    /**
     * Result of a migration operation.
     *
     * @param <T>         the configuration type
     * @param config      the migrated configuration instance
     * @param migrated    whether the content changed: a migration step ran, missing values were
     *                    merged or the strategy is {@code OVERRIDE}; the file was then written
     * @param oldVersion  the version before migration
     * @param newVersion  the version after migration
     * @param backupPath  the backup path, if any
     * @param unknownKeys the keys that the file had but the model does not know, already reported to
     *                    the warning handler of the {@code NTConfig} instance; removed from the file
     *                    when the operation wrote it ({@link #wasWritten()}), left in it otherwise;
     *                    empty if none
     * @param written     whether the call wrote the file, for any reason: a migration, a merge, an
     *                    {@code OVERRIDE}, a missing file created from the template, or the save
     *                    that {@code loadAndUpdate} always does. It can be true while
     *                    {@code migrated} is false
     */
    public record MigrationResult<T>(T config, boolean migrated, MigrationVersion oldVersion, MigrationVersion newVersion, Path backupPath,
                                     @NotNull List<String> unknownKeys, boolean written) {
        /**
         * Checks the unknown keys list, which a caller may leave null, and copies it so that later
         * changes of the given list do not leak into the result.
         */
        public MigrationResult {
            unknownKeys = unknownKeys != null ? List.copyOf(unknownKeys) : List.of();
        }

        /**
         * Creates a result that wrote the file exactly when it migrated it.
         *
         * @param config      the migrated configuration instance
         * @param migrated    whether migration was performed, which also tells whether the file was
         *                    written
         * @param oldVersion  the version before migration
         * @param newVersion  the version after migration
         * @param backupPath  the backup path, if any
         * @param unknownKeys the unknown keys reported, may be null for none
         */
        public MigrationResult(T config, boolean migrated, MigrationVersion oldVersion, MigrationVersion newVersion, Path backupPath,
                               List<String> unknownKeys) {
            this(config, migrated, oldVersion, newVersion, backupPath, unknownKeys, migrated);
        }

        /**
         * Creates a result without unknown keys, that wrote the file exactly when it migrated it.
         *
         * @param config     the migrated configuration instance
         * @param migrated   whether migration was performed
         * @param oldVersion the version before migration
         * @param newVersion the version after migration
         * @param backupPath the backup path, if any
         */
        public MigrationResult(T config, boolean migrated, MigrationVersion oldVersion, MigrationVersion newVersion, Path backupPath) {
            this(config, migrated, oldVersion, newVersion, backupPath, List.of());
        }

        /**
         * Returns whether migration was performed.
         *
         * @return true if migration occurred
         */
        public boolean wasMigrated() {
            return migrated;
        }

        /**
         * Returns whether the call wrote the file, whatever the reason: a migration, a merge, an
         * {@code OVERRIDE}, a missing file created from the template, or the save that
         * {@code loadAndUpdate} always does. Unlike {@link #wasMigrated()}, it is true whenever the
         * file on disk was replaced.
         *
         * @return true if the file was written
         */
        public boolean wasWritten() {
            return written;
        }

        /**
         * Returns whether a backup was created.
         *
         * @return true if a backup exists
         */
        public boolean hasBackup() {
            return backupPath != null;
        }

        /**
         * Returns whether the file had keys that the model does not know.
         *
         * @return true if unknown keys were reported
         */
        public boolean hasUnknownKeys() {
            return !unknownKeys.isEmpty();
        }

        @Override
        public @NotNull String toString() {
            return "MigrationResult{" +
                    "config=" + config +
                    ", migrated=" + migrated +
                    ", oldVersion=" + oldVersion +
                    ", newVersion=" + newVersion +
                    ", backupPath=" + backupPath +
                    ", unknownKeys=" + unknownKeys +
                    ", written=" + written +
                    '}';
        }
    }

    /**
     * Result of a raw config migration operation.
     *
     * @param config     the raw config instance
     * @param migrated   whether migration was performed
     * @param oldVersion the version before migration
     * @param newVersion the version after migration
     * @param backupPath the backup path, if any
     */
    public record RawMigrationResult(@NotNull Config config, boolean migrated, @Nullable MigrationVersion oldVersion,
                                     @Nullable MigrationVersion newVersion, @Nullable Path backupPath) {
        /**
         * Returns whether migration was performed.
         *
         * @return true if migration occurred
         */
        public boolean wasMigrated() {
            return migrated;
        }

        /**
         * Returns whether a backup was created.
         *
         * @return true if a backup exists
         */
        public boolean hasBackup() {
            return backupPath != null;
        }
    }
}
