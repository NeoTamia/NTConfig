package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.NullObject;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.SerdeContext;
import re.neotamia.schema.validate.Anomaly;
import re.neotamia.schema.validate.Category;
import re.neotamia.schema.validate.Path;
import re.neotamia.schema.validate.Severity;
import re.neotamia.schema.validate.ValidationReport;

import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The checks of NTConfig the schema cannot decide (research R8 of spec 002): the precision of a number read
 * for a floating-point field, and the conversion probes of the types the fork reads from a text. A probe
 * converts one value alone through {@link SerdeContext#deserialize(Object, Type)}, catches every exception
 * of that conversion (an {@code Error} propagates) and never assigns the result. Only the values with no
 * conversion error at or above their path are checked, so a report has no cascade.
 */
final class ValueChecks {
    private ValueChecks() {}

    /**
     * The result of the checks.
     *
     * @param report    the report of the schema, without the {@code wrong-type} of the non-finite numbers
     *                  the fork reads (research R5)
     * @param anomalies the anomalies of the checks, in walk order
     */
    record Result(@NotNull ValidationReport report, @NotNull List<Anomaly> anomalies) {}

    /**
     * Runs the checks on a filled tree.
     *
     * @param model        the model class
     * @param validation   the validation model of the class and the format
     * @param tree         the filled tree
     * @param json         the tree as the JSON value the report was computed from
     * @param report       the report of the schema, in the mode of the call
     * @param strict       whether the call runs in strict mode
     * @param serdeContext the serde context of the format
     * @return the report of the schema, corrected, and the anomalies of the checks
     */
    static @NotNull Result check(@NotNull Class<?> model, @NotNull ValidationModels.Model validation, @NotNull UnmodifiableConfig tree,
                                 @Nullable Object json, @NotNull ValidationReport report, boolean strict, @NotNull SerdeContext serdeContext) {
        final ValidationModels.Plan plan = validation.plan();
        final List<ModelValueWalker.Visit> visits = plan.walker().walk(model, tree);
        final Map<Path, ModelValueWalker.Visit> byPath = new LinkedHashMap<>();
        for (final ModelValueWalker.Visit visit : visits) byPath.put(visit.path(), visit);
        final ValidationReport corrected = withoutReadableNonFinite(report, byPath);
        final Set<Path> conversionErrors = conversionErrors(corrected, validation, json, strict, byPath);
        final List<Anomaly> anomalies = new ArrayList<>();
        // The values night-config may replace or ignore on read are its own business (research R28).
        final Set<Path> replaced = new HashSet<>();
        for (final ModelValueWalker.Visit visit : visits)
            if (visit.field() != null && ReadOverrides.mayReplace(visit.field())) replaced.add(visit.path());
        for (final ModelValueWalker.Visit visit : visits) {
            if (underError(visit.path(), replaced)) continue;
            // A null, as the tree holds it (NullObject) or not, is the business of the schema: a probe never converts it.
            if (visit.value() == null || visit.value() instanceof NullObject || underError(visit.path(), conversionErrors)) continue;
            final Anomaly anomaly = switch (plan.probeOf(visit.type())) {
                case FLOATING -> floating(visit, serdeContext);
                case TEXT_TYPE -> visit.value() instanceof String ? textType(visit, serdeContext) : null;
                case UNREADABLE_TEXT -> visit.value() instanceof String ? unreadableText(visit, serdeContext) : null;
                case ADAPTER -> adapter(visit, serdeContext, plan);
                case NONE -> null;
            };
            if (anomaly != null) anomalies.add(anomaly);
        }
        return new Result(corrected, List.copyOf(anomalies));
    }

    /**
     * The paths that hold a conversion error: an error the type schema gives there, in the normal options
     * (research R8), so a severity of the mode ({@code unknown-key}, {@code decimal-for-integer} in strict
     * mode) is never one. The type validator runs only when the report holds an error.
     */
    private static @NotNull Set<Path> conversionErrors(@NotNull ValidationReport report, @NotNull ValidationModels.Model validation,
                                                       @Nullable Object json, boolean strict, @NotNull Map<Path, ModelValueWalker.Visit> byPath) {
        if (report.isSuccess()) return Set.of();
        final ValidationReport types = strict ? withoutReadableNonFinite(validation.normal().validate(json), byPath) : report;
        final Set<Path> paths = new HashSet<>();
        for (final Anomaly anomaly : types.errors()) paths.add(anomaly.path());
        return paths;
    }

    private static boolean underError(@NotNull Path path, @NotNull Set<Path> errors) {
        if (errors.isEmpty()) return false;
        for (Optional<Path> current = Optional.of(path); current.isPresent(); current = current.get().parent())
            if (errors.contains(current.get())) return true;
        return false;
    }

    /**
     * Drops the {@code wrong-type} of a non-finite number where the fork reads it: any at a {@code double},
     * an infinity at a {@code float} (research R5); a {@code NaN} at a {@code float} stays refused.
     */
    private static @NotNull ValidationReport withoutReadableNonFinite(@NotNull ValidationReport report,
                                                                      @NotNull Map<Path, ModelValueWalker.Visit> byPath) {
        final List<Anomaly> kept = new ArrayList<>();
        boolean dropped = false;
        for (final Anomaly anomaly : report.anomalies()) {
            if (anomaly.category().equals(Category.WRONG_TYPE) && readsNonFinite(byPath.get(anomaly.path()))) dropped = true;
            else kept.add(anomaly);
        }
        return dropped ? ValidationReport.of(kept) : report;
    }

    private static boolean readsNonFinite(@Nullable ModelValueWalker.Visit visit) {
        if (visit == null) return false;
        final Class<?> raw = SchemaTypes.rawClass(visit.type());
        final double number;
        if (visit.value() instanceof Double value) number = value;
        else if (visit.value() instanceof Float value) number = value;
        else return false;
        if (Double.isFinite(number)) return false;
        if (raw == double.class || raw == Double.class) return true;
        return (raw == float.class || raw == Float.class) && Double.isInfinite(number);
    }

    /**
     * A number read for a {@code float} or a {@code double} (research R8): one the fork cannot read at all (a
     * lossy {@code Float}, an integer beyond 64 bits) is an error in every mode; an integer the conversion
     * accepts but does not keep exactly is a warning (which the strict mode of research R12 makes an error).
     */
    private static @Nullable Anomaly floating(@NotNull ModelValueWalker.Visit visit, @NotNull SerdeContext serdeContext) {
        if (!(visit.value() instanceof Number number)) return null;
        final Class<?> raw = SchemaTypes.rawClass(visit.type());
        final boolean single = raw == float.class || raw == Float.class;
        try {
            serdeContext.deserialize(number, visit.type());
        } catch (Exception e) {
            final boolean wide = number instanceof BigInteger || number instanceof BigDecimal;
            return Anomaly.builder(visit.path(), NTConfigCategories.PRECISION_LOSS).severity(Severity.ERROR)
                    .expected(wide ? "number a double can read (a signed 64-bit integer or a decimal)"
                            : "number exactly representable as a " + (single ? "float" : "double"))
                    .foundValue(ReadTreeValues.toJson(number))
                    .message("night-config cannot read " + Anomaly.render(ReadTreeValues.toJson(number)) + " into a " + raw.getSimpleName() + ": "
                            + e.getMessage() + ".")
                    .build();
        }
        if (!(number instanceof Integer) && !(number instanceof Long) && !(number instanceof Short) && !(number instanceof Byte)) return null;
        final long exact = number.longValue();
        final double converted = single ? (double) (float) exact : (double) exact;
        if (new BigDecimal(exact).compareTo(new BigDecimal(converted)) == 0) return null;
        final String type = single ? "float" : "double";
        return Anomaly.builder(visit.path(), NTConfigCategories.PRECISION_LOSS).expected("number exactly representable as a " + type)
                .foundValue(exact)
                .message("The integer " + exact + " is not exactly representable as a " + type + ": it is read as " + BigDecimal.valueOf(converted)
                        .toPlainString() + ".")
                .build();
    }

    /** A value the type adapter of its field refuses: the message of the adapter (edge case of spec 002). */
    private static @Nullable Anomaly adapter(@NotNull ModelValueWalker.Visit visit, @NotNull SerdeContext serdeContext,
                                             @NotNull ValidationModels.Plan plan) {
        final String failure = conversionFailure(visit, serdeContext);
        if (failure == null) return null;
        final String adapter = plan.adapters().apply(visit.type());
        return Anomaly.builder(visit.path(), NTConfigCategories.ADAPTER).expected("value accepted by " + adapter)
                .foundValue(ReadTreeValues.toJson(visit.value()))
                .message("The type adapter " + adapter + " refuses " + Anomaly.render(ReadTreeValues.toJson(visit.value())) + ": " + failure + ".")
                .build();
    }

    /** A text for {@code Path}, {@code File}, {@code URI} or {@code URL} the fork refuses: an invalid format. */
    private static @Nullable Anomaly textType(@NotNull ModelValueWalker.Visit visit, @NotNull SerdeContext serdeContext) {
        final String failure = conversionFailure(visit, serdeContext);
        if (failure == null) return null;
        final Class<?> raw = SchemaTypes.rawClass(visit.type());
        final String name = raw == null ? visit.type().getTypeName() : raw.getSimpleName();
        return Anomaly.builder(visit.path(), Category.INVALID_FORMAT).expected(name + " text").foundValue(visit.value())
                .message("Expected " + name + " text, found " + Anomaly.render(visit.value()) + ": " + failure + ".").build();
    }

    /** A text for a type the fork cannot read from a text, with no adapter: a model error (research R8). */
    private static @Nullable Anomaly unreadableText(@NotNull ModelValueWalker.Visit visit, @NotNull SerdeContext serdeContext) {
        final String failure = conversionFailure(visit, serdeContext);
        if (failure == null) return null;
        final String type = visit.type().getTypeName();
        return Anomaly.builder(visit.path(), NTConfigCategories.DESERIALIZATION).expected("a value night-config can read as " + type)
                .foundValue(visit.value())
                .message("The model declares " + type + ", which night-config cannot read from a text; register a type adapter for it ("
                        + failure + ").")
                .build();
    }

    /** The message of the failure of the conversion of one value alone, or null when it converts. */
    private static @Nullable String conversionFailure(@NotNull ModelValueWalker.Visit visit, @NotNull SerdeContext serdeContext) {
        try {
            serdeContext.deserialize(visit.value(), visit.type());
            return null;
        } catch (Exception e) {
            return rootMessage(e);
        }
    }

    private static @NotNull String rootMessage(@NotNull Throwable error) {
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        final String message = root.getMessage();
        return message == null || message.isBlank() ? root.getClass().getName() : message;
    }
}
