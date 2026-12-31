package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.schema.IntegerSchema;
import re.neotamia.schema.NumberSchema;
import re.neotamia.schema.SchemaBuilder;
import re.neotamia.schema.Schemas;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Maps a declared Java type to the builder of its NTSchema shape (data-model "Type mapping"), for the
 * rows that depend on the class alone: the scalars. The generator handles the rows that need the
 * occurrence (adapters, containers, model classes, permissive types) and falls back to {@code any()} for
 * a type no row maps.
 */
final class SchemaTypeShapes {
    private static final Set<Class<?>> BOOLEANS = Set.of(boolean.class, Boolean.class);
    private static final Set<Class<?>> INTEGERS = Set.of(byte.class, Byte.class, short.class, Short.class, int.class, Integer.class, long.class,
            Long.class);
    private static final Set<Class<?>> NUMBERS = Set.of(float.class, Float.class, double.class, Double.class);
    private static final Set<Class<?>> CHARACTERS = Set.of(char.class, Character.class);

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
        return null;
    }

    /** The names the serializer writes for the constants of an enumeration ({@code Enum.name()}). */
    private static @NotNull List<Object> constantNames(@NotNull Class<?> type) {
        final List<Object> names = new ArrayList<>();
        for (final Object constant : type.getEnumConstants()) names.add(((Enum<?>) constant).name());
        return names;
    }
}
