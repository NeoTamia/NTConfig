package re.neotamia.config;

import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.NullObject;
import re.neotamia.nightconfig.core.UnmodifiableConfig;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns a tree read by night-config into the generic JSON value the NTSchema validator reads (research R5
 * of spec 002). Unlike {@link SchemaJsonValues}, which converts a rendered default, it keeps what the file
 * holds: every number as read ({@code 25565.0} stays a {@code Double}, for {@code decimal-for-integer}), a
 * non-finite number included, and any object it does not know, which NTSchema reports as a wrong type.
 */
final class ReadTreeValues {
    private ReadTreeValues() {}

    /**
     * Converts a read value: a section to a {@link LinkedHashMap} in the order of the file, a list or another
     * collection to a list in its iteration order,
     * {@link NullObject} and {@code null} to {@code null}, a {@code Character} to a one-character text, the
     * native temporals of TOML to their ISO text with the seconds always written; every other value is kept.
     *
     * @param read the value read by night-config, a whole tree or one value of it
     * @return the JSON value
     */
    static @Nullable Object toJson(@Nullable Object read) {
        if (read == null || read instanceof NullObject) return null;
        if (read instanceof UnmodifiableConfig section) {
            final Map<String, Object> entries = new LinkedHashMap<>();
            for (final UnmodifiableConfig.Entry entry : section.entrySet()) entries.put(entry.getKey(), toJson(entry.getRawValue()));
            return entries;
        }
        // A parser gives a list; a tree changed in memory (a migration step) may hold another collection.
        if (read instanceof java.util.Collection<?> items) {
            final List<Object> values = new ArrayList<>(items.size());
            for (final Object item : items) values.add(toJson(item));
            return values;
        }
        if (read instanceof Character character) return String.valueOf(character);
        // The ISO formatters always write the seconds, which LocalTime.toString() omits when they are zero.
        if (read instanceof LocalDate date) return DateTimeFormatter.ISO_LOCAL_DATE.format(date);
        if (read instanceof LocalTime time) return DateTimeFormatter.ISO_LOCAL_TIME.format(time);
        if (read instanceof LocalDateTime dateTime) return DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(dateTime);
        if (read instanceof OffsetDateTime moment) return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(moment);
        return read;
    }
}
