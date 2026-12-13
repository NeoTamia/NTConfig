package re.neotamia.config.yaml.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigException
import re.neotamia.config.NTConfigWarning
import re.neotamia.config.Strictness
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationHelpers
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.migration.step.IConfigMigrationStep
import re.neotamia.config.migration.version.MigrationVersion
import re.neotamia.config.yaml.registerYaml
import re.neotamia.nightconfig.core.Config
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class YamlUnreadableFileTest {
    @TempDir
    lateinit var tempDir: Path

    class BasicConfig {
        var name: String = "default"
    }

    class MigratingConfig {
        @ConfigVersion(defaultVersion = "2")
        var version: Int = 2

        var newName: String = "default"
    }

    class RenameStep : IConfigMigrationStep {
        override fun fromVersion(): MigrationVersion = MigrationVersion("1")

        override fun toVersion(): MigrationVersion = MigrationVersion("2")

        override fun migrate(config: Config) {
            ConfigMigrationHelpers.rename(config, "old-name", "new-name")
        }
    }

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerYaml()
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        return ntConfig
    }

    @Test
    fun `an unreadable file is backed up with the unreadable suffix`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("broken.yml")
        Files.writeString(path, "name: [unclosed\nport: 1\n")
        val original = path.readBytes()

        ntConfig.save(path, BasicConfig()).close()

        val backups = tempDir.resolve("backups").listDirectoryEntries()
        assertEquals(1, backups.size)
        assertTrue(backups.first().fileName.toString().contains("_unreadable_"), backups.first().toString())
        assertContentEquals(original, backups.first().readBytes())
        assertTrue(path.readText().contains("name: default"), path.readText())
    }

    @Test
    fun `strict mode refuses to overwrite an unreadable file`() {
        val ntConfig = newNtConfig()
        ntConfig.setStrictMode(true)
        val path = tempDir.resolve("broken-strict.yml")
        Files.writeString(path, "name: [unclosed\nport: 1\n")
        val original = path.readBytes()

        assertFailsWith<NTConfigException> { ntConfig.save(path, BasicConfig()) }

        assertContentEquals(original, path.readBytes())
        assertFalse(Files.exists(tempDir.resolve("backups")))
    }

    @Test
    fun `strict mode during a migration keeps the migration backup`() {
        val ntConfig = newNtConfig()
        ntConfig.setStrictMode(true)
        ntConfig.registerMigrationSteps(MigratingConfig::class.java, RenameStep())
        val path = tempDir.resolve("migrating.yml")
        Files.writeString(path, "version: 1\nold-name: legacy\nobsolete: true\n")
        val original = path.readBytes()

        val exception = assertFailsWith<NTConfigException> {
            ntConfig.migrateAndLoad(path, MigratingConfig::class.java, MigratingConfig())
        }

        assertTrue(requireNotNull(exception.message).contains("$.obsolete"), exception.message)
        assertContentEquals(original, path.readBytes())
        assertEquals(1, tempDir.resolve("backups").listDirectoryEntries().size)
    }

    @Test
    fun `disabled backups still back an unreadable file up before overwriting it`() {
        val ntConfig = NTConfig()
        ntConfig.registerYaml()
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups"), false))
        val path = tempDir.resolve("broken-nobackup.yml")
        Files.writeString(path, "name: [unclosed\nport: 1\n")
        val original = path.readBytes()

        ntConfig.save(path, BasicConfig()).close()

        val backups = tempDir.resolve("backups").listDirectoryEntries()
        assertEquals(1, backups.size)
        assertTrue(backups.first().fileName.toString().contains("_unreadable_"), backups.first().toString())
        assertContentEquals(original, backups.first().readBytes())
    }

    private fun assertOverwrittenAfterBackup(path: Path, original: ByteArray, warnings: List<NTConfigWarning>) {
        val warning = warnings.single()
        assertEquals(NTConfigWarning.Kind.UNREADABLE_FILE, warning.kind())
        assertContentEquals(original, requireNotNull(warning.backupPath()).readBytes())
        assertTrue(requireNotNull(warning.backupPath()).fileName.toString().contains("_unreadable_"))
        assertTrue(path.readText().contains("new-name: default"), path.readText())
    }

    @Test
    fun `migrateAndLoad backs an unreadable file up, warns and writes the template`() {
        val ntConfig = newNtConfig()
        val warnings = mutableListOf<NTConfigWarning>()
        ntConfig.setWarningHandler { warnings.add(it) }
        val path = tempDir.resolve("broken-migrate.yml")
        Files.writeString(path, "name: [unclosed\nport: 1\n")
        val original = path.readBytes()

        val result = ntConfig.migrateAndLoad(path, MigratingConfig::class.java, MigratingConfig())

        assertEquals("default", result.config.newName)
        assertOverwrittenAfterBackup(path, original, warnings)
    }

    @Test
    fun `loadAndUpdate backs an unreadable file up, warns and writes the template`() {
        val ntConfig = newNtConfig()
        val warnings = mutableListOf<NTConfigWarning>()
        ntConfig.setWarningHandler { warnings.add(it) }
        val path = tempDir.resolve("broken-update.yml")
        Files.writeString(path, "name: [unclosed\nport: 1\n")
        val original = path.readBytes()

        val result = ntConfig.loadAndUpdate(path, MigratingConfig::class.java, MigratingConfig())

        assertEquals("default", result.config.newName)
        assertOverwrittenAfterBackup(path, original, warnings)
    }

    @Test
    fun `strict migrateAndLoad and loadAndUpdate refuse an unreadable file`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("broken-strict-migrate.yml")
        Files.writeString(path, "name: [unclosed\nport: 1\n")
        val original = path.readBytes()

        assertFailsWith<NTConfigException> {
            ntConfig.migrateAndLoad(path, MigratingConfig::class.java, MigratingConfig(), null, Strictness.STRICT)
        }
        assertFailsWith<NTConfigException> {
            ntConfig.loadAndUpdate(path, MigratingConfig::class.java, MigratingConfig(), null, Strictness.STRICT)
        }

        assertContentEquals(original, path.readBytes())
        assertFalse(Files.exists(tempDir.resolve("backups")))
    }
}
