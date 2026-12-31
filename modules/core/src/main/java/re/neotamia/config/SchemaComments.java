package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.schema.SchemaBuilder;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns the comment of a key into the two descriptions of its shape (research R9): {@code description},
 * the text with its line breaks, and {@code markdownDescription}, the form editors show on hover, with the
 * CommonMark punctuation escaped and every line break turned into a hard line break ({@code \} + LF), so
 * that the lines do not fold into one and a {@code *} does not start an emphasis.
 */
final class SchemaComments {
    private static final String MARKDOWN_PUNCTUATION = "\\*_`[]#<>";

    private SchemaComments() {}

    /**
     * Sets both descriptions of {@code builder} from {@code comment}; a null or blank comment sets none.
     * Trailing spaces of each line are dropped.
     *
     * @param builder the builder of the shape of the key
     * @param comment the comment of the key, may be null
     */
    static void apply(@NotNull SchemaBuilder<?, ?> builder, @Nullable String comment) {
        if (comment == null || comment.isBlank()) return;
        final List<String> lines = new ArrayList<>();
        for (final String line : comment.split("\n", -1)) lines.add(line.stripTrailing());
        builder.description(String.join("\n", lines));
        final List<String> escaped = new ArrayList<>(lines.size());
        for (final String line : lines) escaped.add(escapeMarkdown(line));
        builder.markdownDescription(String.join("\\\n", escaped));
    }

    private static @NotNull String escapeMarkdown(@NotNull String line) {
        final StringBuilder out = new StringBuilder(line.length());
        for (int i = 0; i < line.length(); i++) {
            final char c = line.charAt(i);
            if (MARKDOWN_PUNCTUATION.indexOf(c) >= 0) out.append('\\');
            out.append(c);
        }
        return out.toString();
    }
}
