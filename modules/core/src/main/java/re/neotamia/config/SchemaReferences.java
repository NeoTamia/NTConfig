package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.config.schema.SchemaReferenceStyle;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Writes the schema reference into the tree a save is about to write (data-model "Reference on save"),
 * after the comments of the file were copied into it: the file never holds more than one reference
 * (FR-027, SC-004).
 */
final class SchemaReferences {
    private SchemaReferences() {}

    /**
     * Puts the reference into the rendered tree, in the way {@code style} writes it.
     *
     * @param rendered  the rendered tree, its comments and header already those of the file
     * @param style     the reference style of the format of the file
     * @param reference the reference to write, or null when the model has none: the tree is left as it is
     */
    static void splice(@NotNull Config rendered, @NotNull SchemaReferenceStyle style, @Nullable String reference) {
        switch (style) {
            case SchemaReferenceStyle.HeaderLine headerLine -> {
                if (reference != null && rendered instanceof CommentedConfig commented) spliceHeaderLine(commented, headerLine.prefix(), reference);
            }
            case SchemaReferenceStyle.RootKey ignored -> {
                // Written by phase 6 of spec 001.
            }
            case SchemaReferenceStyle.None ignored -> {
                // No reference in the files of this format.
            }
        }
    }

    /**
     * The header-line style (research R15): every line that, trimmed, starts with the prefix is removed
     * from the header and from the comment of the first top-level key (a file whose blank line after the
     * header was removed by hand reads the reference as that comment), then the current reference becomes
     * the first header line, above the rest of the header.
     */
    private static void spliceHeaderLine(@NotNull CommentedConfig rendered, @NotNull String prefix, @NotNull String reference) {
        final String trimmedPrefix = prefix.trim();
        final List<String> header = withoutReferenceLines(rendered.getHeaderComment(), trimmedPrefix);
        final String firstKey = firstKey(rendered);
        if (firstKey != null) {
            final List<String> keyPath = Collections.singletonList(firstKey);
            final String comment = rendered.getComment(keyPath);
            if (comment != null) {
                final List<String> kept = withoutReferenceLines(comment, trimmedPrefix);
                if (kept.isEmpty()) rendered.removeComment(keyPath);
                else rendered.setComment(keyPath, String.join("\n", kept));
            }
        }
        header.addFirst(prefix + reference);
        rendered.setHeaderComment(String.join("\n", header));
    }

    private static @NotNull List<String> withoutReferenceLines(@Nullable String comment, @NotNull String trimmedPrefix) {
        final List<String> kept = new ArrayList<>();
        if (comment == null) return kept;
        for (final String line : comment.split("\n", -1))
            if (!line.trim().startsWith(trimmedPrefix)) kept.add(line);
        // A header made only of reference lines leaves no empty line behind.
        while (!kept.isEmpty() && kept.getLast().isBlank()) kept.removeLast();
        return kept;
    }

    private static @Nullable String firstKey(@NotNull UnmodifiableConfig rendered) {
        for (final UnmodifiableConfig.Entry entry : rendered.entrySet()) return entry.getKey();
        return null;
    }
}
