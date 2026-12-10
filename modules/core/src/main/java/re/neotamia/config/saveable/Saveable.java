package re.neotamia.config.saveable;

import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;

/**
 * Interface for configuration objects that write and read their own keys instead of being
 * serialized field by field.
 * <p>
 * The object only fills and reads an in-memory tree: reading and writing the file stays the job of
 * {@link re.neotamia.config.NTConfig}, which compares the tree with the existing file, backs it up
 * and writes it.
 */
public interface Saveable {
    /**
     * Writes the configuration state into the provided tree.
     *
     * @param config the in-memory tree to fill; a serde context is attached, so typed setters work
     */
    void save(Config config);

    /**
     * Reads the configuration state from the provided tree.
     *
     * @param config a read-only view of the tree read from the file; a serde context is attached, so
     *               typed getters work
     */
    void load(UnmodifiableConfig config);
}
