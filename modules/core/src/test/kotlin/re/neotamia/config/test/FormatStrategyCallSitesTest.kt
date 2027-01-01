package re.neotamia.config.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigWarning
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.migration.step.ConfigMigrationStep
import re.neotamia.nightconfig.core.serde.NamingStrategy
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf.SkipSerIf
import re.neotamia.nightconfig.json.JsonFormat
import re.neotamia.nightconfig.yaml.YamlFormat
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Every place that turns field names into keys uses the strategy of the file: a camelCase (IDENTITY)
 * JSON file and a kebab-case YAML file on the same instance, with a field the render omits, so its
 * key comes from the naming strategy and not from the render, and a versioned model.
 */
class FormatStrategyCallSitesTest {
    @TempDir
    lateinit var tempDir: Path

    class Profile {
        @ConfigVersion(defaultVersion = "2")
        var configVersion: Int = 2

        var displayName: String = "default"

        @SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)
        var extraTags: List<String> = emptyList()
    }

    private val warnings = mutableListOf<NTConfigWarning>()
    private val ran = mutableListOf<String>()

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerFormat(YamlFormat.defaultInstance(), "yml")
        ntConfig.registerFormat(JsonFormat.fancyInstance(), "json")
        ntConfig.setNamingStrategy(JsonFormat::class.java, NamingStrategy.IDENTITY)
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        ntConfig.setWarningHandler { warnings.add(it) }
        ntConfig.registerMigrationSteps(Profile::class.java, ConfigMigrationStep("1", "2", { ran.add("1->2") }, "record"))
        return ntConfig
    }

    @Test
    fun `a save detects the unknown keys with the strategy of each format`() {
        val ntConfig = newNtConfig()
        val json = tempDir.resolve("save.json")
        val yaml = tempDir.resolve("save.yml")
        Files.writeString(json, """{"configVersion": 2, "displayName": "a", "extraTags": ["t"]}""")
        Files.writeString(yaml, "config-version: 2\ndisplay-name: a\nextra-tags:\n  - t\n")

        ntConfig.save(json, Profile()).close()
        ntConfig.save(yaml, Profile()).close()

        assertTrue(warnings.isEmpty(), warnings.toString())
    }

    @Test
    fun `a load detects the unknown keys with the strategy of each format`() {
        val ntConfig = newNtConfig()
        val json = tempDir.resolve("load.json")
        val yaml = tempDir.resolve("load.yml")
        Files.writeString(json, """{"configVersion": 2, "displayName": "a", "extraTags": []}""")
        Files.writeString(yaml, "config-version: 2\ndisplay-name: a\nextra-tags: []\n")

        assertEquals("a", ntConfig.load(json, Profile::class.java).displayName)
        assertEquals("a", ntConfig.load(yaml, Profile::class.java).displayName)

        assertTrue(warnings.isEmpty(), warnings.toString())
    }

    @Test
    fun `a migration reads the version key of the strategy of each format`() {
        val ntConfig = newNtConfig()
        val json = tempDir.resolve("migrate.json")
        val yaml = tempDir.resolve("migrate.yml")
        // The kebab-case key is a leftover in the JSON file: its version is the camelCase one.
        Files.writeString(json, """{"configVersion": 2, "config-version": 1, "displayName": "a", "extraTags": ["t"]}""")
        Files.writeString(yaml, "config-version: 2\nconfigVersion: 1\ndisplay-name: a\nextra-tags:\n  - t\n")

        val jsonResult = ntConfig.migrateAndLoad(json, Profile::class.java, Profile())
        val yamlResult = ntConfig.migrateAndLoad(yaml, Profile::class.java, Profile())

        assertFalse(jsonResult.wasMigrated())
        assertFalse(yamlResult.wasMigrated())
        assertTrue(ran.isEmpty(), ran.toString())
        assertEquals(listOf("$['config-version']"), jsonResult.unknownKeys())
        assertEquals(listOf("$.configVersion"), yamlResult.unknownKeys())
    }
}
