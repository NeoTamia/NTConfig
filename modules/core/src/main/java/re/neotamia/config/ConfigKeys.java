package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.NamingStrategy;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeKey;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkip;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * Tells which configuration key the serializer uses for a model field. It is the single source of
 * truth for the keys of the fields: the version key, the unknown key detection and
 * {@link re.neotamia.config.migration.core.ConfigMigrationHelpers#renameKeys(re.neotamia.nightconfig.core.Config, Class,
 * NamingStrategy, NamingStrategy)} use it, so they agree with what the serializer writes.
 */
public final class ConfigKeys {
    private ConfigKeys() {}

    /**
     * Computes the configuration key of a field, exactly like the serializer does: a
     * {@code @SerdeConfig} wins, and its key falls back to the raw field name when it is blank; then
     * {@code @SerdeKey}; then the naming strategy applied to the name.
     *
     * @param field          the model field
     * @param namingStrategy the naming strategy, or null to use the field name as it is
     * @return the configuration key of the field
     */
    public static @NotNull String keyOf(@NotNull Field field, @Nullable NamingStrategy namingStrategy) {
        final SerdeConfig serdeConfig = field.getAnnotation(SerdeConfig.class);
        if (serdeConfig != null) return serdeConfig.key().isBlank() ? field.getName() : serdeConfig.key();

        final SerdeKey serdeKey = field.getAnnotation(SerdeKey.class);
        if (serdeKey != null) return serdeKey.value();

        return namingStrategy != null ? namingStrategy.transformName(field.getName()) : field.getName();
    }

    /**
     * Returns whether the key of a field is fixed by an annotation, {@code @SerdeKey} or
     * {@code @SerdeConfig}, and so does not depend on the naming strategy.
     *
     * @param field the model field
     * @return true if the naming strategy does not apply to the field
     */
    public static boolean hasFixedKey(@NotNull Field field) {
        return field.isAnnotationPresent(SerdeConfig.class) || field.isAnnotationPresent(SerdeKey.class);
    }

    /**
     * Returns whether serde neither reads nor writes a field: a static, synthetic or
     * {@code transient} field, or a field skipped with the {@code ALWAYS} condition of
     * {@code @SerdeSkip}, standalone or inside {@code @SerdeConfig}. The default serializer always
     * honours the {@code transient} modifier, see
     * {@code ObjectSerializerBuilder.serializeTransientFields()}.
     *
     * @param field the model field
     * @return true if serde ignores the field in both directions
     */
    public static boolean isIgnoredBySerde(@NotNull Field field) {
        if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) return true;
        if (Modifier.isTransient(field.getModifiers())) return true;

        final SerdeSkip skip = field.getAnnotation(SerdeSkip.class);
        if (skip != null && alwaysSkips(skip)) return true;

        final SerdeConfig serdeConfig = field.getAnnotation(SerdeConfig.class);
        if (serdeConfig != null) {
            for (final SerdeSkip nested : serdeConfig.skip()) {
                if (alwaysSkips(nested)) return true;
            }
        }
        return false;
    }

    /**
     * Returns whether the keys of a declared type, with no value to look at, are derived from its
     * fields: a concrete class that is not a primitive, an enum, an array, a configuration, nor part
     * of the JDK or of the Kotlin library. An interface or an abstract class may be implemented by
     * classes declaring other keys, so its keys are not derived.
     *
     * @param type the declared type
     * @return true if the type is a model class whose fields are keys
     */
    public static boolean isModelType(@NotNull Class<?> type) {
        return !type.isPrimitive() && !type.isEnum() && !type.isArray() && !type.isInterface()
                && !Modifier.isAbstract(type.getModifiers())
                && !type.getName().startsWith("java.") && !type.getName().startsWith("kotlin.")
                && !UnmodifiableConfig.class.isAssignableFrom(type);
    }

    /**
     * Returns whether a skip annotation skips the field in every case. The conditions of a
     * {@code @SerdeSkip} are combined with a logical or.
     *
     * @param skip the skip annotation
     * @return true if the field is always skipped
     */
    private static boolean alwaysSkips(@NotNull SerdeSkip skip) {
        for (final SerdeSkip.SkipIf condition : skip.value()) {
            if (condition == SerdeSkip.SkipIf.ALWAYS) return true;
        }
        return false;
    }
}
