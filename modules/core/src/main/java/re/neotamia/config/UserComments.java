package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;

import java.util.Collections;

/**
 * Moves the comments of a rendered configuration tree into the configuration that writes it.
 * <p>
 * The comments of sub-sections follow their configuration object, which is shared between the two
 * trees, so only the header and the top level comments have to be copied.
 */
final class UserComments {
    private UserComments() {}

    /**
     * Copies the header comment and the comments of the top level keys of {@code source} onto
     * {@code target}.
     *
     * @param source the rendered tree
     * @param target the configuration that will be written
     */
    static void copyAll(@NotNull UnmodifiableCommentedConfig source, @NotNull CommentedConfig target) {
        String header = source.getHeaderComment();
        if (header != null && !header.isBlank()) target.setHeaderComment(header);
        for (UnmodifiableCommentedConfig.Entry entry : source.entrySet()) {
            String comment = entry.getComment();
            if (comment != null && !comment.isBlank()) target.setComment(Collections.singletonList(entry.getKey()), comment);
        }
    }
}
