package re.neotamia.config.schema

import org.junit.jupiter.api.Test
import re.neotamia.config.NTConfig
import re.neotamia.nightconfig.yaml.YamlFormat
import re.neotamia.schema.ObjectSchema
import re.neotamia.schema.Schema
import re.neotamia.schema.StringSchema
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SchemaGenerationSectionsTest {
    private val yaml: YamlFormat = YamlFormat.defaultInstance()

    private fun properties(type: Class<*>): Map<String, Schema> {
        val ntConfig = NTConfig().also { it.registerFormat(yaml, "yml") }
        return assertIs<ObjectSchema>(ntConfig.generateSchema(type, yaml).document().root()).properties()
    }

    private fun section(
        properties: Map<String, Schema>,
        key: String,
    ): ObjectSchema = assertIs<ObjectSchema>(properties[key], key)

    private fun defaults(section: ObjectSchema): Map<String, Any?> =
        section.properties().filterValues { it.metadata().hasDefault() }.mapValues { (_, shape) -> shape.metadata().defaultValue() }

    private val sections by lazy { properties(SectionsModel::class.java) }

    @Test
    fun `a nested class is inlined and closed`() {
        val first = section(sections, "first")
        assertIs<ObjectSchema.Additional.Closed>(first.additional())
        assertEquals(listOf("x", "y"), first.properties().keys.toList())
    }

    @Test
    fun `two fields of the same class keep their own defaults`() {
        assertEquals(mapOf<String, Any?>("x" to 1, "y" to 2), defaults(section(sections, "first")))
        assertEquals(mapOf<String, Any?>("x" to 3, "y" to 4), defaults(section(sections, "second")))
    }

    @Test
    fun `a record is described from its components`() {
        val record = section(sections, "record")
        assertEquals(mapOf<String, Any?>("a" to 1, "b" to "b"), defaults(record))
    }

    @Test
    fun `a subclass describes the keys of its base class, the class first`() {
        val derived = properties(DerivedModel::class.java)
        assertEquals(listOf("own", "base-name", "base-count"), derived.keys.toList())
        assertEquals("base", derived["base-name"]!!.metadata().defaultValue())
        assertEquals(1, derived["base-count"]!!.metadata().defaultValue())
    }

    @Test
    fun `a null section with a no-argument constructor gets the defaults of a fresh instance`() {
        val missing = section(sections, "missing")
        assertTrue(missing.nullable())
        assertTrue(missing.metadata().hasDefault())
        assertNull(missing.metadata().defaultValue())
        assertEquals(mapOf<String, Any?>("x" to 0, "y" to 0), defaults(missing))
    }

    @Test
    fun `a null section without a no-argument constructor has no nested defaults`() {
        val missing = section(sections, "missing-fixed")
        assertTrue(missing.nullable())
        assertEquals(listOf("label"), missing.properties().keys.toList())
        assertFalse(missing.properties()["label"]!!.metadata().hasDefault())
    }

    @Test
    fun `a generic holder resolves its type variable`() {
        val holder = section(properties(HolderModel::class.java), "holder")
        val value = assertIs<StringSchema>(holder.properties()["value"])
        assertEquals("held", value.metadata().defaultValue())
    }
}
