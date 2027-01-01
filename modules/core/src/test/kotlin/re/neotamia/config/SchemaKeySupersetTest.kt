package re.neotamia.config

import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.schema.AdaptedModel
import re.neotamia.config.schema.AddressModel
import re.neotamia.config.schema.CharModel
import re.neotamia.config.schema.ContainersModel
import re.neotamia.config.schema.DerivedModel
import re.neotamia.config.schema.ExampleModel
import re.neotamia.config.schema.GenericNodesModel
import re.neotamia.config.schema.GenericRoot
import re.neotamia.config.schema.GrowingModel
import re.neotamia.config.schema.HolderModel
import re.neotamia.config.schema.MetadataModel
import re.neotamia.config.schema.MutualA
import re.neotamia.config.schema.NonFiniteModel
import re.neotamia.config.schema.NonTextMapModel
import re.neotamia.config.schema.PermissiveModel
import re.neotamia.config.schema.PlainModel
import re.neotamia.config.schema.RefusedAddressListModel
import re.neotamia.config.schema.RefusedAddressModel
import re.neotamia.config.schema.RenamedModel
import re.neotamia.config.schema.ResourceLocationTypeAdapter
import re.neotamia.config.schema.SameNameModel
import re.neotamia.config.schema.ScalarModel
import re.neotamia.config.schema.SectionsModel
import re.neotamia.config.schema.SelfNode
import re.neotamia.config.schema.SemanticVersionedModel
import re.neotamia.config.schema.SkipModel
import re.neotamia.config.schema.TextFormatsModel
import re.neotamia.config.schema.UnmappedModel
import re.neotamia.config.schema.VersionedModel
import re.neotamia.config.schema.adaptersOfAdaptedModel
import re.neotamia.config.schema.allRootModels
import re.neotamia.config.schema.BadFreshModel
import re.neotamia.config.schema.GridMenu
import re.neotamia.config.schema.Menu
import re.neotamia.config.schema.OptionalMenuHolder
import re.neotamia.config.schema.TaggedParent
import re.neotamia.config.schema.MenuHolder
import re.neotamia.config.schema.RegistryModel
import re.neotamia.config.schema.ServersModel
import re.neotamia.config.schema.NonNullItemsModel
import re.neotamia.config.schema.NullItemsModel
import re.neotamia.nightconfig.core.Config
import re.neotamia.nightconfig.core.ConfigFormat
import re.neotamia.nightconfig.core.UnmodifiableConfig
import re.neotamia.nightconfig.core.file.FileConfig
import re.neotamia.nightconfig.core.io.ParsingException
import re.neotamia.nightconfig.core.serde.NamingStrategy
import re.neotamia.nightconfig.json.JsonFormat
import re.neotamia.nightconfig.toml.TomlFormat
import re.neotamia.nightconfig.yaml.YamlFormat
import re.neotamia.schema.SchemaDocument
import re.neotamia.schema.Schemas
import re.neotamia.schema.validate.Path
import kotlin.test.Test
import kotlin.test.assertTrue

class SchemaKeySupersetTest {
    @TempDir
    lateinit var dir: java.nio.file.Path

    companion object {
        private val yaml = YamlFormat.defaultInstance()
        private val json = JsonFormat.fancyInstance()
        private val toml = TomlFormat.instance()

        /** Every root test model, with a default instance. */
        private fun models(): List<Any> = allRootModels()

        /** The render keeps a Character, which the JSON and TOML writers refuse. */
        private val charModels = setOf<Class<*>>(CharModel::class.java)

        /** The models whose render holds a null: TomlFormat.supportsType(null) is false. */
        private val nullModels =
            setOf<Class<*>>(
                SectionsModel::class.java, GenericRoot::class.java, SelfNode::class.java, MutualA::class.java, GenericNodesModel::class.java,
                GrowingModel::class.java, SameNameModel::class.java, MetadataModel::class.java, NullItemsModel::class.java,
                BadFreshModel::class.java, NonNullItemsModel::class.java, Menu::class.java, MenuHolder::class.java, ServersModel::class.java,
                RegistryModel::class.java, OptionalMenuHolder::class.java, TaggedParent::class.java, GridMenu::class.java,
            )

        /** The JSON writer writes NaN and infinities as bare words, which its parser refuses. */
        private val nonFiniteModels = setOf<Class<*>>(NonFiniteModel::class.java)

        private fun excluded(
            format: ConfigFormat<*>,
            model: Any,
        ): Boolean =
            when (format) {
                json -> model.javaClass in charModels
                toml -> model.javaClass in charModels || model.javaClass in nullModels
                else -> false
            }

        private val strategies =
            mapOf("kebab" to NamingStrategy.KEBAB_CASE, "snake" to NamingStrategy.SNAKE_CASE, "identity" to NamingStrategy.IDENTITY)

        private fun extension(format: ConfigFormat<*>): String =
            when (format) {
                json -> "json"
                toml -> "toml"
                else -> "yml"
            }

    }

    private fun ntConfig(
        format: ConfigFormat<*>,
        strategy: NamingStrategy,
    ): NTConfig =
        NTConfig().also {
            it.registerFormat(format, extension(format))
            @Suppress("UNCHECKED_CAST")
            it.setNamingStrategy(format.javaClass as Class<out ConfigFormat<*>>, strategy)
            adaptersOfAdaptedModel().forEach { adapter -> it.registerTypeAdapter(adapter) }
            it.registerTypeAdapter(ResourceLocationTypeAdapter())
        }

    /** Every key path of a tree: the keys of its sections and the indexes of its lists. */
    private fun keyPaths(tree: UnmodifiableConfig): List<Path> {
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
        walk(tree, Path.root())
        return paths
    }

    @TestFactory
    fun `every saved key is described, in every format and naming strategy`(): List<DynamicTest> =
        listOf(yaml, json, toml).flatMap { format ->
            strategies.flatMap { (name, strategy) ->
                models().map { model ->
                    DynamicTest.dynamicTest("${extension(format)} $name ${model.javaClass.simpleName}") {
                        checkSavedKeys(format, strategy, model)
                    }
                }
            }
        }

    private fun checkSavedKeys(
        format: ConfigFormat<*>,
        strategy: NamingStrategy,
        model: Any,
    ) {
        val ntConfig = ntConfig(format, strategy)
        val file = dir.resolve(model.javaClass.simpleName + "." + extension(format))
        if (excluded(format, model)) {
            // What that save does today: the writer of the format refuses the rendered value.
            assertThrows<NTConfigException> { ntConfig.save(file, model).close() }
            return
        }
        @Suppress("UNCHECKED_CAST")
        val document = ntConfig.generateSchema(model.javaClass as Class<Any>, model, format).document()
        ntConfig.save(file, model).close()
        if (format == json && model.javaClass in nonFiniteModels) {
            // What that save does today: it writes NaN, which the JSON parser then refuses.
            assertThrows<ParsingException> { FileConfig.of(file, format).use { it.load() } }
            return
        }
        val read = FileConfig.of(file, format).also { it.load() }
        try {
            for (path in keyPaths(read)) assertTrue(SchemaShapes.describes(document, path), "$path is not described")
        } finally {
            read.close()
        }
    }

    @Test
    fun `the invariant check names the key a document misses`() {
        val document =
            SchemaDocument.of(
                Schemas
                    .`object`()
                    .property("kept", Schemas.integer())
                    .property("section", Schemas.`object`().property("inner", Schemas.integer()).closed())
                    .closed()
                    .build(),
            )
        val rendered = Config.inMemory()
        rendered.set<Any>("kept", 1)
        val section = Config.inMemory()
        section.set<Any>("inner", 2)
        section.set<Any>("missing", 3)
        rendered.set<Any>("section", section)

        val error = assertThrows<NTConfigException> { SchemaGenerator.checkDescribes(document, rendered) }
        assertTrue(error.message!!.contains("$.section.missing"), error.message)

        section.remove<Any>("missing")
        SchemaGenerator.checkDescribes(document, rendered)
    }
}
