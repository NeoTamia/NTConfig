package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.config.schema.SchemaReferenceStyle;
import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
     * @param fileTree  the tree read from the file, or null when there is none
     * @param declared  the header the model declares ({@code @ConfigHeader}), or null
     * @param declaredComments the comments the model gives its top-level keys, by key
     */
    static void splice(@NotNull Config rendered, @NotNull SchemaReferenceStyle style, @Nullable String reference,
                       @Nullable UnmodifiableConfig fileTree, @Nullable String declared, @NotNull Map<String, String> declaredComments) {
        switch (style) {
            case SchemaReferenceStyle.HeaderLine headerLine -> {
                if (reference != null && rendered instanceof CommentedConfig commented)
                    spliceHeaderLine(commented, headerLine.prefix(), reference, fileTree, declared, declaredComments);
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
     * The header-line style (research R15): every line that, trimmed, starts with the trimmed prefix is
     * removed from the header, from the comment of the first top-level key of the model and of the file (a
     * file whose blank line after the header was removed by hand reads the reference as that comment), and,
     * for a file with no key, from its footer (where the parser puts its comments); then the current
     * reference becomes the first header line, above the rest of the header. The other lines are kept as
     * they are, empty ones included; a block left with empty lines only is removed whole, and a header left
     * so is replaced by the header the model declares.
     */
    private static void spliceHeaderLine(@NotNull CommentedConfig rendered, @NotNull String prefix, @NotNull String reference,
                                         @Nullable UnmodifiableConfig fileTree, @Nullable String declared,
                                         @NotNull Map<String, String> declaredComments) {
        final String trimmedPrefix = prefix.trim();
        for (final String key : firstKeys(rendered, fileTree)) {
            final List<String> keyPath = Collections.singletonList(key);
            final List<String> kept = withoutReferenceLines(rendered.getComment(keyPath), trimmedPrefix);
            if (kept == null) continue;
            if (!allBlank(kept)) rendered.setComment(keyPath, String.join("\n", kept));
            // A comment made only of a reference is no comment: the key gets the one the model declares.
            else if (declaredComments.containsKey(key)) rendered.setComment(keyPath, declaredComments.get(key));
            else rendered.removeComment(keyPath);
        }
        if (fileTree != null && fileTree.isEmpty()) {
            final CommentLayout layout = rendered.getCommentLayout();
            final List<String> kept = layout == null ? null : withoutReferenceLines(layout.getFooterComment(), trimmedPrefix);
            if (kept != null) layout.setFooterComment(allBlank(kept) ? null : String.join("\n", kept));
        }
        final String header = rendered.getHeaderComment();
        final List<String> kept = withoutReferenceLines(header, trimmedPrefix);
        final List<String> lines = new ArrayList<>();
        lines.add(prefix + reference);
        if (kept != null) {
            // A header made only of reference lines is no header: the model's own follows the reference.
            if (!allBlank(kept)) lines.addAll(kept);
            else if (declared != null && !declared.isBlank()) lines.addAll(List.of(declared.split("\n", -1)));
        } else if (header != null && !header.isBlank()) {
            lines.addAll(List.of(header.split("\n", -1)));
        }
        rendered.setHeaderComment(String.join("\n", lines));
    }

    /** The lines of a comment without its reference lines, or null when it holds none (left as it is). */
    private static @Nullable List<String> withoutReferenceLines(@Nullable String comment, @NotNull String trimmedPrefix) {
        if (comment == null) return null;
        final List<String> kept = new ArrayList<>();
        boolean removed = false;
        for (final String line : comment.split("\n", -1)) {
            if (line.trim().startsWith(trimmedPrefix)) removed = true;
            else kept.add(line);
        }
        return removed ? kept : null;
    }

    private static boolean allBlank(@NotNull List<String> lines) {
        for (final String line : lines) if (!line.isBlank()) return false;
        return true;
    }

    /** The first top-level key of the model and of the file, each once. */
    private static @NotNull Set<String> firstKeys(@NotNull UnmodifiableConfig rendered, @Nullable UnmodifiableConfig fileTree) {
        final Set<String> keys = new LinkedHashSet<>();
        for (final UnmodifiableConfig.Entry entry : rendered.entrySet()) {
            keys.add(entry.getKey());
            break;
        }
        if (fileTree != null) {
            for (final UnmodifiableConfig.Entry entry : fileTree.entrySet()) {
                keys.add(entry.getKey());
                break;
            }
        }
        return keys;
    }
}
