package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.config.schema.SchemaReferenceStyle;
import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableConfig;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
                // Written by spliceRootKey, which needs the value the caller's target holds.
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

    /**
     * A root-key reference the caller held in memory and the save did not write.
     *
     * @param written  the value written, the one of the file
     * @param inMemory the value the caller's target held
     */
    record NotWritten(@Nullable Object written, @Nullable Object inMemory) {}

    /**
     * The root-key style (research R16): the key is put first in the rendered tree, with the reference
     * when the model has one (it replaces any value, without a report, FR-027); else the value of the
     * file; else the value the caller's target holds in memory; else the key is left out (a value a
     * Saveable that does not own the key wrote there is replaced the same way).
     *
     * @param rendered     the rendered tree
     * @param key          the root key of the style
     * @param reference    the reference, or null when the model has none
     * @param fileTree     the tree read from the file, or null
     * @param inMemory     the value the caller's target holds in memory
     * @param holdsInMemory whether the target holds the key in memory
     * @return the value the target held and the save did not write, or null
     */
    static @Nullable NotWritten spliceRootKey(@NotNull Config rendered, @NotNull String key, @Nullable String reference,
                                              @Nullable UnmodifiableConfig fileTree, @Nullable Object inMemory, boolean holdsInMemory) {
        final List<String> keyPath = Collections.singletonList(key);
        NotWritten notWritten = null;
        final Object value;
        if (reference != null) {
            value = reference;
        } else if (fileTree != null && fileTree.contains(keyPath)) {
            value = fileTree.getRaw(keyPath);
            if (holdsInMemory && !Objects.equals(value, inMemory)) notWritten = new NotWritten(value, inMemory);
        } else if (holdsInMemory) {
            value = inMemory;
        } else {
            rendered.remove(keyPath);
            return null;
        }
        putFirst(rendered, key, value);
        // The comment the user wrote on the key in the file stays with it, whatever value is written.
        if (rendered instanceof CommentedConfig commented && fileTree instanceof UnmodifiableCommentedConfig commentedFile) {
            final String comment = commentedFile.getComment(keyPath);
            if (comment != null && commented.getComment(keyPath) == null) commented.setComment(keyPath, comment);
        }
        return notWritten;
    }

    /** Sets a root key as the first entry of a tree: the other entries are set again after it, comments kept. */
    private static void putFirst(@NotNull Config tree, @NotNull String key, @Nullable Object value) {
        final List<String> keyPath = Collections.singletonList(key);
        final Map<String, Object> others = new LinkedHashMap<>();
        final Map<String, String> comments = new LinkedHashMap<>();
        for (final UnmodifiableConfig.Entry entry : tree.entrySet()) {
            if (entry.getKey().equals(key)) continue;
            others.put(entry.getKey(), entry.getRawValue());
            if (tree instanceof CommentedConfig commented) {
                final String comment = commented.getComment(Collections.singletonList(entry.getKey()));
                if (comment != null) comments.put(entry.getKey(), comment);
            }
        }
        final String keyComment = tree instanceof CommentedConfig commented ? commented.getComment(keyPath) : null;
        for (final String other : others.keySet()) tree.remove(Collections.singletonList(other));
        tree.remove(keyPath);
        tree.set(keyPath, value);
        if (keyComment != null) ((CommentedConfig) tree).setComment(keyPath, keyComment);
        for (final Map.Entry<String, Object> entry : others.entrySet()) {
            final List<String> path = Collections.singletonList(entry.getKey());
            tree.set(path, entry.getValue());
            final String comment = comments.get(entry.getKey());
            if (comment != null) ((CommentedConfig) tree).setComment(path, comment);
        }
    }
}
