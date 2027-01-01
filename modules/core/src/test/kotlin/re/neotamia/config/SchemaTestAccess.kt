package re.neotamia.config

import re.neotamia.schema.SchemaDocument
import re.neotamia.schema.validate.Path

// Test-only bridge to the package-private schema helpers, for the tests of other packages.

/** The sentinel [schemaJsonValue] returns for a value with no JSON form. */
val NO_JSON_VALUE: Any = SchemaJsonValues.NO_VALUE

/** Converts a value read with night-config to a JSON value, as the generator does for a default. */
fun schemaJsonValue(rendered: Any?): Any? = SchemaJsonValues.toJson(rendered)

/** Whether [document] describes [keyPath], as the key-superset invariant decides. */
fun schemaDescribes(
    document: SchemaDocument,
    keyPath: Path,
): Boolean = SchemaShapes.describes(document, keyPath)

/** The time the last validation of [ntConfig] took, in nanoseconds (the timing hook of spec 002, R14). */
fun lastValidationNanos(ntConfig: NTConfig): Long = ntConfig.configValidation().lastNanos()
