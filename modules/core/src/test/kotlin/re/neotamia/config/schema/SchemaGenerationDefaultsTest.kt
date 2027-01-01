package re.neotamia.config.schema

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigException
import re.neotamia.config.saveable.SaveableCommented
import re.neotamia.nightconfig.core.CommentedConfig
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig
import re.neotamia.nightconfig.yaml.YamlFormat
import re.neotamia.schema.AnySchema
import re.neotamia.schema.ArraySchema
import re.neotamia.schema.MapSchema
import re.neotamia.schema.ObjectSchema
import re.neotamia.schema.Schema
import re.neotamia.schema.StringSchema
import re.neotamia.schema.validate.Path
import re.neotamia.schema.validate.Validator
import java.time.Instant
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** A Saveable root: not supported by the generation before phase 7 of spec 001. */
class SaveableRoot : SaveableCommented {
    var name: String = "saveable"

    override fun save(config: CommentedConfig) {
        config.set<String>("name", name)
    }

    override fun load(config: UnmodifiableCommentedConfig) {
        name = config.getOrElse("name", "saveable")
    }
}

class SchemaGenerationDefaultsTest {
    private val yaml: YamlFormat = YamlFormat.defaultInstance()

    private fun ntConfig(): NTConfig =
        NTConfig().also { config ->
            config.registerFormat(yaml, "yml")
            adaptersOfAdaptedModel().forEach { config.registerTypeAdapter(it) }
        }

    private fun generate(type: Class<*>): GeneratedSchema = ntConfig().generateSchema(type, yaml)

    private fun properties(schema: GeneratedSchema): Map<String, Schema> = assertIs<ObjectSchema>(schema.document().root()).properties()

    private fun warningsAt(
        schema: GeneratedSchema,
        vararg path: Any,
    ): List<SchemaWarning> = schema.warnings().filter { it.path() == Path.of(*path) }

    private fun assertRefused(
        schema: GeneratedSchema,
        key: String,
        value: String,
    ) {
        assertFalse(properties(schema)[key]!!.metadata().hasDefault(), "$key keeps no default")
        val warning = warningsAt(schema, key).single()
        assertEquals(SchemaWarning.Reason.DEFAULT_REFUSED, warning.reason())
        assertTrue(warning.message().contains(value), warning.message())
        assertTrue(warning.message().contains(Path.of(key).toString()), warning.message())
    }

    @Test
    fun `a default its own shape refuses is left out, with a DEFAULT_REFUSED warning`() {
        val schema = generate(RefusedDefaultsModel::class.java)
        assertRefused(schema, "instant", Instant.MAX.toString())
        assertRefused(schema, "date", LocalDate.MAX.toString())
        assertRefused(schema, "instants", Instant.MAX.toString())
        assertEquals(3, schema.warnings().size, schema.warnings().toString())
    }

    @Test
    fun `duplicate sections in a set refuse the default of the set`() {
        val schema = generate(UniqueItemsModel::class.java)
        assertTrue(assertIs<ArraySchema>(properties(schema)["items"]).unique())
        assertFalse(properties(schema)["items"]!!.metadata().hasDefault())
        assertEquals(SchemaWarning.Reason.DEFAULT_REFUSED, warningsAt(schema, "items").single().reason())
    }

    @Test
    fun `null items and values of an element type not declared non-null make the element nullable`() {
        val schema = generate(NullItemsModel::class.java)
        val names = assertIs<ArraySchema>(properties(schema)["names"])
        assertTrue(assertIs<StringSchema>(names.items()).nullable())
        assertEquals(listOf("a", null), names.metadata().defaultValue())
        val values = assertIs<MapSchema>(properties(schema)["values"])
        assertTrue(assertIs<StringSchema>(values.values()).nullable())
        assertEquals(mapOf("a" to null), values.metadata().defaultValue())
        assertTrue(schema.warnings().isEmpty(), schema.warnings().toString())
    }

    @Test
    fun `a null item of an element type declared non-null refuses the default`() {
        val schema = generate(NonNullItemsModel::class.java)
        val items = assertIs<ArraySchema>(properties(schema)["items"])
        assertFalse(items.items().nullable())
        assertFalse(items.metadata().hasDefault())
        assertEquals(SchemaWarning.Reason.DEFAULT_REFUSED, warningsAt(schema, "items").single().reason())
    }

    @Test
    fun `a subclass instance in a concrete declared class is any, with a RUNTIME_SUBTYPE warning`() {
        val schema = generate(RuntimeSubtypeModel::class.java)
        assertIs<AnySchema>(properties(schema)["shape"])
        val shape = warningsAt(schema, "shape").single()
        assertEquals(SchemaWarning.Reason.RUNTIME_SUBTYPE, shape.reason())
        assertTrue(shape.message().contains(PolyBase::class.java.name) && shape.message().contains(PolySub::class.java.name), shape.message())
        assertIs<AnySchema>(assertIs<ArraySchema>(properties(schema)["shapes"]).items())
        assertEquals(SchemaWarning.Reason.RUNTIME_SUBTYPE, warningsAt(schema, "shapes").single().reason())
        assertIs<ObjectSchema>(properties(schema)["plain"])
        assertEquals(2, schema.warnings().size, schema.warnings().toString())
    }

    @Test
    fun `a fresh instance that cannot be rendered gives no defaults, with a warning`() {
        val schema = generate(BadFreshModel::class.java)
        val child = assertIs<ObjectSchema>(properties(schema)["child"])
        assertFalse(child.properties()["map"]!!.metadata().hasDefault())
        assertEquals(SchemaWarning.Reason.DEFAULT_REFUSED, warningsAt(schema, "child").single().reason())
    }

    @Test
    fun `a Saveable root is refused with an explicit message until its inference exists`() {
        val error = assertThrows<NTConfigException> { generate(SaveableRoot::class.java) }
        assertTrue(error.message!!.contains("not supported by the schema generation yet"), error.message)
    }

    @Test
    fun `a recursive model whose written children differ from a fresh instance generates`() {
        for (type in listOf(Menu::class.java, MenuHolder::class.java)) {
            val schema = generate(type)
            assertTrue(schema.warnings().isEmpty(), "$type: ${schema.warnings()}")
        }
        val sub = assertIs<MapSchema>(properties(generate(Menu::class.java))["sub"])
        assertEquals(mapOf("first" to mapOf("title" to "menu", "icon" to null, "sub" to emptyMap<String, Any>())), sub.metadata().defaultValue())
    }

    @Test
    fun `a default refused inside a recursive definition is left out, with a warning`() {
        val schema = generate(TimedMenu::class.java)
        assertFalse(properties(schema)["sub"]!!.metadata().hasDefault())
        assertEquals(SchemaWarning.Reason.DEFAULT_REFUSED, warningsAt(schema, "sub").single().reason())
        assertTrue(warningsAt(schema, "sub").single().message().contains("may be refused at load"), schema.warnings().toString())
    }

    @Test
    fun `a written null in a field of an item section makes that key nullable`() {
        val schema = generate(ServersModel::class.java)
        val servers = assertIs<ArraySchema>(properties(schema)["servers"])
        val item = assertIs<ObjectSchema>(servers.items())
        assertTrue(item.properties()["alias"]!!.nullable())
        assertEquals(listOf(mapOf("alias" to null)), servers.metadata().defaultValue())
        assertTrue(schema.warnings().isEmpty(), schema.warnings().toString())
    }

    @Test
    fun `a NonNull on a type argument that is not the element does not refuse a null item`() {
        val schema = generate(RegistryModel::class.java)
        val names = assertIs<ArraySchema>(properties(schema)["names"])
        assertTrue(assertIs<StringSchema>(names.items()).nullable())
        assertEquals(listOf("a", null), names.metadata().defaultValue())
    }

    @Test
    fun `fresh instances that differ at each construction are rendered once per generation`() {
        repeat(2) {
            val skip = generate(SkipFlipHolder::class.java)
            assertTrue(skip.warnings().all { it.reason() == SchemaWarning.Reason.DEFAULT_REFUSED && it.path() == Path.of("items", "b") }, skip.warnings().toString())
            for (type in listOf(SkipFlopHolder::class.java, NullFlipHolder::class.java, SubtypeFlipHolder::class.java)) {
                val schema = generate(type)
                assertTrue(schema.warnings().none { it.reason() == SchemaWarning.Reason.DEFAULT_REFUSED }, "$type: ${schema.warnings()}")
            }
        }
    }

    @Test
    fun `written nulls of fresh renders and of items inside children are accepted`() {
        for (type in listOf(MenusHolder::class.java, OptionalMenuHolder::class.java, TaggedParent::class.java)) {
            val schema = generate(type)
            assertTrue(schema.warnings().isEmpty(), "$type: ${schema.warnings()}")
        }
        val children = assertIs<ArraySchema>(properties(generate(TaggedParent::class.java))["children"])
        assertEquals(listOf(mapOf("tags" to listOf(null))), children.metadata().defaultValue())
    }

    @Test
    fun `written nulls are recorded at every container depth`() {
        val schema = generate(GridMenu::class.java)
        assertTrue(schema.warnings().isEmpty(), schema.warnings().toString())
        assertTrue(properties(schema)["sub"]!!.metadata().hasDefault())
        val rendered = mapOf("grid" to emptyList<Any>(), "named" to emptyMap<String, Any>(), "sub" to properties(schema)["sub"]!!.metadata().defaultValue())
        assertEquals(emptyList(), Validator.of(schema.document()).validate(rendered).anomalies())
    }

    @Test
    fun `a null written at a generic root makes the same key of a nested level nullable`() {
        val root =
            Tagged<String>().also {
                it.label = null
                it.next = Tagged<String>().also { next -> next.label = "x" }
            }
        @Suppress("UNCHECKED_CAST")
        val schema = ntConfig().generateSchema(Tagged::class.java as Class<Tagged<String>>, root, yaml)
        val next = assertIs<ObjectSchema>(properties(schema)["next"])
        assertTrue(next.properties()["label"]!!.nullable())
    }
}
