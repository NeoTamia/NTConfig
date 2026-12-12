package re.neotamia.config.saveable;

import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;

/**
 * Interface for configuration objects that write and read their own keys, comments and header
 * instead of being serialized field by field.
 * <p>
 * The object only fills and reads an in-memory tree: reading and writing the file stays the job of
 * {@link re.neotamia.config.NTConfig}, which compares the tree with the existing file, backs it up
 * and writes it. The comments of an existing file win over the comments set here, see the
 * configuration documentation.
 */
public interface SaveableCommented {
    /**
     * Writes the configuration state, its comments and its header into the provided tree.
     *
     * @param config the in-memory tree to fill; a serde context is attached, so typed setters work
     */
    void save(CommentedConfig config);

    /**
     * Reads the configuration state from the provided tree.
     *
     * @param config a read-only view of the tree read from the file; a serde context is attached, so
     *               typed getters work
     */
    void load(UnmodifiableCommentedConfig config);
}
