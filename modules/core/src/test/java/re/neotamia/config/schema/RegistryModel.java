package re.neotamia.config.schema;

import re.neotamia.config.typeuse.NonNull;

/** The NonNull on the argument K of a Registry is not about its items, which hold a null. */
public class RegistryModel {
    public Registry<@NonNull Integer> names = new Registry<>();

    public RegistryModel() {
        names.add("a");
        names.add(null);
    }
}
