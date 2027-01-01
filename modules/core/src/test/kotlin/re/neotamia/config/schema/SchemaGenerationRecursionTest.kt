package re.neotamia.config.schema

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.schemaDescribes
import re.neotamia.nightconfig.core.UnmodifiableConfig
import re.neotamia.nightconfig.core.file.FileConfig
import re.neotamia.nightconfig.yaml.YamlFormat
import re.neotamia.schema.AnySchema
import re.neotamia.schema.ArraySchema
import re.neotamia.schema.IntegerSchema
import re.neotamia.schema.ObjectSchema
import re.neotamia.schema.RefSchema
import re.neotamia.schema.StringSchema
import re.neotamia.schema.validate.Path
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Timeout(value = 10, unit = TimeUnit.SECONDS)
class SchemaGenerationRecursionTest {
    @TempDir
    lateinit var dir: java.nio.file.Path

    private val yaml: YamlFormat = YamlFormat.defaultInstance()

    private fun ntConfig(): NTConfig = NTConfig().also { it.registerFormat(yaml, "yml") }

    private fun root(schema: GeneratedSchema): ObjectSchema = assertIs<ObjectSchema>(schema.document().root())

    private fun node(
        value: String,
        next: SelfNode? = null,
        children: List<SelfNode> = emptyList(),
    ): SelfNode =
        SelfNode().also {
            it.value = value
            it.next = next
            it.children = children
        }

    /** Every key path of the file the save writes for [defaults], read back with night-config. */
    private fun savedKeyPaths(
        ntConfig: NTConfig,
        defaults: Any,
    ): List<Path> {
        val file = dir.resolve("saved-${System.nanoTime()}.yml")
        ntConfig.save(file, defaults).close()
        val read = FileConfig.of(file).also { it.load() }
        val paths = mutableListOf<Path>()

        fun walk(
            value: Any?,
            path: Path,
        ) {
            when (value) {
                is UnmodifiableConfig ->
                    for (entry in value.entrySet()) {
                        paths += path.key(entry.key)
                        walk(entry.getRawValue(), path.key(entry.key))
                    }
                is List<*> ->
                    value.forEachIndexed { index, item ->
                        paths += path.index(index)
                        walk(item, path.index(index))
                    }
            }
        }
        walk(read, Path.root())
        read.close()
        return paths
    }

    private fun <T : Any> assertCoversSavedKeys(
        ntConfig: NTConfig,
        type: Class<T>,
        defaults: T,
    ) {
        val document = ntConfig.generateSchema(type, defaults, yaml).document()
        for (path in savedKeyPaths(ntConfig, defaults)) assertTrue(schemaDescribes(document, path), "$path is not described")
    }

    @Test
    fun `self and mutually recursive models terminate`() {
        ntConfig().generateSchema(SelfNode::class.java, yaml)
        ntConfig().generateSchema(MutualA::class.java, yaml)
    }

    @Test
    fun `written levels are inlined with their own defaults, the others reference one definition`() {
        val schema = ntConfig().generateSchema(SelfNode::class.java, node("top", next = node("second")), yaml)
        val top = root(schema)
        assertEquals("top", top.properties()["value"]!!.metadata().defaultValue())

        val second = assertIs<ObjectSchema>(top.properties()["next"])
        assertEquals("second", second.properties()["value"]!!.metadata().defaultValue())
        val third = assertIs<RefSchema>(second.properties()["next"])
        assertTrue(third.metadata().hasDefault())
        assertNull(third.metadata().defaultValue())
        assertTrue(third.nullable())

        val items = assertIs<RefSchema>(assertIs<ArraySchema>(top.properties()["children"]).items())
        assertEquals(third.name(), items.name())

        assertEquals(listOf(third.name()), schema.document().definitions().keys.toList())
        val definition = assertIs<ObjectSchema>(schema.document().definitions()[third.name()])
        assertEquals("node", definition.properties()["value"]!!.metadata().defaultValue())
        assertEquals(third.name(), assertIs<RefSchema>(definition.properties()["next"]).name())
    }

    @Test
    fun `a written list of recursive items is the default of the key, its items one reference`() {
        val defaults = node("top", children = listOf(node("a"), node("b")))
        val schema = ntConfig().generateSchema(SelfNode::class.java, defaults, yaml)
        val children = assertIs<ArraySchema>(root(schema).properties()["children"])
        val written = children.metadata().defaultValue() as List<*>
        assertEquals(listOf("a", "b"), written.map { (it as Map<*, *>)["value"] })
        val item = assertIs<RefSchema>(children.items())
        val definition = assertIs<ObjectSchema>(schema.document().definitions()[item.name()])
        assertEquals("node", definition.properties()["value"]!!.metadata().defaultValue())
    }

    @Test
    fun `a mutually recursive pair references the definition of the class on the stack`() {
        val schema = ntConfig().generateSchema(MutualA::class.java, yaml)
        val b = assertIs<ObjectSchema>(root(schema).properties()["b"])
        val a = assertIs<RefSchema>(b.properties()["a"])
        val definition = assertIs<ObjectSchema>(schema.document().definitions()[a.name()])
        assertEquals("a", definition.properties()["name"]!!.metadata().defaultValue())
    }

    @Test
    fun `two resolved types of one generic class get two definitions`() {
        val schema = ntConfig().generateSchema(GenericNodesModel::class.java, yaml)
        val texts = assertIs<ObjectSchema>(root(schema).properties()["texts"])
        val numbers = assertIs<ObjectSchema>(root(schema).properties()["numbers"])
        assertIs<StringSchema>(texts.properties()["value"])
        assertIs<IntegerSchema>(numbers.properties()["value"])
        val textNext = assertIs<RefSchema>(texts.properties()["next"]).name()
        val numberNext = assertIs<RefSchema>(numbers.properties()["next"]).name()
        assertEquals("Node_String", textNext)
        assertEquals("Node_Integer", numberNext)
        val definitions = schema.document().definitions()
        assertIs<StringSchema>(assertIs<ObjectSchema>(definitions[textNext]).properties()["value"])
        assertIs<IntegerSchema>(assertIs<ObjectSchema>(definitions[numberNext]).properties()["value"])
    }

    @Test
    fun `growing type arguments terminate on the definition of the class, unresolved, with a warning`() {
        val schema = ntConfig().generateSchema(GrowingModel::class.java, yaml)
        val rootNode = assertIs<ObjectSchema>(root(schema).properties()["root"])
        val inner = assertIs<RefSchema>(rootNode.properties()["inner"])
        assertEquals("GrowingNode", inner.name())
        val definition = assertIs<ObjectSchema>(schema.document().definitions()["GrowingNode"])
        assertIs<AnySchema>(definition.properties()["value"])
        assertEquals("GrowingNode", assertIs<RefSchema>(definition.properties()["inner"]).name())
        val warning = schema.warnings().first { it.path() == Path.of("root", "inner") }
        assertEquals(SchemaWarning.Reason.UNRESOLVED_TYPE, warning.reason())
    }

    @Test
    fun `the schema covers every saved key of the recursive models`() {
        val ntConfig = ntConfig()
        assertCoversSavedKeys(ntConfig, SelfNode::class.java, node("top", next = node("second"), children = listOf(node("a"))))
        assertCoversSavedKeys(ntConfig, MutualA::class.java, MutualA())
        assertCoversSavedKeys(ntConfig, GenericNodesModel::class.java, GenericNodesModel())
        assertCoversSavedKeys(ntConfig, GrowingModel::class.java, GrowingModel())
        assertCoversSavedKeys(ntConfig, SameNameModel::class.java, SameNameModel())
    }

    @Test
    fun `two recursive classes with one simple name get distinct, stable definition names`() {
        fun names(): Pair<String, String> {
            val properties = root(ntConfig().generateSchema(SameNameModel::class.java, yaml)).properties()
            val first = assertIs<RefSchema>(assertIs<ObjectSchema>(properties["first"]).properties()["sub"]).name()
            val second = assertIs<RefSchema>(assertIs<ObjectSchema>(properties["second"]).properties()["sub"]).name()
            return first to second
        }
        val (first, second) = names()
        assertNotEquals(first, second)
        assertEquals(first to second, names())
        val definitions = ntConfig().generateSchema(SameNameModel::class.java, yaml).document().definitions()
        assertTrue("leaf" in assertIs<ObjectSchema>(definitions[first]).properties())
        assertTrue("size" in assertIs<ObjectSchema>(definitions[second]).properties())
    }
}
