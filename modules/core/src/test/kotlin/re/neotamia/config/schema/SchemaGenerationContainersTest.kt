package re.neotamia.config.schema

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigException
import re.neotamia.nightconfig.yaml.YamlFormat
import re.neotamia.schema.AnySchema
import re.neotamia.schema.ArraySchema
import re.neotamia.schema.IntegerSchema
import re.neotamia.schema.MapSchema
import re.neotamia.schema.ObjectSchema
import re.neotamia.schema.Schema
import re.neotamia.schema.StringSchema
import re.neotamia.schema.validate.Path
import java.math.BigInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** A map with non-text keys and entries: the serializer refuses it, so the generation does too. */
class NonTextMapWithEntriesModel {
    var byId: Map<Int, String> = mapOf(1 to "a")
}

class SchemaGenerationContainersTest {
    private val yaml: YamlFormat = YamlFormat.defaultInstance()

    private fun ntConfig(): NTConfig = NTConfig().also { it.registerFormat(yaml, "yml") }

    private fun properties(schema: GeneratedSchema): Map<String, Schema> = assertIs<ObjectSchema>(schema.document().root()).properties()

    private val containers by lazy { properties(ntConfig().generateSchema(ContainersModel::class.java, yaml)) }

    private fun list(key: String): ArraySchema = assertIs<ArraySchema>(containers[key], key)

    private fun assertIntItems(
        items: Schema,
        min: Long,
        max: Long,
    ) {
        val integer = assertIs<IntegerSchema>(items)
        assertEquals(BigInteger.valueOf(min), integer.minimum().get())
        assertEquals(BigInteger.valueOf(max), integer.maximum().get())
    }

    private fun defaults(section: ObjectSchema): Map<String, Any?> =
        section.properties().filterValues { it.metadata().hasDefault() }.mapValues { (_, shape) -> shape.metadata().defaultValue() }

    @Test
    fun `a set is a unique list`() {
        val tags = list("tags")
        assertTrue(tags.unique())
        assertIs<StringSchema>(tags.items())
    }

    @Test
    fun `lists, collections, iterables and arrays are lists`() {
        for (key in listOf("names", "iterable", "array")) {
            assertFalse(list(key).unique(), key)
            assertIs<StringSchema>(list(key).items(), key)
        }
        assertIntItems(list("collection").items(), Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())
    }

    @Test
    fun `primitive arrays are lists, with the bounds on the items`() {
        assertIntItems(list("ints").items(), Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())
        assertIntItems(list("bytes").items(), Byte.MIN_VALUE.toLong(), Byte.MAX_VALUE.toLong())
        assertEquals(listOf<Any>(1, 2), containers["ints"]!!.metadata().defaultValue())
    }

    @Test
    fun `nested lists are lists of lists`() {
        val inner = assertIs<ArraySchema>(list("grid").items())
        assertIntItems(inner.items(), Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())
        assertEquals(listOf(listOf(1, 2), listOf(3)), containers["grid"]!!.metadata().defaultValue())
    }

    @Test
    fun `a map with text keys is a map of its values`() {
        val settings = assertIs<MapSchema>(containers["settings"])
        assertIntItems(settings.values(), Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())
        assertEquals(mapOf("k" to 1), settings.metadata().defaultValue())
    }

    @Test
    fun `a map with other keys is any, with a warning at its path, its empty default kept`() {
        val schema = ntConfig().generateSchema(NonTextMapModel::class.java, yaml)
        val byId = assertIs<AnySchema>(properties(schema)["by-id"])
        assertEquals(emptyMap<String, Any>(), byId.metadata().defaultValue())
        assertEquals(1, schema.warnings().size)
        val warning = schema.warnings()[0]
        assertEquals(Path.of("by-id"), warning.path())
        assertEquals(SchemaWarning.Reason.NON_TEXT_MAP_KEY, warning.reason())
        assertTrue(warning.javaType.contains("java.lang.Integer"), warning.javaType)
    }

    @Test
    fun `a map with other keys and entries fails as the save does`() {
        val error = assertThrows<NTConfigException> { ntConfig().generateSchema(NonTextMapWithEntriesModel::class.java, yaml) }
        assertTrue(error.message!!.contains("Map keys must be strings"), error.message)
    }

    @Test
    fun `items of a model class get the defaults of a fresh instance, the list its written items`() {
        val items = list("items")
        val item = assertIs<ObjectSchema>(items.items())
        assertIs<ObjectSchema.Additional.Closed>(item.additional())
        assertEquals(mapOf<String, Any?>("id" to "item", "amount" to 1), defaults(item))
        assertEquals(listOf(mapOf("id" to "first", "amount" to 1)), items.metadata().defaultValue())

        val noItems = list("no-items")
        assertEquals(mapOf<String, Any?>("id" to "item", "amount" to 1), defaults(assertIs<ObjectSchema>(noItems.items())))
        assertEquals(emptyList<Any>(), noItems.metadata().defaultValue())
    }

    @Test
    fun `items of a class without a no-argument constructor have no defaults`() {
        val item = assertIs<ObjectSchema>(list("fixed-items").items())
        assertEquals(listOf("label"), item.properties().keys.toList())
        assertTrue(defaults(item).isEmpty())
    }
}
