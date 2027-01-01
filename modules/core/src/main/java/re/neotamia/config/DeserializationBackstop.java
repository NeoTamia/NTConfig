package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.SerdeAssertException;
import re.neotamia.nightconfig.core.serde.SerdeContext;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.schema.validate.Anomaly;
import re.neotamia.schema.validate.Category;
import re.neotamia.schema.validate.Path;

import java.lang.reflect.Field;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns an exception of a deserialization the report accepted into an anomaly (research R4 of spec 002): the
 * two checks disagree, and the administrator gets the path of the field to fix instead of a bare exception.
 * <p>
 * The path is the Java field chain of the exception, as {@link SerdeErrorFormatter} reads it, mapped to keys
 * through the walk plan of the model, down to the first list, set, array or map on the chain, whose index or
 * key the message does not carry; a chain that cannot be mapped gives the root. A raw exception of the engine
 * (outside the field loop of night-config) escapes only for a root field and carries no chain: it is
 * reported at the root, with a hint.
 */
final class DeserializationBackstop {
    // "field `x`" in the wrapping messages, "Field `x`" in the message of a failed assertion.
    private static final Pattern FIELD_PATTERN = Pattern.compile("field `([^`]+)`", Pattern.CASE_INSENSITIVE);
    private static final String PREFIX = "The deserialization refused a value the validation accepted: ";
    private static final String RAW_HINT = "a value the file gives could not be converted, for example a null that reaches a primitive field;"
            + " check the null values of the file";

    private DeserializationBackstop() {}

    /**
     * The anomaly of an exception of the deserialization.
     *
     * @param error the exception of {@code deserializeFields}
     * @param model the model class
     * @param plan  the walk plan of the model
     * @param tree  the tree that was deserialized, for the value at the path
     * @return the anomaly
     */
    static @NotNull Anomaly anomalyOf(@NotNull Exception error, @NotNull Class<?> model, @NotNull ValidationModels.Plan plan,
                                      @NotNull UnmodifiableConfig tree, @NotNull SerdeContext serdeContext) {
        final Category category = failedAssertion(error) ? NTConfigCategories.ASSERTION : NTConfigCategories.DESERIALIZATION;
        final boolean raw = !(error instanceof SerdeException);
        final Path path = raw ? Path.root() : refined(error, model, plan, tree, serdeContext);
        final Object value = valueAt(tree, path);
        final String message = PREFIX + describe(error) + (raw ? "; " + RAW_HINT : "") + ".";
        final Anomaly.Builder builder = Anomaly.builder(path, category).expected("value night-config accepts");
        if (value == NO_VALUE) builder.found("<unknown>");
        else builder.foundValue(ReadTreeValues.toJson(value));
        return builder.message(message).build();
    }

    /**
     * Whether a failed assertion is behind an exception: the field loop of an outer section wraps the
     * {@code SerdeAssertException} of a nested one into a plain {@code SerdeException}.
     */
    private static boolean failedAssertion(@NotNull Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof SerdeAssertException) return true;
            if (current.getCause() == current) return false;
        }
        return false;
    }

    /**
     * The path of an exception, down to the key when the failure names no field: night-config raises a missing
     * deserializer ("No suitable deserializer") outside the try of its field loop, so the message names at best
     * the section that holds the value. The key is then the member of that section whose value, converted alone,
     * fails with the same message; none found, the section is kept. A member night-config never reads (a read
     * skip {@code ALWAYS}) is never converted; one under a {@code CUSTOM} read skip is, since its predicate
     * cannot be known here, so such a member before the culprit may be named instead. On this failure path the
     * custom deserializers, adapters and constructors of the members before the culprit run once more (their
     * results are discarded).
     */
    private static @NotNull Path refined(@NotNull Throwable error, @NotNull Class<?> model, @NotNull ValidationModels.Plan plan,
                                         @NotNull UnmodifiableConfig tree, @NotNull SerdeContext serdeContext) {
        final Path path = pathOf(error, model, plan);
        final Throwable innermost = innermostSerde(error);
        if (innermost.getMessage() == null || FIELD_PATTERN.matcher(innermost.getMessage()).find()) return path;
        final Type type = sectionTypeAt(plan, model, path);
        final Object holder = path.isRoot() ? tree : valueAt(tree, path);
        if (type == null || !(holder instanceof UnmodifiableConfig section)) return path;
        for (final ModelValueWalker.Member member : plan.walker().members(type)) {
            final List<String> keyPath = Collections.singletonList(member.key());
            if (!section.contains(keyPath) || ReadOverrides.alwaysSkippedOnRead(member.field())) continue;
            try {
                serdeContext.deserialize(section.getRaw(keyPath), member.type());
            } catch (Exception e) {
                if (innermost.getMessage().equals(innermostSerde(e).getMessage())) return path.key(member.key());
            }
        }
        return path;
    }

    /** The deepest {@code SerdeException} of a cause chain, or the exception itself. */
    private static @NotNull Throwable innermostSerde(@NotNull Throwable error) {
        Throwable found = error;
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof SerdeException) found = current;
            if (current.getCause() == current) break;
        }
        return found;
    }

    /** The model section type at a key path of sections, or null when the path does not lead to one. */
    private static @Nullable Type sectionTypeAt(@NotNull ValidationModels.Plan plan, @NotNull Class<?> model, @NotNull Path path) {
        Type type = model;
        for (final re.neotamia.schema.validate.PathSegment segment : path.segments()) {
            if (!(segment instanceof re.neotamia.schema.validate.PathSegment.Key(final String key))) return null;
            Type next = null;
            for (final ModelValueWalker.Member member : plan.walker().members(type)) if (member.key().equals(key)) next = member.type();
            if (next == null || !plan.walker().isSection(next)) return null;
            type = next;
        }
        return type;
    }

    /** The key path of the Java field chain of an exception, or the root when it cannot be mapped. */
    static @NotNull Path pathOf(@NotNull Throwable error, @NotNull Class<?> model, @NotNull ValidationModels.Plan plan) {
        final List<String[]> chain = new ArrayList<>();
        for (Throwable current = error; current != null && current.getCause() != current; current = current.getCause()) {
            if (!(current instanceof SerdeException) || current.getMessage() == null) continue;
            final Matcher matcher = FIELD_PATTERN.matcher(current.getMessage());
            if (matcher.find()) chain.add(fieldOf(matcher.group(1)));
        }
        Path path = Path.root();
        Type type = model;
        for (final String[] field : chain) {
            final ModelValueWalker.Member member = memberOf(plan, type, field[0], field[1]);
            if (member == null) return Path.root();
            path = path.key(member.key());
            if (!plan.walker().isSection(member.type())) return path;
            type = member.type();
        }
        return path;
    }

    /** The declaring class and the name of a field descriptor ({@code private int a.b.C.port}). */
    private static @NotNull String[] fieldOf(@NotNull String descriptor) {
        final String[] parts = descriptor.trim().split("\\s+");
        final String last = parts[parts.length - 1];
        final int dot = last.lastIndexOf('.');
        return dot <= 0 ? new String[] {"", last} : new String[] {last.substring(0, dot), last.substring(dot + 1)};
    }

    private static @Nullable ModelValueWalker.Member memberOf(@NotNull ValidationModels.Plan plan, @NotNull Type type, @NotNull String owner,
                                                             @NotNull String name) {
        for (final ModelValueWalker.Member member : plan.walker().members(type)) {
            final Field field = member.field();
            if (field.getName().equals(name) && field.getDeclaringClass().getName().equals(owner)) return member;
        }
        return null;
    }

    /** The value of a read tree at a key path, or {@link #NO_VALUE}. */
    private static @Nullable Object valueAt(@NotNull UnmodifiableConfig tree, @NotNull Path path) {
        Object value = tree;
        for (final re.neotamia.schema.validate.PathSegment segment : path.segments()) {
            if (!(segment instanceof re.neotamia.schema.validate.PathSegment.Key(final String key)) || !(value instanceof UnmodifiableConfig section))
                return NO_VALUE;
            final List<String> keyPath = Collections.singletonList(key);
            if (!section.contains(keyPath)) return NO_VALUE;
            value = section.getRaw(keyPath);
        }
        return path.isRoot() ? NO_VALUE : value;
    }

    /** The value of a path the tree does not hold. */
    private static final Object NO_VALUE = new Object();

    /** The message of night-config and its causes. */
    private static @NotNull String describe(@NotNull Throwable error) {
        final StringBuilder text = new StringBuilder(error.getClass().getName() + ": " + error.getMessage());
        for (Throwable cause = error.getCause(); cause != null && cause != error; cause = cause.getCause()) {
            text.append("; caused by ").append(cause.getClass().getName()).append(": ").append(cause.getMessage());
            if (cause.getCause() == cause) break;
        }
        return text.toString();
    }
}
