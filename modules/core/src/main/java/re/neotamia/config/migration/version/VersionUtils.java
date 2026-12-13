package re.neotamia.config.migration.version;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.config.ConfigKeys;
import re.neotamia.config.NTConfigException;
import re.neotamia.config.annotation.ConfigVersion;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.ConfigComments;
import re.neotamia.nightconfig.core.serde.NamingStrategy;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Utility class for working with configuration versions.
 */
public class VersionUtils {
    private static final ConcurrentHashMap<Class<?>, Optional<Field>> VERSION_FIELDS = new ConcurrentHashMap<>();
    /** The strategies whose variant of the version field name is looked up, after the raw name. */
    private static final List<NamingStrategy> VARIANT_STRATEGIES =
            List.of(NamingStrategy.KEBAB_CASE, NamingStrategy.SNAKE_CASE, NamingStrategy.CAMEL_CASE, NamingStrategy.PASCAL_CASE);
    /**
     * Utility class for version helpers.
     */
    private VersionUtils() {}

    /**
     * Extracts the version from a configuration object.
     *
     * @param config the configuration object
     * @return the extracted version, or null if no version field is found
     * @throws RuntimeException if version extraction fails
     */
    public static @Nullable MigrationVersion extractVersion(@Nullable Object config) {
        if (config == null) return null;

        Class<?> clazz = config.getClass();
        Field versionField = findVersionField(clazz);

        if (versionField == null) return null;

        try {
            versionField.setAccessible(true);
            Object value = versionField.get(config);

            if (value == null) {
                // Use default version from annotation
                ConfigVersion annotation = versionField.getAnnotation(ConfigVersion.class);
                String defaultVersion = annotation.defaultVersion();
                return new MigrationVersion(defaultVersion);
            }

            return convertToConfigVersion(value);
        } catch (IllegalAccessException e) {
            throw new RuntimeException("Failed to extract version from config", e);
        }
    }

    /**
     * Extracts the version from a raw NightConfig tree using the config class as metadata.
     * <p>
     * The version is read under the key the serializer writes for the version field, see
     * {@link #versionKey(Class, NamingStrategy)}. When that key is missing, it is read under the
     * variants of the field name, see {@link #legacyVersionKeys(Config, Class, NamingStrategy)}: the
     * raw field name, under which older versions of NTConfig read it, and the field name in the other
     * built-in naming strategies, so that a file written before a change of naming convention keeps
     * its version. {@link #setVersion(Config, Class, NamingStrategy, MigrationVersion)} moves it to
     * the key of the serializer, and the variant is removed.
     *
     * @param config         the raw config
     * @param clazz          the configuration class
     * @param namingStrategy the naming strategy used for serialization, or null for the field name
     * @return the extracted version, or null if not found
     * @throws NTConfigException when the key of the serializer is missing and several variants hold
     *                           different versions
     */
    public static @Nullable MigrationVersion extractVersion(@NotNull Config config, @NotNull Class<?> clazz, @Nullable NamingStrategy namingStrategy) {
        final Field versionField = findVersionField(clazz);
        if (versionField == null) return null;
        Object value = config.get(Collections.singletonList(ConfigKeys.keyOf(versionField, namingStrategy)));
        if (value == null) {
            final List<String> legacyKeys = legacyVersionKeys(config, clazz, namingStrategy);
            if (!legacyKeys.isEmpty()) value = config.get(Collections.singletonList(legacyKeys.getFirst()));
        }
        if (value == null) return null;
        return convertToConfigVersion(value);
    }

    /**
     * Returns the keys under which a tree holds the version when the key of the serializer (see
     * {@link #versionKey(Class, NamingStrategy)}) is missing: the variants of the name of the
     * version field that are present, among the raw field name and the field name in
     * {@link NamingStrategy#KEBAB_CASE}, {@link NamingStrategy#SNAKE_CASE},
     * {@link NamingStrategy#CAMEL_CASE} and {@link NamingStrategy#PASCAL_CASE}. A variant that is the
     * key the serializer writes for another field of the model holds that field and is never taken
     * for the version. Several variants are returned only when they hold the same version.
     * <p>
     * Only the variants actually present are returned: they are read as the version, moved to the
     * key of the serializer by {@link #setVersion(Config, Class, NamingStrategy, MigrationVersion)},
     * and never reported as unknown keys.
     *
     * @param config         the raw config
     * @param clazz          the configuration class
     * @param namingStrategy the naming strategy used for serialization, or null for the field name
     * @return the variants present, in the order above; empty when the key of the serializer is
     * present, when no variant is, or when the class has no version field
     * @throws NTConfigException when several variants hold different versions
     */
    public static @NotNull List<String> legacyVersionKeys(@NotNull Config config, @NotNull Class<?> clazz,
                                                          @Nullable NamingStrategy namingStrategy) {
        final Field versionField = findVersionField(clazz);
        if (versionField == null) return List.of();
        final String key = ConfigKeys.keyOf(versionField, namingStrategy);
        if (config.contains(Collections.singletonList(key))) return List.of();

        final Set<String> candidates = new LinkedHashSet<>();
        candidates.add(versionField.getName());
        for (final NamingStrategy strategy : VARIANT_STRATEGIES) candidates.add(strategy.transformName(versionField.getName()));
        candidates.remove(key);
        // A variant that another field of the model writes holds that field, not the version.
        candidates.removeAll(otherFieldKeys(clazz, versionField, namingStrategy));

        final List<String> present = new ArrayList<>();
        MigrationVersion found = null;
        for (final String candidate : candidates) {
            final Object value = config.get(Collections.singletonList(candidate));
            if (value == null) continue;
            final MigrationVersion version = convertToConfigVersion(value);
            if (found != null && !found.isEqualTo(version)) {
                throw new NTConfigException("The version of " + clazz.getName() + " is missing under its key '" + key
                        + "' and is found with different values under " + describe(config, present, candidate)
                        + ": NTConfig cannot tell which one is the version of the file. Keep only one of these keys.");
            }
            found = version;
            present.add(candidate);
        }
        return List.copyOf(present);
    }

    /**
     * Returns the keys the serializer writes for the fields of a model other than its version field.
     *
     * @param clazz          the configuration class
     * @param versionField   the version field
     * @param namingStrategy the naming strategy used for serialization, or null for the field name
     * @return the keys of the other fields
     */
    private static @NotNull Set<String> otherFieldKeys(@NotNull Class<?> clazz, @NotNull Field versionField,
                                                       @Nullable NamingStrategy namingStrategy) {
        final Set<String> keys = new LinkedHashSet<>();
        for (Class<?> current = clazz; current != null && current != Object.class; current = current.getSuperclass()) {
            for (final Field field : current.getDeclaredFields()) {
                if (field.equals(versionField) || ConfigKeys.isIgnoredBySerde(field)) continue;
                keys.add(ConfigKeys.keyOf(field, namingStrategy));
            }
        }
        return keys;
    }

    private static @NotNull String describe(@NotNull Config config, @NotNull List<String> present, @NotNull String conflicting) {
        final List<String> parts = new ArrayList<>();
        for (final String key : present) parts.add("'" + key + "' (" + config.get(Collections.singletonList(key)) + ")");
        parts.add("'" + conflicting + "' (" + config.get(Collections.singletonList(conflicting)) + ")");
        return String.join(", ", parts);
    }

    /**
     * Returns the top-level key of the version field of a configuration class: the key the
     * serializer writes for it, its {@code @SerdeKey} (or {@code @SerdeConfig} key) if any, else
     * the naming strategy applied to the field name.
     *
     * @param clazz          the configuration class
     * @param namingStrategy the naming strategy used for serialization, or null for the field name
     * @return the version key, or null when the class has no version field
     */
    public static @Nullable String versionKey(@NotNull Class<?> clazz, @Nullable NamingStrategy namingStrategy) {
        final Field versionField = findVersionField(clazz);
        return versionField != null ? ConfigKeys.keyOf(versionField, namingStrategy) : null;
    }

    /**
     * Sets the version in a configuration object.
     *
     * @param config  the configuration object
     * @param version the version to set
     * @throws RuntimeException if version setting fails
     */
    public static void setVersion(@Nullable Object config, @Nullable MigrationVersion version) {
        if (config == null || version == null) return;

        Class<?> clazz = config.getClass();
        Field versionField = findVersionField(clazz);

        if (versionField == null) return;

        try {
            versionField.setAccessible(true);
            Object value = convertFromConfigVersion(version, versionField.getType());
            versionField.set(config, value);
        } catch (IllegalAccessException e) {
            throw new RuntimeException("Failed to set version in config", e);
        }
    }

    /**
     * Sets the version in a raw NightConfig tree using the config class as metadata.
     * <p>
     * The version is written under the key the serializer writes for the version field, see
     * {@link #versionKey(Class, NamingStrategy)}. When that key was missing and the version was held
     * by a variant of the field name (see {@link #legacyVersionKeys(Config, Class, NamingStrategy)}),
     * the variant is moved: its comment follows on a {@link CommentedConfig}, and the old key is
     * removed, without a warning.
     *
     * @param config         the raw config
     * @param clazz          the configuration class
     * @param namingStrategy the naming strategy used for serialization, or null for the field name
     * @param version        the version to set
     */
    public static void setVersion(@NotNull Config config, @NotNull Class<?> clazz, @Nullable NamingStrategy namingStrategy,
                                  @Nullable MigrationVersion version) {
        if (version == null) return;
        final Field versionField = findVersionField(clazz);
        if (versionField == null) return;
        final List<String> keyPath = Collections.singletonList(ConfigKeys.keyOf(versionField, namingStrategy));
        final List<String> legacyKeys = legacyVersionKeys(config, clazz, namingStrategy);
        final Object converted = convertFromConfigVersion(version, versionField.getType());
        config.set(keyPath, converted);
        for (final String legacyKey : legacyKeys) {
            final List<String> legacyPath = Collections.singletonList(legacyKey);
            if (config instanceof CommentedConfig commentedConfig && commentedConfig.getComment(keyPath) == null)
                ConfigComments.move(commentedConfig, legacyPath, keyPath);
            config.remove(legacyPath);
        }
    }

    /**
     * Finds the field annotated with @ConfigVersion in the given class or in one of its
     * superclasses, as the serializer walks them; the field of the most specific class wins.
     *
     * @param clazz the class to search
     * @return the version field, or null if not found
     */
    public static @Nullable Field findVersionField(@NotNull Class<?> clazz) {
        Optional<Field> cached = VERSION_FIELDS.computeIfAbsent(clazz, key -> {
            for (Class<?> current = key; current != null && current != Object.class; current = current.getSuperclass()) {
                for (Field field : current.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers())) continue;
                    if (field.isAnnotationPresent(ConfigVersion.class)) {
                        return Optional.of(field);
                    }
                }
            }
            return Optional.empty();
        });
        return cached.orElse(null);
    }

    /**
     * Checks if a configuration class has a version field.
     *
     * @param clazz the class to check
     * @return true if the class has a version field
     */
    public static boolean hasVersionField(@NotNull Class<?> clazz) {
        return findVersionField(clazz) != null;
    }

    /**
     * Gets the default version from a configuration class.
     *
     * @param clazz the configuration class
     * @return the default version, or null if no version field exists
     */
    public static @Nullable MigrationVersion getDefaultVersion(@NotNull Class<?> clazz) {
        Field versionField = findVersionField(clazz);
        if (versionField == null) return null;

        ConfigVersion annotation = versionField.getAnnotation(ConfigVersion.class);
        return new MigrationVersion(annotation.defaultVersion());
    }

    private static @NotNull MigrationVersion convertToConfigVersion(@NotNull Object value) {
        return switch (value) {
            case String s -> new MigrationVersion(s);
            case Integer i -> new MigrationVersion(i);
            case Number number -> new MigrationVersion(number.intValue());
            default -> throw new IllegalArgumentException("Version field must be String, int, or Integer, but was: " + value.getClass().getName());
        };
    }

    private static Object convertFromConfigVersion(@NotNull MigrationVersion version, @NotNull Class<?> fieldType) {
        if (fieldType == String.class)
            return version.getVersion();
        if (fieldType == int.class || fieldType == Integer.class)
            return version.getMajor();
        throw new IllegalArgumentException("Version field must be String, int, or Integer, but was: " + fieldType.getName());
    }
}
