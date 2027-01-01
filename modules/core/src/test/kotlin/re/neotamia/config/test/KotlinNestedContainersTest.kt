package re.neotamia.config.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigWarning
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationHelpers
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.migration.step.ConfigMigrationStep
import re.neotamia.nightconfig.core.Config
import re.neotamia.nightconfig.core.UnmodifiableConfig
import re.neotamia.nightconfig.core.file.FileConfig
import re.neotamia.nightconfig.core.serde.NamingStrategy
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf.SkipSerIf
import re.neotamia.nightconfig.yaml.YamlFormat
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Kotlin compiles `List<List<Item>>` to `List<? extends List<Item>>` and `Map<String, List<Item>>`
 * to `Map<String, ? extends List<Item>>`: the wildcards are unwrapped wherever a declared type is
 * walked.
 */
class KotlinNestedContainersTest {
    @TempDir
    lateinit var tempDir: Path

    class Item {
        var itemName: String = "item"
    }

    class Inventory {
        @ConfigVersion(defaultVersion = "2")
        var configVersion: Int = 2

        var gridRows: List<List<Item>> = listOf(listOf(Item()))
        var namedLists: Map<String, List<Item>> = mapOf("mainBag" to listOf(Item()))
    }

    /** The serializer writes any Iterable as a list; night-config cannot read one back, so only renameKeys uses it. */
    class Bag {
        var itemBag: Iterable<Item> = setOf(Item())
    }

    class EmptyInventory {
        var gridRows: List<List<Item>> = emptyList()

        @SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
        var namedLists: Map<String, List<Item>> = emptyMap()
    }

    private val warnings = mutableListOf<NTConfigWarning>()

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerFormat(YamlFormat.defaultInstance(), "yml")
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        ntConfig.setWarningHandler { warnings.add(it) }
        return ntConfig
    }

    private fun toPlain(value: Any?): Any? = when (value) {
        is UnmodifiableConfig -> value.valueMap().mapValues { (_, item) -> toPlain(item) }
        is List<*> -> value.map { toPlain(it) }
        else -> value
    }

    private fun section(vararg entries: Pair<String, Any>): Config {
        val config = Config.inMemory()
        for ((key, value) in entries) config.set<Any>(listOf(key), value)
        return config
    }

    @Test
    fun `renameKeys walks nested lists, maps of lists and iterables`() {
        val config = section(
            "gridRows" to listOf(listOf(section("itemName" to "a"))),
            "namedLists" to section("mainBag" to listOf(section("itemName" to "b"))),
        )
        val bag = section("itemBag" to listOf(section("itemName" to "c")))

        val renamed = ConfigMigrationHelpers.renameKeys(config, Inventory::class.java, NamingStrategy.IDENTITY, NamingStrategy.KEBAB_CASE)
        val bagRenamed = ConfigMigrationHelpers.renameKeys(bag, Bag::class.java, NamingStrategy.IDENTITY, NamingStrategy.KEBAB_CASE)

        assertEquals(4, renamed)
        assertEquals(2, bagRenamed)
        assertEquals(
            mapOf(
                "grid-rows" to listOf(listOf(mapOf("item-name" to "a"))),
                "named-lists" to mapOf("mainBag" to listOf(mapOf("item-name" to "b"))),
            ),
            toPlain(config),
        )
        assertEquals(mapOf("item-bag" to listOf(mapOf("item-name" to "c"))), toPlain(bag))
    }

    @Test
    fun `a nested Kotlin model migrated with renameKeys has no unknown key`() {
        val ntConfig = newNtConfig()
        ntConfig.registerMigrationSteps(
            Inventory::class.java,
            ConfigMigrationStep("1", "2", { config ->
                ConfigMigrationHelpers.renameKeys(config, Inventory::class.java, NamingStrategy.IDENTITY, NamingStrategy.KEBAB_CASE)
            }, "identity to kebab-case"),
        )
        val path = tempDir.resolve("inventory.yml")
        Files.writeString(
            path,
            """
            configVersion: 1
            gridRows:
              - - itemName: a
            namedLists:
              mainBag:
                - itemName: b
            """.trimIndent() + "\n",
        )

        val result = ntConfig.migrateAndLoad(path, Inventory::class.java, Inventory())

        assertTrue(warnings.isEmpty(), warnings.toString())
        assertEquals("a", result.config().gridRows[0][0].itemName)
        assertEquals("b", result.config().namedLists.getValue("mainBag")[0].itemName)
        val written = FileConfig.builder(path).sync().build().use { file ->
            file.load()
            toPlain(file)
        }
        assertEquals(
            mapOf(
                "config-version" to 2,
                "grid-rows" to listOf(listOf(mapOf("item-name" to "a"))),
                "named-lists" to mapOf("mainBag" to listOf(mapOf("item-name" to "b"))),
            ),
            written,
        )
    }

    @Test
    fun `the declared shape of nested Kotlin containers checks their elements`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("empty.yml")
        Files.writeString(
            path,
            """
            grid-rows:
              - - item-name: a
                  item-nmae: typo
            named-lists:
              mainBag:
                - item-name: b
                  item-nmae: typo
            """.trimIndent() + "\n",
        )

        // A save renders the empty model: the keys of the file are checked against the declared types.
        ntConfig.save(path, EmptyInventory()).close()

        assertEquals(listOf(listOf("$['grid-rows'][0][0]['item-nmae']", "$['named-lists'].mainBag[0]['item-nmae']")), warnings.map { it.unknownKeys() })
    }
}
