package re.neotamia.config.schema

import org.junit.jupiter.api.Test
import re.neotamia.config.NTConfig
import re.neotamia.nightconfig.yaml.YamlFormat
import re.neotamia.schema.BooleanSchema
import re.neotamia.schema.EnumSchema
import re.neotamia.schema.IntegerSchema
import re.neotamia.schema.NumberSchema
import re.neotamia.schema.ObjectSchema
import re.neotamia.schema.Schema
import re.neotamia.schema.StringSchema
import java.math.BigDecimal
import java.math.BigInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SchemaGenerationScalarsTest {
    private val yaml: YamlFormat = YamlFormat.defaultInstance()

    private fun properties(type: Class<*>): Map<String, Schema> {
        val ntConfig = NTConfig().also { it.registerFormat(yaml, "yml") }
        return assertIs<ObjectSchema>(ntConfig.generateSchema(type, yaml).document().root()).properties()
    }

    private val scalars by lazy { properties(ScalarModel::class.java) }

    private fun assertInteger(
        key: String,
        min: Long,
        max: Long,
    ) {
        val shape = assertIs<IntegerSchema>(scalars[key], key)
        assertEquals(BigInteger.valueOf(min), shape.minimum().get(), key)
        assertEquals(BigInteger.valueOf(max), shape.maximum().get(), key)
    }

    @Test
    fun `booleans are booleans`() {
        assertIs<BooleanSchema>(scalars["flag"])
        assertIs<BooleanSchema>(scalars["flag-wrapper"])
    }

    @Test
    fun `integers get the bounds of their type, wrappers too`() {
        assertInteger("tiny", Byte.MIN_VALUE.toLong(), Byte.MAX_VALUE.toLong())
        assertInteger("tiny-wrapper", Byte.MIN_VALUE.toLong(), Byte.MAX_VALUE.toLong())
        assertInteger("small", Short.MIN_VALUE.toLong(), Short.MAX_VALUE.toLong())
        assertInteger("small-wrapper", Short.MIN_VALUE.toLong(), Short.MAX_VALUE.toLong())
        assertInteger("count", Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())
        assertInteger("count-wrapper", Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())
        assertInteger("big", Long.MIN_VALUE, Long.MAX_VALUE)
        assertInteger("big-wrapper", Long.MIN_VALUE, Long.MAX_VALUE)
    }

    @Test
    fun `a float is a number bounded by its largest value, a double is unbounded`() {
        val max = BigDecimal(Float.MAX_VALUE.toString())
        for (key in listOf("ratio", "ratio-wrapper")) {
            val shape = assertIs<NumberSchema>(scalars[key], key)
            assertEquals(0, max.negate().compareTo(shape.minimum().get()), key)
            assertEquals(0, max.compareTo(shape.maximum().get()), key)
        }
        for (key in listOf("precise", "precise-wrapper")) {
            val shape = assertIs<NumberSchema>(scalars[key], key)
            assertFalse(shape.minimum().isPresent, key)
            assertFalse(shape.maximum().isPresent, key)
        }
    }

    @Test
    fun `texts are plain strings`() {
        for (key in listOf("text", "chars")) {
            val shape = assertIs<StringSchema>(scalars[key], key)
            assertFalse(shape.minLength().isPresent, key)
            assertFalse(shape.format().isPresent, key)
            assertFalse(shape.pattern().isPresent, key)
        }
    }

    @Test
    fun `a char is a one-character text`() {
        val shape = assertIs<StringSchema>(properties(CharModel::class.java)["letter"])
        assertEquals(1, shape.minLength().asInt)
        assertEquals(1, shape.maxLength().asInt)
    }

    @Test
    fun `an enumeration lists its constant names`() {
        assertEquals(listOf<Any>("FAST", "SAFE"), assertIs<EnumSchema>(scalars["mode"]).values())
    }

    @Test
    fun `the version field has its type, with no const nor enum`() {
        val version = assertIs<IntegerSchema>(properties(VersionedModel::class.java)["version"])
        assertEquals(BigInteger.valueOf(Int.MAX_VALUE.toLong()), version.maximum().get())
        assertTrue(version.logic().isEmpty)
        assertIs<StringSchema>(properties(SemanticVersionedModel::class.java)["version"])
    }
}
