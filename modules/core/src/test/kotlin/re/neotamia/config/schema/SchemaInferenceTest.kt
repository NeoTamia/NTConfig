package re.neotamia.config.schema

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.schemaJsonValue
import re.neotamia.nightconfig.core.file.FileConfig
import re.neotamia.nightconfig.toml.TomlFormat
import re.neotamia.schema.validate.Validator
import re.neotamia.config.NTConfig
import re.neotamia.config.saveable.SaveableCommented
import re.neotamia.nightconfig.core.CommentedConfig
import re.neotamia.nightconfig.core.Config
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig
import re.neotamia.nightconfig.json.JsonFormat
import re.neotamia.nightconfig.yaml.YamlFormat
import re.neotamia.schema.AnySchema
import re.neotamia.schema.ArraySchema
import re.neotamia.schema.BooleanSchema
import re.neotamia.schema.IntegerSchema
import re.neotamia.schema.NumberSchema
import re.neotamia.schema.ObjectSchema
import re.neotamia.schema.Schema
import re.neotamia.schema.StringSchema
import re.neotamia.schema.validate.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** A SaveableCommented root that writes every kind of value. */
class InferredSaveable : SaveableCommented {
    override fun save(config: CommentedConfig) {
        config.set<String>("name", "saveable")
        config.setComment("name", "The name")
        config.set<Int>("count", 3)
        config.set<Double>("ratio", 0.5)
        config.set<Boolean>("enabled", true)
        val section = Config.inMemory()
        section.set<Int>("port", 25565)
        config.set<Config>("server", section)
        config.set<List<Any>>("merged", listOf(section(mapOf("a" to 1)), section(mapOf("b" to 2))))
        config.set<List<Any>>("mixed", listOf("text", 1))
        config.set<List<Any>>("empty", emptyList<Any>())
        config.set<List<Any>>("numbers", listOf(1, 2.5))
    }

    override fun load(config: UnmodifiableCommentedConfig) {}

    private fun section(values: Map<String, Any>): Config {
        val config = Config.inMemory()
        for ((key, value) in values) config.set<Any>(key, value)
        return config
    }
}

/** A Saveable that writes values with no JSON form of their own. */
class OpaqueSaveable : SaveableCommented {
    override fun save(config: CommentedConfig) {
        config.set<Any>("mode", Mode.FAST)
        config.set<Any>("date", java.time.LocalDate.of(2026, 1, 1))
        config.set<Any>("at", java.time.OffsetDateTime.parse("2026-01-01T10:00:00+02:00"))
        config.set<Any>("ints", intArrayOf(1, 2))
        config.set<Any>("map", java.util.LinkedHashMap(mapOf("a" to 1)))
        val section = Config.inMemory()
        section.set<Any>("mode", Mode.SAFE)
        config.set<Config>("section", section)
        config.set<List<Any>>("list", listOf(Mode.FAST))
        config.set<Double>("nan", Double.NaN)
    }

    override fun load(config: UnmodifiableCommentedConfig) = Unit
}

/** A Saveable that writes arbitrary-precision numbers, at the root, nested and in a list. */
class BigNumberSaveable : SaveableCommented {
    override fun save(config: CommentedConfig) {
        config.set<Any>("dec", java.math.BigDecimal("1.50"))
        config.set<Any>("big", java.math.BigInteger("123456789012345678901234567890"))
        val section = CommentedConfig.inMemory()
        section.set<Any>("dec", java.math.BigDecimal("2.25"))
        section.setComment("dec", "A nested decimal")
        config.set<Config>("nested", section)
        config.set<List<Any>>("decs", listOf(java.math.BigDecimal("3.5")))
    }

    override fun load(config: UnmodifiableCommentedConfig) = Unit
}

class SchemaInferenceTest {
    private val yaml = YamlFormat.defaultInstance()

    private val schema by lazy { NTConfig().also { it.registerFormat(yaml, "yml") }.generateSchema(InferredSaveable::class.java, yaml) }

    private val properties: Map<String, Schema> by lazy { assertIs<ObjectSchema>(schema.document().root()).properties() }

    @Test
    fun `the keys of a Saveable are inferred from its rendered default, with one warning at the root`() {
        assertEquals(listOf("name", "count", "ratio", "enabled", "server", "merged", "mixed", "empty", "numbers"), properties.keys.toList())
        val warning = schema.warnings().single()
        assertEquals(SchemaWarning.Reason.INFERRED_FROM_SAVEABLE, warning.reason())
        assertEquals(Path.root(), warning.path())
    }

    @Test
    fun `scalars get their kind, integers without bounds, and the rendered default and comment`() {
        val name = assertIs<StringSchema>(properties["name"])
        assertEquals("saveable", name.metadata().defaultValue())
        assertEquals("The name", name.metadata().description().get())
        val count = assertIs<IntegerSchema>(properties["count"])
        assertFalse(count.minimum().isPresent)
        assertFalse(count.maximum().isPresent)
        assertIs<NumberSchema>(properties["ratio"])
        assertIs<BooleanSchema>(properties["enabled"])
    }

    @Test
    fun `sections are closed`() {
        val server = assertIs<ObjectSchema>(properties["server"])
        assertIs<ObjectSchema.Additional.Closed>(server.additional())
        assertIs<IntegerSchema>(server.properties()["port"])
        assertIs<ObjectSchema.Additional.Closed>(assertIs<ObjectSchema>(schema.document().root()).additional())
    }

    @Test
    fun `list items are merged over every item`() {
        val merged = assertIs<ObjectSchema>(assertIs<ArraySchema>(properties["merged"]).items())
        assertEquals(setOf("a", "b"), merged.properties().keys)
        assertIs<ObjectSchema.Additional.Closed>(merged.additional())
        assertIs<AnySchema>(assertIs<ArraySchema>(properties["mixed"]).items())
        assertIs<AnySchema>(assertIs<ArraySchema>(properties["empty"]).items())
        assertIs<NumberSchema>(assertIs<ArraySchema>(properties["numbers"]).items())
        assertTrue(properties["merged"]!!.metadata().hasDefault())
    }

    @Test
    fun `the generation decides the ownership of the root key from the defaults given`() {
        val json = JsonFormat.fancyInstance()
        val ntConfig = NTConfig().also { it.registerFormat(json, SchemaReferenceStyle.rootKey("\$schema"), "json") }
        val notWriting = OwningSaveable().also { it.schema = null }
        val reserved = assertIs<ObjectSchema>(ntConfig.generateSchema(OwningSaveable::class.java, notWriting, json).document().root())
        assertEquals(setOf("\$schema"), reserved.extraNames())
        val owned = assertIs<ObjectSchema>(ntConfig.generateSchema(OwningSaveable::class.java, OwningSaveable(), json).document().root())
        assertTrue(owned.extraNames().isEmpty())
        assertTrue("\$schema" in owned.properties())
    }

    @Test
    fun `values with no JSON form are any, with no default, and never a failure`() {
        val schema = NTConfig().also { it.registerFormat(yaml, "yml") }.generateSchema(OpaqueSaveable::class.java, yaml)
        val properties = assertIs<ObjectSchema>(schema.document().root()).properties()
        for (key in listOf("mode", "date", "at", "ints", "map")) {
            assertIs<AnySchema>(properties[key], key)
            assertFalse(properties[key]!!.metadata().hasDefault(), key)
        }
        assertIs<AnySchema>(assertIs<ObjectSchema>(properties["section"]).properties()["mode"])
        assertFalse(properties["section"]!!.metadata().hasDefault())
        assertIs<AnySchema>(assertIs<ArraySchema>(properties["list"]).items())
        assertIs<NumberSchema>(properties["nan"])
        assertFalse(properties["nan"]!!.metadata().hasDefault())
    }

    @Test
    fun `arbitrary-precision numbers accept their text, and the saved files validate`(
        @TempDir dir: java.nio.file.Path,
    ) {
        for ((format, extension) in listOf(yaml to "yml", JsonFormat.fancyInstance() to "json", TomlFormat.instance() to "toml")) {
            val ntConfig = NTConfig().also { it.registerFormat(format, extension) }
            val file = dir.resolve("big.$extension")
            ntConfig.save(file, BigNumberSaveable()).close()
            val document = ntConfig.generateSchema(BigNumberSaveable::class.java, format).document()
            val read = FileConfig.builder(file, format).sync().build().also { it.load() }
            assertEquals(emptyList(), Validator.of(document).validate(schemaJsonValue(read)).anomalies(), extension)
            read.close()
        }
    }

    @Test
    fun `nested keys get their comments`() {
        val schema = NTConfig().also { it.registerFormat(yaml, "yml") }.generateSchema(BigNumberSaveable::class.java, yaml)
        val nested = assertIs<ObjectSchema>(assertIs<ObjectSchema>(schema.document().root()).properties()["nested"])
        assertEquals("A nested decimal", nested.properties()["dec"]!!.metadata().description().get())
    }
}
