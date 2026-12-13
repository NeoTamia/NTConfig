package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.ConfigComments;
import re.neotamia.nightconfig.core.ListComments;
import re.neotamia.nightconfig.core.UnmodifiableCommentLayout;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableListComments;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Carries the comments of an existing configuration file over to the tree that is about to be
 * written, so that user comments survive a save.
 * <p>
 * Every kind of comment that night-config reads is carried: the header, the comment above a key,
 * the comment at the end of the line of a key or of a value, the comments after them, the blank
 * lines before an entry, the comments of list items and the footer of each section.
 * <p>
 * Only the keys that both trees contain are handled: a comment attached to a key that the model
 * does not know belongs to an unknown key and stays in the backup. Comments of sections inside a
 * list are carried over by position, and only when the list has the same size in the file and in
 * the rendered tree. The comments of the items of a list are written back per item only while the
 * list still holds the items they were read with; otherwise night-config folds them above the key.
 * When a list of sections changed size, the comments inside its elements are folded above the key
 * of the list the same way, so that no comment of the file disappears silently.
 */
final class UserComments {
    private UserComments() {}

    /**
     * Copies every comment of {@code source} onto the matching keys of {@code target},
     * recursively. The comments already present on {@code target} (typically the ones generated
     * from the model) are replaced, so the file wins; a comment that the file does not have leaves
     * the one of {@code target} in place.
     *
     * @param source the tree read from the existing file
     * @param target the tree rendered from the model, about to be written
     */
    static void copy(@NotNull UnmodifiableCommentedConfig source, @NotNull CommentedConfig target) {
        ConfigComments.copyAll(source, target);
        foldSections(source, target);
    }

    /**
     * Walks the entries both trees share and folds the comments of the elements of every list of
     * sections whose size changed above the key of that list, where {@link ConfigComments} could not
     * carry them by position.
     *
     * @param source the tree read from the existing file
     * @param target the tree rendered from the model
     */
    private static void foldSections(@NotNull UnmodifiableCommentedConfig source, @NotNull CommentedConfig target) {
        for (UnmodifiableCommentedConfig.Entry entry : source.entrySet()) {
            final List<String> keyPath = Collections.singletonList(entry.getKey());
            if (!target.contains(keyPath)) continue;
            foldValue(entry.getRawValue(), target.getRaw(keyPath), target, keyPath);
        }
    }

    private static void foldValue(@Nullable Object sourceValue, @Nullable Object targetValue, @NotNull CommentedConfig owner,
                                  @NotNull List<String> ownerKey) {
        if (sourceValue instanceof UnmodifiableCommentedConfig sourceConfig && targetValue instanceof CommentedConfig targetConfig) {
            foldSections(sourceConfig, targetConfig);
            return;
        }
        if (!(sourceValue instanceof List<?> sourceList) || !(targetValue instanceof List<?> targetList)) return;
        if (sourceList.size() == targetList.size()) {
            for (int index = 0; index < sourceList.size(); index++) foldValue(sourceList.get(index), targetList.get(index), owner, ownerKey);
            return;
        }
        // Positions no longer match: the comments of the elements go above the key of the list.
        final List<String> folded = new ArrayList<>();
        for (Object item : sourceList) collectComments(item, folded);
        if (folded.isEmpty()) return;
        final String existing = owner.getComment(ownerKey);
        final String joined = String.join("\n", folded);
        owner.setComment(ownerKey, isMeaningful(existing) ? existing + "\n" + joined : joined);
    }

    /**
     * Collects the text of every comment held inside a value: for a section, the comments of each
     * entry in order (above the key, at the end of its line, after it, those of its list items and
     * of its nested values) and then its footer.
     *
     * @param value     the value of a list element
     * @param collected the comments found, in the order of the file
     */
    private static void collectComments(@Nullable Object value, @NotNull List<String> collected) {
        if (value instanceof List<?> list) {
            for (Object item : list) collectComments(item, collected);
            return;
        }
        if (!(value instanceof UnmodifiableCommentedConfig section)) return;
        final UnmodifiableCommentLayout layout = section.getCommentLayout();
        for (UnmodifiableCommentedConfig.Entry entry : section.entrySet()) {
            final String key = entry.getKey();
            addComment(collected, entry.getComment());
            if (layout != null) {
                for (CommentTarget node : CommentTarget.values()) {
                    for (CommentPosition position : CommentPosition.values()) {
                        if (node == CommentTarget.KEY && position == CommentPosition.BEFORE) continue;
                        addComment(collected, layout.getComment(key, node, position));
                    }
                }
                final UnmodifiableListComments listComments = layout.getListComments(key);
                if (listComments != null) {
                    for (int index : listComments.indices()) {
                        addComment(collected, listComments.getAbove(index));
                        addComment(collected, listComments.getInline(index));
                    }
                }
            }
            collectComments(entry.getRawValue(), collected);
        }
        if (layout != null) addComment(collected, layout.getFooterComment());
    }

    private static void addComment(@NotNull List<String> collected, @Nullable String comment) {
        if (isMeaningful(comment)) collected.add(comment);
    }

    /**
     * Copies the header, the footer and the comments of the top level keys of {@code source} onto
     * {@code target}. Used to move a rendered tree into the file configuration that writes it: the
     * sub-sections are moved as they are, so their comments follow them.
     *
     * @param source the rendered tree
     * @param target the configuration that will be written
     */
    static void copyTopLevel(@NotNull UnmodifiableCommentedConfig source, @NotNull CommentedConfig target) {
        final String header = source.getHeaderComment();
        if (isMeaningful(header)) target.setHeaderComment(header);

        final UnmodifiableCommentLayout sourceLayout = source.getCommentLayout();
        final CommentLayout targetLayout = target.getCommentLayout();
        for (UnmodifiableCommentedConfig.Entry entry : source.entrySet()) {
            final String comment = entry.getComment();
            if (isMeaningful(comment)) target.setComment(Collections.singletonList(entry.getKey()), comment);
            if (sourceLayout != null && targetLayout != null) copyEntryLayout(sourceLayout, targetLayout, entry.getKey());
        }
        if (sourceLayout == null || targetLayout == null) return;

        final String footer = sourceLayout.getFooterComment();
        if (isMeaningful(footer)) targetLayout.setFooterComment(footer);
        final int footerBlankLines = sourceLayout.getBlankLinesBeforeFooter();
        if (footerBlankLines > 0) targetLayout.setBlankLinesBeforeFooter(footerBlankLines);
    }

    /**
     * Copies what the layout of a section stores for one entry: every comment position but the
     * one above the key, the blank lines before it and the comments of its list items.
     *
     * @param source the layout to read
     * @param target the layout to write
     * @param key    the key of the entry
     */
    private static void copyEntryLayout(@NotNull UnmodifiableCommentLayout source, @NotNull CommentLayout target, @NotNull String key) {
        for (CommentTarget node : CommentTarget.values()) {
            for (CommentPosition position : CommentPosition.values()) {
                // The comment above the key is the comment of the configuration, copied above.
                if (node == CommentTarget.KEY && position == CommentPosition.BEFORE) continue;
                final String value = source.getComment(key, node, position);
                if (value != null) target.setComment(key, node, position, value);
            }
        }
        final int blankLines = source.getBlankLinesBefore(key);
        if (blankLines > 0) target.setBlankLinesBefore(key, blankLines);

        final UnmodifiableListComments listComments = source.getListComments(key);
        if (listComments == null || listComments.isEmpty()) return;
        final ListComments targetComments = target.getOrCreateListComments(key);
        if (listComments.getFingerprint() != null) targetComments.setFingerprint(listComments.getFingerprint());
        for (int index : listComments.indices()) {
            final String above = listComments.getAbove(index);
            if (above != null) targetComments.setAbove(index, above);
            final String inline = listComments.getInline(index);
            if (inline != null) targetComments.setInline(index, inline);
        }
    }

    private static boolean isMeaningful(@Nullable String comment) {
        return comment != null && !comment.isBlank();
    }
}
