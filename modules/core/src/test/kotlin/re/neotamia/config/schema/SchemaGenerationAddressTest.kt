package re.neotamia.config.schema

import org.junit.jupiter.api.Test
import re.neotamia.config.NTConfig
import re.neotamia.nightconfig.yaml.YamlFormat
import re.neotamia.schema.ArraySchema
import re.neotamia.schema.MapSchema
import re.neotamia.schema.ObjectSchema
import re.neotamia.schema.Schema
import re.neotamia.schema.SchemaDocument
import re.neotamia.schema.StringFormat
import re.neotamia.schema.StringSchema
import re.neotamia.schema.validate.Category
import re.neotamia.schema.validate.Path
import re.neotamia.schema.validate.Validator
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SchemaGenerationAddressTest {
    private val yaml: YamlFormat = YamlFormat.defaultInstance()

    private fun generate(type: Class<*>): GeneratedSchema = NTConfig().also { it.registerFormat(yaml, "yml") }.generateSchema(type, yaml)

    private fun properties(schema: GeneratedSchema): Map<String, Schema> = assertIs<ObjectSchema>(schema.document().root()).properties()

    private fun assertUri(
        shape: Schema?,
        what: String,
    ) {
        assertEquals(StringFormat.URI, assertIs<StringSchema>(shape, what).format().orElse(null), what)
    }

    private val addresses by lazy { properties(generate(AddressModel::class.java)) }

    @Test
    fun `a URL is a text with the uri format, which refuses an unencoded space`() {
        val homepage = addresses["homepage"]
        assertUri(homepage, "homepage")
        val validator = Validator.of(SchemaDocument.of(homepage!!))
        val refused = validator.validate("https://example.com/a b")
        assertEquals(listOf(Category.INVALID_FORMAT), refused.anomalies().map { it.category() })
        assertTrue(validator.validate("https://example.com/a%20b").isSuccess)
    }

    @Test
    fun `the elements of collections and maps of URL have the uri format`() {
        assertUri(assertIs<ArraySchema>(addresses["mirrors"]).items(), "mirrors")
        assertUri(assertIs<ArraySchema>(addresses["unique-mirrors"]).items(), "unique-mirrors")
        assertUri(assertIs<ArraySchema>(addresses["array-mirrors"]).items(), "array-mirrors")
        assertUri(assertIs<MapSchema>(addresses["named-mirrors"]).values(), "named-mirrors")
        assertUri(assertIs<ArraySchema>(assertIs<ArraySchema>(addresses["mirror-groups"]).items()).items(), "mirror-groups")
        assertUri(assertIs<ObjectSchema>(addresses["section"]).properties()["url"], "section.url")
    }

    @Test
    fun `a URI is a plain text, a relative default validates`() {
        val reference = assertIs<StringSchema>(addresses["reference"])
        assertFalse(reference.format().isPresent)
        assertTrue(Validator.of(SchemaDocument.of(reference)).validate(reference.metadata().defaultValue()).isSuccess)
    }

    @Test
    fun `a precise address model has no warning`() {
        assertTrue(generate(AddressModel::class.java).warnings().isEmpty())
    }

    @Test
    fun `a refused URL default keeps the format, leaves the default out, with one warning`() {
        val schema = generate(RefusedAddressModel::class.java)
        val homepage = properties(schema)["homepage"]
        assertUri(homepage, "homepage")
        // NTSchema refuses a default its shape refuses: the format stays, the default is left out.
        assertFalse(homepage!!.metadata().hasDefault())

        assertEquals(1, schema.warnings().size)
        val warning = schema.warnings()[0]
        assertEquals(SchemaWarning.Reason.ADDRESS_DEFAULT_REFUSED, warning.reason())
        assertEquals(Path.of("homepage"), warning.path())
        assertTrue(warning.message().contains("https://example.com/a b"), warning.message())
        assertTrue(warning.message().contains("new URI(value).toURL()"), warning.message())
        assertTrue(warning.message().contains("left out"), warning.message())

        val report = Validator.of(schema.document()).validate(mapOf("homepage" to "https://example.com/a b"))
        assertEquals(listOf(Category.INVALID_FORMAT), report.anomalies().map { it.category() })
    }

    @Test
    fun `a list of URL with refused defaults gets one warning naming the first, and no default`() {
        val schema = generate(RefusedAddressListModel::class.java)
        val mirrors = assertIs<ArraySchema>(properties(schema)["mirrors"])
        assertUri(mirrors.items(), "mirrors")
        assertFalse(mirrors.metadata().hasDefault())
        assertEquals(1, schema.warnings().size)
        val warning = schema.warnings()[0]
        assertEquals(SchemaWarning.Reason.ADDRESS_DEFAULT_REFUSED, warning.reason())
        assertEquals(Path.of("mirrors"), warning.path())
        assertTrue(warning.message().contains("https://example.com/a b"), warning.message())
        assertFalse(warning.message().contains("c d"), warning.message())
    }
}
