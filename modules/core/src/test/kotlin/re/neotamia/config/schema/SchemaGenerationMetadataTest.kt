package re.neotamia.config.schema

import org.junit.jupiter.api.Test
import re.neotamia.config.NTConfig
import re.neotamia.nightconfig.yaml.YamlFormat
import re.neotamia.schema.ObjectSchema
import re.neotamia.schema.Schema
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SchemaGenerationMetadataTest {
    private val yaml: YamlFormat = YamlFormat.defaultInstance()

    private fun properties(type: Class<*>): Map<String, Schema> {
        val ntConfig = NTConfig().also { it.registerFormat(yaml, "yml") }
        return assertIs<ObjectSchema>(ntConfig.generateSchema(type, yaml).document().root()).properties()
    }

    private val metadata by lazy { properties(MetadataModel::class.java) }
    private val skip by lazy { properties(SkipModel::class.java) }

    @Test
    fun `the comments of SerdeComment and SerdeConfig give both descriptions, line breaks kept`() {
        val commented = assertNotNull(metadata["commented"]).metadata()
        assertEquals("First line\nSecond line", commented.description().get())
        assertEquals("First line\\\nSecond line", commented.markdownDescription().get())
        val configCommented = assertNotNull(metadata["config-commented"]).metadata()
        assertEquals("From SerdeConfig", configCommented.description().get())
        assertEquals("From SerdeConfig", configCommented.markdownDescription().get())
        assertFalse(assertNotNull(metadata["wrapper"]).metadata().description().isPresent)
    }

    @Test
    fun `a null default or a runtime Nullable makes a key nullable, a primitive never`() {
        assertTrue(assertNotNull(metadata["nothing"]).nullable())
        assertTrue(assertNotNull(metadata["annotated"]).nullable())
        assertFalse(assertNotNull(metadata["primitive"]).nullable())
        assertFalse(assertNotNull(metadata["wrapper"]).nullable())
        assertFalse(assertNotNull(metadata["commented"]).nullable())
    }

    @Test
    fun `the fields serde ignores are absent`() {
        assertFalse("hidden" in skip)
        assertFalse("skipped" in skip)
        assertTrue("kept" in skip)
    }

    @Test
    fun `a field skipped on a condition is present, with a default only when the instance writes it`() {
        val emptyTags = assertNotNull(skip["empty-tags"])
        assertFalse(emptyTags.metadata().hasDefault())
        val writtenTags = assertNotNull(skip["written-tags"])
        assertTrue(writtenTags.metadata().hasDefault())
        assertEquals(listOf<Any>("t"), writtenTags.metadata().defaultValue())
        val nickname = assertNotNull(skip["nickname"])
        assertFalse(nickname.metadata().hasDefault())
    }

    @Test
    fun `a skipped field takes its nullability from the value of the instance, not from its absence`() {
        // Not written (empty), but its value is an empty text: not a null default.
        val emptyText = assertNotNull(skip["empty-text"])
        assertFalse(emptyText.metadata().hasDefault())
        assertFalse(emptyText.nullable())
        // Not written because it is null: a null default.
        assertTrue(assertNotNull(skip["nickname"]).nullable())
    }

    @Test
    fun `a non-finite default is left out, not written as null`() {
        val nonFinite = properties(NonFiniteModel::class.java)
        assertFalse(assertNotNull(nonFinite["not-a-number"]).metadata().hasDefault())
        assertFalse(assertNotNull(nonFinite["section"]).metadata().hasDefault())
    }
}
