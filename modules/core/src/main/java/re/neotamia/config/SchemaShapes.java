package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import re.neotamia.schema.AnySchema;
import re.neotamia.schema.ArraySchema;
import re.neotamia.schema.BooleanSchema;
import re.neotamia.schema.ConstSchema;
import re.neotamia.schema.EnumSchema;
import re.neotamia.schema.IntegerSchema;
import re.neotamia.schema.Logic;
import re.neotamia.schema.MapSchema;
import re.neotamia.schema.NullSchema;
import re.neotamia.schema.NumberSchema;
import re.neotamia.schema.ObjectSchema;
import re.neotamia.schema.RefSchema;
import re.neotamia.schema.Schema;
import re.neotamia.schema.SchemaDocument;
import re.neotamia.schema.StringSchema;
import re.neotamia.schema.TupleSchema;
import re.neotamia.schema.validate.Path;
import re.neotamia.schema.validate.PathSegment;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The one walker over finished NTSchema shapes (research R12). It holds the only exhaustive
 * {@code switch} over {@link Schema} of NTConfig, with no {@code default} branch: when NTSchema adds a
 * shape, the compiler names this file and no other. Every other class only builds shapes.
 * <p>
 * Deliberately not walked: {@code dependentSchemas} of an object (a key they describe exists only when
 * another key is present), the condition {@code if} (it selects, it does not describe), and {@code not}
 * (it describes what is refused).
 */
final class SchemaShapes {
    private SchemaShapes() {}

    /**
     * Returns whether the schema describes a key path: a property path of an object, any key under a
     * map, an item of a list or of a tuple, a path through a reference, any path under an open object or
     * a free shape without logic, or a path that a member of the logic of a shape describes
     * ({@code allOf}, {@code anyOf}, {@code oneOf}, {@code then}, {@code else}).
     *
     * @param document the document, which resolves the references
     * @param keyPath  the path of a key, from the root
     * @return true if the document describes the path
     */
    static boolean describes(@NotNull SchemaDocument document, @NotNull Path keyPath) {
        return describes(document, document.root(), keyPath.segments(), 0, new HashSet<>());
    }

    /**
     * @param refsHere the definitions entered since the last segment was consumed: entering one twice
     *                 without consuming a segment is a cycle that describes nothing more
     */
    private static boolean describes(@NotNull SchemaDocument document, @NotNull Schema schema, @NotNull List<PathSegment> segments,
                                     int index, @NotNull Set<String> refsHere) {
        if (index == segments.size()) return true;
        final PathSegment segment = segments.get(index);
        final boolean own = switch (schema) {
            case ObjectSchema object -> describesInObject(document, object, segments, index, segment);
            case MapSchema map -> segment instanceof PathSegment.Key && next(document, map.values(), segments, index);
            case ArraySchema array -> segment instanceof PathSegment.Index && next(document, array.items(), segments, index);
            case TupleSchema tuple -> segment instanceof PathSegment.Index(final int position) && position < tuple.items().size()
                    && next(document, tuple.items().get(position), segments, index);
            case AnySchema any -> any.logic().isEmpty();
            case RefSchema ref -> refsHere.add(ref.name()) && describes(document, document.resolve(ref), segments, index, refsHere);
            case StringSchema ignored -> false;
            case IntegerSchema ignored -> false;
            case NumberSchema ignored -> false;
            case BooleanSchema ignored -> false;
            case NullSchema ignored -> false;
            case EnumSchema ignored -> false;
            case ConstSchema ignored -> false;
        };
        if (own) return true;
        for (final Schema member : members(schema.logic()))
            if (describes(document, member, segments, index, new HashSet<>(refsHere))) return true;
        return false;
    }

    private static boolean describesInObject(@NotNull SchemaDocument document, @NotNull ObjectSchema object, @NotNull List<PathSegment> segments,
                                             int index, @NotNull PathSegment segment) {
        if (!(segment instanceof PathSegment.Key(final String name))) return false;
        final Schema property = object.properties().get(name);
        if (property != null) return next(document, property, segments, index);
        if (object.extraNames().contains(name)) return true;
        return switch (object.additional()) {
            case ObjectSchema.Additional.Closed ignored -> false;
            case ObjectSchema.Additional.Open ignored -> true;
            case ObjectSchema.Additional.Typed typed -> next(document, typed.schema(), segments, index);
        };
    }

    private static boolean next(@NotNull SchemaDocument document, @NotNull Schema child, @NotNull List<PathSegment> segments, int index) {
        return describes(document, child, segments, index + 1, new HashSet<>());
    }

    private static @NotNull List<Schema> members(@NotNull Logic logic) {
        final List<Schema> members = new ArrayList<>(logic.allOf());
        members.addAll(logic.anyOf());
        members.addAll(logic.oneOf());
        logic.then().ifPresent(members::add);
        logic.otherwise().ifPresent(members::add);
        return members;
    }
}
