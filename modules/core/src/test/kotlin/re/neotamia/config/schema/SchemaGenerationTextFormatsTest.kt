package re.neotamia.config.schema

import org.junit.jupiter.api.Test
import re.neotamia.config.NTConfig
import re.neotamia.nightconfig.yaml.YamlFormat
import re.neotamia.schema.AnySchema
import re.neotamia.schema.IntegerSchema
import re.neotamia.schema.NumberSchema
import re.neotamia.schema.ObjectSchema
import re.neotamia.schema.Schema
import re.neotamia.schema.SchemaDocument
import re.neotamia.schema.StringFormat
import re.neotamia.schema.StringSchema
import re.neotamia.schema.validate.Validator
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SchemaGenerationTextFormatsTest {
    private val yaml: YamlFormat = YamlFormat.defaultInstance()

    private val properties: Map<String, Schema> by lazy {
        val ntConfig = NTConfig().also { it.registerFormat(yaml, "yml") }
        assertIs<ObjectSchema>(ntConfig.generateSchema(TextFormatsModel::class.java, yaml).document().root()).properties()
    }

    private fun text(key: String): StringSchema = assertIs<StringSchema>(properties[key], key)

    private fun assertFormat(
        key: String,
        format: StringFormat?,
    ) {
        assertEquals(format, text(key).format().orElse(null), key)
    }

    /** Whether the default of a key validates against the shape of that key alone. */
    private fun defaultValidates(key: String): Boolean {
        val shape = assertNotNull(properties[key], key)
        return Validator.of(SchemaDocument.of(shape)).validate(shape.metadata().defaultValue()).isSuccess
    }

    @Test
    fun `dates and times get their formats`() {
        assertFormat("date", StringFormat.DATE)
        assertFormat("time", StringFormat.LOCAL_TIME)
        assertFormat("date-time", StringFormat.LOCAL_DATE_TIME)
        assertFormat("instant", StringFormat.DATE_TIME)
    }

    @Test
    fun `the other temporals are plain texts`() {
        assertFormat("offset-date-time", null)
        assertFormat("zoned-date-time", null)
    }

    @Test
    fun `the default of a local time validates against its own shape`() {
        assertEquals("10:00", properties["time"]!!.metadata().defaultValue())
        assertTrue(defaultValidates("time"))
        assertTrue(defaultValidates("date-time"))
        assertTrue(defaultValidates("instant"))
    }

    @Test
    fun `identifiers and addresses`() {
        assertFormat("id", StringFormat.UUID)
        assertFormat("address", StringFormat.URI)
        assertEquals("https://example.com/a", properties["address"]!!.metadata().defaultValue())
        assertFormat("relative", null)
        assertTrue(defaultValidates("relative"))
    }

    @Test
    fun `paths and files are plain texts`() {
        for (key in listOf("path", "file")) {
            assertFormat(key, null)
            assertFalse(text(key).pattern().isPresent, key)
        }
    }

    @Test
    fun `arbitrary-precision numbers accept a number or their text`() {
        val bigInteger = assertIs<AnySchema>(properties["big-integer"])
        val integerAlternatives = bigInteger.logic().anyOf()
        assertEquals(2, integerAlternatives.size)
        assertIs<IntegerSchema>(integerAlternatives[0])
        assertEquals("^-?[0-9]+$", assertIs<StringSchema>(integerAlternatives[1]).pattern().get())
        assertEquals("123456789012345678901234567890", bigInteger.metadata().defaultValue())

        val bigDecimal = assertIs<AnySchema>(properties["big-decimal"])
        val decimalAlternatives = bigDecimal.logic().anyOf()
        assertEquals(2, decimalAlternatives.size)
        assertIs<NumberSchema>(decimalAlternatives[0])
        assertIs<StringSchema>(decimalAlternatives[1])
        assertEquals("12345.678901234567890", bigDecimal.metadata().defaultValue())

        assertTrue(defaultValidates("big-integer"))
        assertTrue(defaultValidates("big-decimal"))
        val decimals = Validator.of(SchemaDocument.of(bigDecimal))
        for (value in listOf("-0.5", "1E+3", "12", "3.25e-7")) assertTrue(decimals.validate(value).isSuccess, value)
        for (value in listOf("abc", "1.", "--1")) assertFalse(decimals.validate(value).isSuccess, value)
    }
}
