package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.schema.SchemaBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Turns the comment of a key into the two descriptions of its shape (research R9): {@code description},
 * the text with its line breaks, and {@code markdownDescription}, the form editors show on hover, where
 * the text must read as written: every line break is a hard line break ({@code \} + LF), so that the
 * lines do not fold into one, and nothing the text holds starts a CommonMark construct. The inline
 * punctuation ({@code \ * _ ` [ ] # < > & ~ |}: emphasis, code, links, HTML, entities, GFM fences,
 * strikethrough and tables) is escaped everywhere; at the start of a line, the leading
 * spaces are trimmed (four would start a code block) and a block marker is escaped: a {@code -},
 * {@code +} or {@code =} (lists, setext headings), or the {@code .} or {@code )} after leading digits
 * (ordered lists).
 * <p>
 * Both descriptions drop the trailing spaces of each line and the empty lines at the start and at the
 * end; {@code \r\n} and a lone {@code \r} are line breaks.
 */
final class SchemaComments {
    private static final String MARKDOWN_PUNCTUATION = "\\*_`[]#<>&~|";
    private static final Pattern ORDERED_ITEM = Pattern.compile("^([0-9]+)([.)])");

    private SchemaComments() {}

    /**
     * Sets both descriptions of {@code builder} from {@code comment}; a null or blank comment sets none.
     *
     * @param builder the builder of the shape of the key
     * @param comment the comment of the key, may be null
     */
    static void apply(@NotNull SchemaBuilder<?, ?> builder, @Nullable String comment) {
        if (comment == null || comment.isBlank()) return;
        final List<String> lines = new ArrayList<>();
        for (final String line : comment.split("\r\n|\r|\n", -1)) lines.add(line.stripTrailing());
        while (lines.getFirst().isEmpty()) lines.removeFirst();
        while (lines.getLast().isEmpty()) lines.removeLast();
        builder.description(String.join("\n", lines));
        final List<String> escaped = new ArrayList<>(lines.size());
        for (final String line : lines) escaped.add(escapeMarkdown(line));
        builder.markdownDescription(String.join("\\\n", escaped));
    }

    private static @NotNull String escapeMarkdown(@NotNull String line) {
        final String text = line.stripLeading();
        final StringBuilder out = new StringBuilder(text.length() + 4);
        int start = 0;
        final var ordered = ORDERED_ITEM.matcher(text);
        if (ordered.find()) {
            out.append(ordered.group(1)).append('\\').append(ordered.group(2));
            start = ordered.end();
        } else if (!text.isEmpty() && "-+=".indexOf(text.charAt(0)) >= 0) {
            out.append('\\').append(text.charAt(0));
            start = 1;
        }
        for (int i = start; i < text.length(); i++) {
            final char c = text.charAt(i);
            if (MARKDOWN_PUNCTUATION.indexOf(c) >= 0) out.append('\\');
            out.append(c);
        }
        return out.toString();
    }
}
