package re.neotamia.config.yaml.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationHelpers
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.migration.core.MergeStrategy
import re.neotamia.config.migration.step.IConfigMigrationStep
import re.neotamia.config.migration.version.MigrationVersion
import re.neotamia.config.yaml.registerYaml
import re.neotamia.nightconfig.core.Config
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readBytes
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** MigrationResult.wasWritten() tells whether the call wrote the file, whatever the reason. */
class YamlMigrationResultWrittenTest {
    @TempDir
    lateinit var tempDir: Path

    class Settings {
        @ConfigVersion(defaultVersion = "2")
        var version: Int = 2
        var name: String = "default"
    }

    class RenameStep : IConfigMigrationStep {
        override fun fromVersion(): MigrationVersion = MigrationVersion("1")

        override fun toVersion(): MigrationVersion = MigrationVersion("2")

        override fun migrate(config: Config) {
            ConfigMigrationHelpers.rename(config, "old-name", "name")
        }
    }

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerYaml()
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        ntConfig.registerMigrationSteps(Settings::class.java, RenameStep())
        return ntConfig
    }

    private fun file(name: String, content: String): Path {
        val path = tempDir.resolve(name)
        Files.writeString(path, content)
        return path
    }

    @Test
    fun `an up to date file is not written`() {
        val path = file("clean.yml", "version: 2\nname: custom\n")
        val original = path.readBytes()

        val result = newNtConfig().migrateAndLoad(path, Settings::class.java, Settings())

        assertFalse(result.wasWritten())
        assertFalse(result.wasMigrated())
        assertContentEquals(original, path.readBytes())
    }

    @Test
    fun `a missing file is written from the template`() {
        val result = newNtConfig().migrateAndLoad(tempDir.resolve("missing.yml"), Settings::class.java, Settings())

        assertTrue(result.wasWritten())
        assertFalse(result.wasMigrated())
    }

    @Test
    fun `a migration, a merge and an override write the file`() {
        val ntConfig = newNtConfig()

        assertTrue(ntConfig.migrateAndLoad(file("old.yml", "version: 1\nold-name: x\n"), Settings::class.java, Settings()).wasWritten())
        assertTrue(ntConfig.migrateAndLoad(file("merge.yml", "version: 2\n"), Settings::class.java, Settings()).wasWritten())
        assertTrue(
            ntConfig.migrateAndLoad(file("override.yml", "version: 2\nname: x\n"), Settings::class.java, Settings(), MergeStrategy.OVERRIDE)
                .wasWritten()
        )
    }

    @Test
    fun `loadAndUpdate always writes the file`() {
        val path = file("update.yml", "version: 2\nname: custom\n")

        val result = newNtConfig().loadAndUpdate(path, Settings::class.java, Settings())

        assertTrue(result.wasWritten())
        assertFalse(result.wasMigrated())
    }
}
