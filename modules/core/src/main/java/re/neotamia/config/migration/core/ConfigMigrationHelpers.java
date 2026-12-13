package re.neotamia.config.migration.core;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.ConfigComments;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.utils.StringUtils;

/**
 * Helper methods for common raw-config migration operations.
 */
public final class ConfigMigrationHelpers {
    /**
     * Utility class for migration helpers.
     */
    private ConfigMigrationHelpers() {
    }

    /**
     * Renames a configuration path (moves value and removes the old key).
     * <p>
     * On a {@link CommentedConfig} every comment of the old path (above the key, at the end of the line,
     * on its list items, the blank lines before it) is carried over to the new one.
     *
     * @param config   the config to mutate
     * @param fromPath source path
     * @param toPath   target path
     * @return true if the value was moved, false otherwise
     */
    public static boolean rename(@NotNull Config config, @NotNull String fromPath, @NotNull String toPath) {
        return move(config, fromPath, toPath, false);
    }

    /**
     * Moves a configuration value from one path to another.
     * <p>
     * On a {@link CommentedConfig} every comment of the old path (above the key, at the end of the line,
     * on its list items, the blank lines before it) is carried over to the new one.
     *
     * @param config    the config to mutate
     * @param fromPath  source path
     * @param toPath    target path
     * @param overwrite whether to overwrite an existing value at the target
     * @return true if the value was moved, false otherwise
     */
    public static boolean move(@NotNull Config config, @NotNull String fromPath, @NotNull String toPath, boolean overwrite) {
        Object value = config.get(fromPath);
        if (value == null) return false;
        if (!overwrite && config.get(toPath) != null) return false;
        config.set(toPath, value);
        // Every comment of the entry follows it: above, at the end of the line, its list items...
        if (config instanceof CommentedConfig commentedConfig)
            ConfigComments.move(commentedConfig, StringUtils.split(fromPath, '.'), StringUtils.split(toPath, '.'));
        config.remove(fromPath);
        return true;
    }

    /**
     * Copies a configuration value from one path to another.
     * <p>
     * On a {@link CommentedConfig} the comment of the source path is copied too.
     *
     * @param config    the config to mutate
     * @param fromPath  source path
     * @param toPath    target path
     * @param overwrite whether to overwrite an existing value at the target
     * @return true if the value was copied, false otherwise
     */
    public static boolean copy(@NotNull Config config, @NotNull String fromPath, @NotNull String toPath, boolean overwrite) {
        Object value = config.get(fromPath);
        if (value == null) return false;
        if (!overwrite && config.get(toPath) != null) return false;
        config.set(toPath, value);
        writeComment(config, toPath, readComment(config, fromPath));
        return true;
    }

    /**
     * Wraps a scalar value into an object under the provided nested key.
     * <p>
     * Example: {@code server = "monserver"} -> {@code server = { id = "monserver" }}.
     * On a {@link CommentedConfig} the comment of the wrapped value follows it under the nested key.
     *
     * @param config   the config to mutate
     * @param path     the path to wrap
     * @param nestedKey the nested key to use for the old value
     * @return true if wrapping was performed, false otherwise
     */
    public static boolean wrapValue(@NotNull Config config, @NotNull String path, @NotNull String nestedKey) {
        Object value = config.get(path);
        if (value == null) return false;
        if (value instanceof Config) return false;
        String comment = readComment(config, path);
        Config wrapper = createSubConfig(config);
        wrapper.set(nestedKey, value);
        config.set(path, wrapper);
        writeComment(config, path + "." + nestedKey, comment);
        removeComment(config, path);
        return true;
    }

    /**
     * Removes the comment attached to a path, so that the comment coming from the model
     * (the {@code @SerdeComment} annotation) applies again when the config is written.
     *
     * @param config the config to mutate
     * @param path   the path whose comment to drop
     */
    public static void resetComment(@NotNull Config config, @NotNull String path) {
        if (config instanceof CommentedConfig commentedConfig) commentedConfig.removeComment(path);
    }

    /**
     * Sets the comment attached to a path. When the config is written, this comment wins over the
     * one coming from the model (the {@code @SerdeComment} annotation).
     *
     * @param config the config to mutate
     * @param path   the path whose comment to set
     * @param text   the comment to set
     */
    public static void setComment(@NotNull Config config, @NotNull String path, @NotNull String text) {
        if (config instanceof CommentedConfig commentedConfig) commentedConfig.setComment(path, text);
    }

    private static @Nullable String readComment(@NotNull Config config, @NotNull String path) {
        return config instanceof CommentedConfig commentedConfig ? commentedConfig.getComment(path) : null;
    }

    private static void writeComment(@NotNull Config config, @NotNull String path, @Nullable String comment) {
        if (comment != null && config instanceof CommentedConfig commentedConfig) commentedConfig.setComment(path, comment);
    }

    private static void removeComment(@NotNull Config config, @NotNull String path) {
        if (config instanceof CommentedConfig commentedConfig) commentedConfig.removeComment(path);
    }

    /**
     * Creates an empty sub-config compatible with the provided config type.
     *
     * @param parent the parent config
     * @return a new empty config
     */
    public static @NotNull Config createSubConfig(@NotNull Config parent) {
        if (parent instanceof CommentedConfig) {
            return CommentedConfig.inMemory();
        }
        return Config.inMemory();
    }

    /**
     * Reads a configuration value at the given path.
     *
     * @param config the config to read
     * @param path   the path
     * @return the value or null if missing
     */
    public static @Nullable Object read(@NotNull Config config, @NotNull String path) {
        return config.get(path);
    }
}
