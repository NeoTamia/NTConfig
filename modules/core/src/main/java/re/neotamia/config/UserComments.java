package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;

import java.util.Collections;
import java.util.List;

/**
 * Carries the comments of an existing configuration file over to the tree that is about to be
 * written, so that user comments survive a save.
 * <p>
 * Only the keys that both trees contain are handled: a comment attached to a key that the model
 * does not know belongs to an unknown key and stays in the backup. Comments of sections inside a
 * list are carried over by position, and only when the list has the same size in the file and in
 * the rendered tree.
 */
final class UserComments {
    private UserComments() {}

    /**
     * Copies the header comment and the key comments of {@code source} onto the matching keys of
     * {@code target}. The comments already present on {@code target} (typically the ones generated
     * from the model) are replaced, so the file wins.
     *
     * @param source the tree read from the existing file
     * @param target the tree rendered from the model, about to be written
     */
    static void copy(@NotNull UnmodifiableCommentedConfig source, @NotNull CommentedConfig target) {
        String header = source.getHeaderComment();
        if (isMeaningful(header)) target.setHeaderComment(header);
        copyKeys(source, target);
    }

    /**
     * Copies the header comment and the comments of the top level keys of {@code source} onto
     * {@code target}, without the file-wins rules. Used to move a rendered tree into the file
     * configuration that writes it; the comments of sub-sections follow their configuration object.
     *
     * @param source the rendered tree
     * @param target the configuration that will be written
     */
    static void copyAll(@NotNull UnmodifiableCommentedConfig source, @NotNull CommentedConfig target) {
        String header = source.getHeaderComment();
        if (isMeaningful(header)) target.setHeaderComment(header);
        for (UnmodifiableCommentedConfig.Entry entry : source.entrySet()) {
            String comment = entry.getComment();
            if (isMeaningful(comment)) target.setComment(Collections.singletonList(entry.getKey()), comment);
        }
    }

    private static void copyKeys(@NotNull UnmodifiableCommentedConfig source, @NotNull CommentedConfig target) {
        for (UnmodifiableCommentedConfig.Entry entry : source.entrySet()) {
            String key = entry.getKey();
            List<String> keyPath = Collections.singletonList(key);
            String comment = entry.getComment();

            if (!target.contains(keyPath)) continue;
            if (isMeaningful(comment)) target.setComment(keyPath, comment);

            copyValues(entry.getValue(), target.getRaw(keyPath));
        }
    }

    private static void copyValues(@Nullable Object sourceValue, @Nullable Object targetValue) {
        if (sourceValue instanceof UnmodifiableCommentedConfig sourceConfig && targetValue instanceof CommentedConfig targetConfig) {
            copyKeys(sourceConfig, targetConfig);
            return;
        }
        if (sourceValue instanceof List<?> sourceList && targetValue instanceof List<?> targetList) {
            // Elements are only matched by position when both lists have the same size: otherwise a
            // removal or an insertion would move the comments onto the wrong element.
            if (sourceList.size() != targetList.size()) return;
            for (int index = 0; index < sourceList.size(); index++) {
                copyValues(sourceList.get(index), targetList.get(index));
            }
        }
    }

    private static boolean isMeaningful(@Nullable String comment) {
        return comment != null && !comment.isBlank();
    }
}
