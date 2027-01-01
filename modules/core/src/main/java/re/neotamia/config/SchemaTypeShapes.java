package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.schema.IntegerSchema;
import re.neotamia.schema.NumberSchema;
import re.neotamia.schema.SchemaBuilder;
import re.neotamia.schema.Schemas;
import re.neotamia.schema.StringFormat;

import java.io.File;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.net.URL;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.Temporal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Maps a declared Java type to the builder of its NTSchema shape (data-model "Type mapping"), for the
 * rows that depend on the class alone: the scalars and the text formats. The generator handles the rows that need the
 * occurrence (adapters, containers, model classes, permissive types) and falls back to {@code any()} for
 * a type no row maps.
 */
final class SchemaTypeShapes {
    private static final Set<Class<?>> BOOLEANS = Set.of(boolean.class, Boolean.class);
    private static final Set<Class<?>> INTEGERS = Set.of(byte.class, Byte.class, short.class, Short.class, int.class, Integer.class, long.class,
            Long.class);
    private static final Set<Class<?>> NUMBERS = Set.of(float.class, Float.class, double.class, Double.class);
    private static final Set<Class<?>> CHARACTERS = Set.of(char.class, Character.class);
    /** The text of a {@code BigInteger}, as {@code toString()} writes it. */
    static final String INTEGER_TEXT = "^-?[0-9]+$";
    /** The text of a {@code BigDecimal}, as {@code toString()} writes it (scientific notation included). */
    static final String DECIMAL_TEXT = "^-?[0-9]+(\\.[0-9]+)?([eE][+-]?[0-9]+)?$";

    private SchemaTypeShapes() {}

    /**
     * The shape of a scalar type. The numeric builders are given apart, so that the generator writes the
     * bounds of the field contributors to them once.
     *
     * @param builder the builder of the shape
     * @param integer the same builder when the shape is an integer, else null
     * @param number  the same builder when the shape is a number, else null
     */
    record Leaf(@NotNull SchemaBuilder<?, ?> builder, @Nullable IntegerSchema.Builder integer, @Nullable NumberSchema.Builder number) {
        static @NotNull Leaf of(@NotNull SchemaBuilder<?, ?> builder) {
            return new Leaf(builder, null, null);
        }
    }

    /**
     * Returns the shape of a class that a scalar row maps.
     *
     * @param type the class of the declared type
     * @return the shape, or null when no scalar row maps the class
     */
    static @Nullable Leaf leafOf(@NotNull Class<?> type) {
        if (BOOLEANS.contains(type)) return Leaf.of(Schemas.bool());
        if (INTEGERS.contains(type)) {
            final IntegerSchema.Builder integer = Schemas.integer();
            return new Leaf(integer, integer, null);
        }
        if (NUMBERS.contains(type)) {
            final NumberSchema.Builder number = Schemas.number();
            return new Leaf(number, null, number);
        }
        // A char is a one-character text: the render keeps a Character (research R6).
        if (CHARACTERS.contains(type)) return Leaf.of(Schemas.string().minLength(1).maxLength(1));
        if (type == String.class || type == CharSequence.class) return Leaf.of(Schemas.string());
        if (type.isEnum()) return Leaf.of(Schemas.enumOf(constantNames(type)));
        return textFormatOf(type);
    }

    /**
     * The rows of the types the fork writes as a text ({@code toString()}, research R6): the arbitrary-precision
     * numbers (also read from a number), the dates and times, the identifiers, the addresses and the paths.
     */
    private static @Nullable Leaf textFormatOf(@NotNull Class<?> type) {
        if (type == BigInteger.class) return Leaf.of(Schemas.any().anyOf(Schemas.integer(), Schemas.string().pattern(INTEGER_TEXT)));
        if (type == BigDecimal.class) return Leaf.of(Schemas.any().anyOf(Schemas.number(), Schemas.string().pattern(DECIMAL_TEXT)));
        if (type == LocalDate.class) return Leaf.of(Schemas.string().format(StringFormat.DATE));
        if (type == LocalTime.class) return Leaf.of(Schemas.string().format(StringFormat.LOCAL_TIME));
        if (type == LocalDateTime.class) return Leaf.of(Schemas.string().format(StringFormat.LOCAL_DATE_TIME));
        if (type == Instant.class) return Leaf.of(Schemas.string().format(StringFormat.DATE_TIME));
        // The other temporals: their toString() omits zero seconds or adds a zone id, which RFC 3339 refuses.
        if (Temporal.class.isAssignableFrom(type)) return Leaf.of(Schemas.string());
        if (type == UUID.class) return Leaf.of(Schemas.string().format(StringFormat.UUID));
        // The fork reads a URL with new URI(value).toURL(), which refuses what the uri format refuses (R25).
        if (type == URL.class) return Leaf.of(Schemas.string().format(StringFormat.URI));
        // A URI may be relative, which the uri format refuses: plain until uri-reference (R25).
        if (type == URI.class) return Leaf.of(Schemas.string());
        if (Path.class.isAssignableFrom(type) || type == File.class) return Leaf.of(Schemas.string());
        return null;
    }

    /** The names the serializer writes for the constants of an enumeration ({@code Enum.name()}). */
    private static @NotNull List<Object> constantNames(@NotNull Class<?> type) {
        final List<Object> names = new ArrayList<>();
        for (final Object constant : type.getEnumConstants()) names.add(((Enum<?>) constant).name());
        return names;
    }
}
