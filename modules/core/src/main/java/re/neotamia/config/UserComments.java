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

import java.util.Collections;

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
