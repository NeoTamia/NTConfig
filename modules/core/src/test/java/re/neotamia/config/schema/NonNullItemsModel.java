package re.neotamia.config.schema;

import re.neotamia.config.typeuse.NonNull;

import java.util.Arrays;
import java.util.List;

/** A list whose element type is declared non-null (a runtime type-use annotation), holding a null. */
public class NonNullItemsModel {
    public List<@NonNull String> items = Arrays.asList("a", null);
}
