package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.NullObject;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.schema.ObjectSchema;
import re.neotamia.schema.SchemaBuilder;
import re.neotamia.schema.Schemas;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Infers the schema of a {@code Saveable} root, which has no fields to read, from the tree its default
 * instance renders (research R21): texts, integers with no bound, numbers, booleans, closed sections. The
 * item shape of a list is the merge of all its items: sections merge into one closed section holding the
 * union of their keys, each key merged the same way; an integer and a number merge into a number; two
 * other kinds at one place give {@code any()}, as does an empty list; an arbitrary-precision number is a
 * number or its text, as for a field. Each key of a section, at every depth outside lists, gets its rendered
 * default and comment; a value with no JSON form (a non-finite number, or an object the Saveable wrote as
 * it is: an enumeration, a date, an array, a map) gets no default, and such an object is {@code any()}.
 */
final class SchemaInference {
    private SchemaInference() {}

    /** The kind of a rendered value, with the merged children of a section and the items of a list. */
    private sealed interface Kind {
        record Text() implements Kind {}

        record Integer() implements Kind {}

        record Number() implements Kind {}

        record Bool() implements Kind {}

        record BigInteger() implements Kind {}

        record BigDecimal() implements Kind {}

        record Free() implements Kind {}

        record Section(Map<String, Kind> keys) implements Kind {}

        record Items(@Nullable Kind items) implements Kind {}
    }

    /**
     * Describes a rendered root as a closed object.
     *
     * @param rendered the tree the default instance renders
     * @return the builder of the root
     */
    static @NotNull ObjectSchema.Builder infer(@NotNull UnmodifiableConfig rendered) {
        final ObjectSchema.Builder section = Schemas.object().closed();
        for (final UnmodifiableConfig.Entry entry : rendered.entrySet()) {
            final Object value = entry.getRawValue();
            // A section keeps the comments and the defaults of its own keys; the items of a list merge.
            final SchemaBuilder<?, ?> shape = value instanceof UnmodifiableConfig child ? infer(child) : shapeOf(kindOf(value));
            if (rendered instanceof UnmodifiableCommentedConfig commented)
                SchemaComments.apply(shape, commented.getComment(Collections.singletonList(entry.getKey())));
            if (value == null || value instanceof NullObject) shape.nullable(true);
            final Object json = jsonOf(value);
            if (json != SchemaJsonValues.NO_VALUE) shape.defaultValue(json);
            section.property(entry.getKey(), shape);
        }
        return section;
    }

    /**
     * The default of a key: its JSON value, or {@link SchemaJsonValues#NO_VALUE} when it has none (a
     * non-finite number, as for a field; or an object a Saveable wrote as it is, an enumeration, a date, an
     * array, a map, anywhere in the value).
     */
    private static @Nullable Object jsonOf(@Nullable Object value) {
        try {
            return SchemaJsonValues.toJson(value);
        } catch (IllegalArgumentException e) {
            return SchemaJsonValues.NO_VALUE;
        }
    }

    private static @NotNull Kind kindOf(@Nullable Object value) {
        if (value instanceof String || value instanceof Character) return new Kind.Text();
        if (value instanceof Byte || value instanceof Short || value instanceof java.lang.Integer || value instanceof Long) return new Kind.Integer();
        if (value instanceof Float || value instanceof Double) return new Kind.Number();
        // Written as text by some formats (YAML): the same shape as a field of that type (research R6, R24).
        if (value instanceof BigInteger) return new Kind.BigInteger();
        if (value instanceof BigDecimal) return new Kind.BigDecimal();
        if (value instanceof Boolean) return new Kind.Bool();
        if (value instanceof UnmodifiableConfig section) {
            final Map<String, Kind> keys = new LinkedHashMap<>();
            for (final UnmodifiableConfig.Entry entry : section.entrySet()) keys.put(entry.getKey(), kindOf(entry.getRawValue()));
            return new Kind.Section(keys);
        }
        if (value instanceof List<?> list) {
            Kind items = null;
            for (final Object item : list) items = items == null ? kindOf(item) : merge(items, kindOf(item));
            return new Kind.Items(items);
        }
        return new Kind.Free();
    }

    private static @NotNull Kind merge(@NotNull Kind left, @NotNull Kind right) {
        if (left.equals(right) && !(left instanceof Kind.Section) && !(left instanceof Kind.Items)) return left;
        if (isNumeric(left) && isNumeric(right)) return new Kind.Number();
        if (left instanceof Kind.Section(final Map<String, Kind> leftKeys) && right instanceof Kind.Section(final Map<String, Kind> rightKeys)) {
            final Map<String, Kind> keys = new LinkedHashMap<>(leftKeys);
            for (final Map.Entry<String, Kind> entry : rightKeys.entrySet()) keys.merge(entry.getKey(), entry.getValue(), SchemaInference::merge);
            return new Kind.Section(keys);
        }
        if (left instanceof Kind.Items(final Kind leftItems) && right instanceof Kind.Items(final Kind rightItems)) {
            if (leftItems == null) return right;
            if (rightItems == null) return left;
            return new Kind.Items(merge(leftItems, rightItems));
        }
        return new Kind.Free();
    }

    private static boolean isNumeric(@NotNull Kind kind) {
        return kind instanceof Kind.Integer || kind instanceof Kind.Number;
    }

    private static @NotNull SchemaBuilder<?, ?> shapeOf(@NotNull Kind kind) {
        return switch (kind) {
            case Kind.Text ignored -> Schemas.string();
            case Kind.Integer ignored -> Schemas.integer();
            case Kind.Number ignored -> Schemas.number();
            case Kind.Bool ignored -> Schemas.bool();
            case Kind.BigInteger ignored -> SchemaTypeShapes.leafOf(java.math.BigInteger.class).builder();
            case Kind.BigDecimal ignored -> SchemaTypeShapes.leafOf(java.math.BigDecimal.class).builder();
            case Kind.Free ignored -> Schemas.any();
            case Kind.Section(final Map<String, Kind> keys) -> {
                final ObjectSchema.Builder section = Schemas.object().closed();
                for (final Map.Entry<String, Kind> entry : keys.entrySet()) section.property(entry.getKey(), shapeOf(entry.getValue()));
                yield section;
            }
            case Kind.Items(final Kind items) -> Schemas.list(items == null ? Schemas.any() : shapeOf(items));
        };
    }
}
