package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.NamingStrategy;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeKey;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkip;
import re.neotamia.nightconfig.core.serde.annotations.SerdeWords;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;

/**
 * Tells which configuration key the serializer uses for a model field. It is the single source of
 * truth for the keys of the fields: the version key, the unknown key detection and
 * {@link re.neotamia.config.migration.core.ConfigMigrationHelpers#renameKeys(re.neotamia.nightconfig.core.Config, Class,
 * NamingStrategy, NamingStrategy)} use it, so they agree with what the serializer writes.
 */
public final class ConfigKeys {
    private ConfigKeys() {}

    /**
     * Computes the configuration key of a field, exactly like the serializer does: a non-blank
     * {@code @SerdeConfig} key wins; then {@code @SerdeKey}; then the words of {@code @SerdeWords},
     * joined by the naming strategy; then the naming strategy applied to the field name. A blank
     * {@code @SerdeConfig} key does not stop the lookup: the naming strategy applies to the field
     * name, as it does for a field without any annotation.
     * <p>
     * The conventions belong to the strategy, so this class never splits nor joins a key itself:
     * {@link NamingStrategy#transformName(String)} splits the acronyms of a field name
     * ({@code maxHPValue} becomes {@code max-hp-value} in kebab-case) and
     * {@link NamingStrategy#transformWords(List)} joins the words of {@code @SerdeWords} the way the
     * strategy writes a key. A null strategy is {@link NamingStrategy#IDENTITY}.
     *
     * @param field          the model field
     * @param namingStrategy the naming strategy, or null for {@link NamingStrategy#IDENTITY}
     * @return the configuration key of the field
     * @throws SerdeException if {@code @SerdeWords} has no word, or a word that is empty or not made
     *                        of letters and digits, as the serializer does
     */
    public static @NotNull String keyOf(@NotNull Field field, @Nullable NamingStrategy namingStrategy) {
        final NamingStrategy strategy = namingStrategy != null ? namingStrategy : NamingStrategy.IDENTITY;

        final SerdeConfig serdeConfig = field.getAnnotation(SerdeConfig.class);
        if (serdeConfig != null && !serdeConfig.key().isBlank()) return serdeConfig.key();

        final SerdeKey serdeKey = field.getAnnotation(SerdeKey.class);
        if (serdeKey != null) return serdeKey.value();

        final SerdeWords serdeWords = field.getAnnotation(SerdeWords.class);
        if (serdeWords != null) return strategy.transformWords(words(serdeWords, field));

        return strategy.transformName(field.getName());
    }

    /**
     * Returns whether an annotation fixes the key of a field, so that the naming strategy does not
     * apply to it: a non-blank {@code @SerdeConfig} key, or {@code @SerdeKey}.
     * <p>
     * {@code @SerdeWords} does not fix the key: the naming strategy joins its words, so the key it
     * gives changes with the strategy, like the key of a field without any annotation. A blank
     * {@code @SerdeConfig} key does not fix it either: such a field takes the key of its
     * {@code @SerdeKey}, of its {@code @SerdeWords}, or of the strategy applied to its name.
     *
     * @param field the model field
     * @return true if the naming strategy does not apply to the field
     */
    public static boolean hasFixedKey(@NotNull Field field) {
        final SerdeConfig serdeConfig = field.getAnnotation(SerdeConfig.class);
        if (serdeConfig != null && !serdeConfig.key().isBlank()) return true;
        return field.isAnnotationPresent(SerdeKey.class);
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

    /**
     * Reads and validates the words of a {@code @SerdeWords} as the serializer does: at least one
     * word, every word non-empty and made of letters or digits. The messages are the ones of
     * night-config, so a model that fails here fails the same way at save and at load.
     *
     * @param annotation the annotation of the field
     * @param field      the annotated field, for the message
     * @return the words of the key, in order
     */
    private static @NotNull List<String> words(@NotNull SerdeWords annotation, @NotNull Field field) {
        final String[] words = annotation.value();
        if (words.length == 0) {
            throw new SerdeException("@SerdeWords on " + field.getDeclaringClass().getName() + "."
                    + field.getName() + " must have at least one word");
        }
        for (final String word : words) {
            if (!isLetterOrDigit(word)) {
                throw new SerdeException("@SerdeWords on " + field.getDeclaringClass().getName() + "."
                        + field.getName() + " has the invalid word \"" + word
                        + "\": a word must be non-empty and contain only letters or digits");
            }
        }
        return List.of(words);
    }

    /**
     * Returns whether a word of a key is made of letters and digits only.
     *
     * @param word the word to check
     * @return true if the word is not empty and every code point is a letter or a digit
     */
    private static boolean isLetterOrDigit(@NotNull String word) {
        if (word.isEmpty()) return false;
        for (int i = 0; i < word.length(); ) {
            final int codePoint = word.codePointAt(i);
            if (!Character.isLetterOrDigit(codePoint)) return false;
            i += Character.charCount(codePoint);
        }
        return true;
    }
}
