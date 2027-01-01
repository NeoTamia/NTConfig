package re.neotamia.config

import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.validation.AdaptedModel
import re.neotamia.config.validation.AssertedModel
import re.neotamia.config.validation.BadDefaultModel
import re.neotamia.config.validation.BaseModel
import re.neotamia.config.validation.CurrentV2
import re.neotamia.config.validation.Entry
import re.neotamia.config.validation.InheritedModel
import re.neotamia.config.validation.ItemWithoutDefault
import re.neotamia.config.validation.LegacyV1
import re.neotamia.config.validation.NullableModel
import re.neotamia.config.validation.Root
import re.neotamia.config.validation.SaveableRoot
import re.neotamia.config.validation.SchemaOwnerModel
import re.neotamia.config.validation.Server
import re.neotamia.config.validation.TokenAdapter
import re.neotamia.nightconfig.core.Config
import re.neotamia.nightconfig.core.serde.NamingStrategy
import re.neotamia.nightconfig.core.serde.annotations.SerdeKey
import re.neotamia.nightconfig.yaml.YamlFormat
import re.neotamia.schema.validate.Path
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import java.nio.file.Path as FilePath

/** The walk of a read tree along the declared types of the model (research R7 of spec 002). */
class ModelValueWalkerTest {
    @TempDir
    lateinit var tempDir: FilePath

    private val yaml = YamlFormat.defaultInstance()

    private fun parse(text: String): Config = yaml.createParser().parse(text)

    private fun walk(
        model: Class<*>,
        text: String,
        strategy: NamingStrategy = NamingStrategy.KEBAB_CASE,
    ): List<ModelValueWalker.Visit> = ModelValueWalker(strategy) { false }.walk(model, parse(text))

    private fun List<ModelValueWalker.Visit>.at(path: String): ModelValueWalker.Visit = single { it.path().toString() == path }

    private fun List<ModelValueWalker.Visit>.paths(): List<String> = map { it.path().toString() }

    private fun resource(name: String): String = javaClass.getResource("/validation/$name")!!.readText()

    @Test
    fun aFieldOfAListItemIsVisitedWithItsIndexFieldAndType() {
        val visits = walk(Root::class.java, resource("valid.yml"))

        val port = visits.at("$.servers[2].port")
        assertEquals(Server::class.java.getDeclaredField("port"), port.field())
        assertEquals<Any?>(Int::class.javaPrimitiveType, port.type())
        assertEquals(25567, port.value())
        val item = visits.at("$.servers[2]")
        assertNull(item.field())
        assertEquals<Any?>(Server::class.java, item.type())
    }

    @Test
    fun aMapValueIsVisitedWithTheValueType() {
        val visits = walk(Root::class.java, resource("valid.yml"))

        val value = visits.at("$.names.a")
        assertNull(value.field())
        assertEquals<Any?>(String::class.java, value.type())
        assertEquals("alpha", value.value())
    }

    @Test
    fun theVersionKeyIsVisited() {
        val visits = walk(Root::class.java, resource("valid.yml"))

        assertEquals(Root::class.java.getDeclaredField("version"), visits.at("$.version").field())
    }

    @Test
    fun theFieldsOfASuperclassComeAfterThoseOfTheClass() {
        val visits = walk(InheritedModel::class.java, "host: a\nport: 1\n")

        assertEquals(listOf("$.port", "$.host"), visits.paths())
        assertEquals(BaseModel::class.java.getDeclaredField("host"), visits.at("$.host").field())
    }

    @Test
    fun anAbsentKeyIsNotVisited() {
        val visits = walk(Root::class.java, "port: 1\n")

        assertEquals(listOf("$.port"), visits.paths())
    }

    @Test
    fun aNullValueIsVisited() {
        val visits = walk(NullableModel::class.java, resource("explicit-null.yml"))

        assertTrue("$.port" in visits.paths())
    }

    @Test
    fun keysFollowTheNamingStrategyOfTheFormat() {
        val ntConfig = NTConfig()
        ntConfig.setNamingStrategy(NamingStrategy.IDENTITY)
        ntConfig.setNamingStrategy(YamlFormat::class.java, NamingStrategy.KEBAB_CASE)
        val strategy = ntConfig.getNamingStrategy(yaml)

        val kebab = ModelValueWalker(strategy) { false }.walk(CurrentV2::class.java, parse("server-name: a\nserverName: b\n"))
        val identity = walk(CurrentV2::class.java, "server-name: a\nserverName: b\n", NamingStrategy.IDENTITY)

        assertEquals(listOf("$['server-name']"), kebab.paths())
        assertEquals(listOf("$.serverName"), identity.paths())
    }

    @Test
    fun aRecordIsWalkedByItsComponents() {
        val visits = walk(ItemWithoutDefault::class.java, "entries:\n  - host: a\n    port: 1\n")

        assertEquals(listOf("$.entries", "$.entries[0]", "$.entries[0].host", "$.entries[0].port"), visits.paths())
        assertEquals(Entry::class.java.getDeclaredField("host"), visits.at("$.entries[0].host").field())
    }

    @Test
    fun anAdaptedValueIsNotWalkedInto() {
        val adapted = ModelValueWalker(NamingStrategy.KEBAB_CASE) { it == Server::class.java }

        val visits = adapted.walk(Root::class.java, parse("servers:\n  - host: a\n    port: 1\n"))

        assertEquals(listOf("$.servers", "$.servers[0]"), visits.paths())
    }

    @Test
    fun aValueOfAnotherShapeIsNotWalkedInto() {
        val visits = walk(Root::class.java, "servers: text\nnames: 3\n")

        assertEquals(listOf("$.servers", "$.names"), visits.paths())
        assertFalse(visits.isEmpty())
    }

    @Test
    fun everyPathOfTheRenderedDefaultsIsDescribedByTheSchema() {
        val ntConfig = NTConfig()
        ntConfig.registerFormat(yaml, "yml")
        ntConfig.registerTypeAdapter(TokenAdapter())
        val models: List<Any> =
            listOf(
                Root(),
                NullableModel(),
                AdaptedModel(),
                AssertedModel(),
                BadDefaultModel(),
                SaveableRoot(),
                LegacyV1(),
                CurrentV2(),
                InheritedModel(),
                SchemaOwnerModel(),
                ItemWithoutDefault(),
            )
        for (model in models) {
            val file = tempDir.resolve(model.javaClass.simpleName + ".yml")
            ntConfig.save(file, model).close()
            val tree = parse(Files.readString(file))
            val schema = ntConfig.generateSchema(model.javaClass, yaml).document()
            val visits = ModelValueWalker(ntConfig.getNamingStrategy(yaml), ntConfig::hasTypeAdapter).walk(model.javaClass, tree)

            assertTrue(visits.isNotEmpty(), "nothing visited for ${model.javaClass.simpleName}")
            for (visit in visits) {
                assertTrue(schemaDescribes(schema, visit.path()), "${model.javaClass.simpleName}: ${visit.path()} is not described")
            }
        }
    }

    /** A generic class that holds itself under other type arguments. */
    class Node<T> {
        var value: T? = null
        var child: Node<List<T>>? = null
    }

    class NodeHolder {
        var node: Node<String> = Node()
    }

    @Test
    fun aClassMetAgainUnderOtherArgumentsIsWalkedWithItsVariablesUnresolved() {
        val visits = walk(NodeHolder::class.java, "node:\n  value: a\n  child:\n    value:\n      - b\n")

        assertEquals<Any?>(String::class.java, visits.at("$.node.value").type())
        assertTrue(visits.at("$.node.child.value").type() is java.lang.reflect.TypeVariable<*>)
        assertEquals(listOf("$.node", "$.node.value", "$.node.child", "$.node.child.value"), visits.paths())
    }

    open class PortBase {
        var port: Int = 1
    }

    /** Declares the key `port` of its superclass again, under another field. */
    class PortShadow : PortBase() {
        @SerdeKey("port")
        var own: Int = 2
    }

    @Test
    fun aKeyDeclaredByAClassAndItsSuperclassIsVisitedOnceWithTheFieldOfTheClass() {
        val visits = walk(PortShadow::class.java, "port: 3\n")

        assertEquals(PortShadow::class.java.getDeclaredField("own"), visits.single().field())
    }

    class Tagged {
        var tags: Set<String> = setOf("a")
    }

    @Test
    fun theItemsOfASetTheTreeHoldsAreVisited() {
        // A parser gives a list; a tree changed in memory (a migration step) may hold any collection.
        val tree = Config.inMemory()
        tree.set<Any>("tags", linkedSetOf("a", "b"))

        val visits = ModelValueWalker(NamingStrategy.KEBAB_CASE) { false }.walk(Tagged::class.java, tree)

        assertEquals(listOf("$.tags", "$.tags[0]", "$.tags[1]"), visits.paths())
        assertEquals("b", visits.at("$.tags[1]").value())
    }

    @Test
    fun theRootIsNotVisited() {
        val visits = walk(Root::class.java, "")

        assertTrue(visits.none { it.path() == Path.root() })
    }
}
