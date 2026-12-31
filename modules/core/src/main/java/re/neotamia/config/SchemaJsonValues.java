package re.neotamia.config;

import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.NullObject;
import re.neotamia.nightconfig.core.UnmodifiableConfig;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Converts a value of the tree the save renders into a JSON value, the form NTSchema takes for a
 * {@code default} (data-model "Metadata of an occurrence"): a section becomes an ordered map, a list a
 * list, {@link NullObject} {@code null}, a {@code Float} the decimal of its text (no binary noise), a
 * {@code Character} a one-character text; the other numbers, the booleans and the texts are kept.
 * <p>
 * JSON has no {@code NaN} nor infinity, and NTSchema refuses them as a default: a value that holds one,
 * anywhere, has no JSON form, and the conversion returns {@link #NO_VALUE}, distinct from {@code null}
 * (the JSON value of a null default).
 */
final class SchemaJsonValues {
    /** Returned for a value that has no JSON form; the generator then writes no {@code default}. */
    static final Object NO_VALUE = new Object() {
        @Override
        public String toString() {
            return "NO_VALUE";
        }
    };

    private SchemaJsonValues() {}

    /**
     * Converts a rendered value into a JSON value.
     *
     * @param rendered the value of the rendered tree, may be null
     * @return the JSON value, or {@link #NO_VALUE} when the value holds a non-finite number
     * @throws IllegalArgumentException for a value of another Java type, naming its class
     */
    static @Nullable Object toJson(@Nullable Object rendered) {
        if (rendered == null || rendered instanceof NullObject) return null;
        if (rendered instanceof UnmodifiableConfig section) {
            final Map<String, Object> map = new LinkedHashMap<>();
            for (final UnmodifiableConfig.Entry entry : section.entrySet()) {
                final Object value = toJson(entry.getRawValue());
                if (value == NO_VALUE) return NO_VALUE;
                map.put(entry.getKey(), value);
            }
            return Collections.unmodifiableMap(map);
        }
        if (rendered instanceof Iterable<?> items) {
            final List<Object> list = new ArrayList<>();
            for (final Object item : items) {
                final Object value = toJson(item);
                if (value == NO_VALUE) return NO_VALUE;
                list.add(value);
            }
            return Collections.unmodifiableList(list);
        }
        if (rendered instanceof Float number) return Float.isFinite(number) ? new BigDecimal(Float.toString(number)) : NO_VALUE;
        if (rendered instanceof Double number) return Double.isFinite(number) ? number : NO_VALUE;
        if (rendered instanceof Character character) return character.toString();
        if (rendered instanceof Byte || rendered instanceof Short || rendered instanceof Integer || rendered instanceof Long
                || rendered instanceof BigInteger || rendered instanceof BigDecimal || rendered instanceof Boolean
                || rendered instanceof String)
            return rendered;
        throw new IllegalArgumentException("No JSON value for a rendered value of type " + rendered.getClass().getName());
    }
}
