package re.neotamia.config.schema;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Raw containers: their items and values have no declared type. */
@SuppressWarnings({"rawtypes", "unchecked"})
public class RawContainersModel {
    public List raw = new ArrayList(List.of("a"));
    public Map rawMap = new HashMap();
}
