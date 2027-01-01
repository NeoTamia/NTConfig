package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.schema.validate.Anomaly;
import re.neotamia.schema.validate.Category;
import re.neotamia.schema.validate.Path;
import re.neotamia.schema.validate.PathSegment;
import re.neotamia.schema.validate.ValidationReport;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Adds hints to the messages of a report (research R19 of spec 002), so that an administrator fixes the
 * file from the console alone. The path, the category, the severity, {@code expected} and {@code found} of
 * an anomaly never change, and no decision is taken on the text of a message: the hints are chosen from the
 * category, {@code expected}, {@code found}, the paths and the keys of the model.
 */
final class ReportMessages {
    /** The category of a key filled with its default value. */
    private static final Category DEFAULT_FILLED = NTConfigCategories.DEFAULT_FILLED;

    private static final String MISSING_VALUE_HINT = "remove the key to use the default value, or accept null with @Nullable";
    private static final String YAML_BOOLEAN_HINT = "YAML 1.2 reads yes/no/on/off as text; write true or false";
    private static final Set<String> YAML_BOOLEANS = Set.of("\"yes\"", "\"no\"", "\"on\"", "\"off\"");
    /** The greatest distance at which NTSchema suggests a key ({@code internal/Suggestions} of NTSchema 0.1.0). */
    private static final int MAX_DISTANCE = 2;

    private ReportMessages() {}

    /**
     * A key of the model that the file lacks and the fill gave a value (research R27).
     *
     * @param path   the path of the key
     * @param value  what it took, as the messages name it: {@code default value 25565}, {@code default section}
     * @param source where the value came from, as the hint of the anomalies at or below it writes it:
     *               {@code (the value was filled from the template)}, {@code (from the given instance)},
     *               {@code (from the defaults of Root)}
     */
    record FilledKey(@NotNull Path path, @NotNull String value, @NotNull String source) {}

    /**
     * Adds to the messages of a report the source of a value filled from the defaults: an anomaly at or
     * below a filled key names where its value came from ({@code (from the defaults of Root)}), since the
     * file does not hold it. The filled anomalies themselves are unchanged.
     *
     * @param report the merged report
     * @param filled the keys the fill gave a value
     * @return the report with the sources named, in the same order
     */
    static @NotNull ValidationReport withSources(@NotNull ValidationReport report, @NotNull List<FilledKey> filled) {
        if (filled.isEmpty()) return report;
        final Map<Path, FilledKey> fills = fills(filled);
        final List<Anomaly> rewritten = new ArrayList<>();
        for (final Anomaly anomaly : report.anomalies())
            rewritten.add(anomaly.category().equals(DEFAULT_FILLED) ? anomaly : withSource(anomaly, fills));
        return ValidationReport.of(rewritten);
    }

    private static @NotNull Map<Path, FilledKey> fills(@NotNull List<FilledKey> filled) {
        final Map<Path, FilledKey> fills = new LinkedHashMap<>();
        for (final FilledKey key : filled) fills.put(key.path(), key);
        return fills;
    }

    /**
     * Rewrites the messages of a report: the hint of a {@code missing-value}, the YAML 1.2 hint of a text
     * read for a boolean, the link between a typo and the key it filled, and the source of a value filled
     * from the defaults.
     *
     * @param report       the merged report
     * @param filled       the keys the fill gave a value, in the order of the fill
     * @param declaredKeys the keys the model declares in the section at a path, in the order of the model
     * @param yaml         whether the file is a YAML file: only YAML reads {@code yes}/{@code no} as a text
     * @return the report with the rewritten messages, in the same order
     */
    static @NotNull ValidationReport rewrite(@NotNull ValidationReport report, @NotNull List<FilledKey> filled,
                                             @NotNull Function<Path, List<String>> declaredKeys, boolean yaml) {
        final Map<Path, FilledKey> fills = fills(filled);
        final List<Anomaly> anomalies = report.anomalies();
        final Map<Path, String> typoOf = new LinkedHashMap<>();
        final Map<Integer, FilledKey> linked = new LinkedHashMap<>();
        for (int index = 0; index < anomalies.size(); index++) {
            final Anomaly anomaly = anomalies.get(index);
            if (!anomaly.category().equals(Category.UNKNOWN_KEY)) continue;
            final FilledKey target = typoTarget(anomaly.path(), fills, anomalies, declaredKeys);
            if (target == null) continue;
            linked.put(index, target);
            typoOf.putIfAbsent(target.path(), keyOf(anomaly.path()));
        }
        final List<Anomaly> rewritten = new ArrayList<>(anomalies.size());
        for (int index = 0; index < anomalies.size(); index++) {
            final Anomaly anomaly = anomalies.get(index);
            final FilledKey target = linked.get(index);
            if (target != null) {
                final String name = keyOf(target.path());
                // A suggestion, never a fact: the typo may be another key.
                rewritten.add(withMessage(anomaly, "Unknown key \"" + keyOf(anomaly.path()) + "\"; did you mean \"" + name + "\"? if so, \""
                        + name + "\" took its " + target.value() + "."));
            } else if (anomaly.category().equals(DEFAULT_FILLED)) {
                final String typo = typoOf.get(anomaly.path());
                rewritten.add(typo == null ? anomaly : withMessage(anomaly, clause(anomaly.message(), "\"" + typo + "\" may be a typo of it")));
            } else {
                rewritten.add(withSource(filledSource(anomaly, fills) != null ? anomaly : hinted(anomaly, yaml), fills));
            }
        }
        return ValidationReport.of(rewritten);
    }

    /** The hint of the category of an anomaly, or the anomaly as it is. */
    private static @NotNull Anomaly hinted(@NotNull Anomaly anomaly, boolean yaml) {
        if (anomaly.category().equals(Category.MISSING_VALUE)) return withMessage(anomaly, clause(anomaly.message(), MISSING_VALUE_HINT));
        if (yaml && anomaly.category().equals(Category.WRONG_TYPE) && "boolean".equals(anomaly.expected())
                && YAML_BOOLEANS.contains(anomaly.found().toLowerCase(Locale.ROOT)))
            return withMessage(anomaly, clause(anomaly.message(), YAML_BOOLEAN_HINT));
        return anomaly;
    }

    /**
     * The source of the value of the deepest filled key at or above an anomaly, appended to its message. The
     * hints about the file (remove the key, YAML booleans) are not given there: the file does not hold it.
     */
    private static @NotNull Anomaly withSource(@NotNull Anomaly anomaly, @NotNull Map<Path, FilledKey> fills) {
        final FilledKey fill = filledSource(anomaly, fills);
        return fill == null ? anomaly : withMessage(anomaly, note(anomaly.message(), fill.source()));
    }

    /** The deepest filled key at or above an anomaly, or null. */
    private static @Nullable FilledKey filledSource(@NotNull Anomaly anomaly, @NotNull Map<Path, FilledKey> fills) {
        for (Optional<Path> path = Optional.of(anomaly.path()); path.isPresent(); path = path.get().parent()) {
            final FilledKey fill = fills.get(path.get());
            if (fill != null) return fill;
        }
        return null;
    }

    /**
     * The filled key a typo is linked to: the closest declared key of its section, under the rule of the
     * suggestions of NTSchema 0.1.0 (the key NTSchema suggests itself), when the fill gave it a value and the
     * report holds its filled anomaly. The rule: the keys are compared case-folded, a key is close when their
     * Levenshtein distance is at most two and smaller than the length of the longer key, and a tie is settled
     * by the order of the model.
     */
    private static @Nullable FilledKey typoTarget(@NotNull Path unknown, @NotNull Map<Path, FilledKey> fills, @NotNull List<Anomaly> anomalies,
                                        @NotNull Function<Path, List<String>> declaredKeys) {
        final Optional<Path> section = unknown.parent();
        if (section.isEmpty() || !(unknown.segments().getLast() instanceof PathSegment.Key(final String typo))) return null;
        final String folded = typo.toLowerCase(Locale.ROOT);
        String closest = null;
        int best = Integer.MAX_VALUE;
        for (final String key : declaredKeys.apply(section.get())) {
            final String foldedKey = key.toLowerCase(Locale.ROOT);
            final int distance = distance(folded, foldedKey);
            if (distance <= MAX_DISTANCE && distance < Math.max(folded.length(), foldedKey.length()) && distance < best) {
                best = distance;
                closest = key;
            }
        }
        if (closest == null) return null;
        final Path candidate = section.get().key(closest);
        final FilledKey fill = fills.get(candidate);
        if (fill == null) return null;
        for (final Anomaly anomaly : anomalies)
            if (anomaly.category().equals(DEFAULT_FILLED) && anomaly.path().equals(candidate)) return fill;
        return null;
    }

    /** The name of the last key of a path. */
    private static @NotNull String keyOf(@NotNull Path path) {
        return path.segments().getLast() instanceof PathSegment.Key(final String name) ? name : path.toString();
    }

    /**
     * The Levenshtein distance of two keys, in code units as NTSchema counts them, bounded by
     * {@link #MAX_DISTANCE}: a distance of more than {@code MAX_DISTANCE} is returned as
     * {@code MAX_DISTANCE + 1}. As in NTSchema 0.1.0
     * ({@code internal/Suggestions}), only the band of the cells at most {@code MAX_DISTANCE} away from the
     * diagonal is computed, and the computation stops as soon as a row cannot come back under the bound, so two
     * long keys cost a few cells per character.
     */
    private static int distance(@NotNull String left, @NotNull String right) {
        final int leftLength = left.length();
        final int rightLength = right.length();
        final int beyond = MAX_DISTANCE + 1;
        if (Math.abs(leftLength - rightLength) > MAX_DISTANCE) return beyond;
        int[] previous = new int[rightLength + 1];
        int[] current = new int[rightLength + 1];
        java.util.Arrays.fill(previous, beyond);
        java.util.Arrays.fill(current, beyond);
        for (int column = 0; column <= Math.min(rightLength, MAX_DISTANCE); column++) previous[column] = column;
        for (int row = 1; row <= leftLength; row++) {
            final int low = Math.max(1, row - MAX_DISTANCE);
            final int high = Math.min(rightLength, row + MAX_DISTANCE);
            current[low - 1] = low == 1 ? row : beyond;
            int smallest = current[low - 1];
            for (int column = low; column <= high; column++) {
                final int substitution = previous[column - 1] + (left.charAt(row - 1) == right.charAt(column - 1) ? 0 : 1);
                current[column] = Math.min(substitution, Math.min(previous[column] + 1, current[column - 1] + 1));
                smallest = Math.min(smallest, current[column]);
            }
            if (smallest > MAX_DISTANCE) return beyond;
            final int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[rightLength];
    }

    /** A message with one more clause: {@code Expected integer, found null; <clause>.} */
    private static @NotNull String clause(@NotNull String message, @NotNull String clause) {
        final String base = message.endsWith(".") ? message.substring(0, message.length() - 1) : message;
        return base + (base.endsWith("?") ? " " : "; ") + clause + ".";
    }

    /** A message with a note before its final period: {@code Expected string, found null (from the defaults of Root).} */
    private static @NotNull String note(@NotNull String message, @NotNull String note) {
        final String base = message.endsWith(".") ? message.substring(0, message.length() - 1) : message;
        return base + " " + note + ".";
    }

    /** The same anomaly with another message: everything else is kept. */
    static @NotNull Anomaly withMessage(@NotNull Anomaly anomaly, @NotNull String message) {
        Objects.requireNonNull(message, "message");
        final Anomaly.Builder builder = Anomaly.builder(anomaly.path(), anomaly.category()).severity(anomaly.severity()).expected(anomaly.expected());
        if (anomaly.cycleTarget().isPresent()) {
            // found() already ends with the target that foundCycle appends: it is given without it.
            final String suffix = " (cycle to " + anomaly.cycleTarget().get() + ")";
            final String found = anomaly.found();
            builder.foundCycle(found.endsWith(suffix) ? found.substring(0, found.length() - suffix.length()) : found, anomaly.cycleTarget().get());
        } else {
            builder.found(anomaly.found());
        }
        for (final Anomaly.Alternative alternative : anomaly.alternatives()) builder.alternative(alternative.index(), alternative.anomalies());
        anomaly.selection().ifPresent(builder::selection);
        anomaly.keyword().ifPresent(builder::keyword);
        return builder.message(message).build();
    }
}
