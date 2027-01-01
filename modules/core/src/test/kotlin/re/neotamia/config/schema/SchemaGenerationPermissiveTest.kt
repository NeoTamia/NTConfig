package re.neotamia.config.schema

import org.junit.jupiter.api.Test
import re.neotamia.config.NTConfig
import re.neotamia.nightconfig.yaml.YamlFormat
import re.neotamia.schema.AnySchema
import re.neotamia.schema.ArraySchema
import re.neotamia.schema.BooleanSchema
import re.neotamia.schema.IntegerSchema
import re.neotamia.schema.MapSchema
import re.neotamia.schema.ObjectSchema
import re.neotamia.schema.Schema
import re.neotamia.schema.StringSchema
import re.neotamia.schema.validate.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SchemaGenerationPermissiveTest {
    private val yaml: YamlFormat = YamlFormat.defaultInstance()

    private fun ntConfig(): NTConfig = NTConfig().also { it.registerFormat(yaml, "yml") }

    private fun properties(schema: GeneratedSchema): Map<String, Schema> = assertIs<ObjectSchema>(schema.document().root()).properties()

    private fun warningAt(
        schema: GeneratedSchema,
        vararg path: Any,
    ): SchemaWarning {
        val found = schema.warnings().filter { it.path() == Path.of(*path) }
        assertEquals(1, found.size, "warnings at ${Path.of(*path)}: ${schema.warnings()}")
        return found[0]
    }

    @Test
    fun `Object, an interface and an abstract class are any, with an ABSTRACT_TYPE warning each`() {
        val schema = ntConfig().generateSchema(PermissiveModel::class.java, yaml)
        val properties = properties(schema)
        for ((key, type) in listOf("anything" to "java.lang.Object", "named" to Named::class.java.name, "shape" to AbstractShape::class.java.name)) {
            assertIs<AnySchema>(properties[key], key)
            val warning = warningAt(schema, key)
            assertEquals(SchemaWarning.Reason.ABSTRACT_TYPE, warning.reason())
            assertEquals(type, warning.javaType())
            assertTrue(warning.message().contains(Path.of(key).toString()), warning.message())
        }
    }

    @Test
    fun `a wildcard is any, with an UNRESOLVED_TYPE warning at the path of the list`() {
        val schema = ntConfig().generateSchema(PermissiveModel::class.java, yaml)
        assertIs<AnySchema>(assertIs<ArraySchema>(properties(schema)["wild"]).items())
        val warning = warningAt(schema, "wild")
        assertEquals(SchemaWarning.Reason.UNRESOLVED_TYPE, warning.reason())
        assertEquals("?", warning.javaType())
        assertEquals(4, schema.warnings().size)
    }

    @Test
    fun `an unresolved type variable is any, with an UNRESOLVED_TYPE warning`() {
        val schema = ntConfig().generateSchema(GenericRoot::class.java, yaml)
        assertIs<AnySchema>(properties(schema)["item"])
        val warning = warningAt(schema, "item")
        assertEquals(SchemaWarning.Reason.UNRESOLVED_TYPE, warning.reason())
        assertEquals("T", warning.javaType())
        assertEquals(1, schema.warnings().size)
    }

    @Test
    fun `an adapted field is described by the form of its rendered default, never with type bounds`() {
        val ntConfig = ntConfig().also { config -> adaptersOfAdaptedModel().forEach { config.registerTypeAdapter(it) } }
        val schema = ntConfig.generateSchema(AdaptedModel::class.java, yaml)
        val properties = properties(schema)

        val coords = assertIs<StringSchema>(properties["coords"])
        assertFalse(coords.format().isPresent)
        assertEquals("1,2", coords.metadata().defaultValue())
        val level = assertIs<IntegerSchema>(properties["level"])
        assertFalse(level.minimum().isPresent)
        assertFalse(level.maximum().isPresent)
        assertIs<BooleanSchema>(properties["toggle"])
        assertIs<AnySchema>(assertIs<ArraySchema>(properties["pair"]).items())
        val bag = assertIs<ObjectSchema>(properties["bag"])
        assertIs<ObjectSchema.Additional.Open>(bag.additional())
        assertTrue(bag.properties().isEmpty())
    }

    @Test
    fun `an adapted field with no rendered value is any, with ADAPTER_FORM_UNKNOWN`() {
        val ntConfig = ntConfig().also { config -> adaptersOfAdaptedModel().forEach { config.registerTypeAdapter(it) } }
        val schema = ntConfig.generateSchema(AdaptedModel::class.java, yaml)
        assertIs<AnySchema>(properties(schema)["unknown"])
        val warning = warningAt(schema, "unknown")
        assertEquals(SchemaWarning.Reason.ADAPTER_FORM_UNKNOWN, warning.reason())
        assertEquals(Coords::class.java.name, warning.javaType())
        assertEquals(1, schema.warnings().size)
    }

    @Test
    fun `the adapter of the example model writes a text`() {
        val ntConfig = ntConfig().also { it.registerTypeAdapter(ResourceLocationTypeAdapter()) }
        val schema = ntConfig.generateSchema(ExampleModel::class.java, yaml)
        val resource = assertIs<StringSchema>(properties(schema)["resource"])
        assertEquals("example:resource_path", resource.metadata().defaultValue())
        assertTrue(schema.warnings().isEmpty(), schema.warnings().toString())
    }

    @Test
    fun `a precise model has no warning`() {
        assertTrue(ntConfig().generateSchema(ScalarModel::class.java, yaml).warnings().isEmpty())
        assertTrue(ntConfig().generateSchema(ContainersModel::class.java, yaml).warnings().isEmpty())
        assertTrue(ntConfig().generateSchema(SectionsModel::class.java, yaml).warnings().isEmpty())
    }

    @Test
    fun `items and values of an adapted type take the form of the first written one`() {
        val ntConfig = ntConfig().also { config -> adaptersOfAdaptedModel().forEach { config.registerTypeAdapter(it) } }
        val schema = ntConfig.generateSchema(AdaptedItemsModel::class.java, yaml)
        val properties = properties(schema)
        assertIs<StringSchema>(assertIs<ArraySchema>(properties["coords"]).items())
        assertIs<StringSchema>(assertIs<MapSchema>(properties["named"]).values())
        assertIs<AnySchema>(assertIs<ArraySchema>(properties["none"]).items())
        val warning = warningAt(schema, "none")
        assertEquals(SchemaWarning.Reason.ADAPTER_FORM_UNKNOWN, warning.reason())
        assertTrue(warning.message().contains("empty"), warning.message())
        assertEquals(1, schema.warnings().size, schema.warnings().toString())
    }

    @Test
    fun `a type no row maps is any, with an UNMAPPED_TYPE warning`() {
        val schema = ntConfig().generateSchema(UnmappedModel::class.java, yaml)
        assertIs<AnySchema>(properties(schema)["pair"])
        val warning = warningAt(schema, "pair")
        assertEquals(SchemaWarning.Reason.UNMAPPED_TYPE, warning.reason())
        assertTrue(warning.javaType().startsWith("kotlin.Pair"), warning.javaType())
    }

    @Test
    fun `the items and values of raw containers are unresolved`() {
        val schema = ntConfig().generateSchema(RawContainersModel::class.java, yaml)
        assertIs<AnySchema>(assertIs<ArraySchema>(properties(schema)["raw"]).items())
        assertEquals(SchemaWarning.Reason.UNRESOLVED_TYPE, warningAt(schema, "raw").reason())
        assertEquals(SchemaWarning.Reason.UNRESOLVED_TYPE, warningAt(schema, "raw-map").reason())
    }

    @Test
    fun `a map whose key type is unresolved warns UNRESOLVED_TYPE, not NON_TEXT_MAP_KEY`() {
        val schema = ntConfig().generateSchema(GenericMapHolder::class.java, yaml)
        assertEquals(SchemaWarning.Reason.UNRESOLVED_TYPE, warningAt(schema, "map").reason())
    }
}
