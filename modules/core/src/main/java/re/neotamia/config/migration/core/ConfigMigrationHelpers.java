package re.neotamia.config.migration.core;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.config.ConfigKeys;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.ConfigComments;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.serde.NamingStrategy;
import re.neotamia.nightconfig.core.utils.StringUtils;

import java.lang.reflect.Field;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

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
     * Renames the keys of a configuration from one naming convention to another, following the
     * fields of a model class: for each field the serializer writes, the key
     * {@code from.transformName(name)} becomes {@code to.transformName(name)}, with its comments on a
     * {@link CommentedConfig}. It is the migration step of a change of naming strategy, for
     * instance a file written in camelCase that the model now reads in kebab-case.
     * <p>
     * It walks the model recursively, guided by the declared types of the fields:
     * <ul>
     *   <li>a field whose type is a model class is a section: its keys are renamed too;</li>
     *   <li>a list, any {@link Iterable} or an array of sections, which the serializer writes as a
     *       list, has the keys of each element renamed, through nested lists too; the wildcards
     *       Kotlin puts in nested types ({@code List<? extends List<Item>>}) are unwrapped;</li>
     *   <li>the keys of a {@link java.util.Map} are data, not field names: they are never renamed,
     *       but the values of a map whose value type is a model class are sections, as the
     *       serializer writes them, and have their keys renamed;</li>
     *   <li>a field whose key an annotation fixes, {@code @SerdeKey} or a non-blank
     *       {@code @SerdeConfig} key, keeps it, since no naming strategy changes it; the section it
     *       holds is still walked. The key of a field with {@code @SerdeWords}, or with a blank
     *       {@code @SerdeConfig} key, is renamed as any other: the strategy builds both keys, from
     *       the words or from the field name;</li>
     *   <li>a field the serializer never writes, {@code transient} or {@code @SerdeSkip} (always),
     *       is ignored;</li>
     *   <li>the value of a field whose type is an interface, an abstract class, a JDK or Kotlin type,
     *       is not walked: its keys are not known from the declared type.</li>
     * </ul>
     * The keys that no field of the model names, the unknown keys, are left untouched: the next
     * save reports them. A key is never overwritten: when the target key already exists, both stay,
     * the target wins and the source is then reported as an unknown key, and backed up, by the save
     * that follows the migration.
     * <p>
     * This overload walks into the value of every model class. A type written by a type adapter
     * holds the keys the adapter writes, not those of its fields: use
     * {@link #renameKeys(Config, Class, NamingStrategy, NamingStrategy, Predicate)} with
     * {@code ntConfig::hasTypeAdapter} to leave those values untouched.
     * <p>
     * The walk uses the <em>current</em> model: register the step that calls it last, after the
     * steps that rename or move other keys, or rename by hand, with {@link #rename}, the keys of the
     * fields whose name changed since the file was written. The version key is renamed as any other
     * field; the migration then writes the new version under the key of the current strategy.
     *
     * <p>
     * Give the strategy the file was really written with. For a file whose keys are the field names,
     * that is {@link NamingStrategy#IDENTITY}, the strategy that never changes a key.
     * {@link NamingStrategy#CAMEL_CASE} reads such a file too, since it keeps a name that is already
     * camelCase as it is ({@code serverURL}, {@code useSSL}, {@code posX}), but it rewrites a name
     * written with separators or in capitals ({@code max_players} becomes {@code maxPlayers}).
     *
     * @param config the configuration to mutate, the root of the file
     * @param model  the model class the root of the file maps to
     * @param from   the naming strategy the file was written with
     * @param to     the naming strategy of the model now
     * @return the number of keys renamed
     */
    public static int renameKeys(@NotNull Config config, @NotNull Class<?> model, @NotNull NamingStrategy from, @NotNull NamingStrategy to) {
        return renameKeys(config, model, from, to, type -> false);
    }

    /**
     * Renames the keys of a configuration from one naming convention to another, following the
     * fields of a model class, as {@link #renameKeys(Config, Class, NamingStrategy, NamingStrategy)}
     * does, without walking into the values of the opaque types.
     * <p>
     * An opaque type is written by a type adapter: its value holds the keys the adapter writes, not
     * those of its fields, so the key of a field of that type is renamed but its value is left as it
     * is. Pass {@code ntConfig::hasTypeAdapter} to use the adapters registered on an
     * {@link re.neotamia.config.NTConfig}.
     *
     * @param config the configuration to mutate, the root of the file
     * @param model  the model class the root of the file maps to
     * @param from   the naming strategy the file was written with
     * @param to     the naming strategy of the model now
     * @param opaque tells whether a declared type is written by a type adapter, and is not walked
     * @return the number of keys renamed
     */
    public static int renameKeys(@NotNull Config config, @NotNull Class<?> model, @NotNull NamingStrategy from, @NotNull NamingStrategy to,
                                 @NotNull Predicate<Type> opaque) {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(opaque, "opaque");
        return renameSection(config, model, from, to, opaque);
    }

    private static int renameSection(@NotNull Config section, @NotNull Class<?> type, @NotNull NamingStrategy from, @NotNull NamingStrategy to,
                                     @NotNull Predicate<Type> opaque) {
        int renamed = 0;
        for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            for (final Field field : current.getDeclaredFields()) {
                if (ConfigKeys.isIgnoredBySerde(field)) continue;
                String key;
                if (ConfigKeys.hasFixedKey(field)) {
                    key = ConfigKeys.keyOf(field, null);
                } else {
                    // The key of the field under each strategy: the name of the field, or the words
                    // of its `@SerdeWords`, joined by the strategy.
                    final String fromKey = ConfigKeys.keyOf(field, from);
                    key = ConfigKeys.keyOf(field, to);
                    if (!fromKey.equals(key) && moveKey(section, fromKey, key)) renamed++;
                }
                final Type fieldType = field.getGenericType();
                if (!isOpaque(opaque, fieldType)) renamed += renameValue(section.get(Collections.singletonList(key)), fieldType, from, to, opaque);
            }
        }
        return renamed;
    }

    private static int renameValue(@Nullable Object value, @Nullable Type type, @NotNull NamingStrategy from, @NotNull NamingStrategy to,
                                   @NotNull Predicate<Type> opaque) {
        final Type resolved = resolve(type);
        final Class<?> raw = rawClass(resolved);
        if (value == null || raw == null || isOpaque(opaque, resolved)) return 0;
        // The same order as the standard serializers of night-config: a map, then any iterable or
        // array, written as a list.
        if (Map.class.isAssignableFrom(raw)) {
            // The keys of a map are data: only the sections it holds are walked.
            if (!(value instanceof Config map)) return 0;
            final Type valueType = resolved instanceof ParameterizedType parameterized && parameterized.getActualTypeArguments().length == 2
                    ? resolve(parameterized.getActualTypeArguments()[1])
                    : null;
            int renamed = 0;
            for (final var entry : map.entrySet()) renamed += renameValue(entry.getRawValue(), valueType, from, to, opaque);
            return renamed;
        }
        if (Iterable.class.isAssignableFrom(raw) || raw.isArray()) {
            if (!(value instanceof List<?> list)) return 0;
            final Type elementType = elementType(resolved);
            int renamed = 0;
            for (final Object element : list) renamed += renameValue(element, elementType, from, to, opaque);
            return renamed;
        }
        if (value instanceof Config section && ConfigKeys.isModelType(raw)) return renameSection(section, raw, from, to, opaque);
        return 0;
    }

    /**
     * Moves one key of a section, never overwriting the target, with every comment of the entry on
     * a {@link CommentedConfig}.
     *
     * @return true if the key was moved
     */
    private static boolean moveKey(@NotNull Config section, @NotNull String fromKey, @NotNull String toKey) {
        final List<String> fromPath = Collections.singletonList(fromKey);
        final List<String> toPath = Collections.singletonList(toKey);
        if (!section.contains(fromPath) || section.contains(toPath)) return false;
        section.set(toPath, section.<Object>getRaw(fromPath));
        if (section instanceof CommentedConfig commentedSection) ConfigComments.move(commentedSection, fromPath, toPath);
        section.remove(fromPath);
        return true;
    }

    private static boolean isOpaque(@NotNull Predicate<Type> opaque, @Nullable Type type) {
        if (type == null) return false;
        try {
            return opaque.test(type);
        } catch (RuntimeException e) {
            // A predicate that cannot answer leaves the value as it is.
            return true;
        }
    }

    /**
     * Returns the class behind a declared type: the raw type of a parameterized type, the upper
     * bound of a wildcard or of a type variable.
     */
    private static @Nullable Class<?> rawClass(@Nullable Type type) {
        if (type instanceof Class<?> clazz) return clazz;
        if (type instanceof ParameterizedType parameterized) return rawClass(parameterized.getRawType());
        if (type instanceof GenericArrayType arrayType) {
            final Class<?> component = rawClass(arrayType.getGenericComponentType());
            return component != null ? component.arrayType() : null;
        }
        if (type instanceof WildcardType wildcard) return rawClass(wildcard.getUpperBounds()[0]);
        if (type instanceof TypeVariable<?> variable) return rawClass(variable.getBounds()[0]);
        return null;
    }

    /**
     * Returns the declared type of the elements of a collection or an array type, or null when it is
     * unknown.
     */
    private static @Nullable Type elementType(@Nullable Type type) {
        final Type resolved = resolve(type);
        if (resolved instanceof Class<?> clazz) return clazz.isArray() ? clazz.getComponentType() : null;
        if (resolved instanceof GenericArrayType arrayType) return resolve(arrayType.getGenericComponentType());
        if (resolved instanceof ParameterizedType parameterized && parameterized.getActualTypeArguments().length == 1)
            return resolve(parameterized.getActualTypeArguments()[0]);
        return null;
    }

    /**
     * Unwraps the wildcards and the type variables of a declared type: a wildcard becomes its upper
     * bound and a type variable its first bound. Kotlin declares {@code List<List<Item>>} as
     * {@code List<? extends List<Item>>}.
     *
     * @param type the declared type
     * @return the type behind it
     */
    private static @Nullable Type resolve(@Nullable Type type) {
        Type current = type;
        while (true) {
            if (current instanceof WildcardType wildcard) current = wildcard.getUpperBounds()[0];
            else if (current instanceof TypeVariable<?> variable) current = variable.getBounds()[0];
            else return current;
        }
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
