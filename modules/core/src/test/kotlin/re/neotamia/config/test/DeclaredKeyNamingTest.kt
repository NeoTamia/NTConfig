package re.neotamia.config.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.nightconfig.core.UnmodifiableConfig
import re.neotamia.nightconfig.core.file.FileConfig
import re.neotamia.nightconfig.core.serde.NamingStrategy
import re.neotamia.nightconfig.core.serde.annotations.SerdeComment
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf.SkipSerIf
import re.neotamia.nightconfig.core.serde.annotations.SerdeWords
import re.neotamia.nightconfig.json.JsonFormat
import re.neotamia.nightconfig.toml.TomlFormat
import re.neotamia.nightconfig.yaml.YamlFormat
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The declared keys follow the strategy of the format: the words of `@SerdeWords`, the field name of a
 * blank `@SerdeConfig` key and the acronyms of a name are keys the detection must know, under every
 * strategy.
 */
class DeclaredKeyNamingTest {
    @TempDir
    lateinit var tempDir: Path

    class Settings {
        var name: String = "n"

        @SerdeWords("max", "hp", "value")
        var maxHPValue: Int = 5

        @SerdeConfig(comments = [SerdeComment("blank key")])
        var serverName: String = "main"

        var userIDs: List<Int> = listOf(1)

        @SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
        var extraTags: List<String> = emptyList()
    }

    private val reports = mutableListOf<List<String>>()

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerFormat(YamlFormat.defaultInstance(), "yml")
        ntConfig.registerFormat(JsonFormat.fancyInstance(), "json")
        ntConfig.registerFormat(TomlFormat.instance(), "toml")
        ntConfig.setNamingStrategy(JsonFormat::class.java, NamingStrategy.CAMEL_CASE)
        ntConfig.setNamingStrategy(TomlFormat::class.java, NamingStrategy.SNAKE_CASE)
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        ntConfig.setWarningHandler { if (it.removing()) reports.add(it.unknownKeys()) }
        return ntConfig
    }

    private fun readTree(path: Path): Map<String, Any?> = FileConfig.builder(path).sync().build().use { file ->
        file.load()
        toMap(file)
    }

    private fun toMap(config: UnmodifiableConfig): Map<String, Any?> =
        config.valueMap().mapValues { (_, value) -> if (value is UnmodifiableConfig) toMap(value) else value }

    private fun backups(): Int =
        if (tempDir.resolve("backups").exists()) tempDir.resolve("backups").listDirectoryEntries().size else 0

    @Test
    fun `the declared keys follow the strategy of each format`() {
        val ntConfig = newNtConfig()
        val yaml = tempDir.resolve("keys.yml")
        val json = tempDir.resolve("keys.json")
        val toml = tempDir.resolve("keys.toml")

        for (path in listOf(yaml, json, toml)) {
            ntConfig.save(path, Settings()).close()
            val loaded = ntConfig.load(path, Settings::class.java)
            assertEquals(5, loaded.maxHPValue, path.toString())
            assertEquals("main", loaded.serverName, path.toString())
            assertEquals(listOf(1), loaded.userIDs, path.toString())
        }

        assertEquals(setOf("name", "max-hp-value", "server-name", "user-ids"), readTree(yaml).keys)
        assertEquals(setOf("name", "maxHpValue", "serverName", "userIDs"), readTree(json).keys)
        assertEquals(setOf("name", "max_hp_value", "server_name", "user_ids"), readTree(toml).keys)
        assertTrue(reports.isEmpty(), reports.toString())
        assertEquals(0, backups())
    }

    @Test
    fun `the keys of another convention are reported as unknown`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("typos.yml")
        // The raw field names: `@SerdeWords` and a blank `@SerdeConfig` key are not fixed keys, so
        // kebab-case is what YAML reads.
        Files.writeString(
            path,
            "name: x\nmax-hp-value: 5\nserver-name: m\nuser-ids: [1]\nmaxHPValue: 9\nserverName: typo\n",
        )

        ntConfig.save(path, ntConfig.load(path, Settings::class.java)).close()

        assertEquals(listOf(listOf("$.maxHPValue", "$.serverName")), reports)
        assertEquals(1, backups())
    }
}
