package re.neotamia.config.toml.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationHelpers
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.migration.step.IConfigMigrationStep
import re.neotamia.config.migration.version.MigrationVersion
import re.neotamia.config.toml.registerToml
import re.neotamia.nightconfig.core.Config
import re.neotamia.nightconfig.core.serde.annotations.SerdeComment
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TomlMigrationTest {
    @TempDir
    lateinit var tempDir: Path

    class ConfigV3 {
        @ConfigVersion(defaultVersion = "3")
        var version: Int = 3

        @SerdeComment("model name comment")
        var newName: String = "default"

        var value: Int = 0
    }

    class StepOneToTwo : IConfigMigrationStep {
        override fun fromVersion(): MigrationVersion = MigrationVersion("1")

        override fun toVersion(): MigrationVersion = MigrationVersion("2")

        override fun migrate(config: Config) {
            ConfigMigrationHelpers.rename(config, "old-name", "new-name")
        }
    }

    class StepTwoToThree : IConfigMigrationStep {
        override fun fromVersion(): MigrationVersion = MigrationVersion("2")

        override fun toVersion(): MigrationVersion = MigrationVersion("3")

        override fun migrate(config: Config) {
            config.set<Int>("value", 42)
        }
    }

    class PlainConfig {
        var name: String = "default"
    }

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerToml()
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        return ntConfig
    }

    @Test
    fun `migration chain reports only the stale key and keeps a single backup`() {
        val ntConfig = newNtConfig()
        ntConfig.registerMigrationSteps(ConfigV3::class.java, StepOneToTwo(), StepTwoToThree())
        val path = tempDir.resolve("config.toml")
        Files.writeString(
            path,
            """
            version = 1
            # legacy name comment
            old-name = "legacy"
            legacy-flag = true
            """.trimIndent()
        )
        val original = path.readBytes()
        val reported = mutableListOf<List<String>>()
        ntConfig.setWarningHandler { reported.add(it.unknownKeys()) }

        val result = ntConfig.migrateAndLoad(path, ConfigV3::class.java, ConfigV3())

        assertTrue(result.wasMigrated())
        assertEquals(3, result.config.version)
        assertEquals("legacy", result.config.newName)
        // Spec 002 (research R10): the key is reported by the load (VALIDATION), then by the save that removes it.
        assertEquals(listOf(listOf("$['legacy-flag']"), listOf("$['legacy-flag']")), reported)
        assertEquals(listOf("$['legacy-flag']"), result.unknownKeys)

        val backups = tempDir.resolve("backups").listDirectoryEntries()
        assertEquals(1, backups.size)
        assertContentEquals(original, backups.first().readBytes())

        val content = path.readText()
        assertFalse(content.contains("legacy-flag"), content)
        assertFalse(content.contains("old-name"), content)
        assertTrue(content.contains("new-name = \"legacy\""), content)
        assertTrue(content.contains("# legacy name comment"), content)
    }

    @Test
    fun `user comment survives a plain save`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("comment.toml")
        Files.writeString(path, "# user name comment\nname = \"custom\"\n")

        ntConfig.save(path, PlainConfig()).close()

        val content = path.readText()
        assertTrue(content.contains("# user name comment"), content)
        assertTrue(content.contains("name = \"default\""), content)
    }

    @Test
    fun `no unknown key means no backup`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("clean.toml")
        Files.writeString(path, "name = \"custom\"\n")
        var handlerCalled = false
        ntConfig.setWarningHandler { handlerCalled = true }

        ntConfig.save(path, PlainConfig()).close()

        assertFalse(handlerCalled)
        assertFalse(Files.exists(tempDir.resolve("backups")))
    }
}
