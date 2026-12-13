package re.neotamia.config.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigWarning
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.migration.step.IConfigMigrationStep
import re.neotamia.config.migration.version.MigrationVersion
import re.neotamia.config.migration.version.VersionUtils
import re.neotamia.nightconfig.core.Config
import re.neotamia.nightconfig.core.file.FileConfig
import re.neotamia.nightconfig.core.serde.NamingStrategy
import re.neotamia.nightconfig.core.serde.annotations.SerdeKey
import re.neotamia.nightconfig.json.JsonFormat
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The version key is the key the serializer writes for the version field: its `@SerdeKey`, else the
 * naming strategy applied to its name. It is read and written under that key everywhere.
 */
class VersionKeyNamingTest {
    @TempDir
    lateinit var tempDir: Path

    class KebabVersionConfig {
        @ConfigVersion(defaultVersion = "2")
        var configVersion: Int = 2

        var name: String = "default"
    }

    class SerdeKeyVersionConfig {
        @ConfigVersion(defaultVersion = "2")
        @SerdeKey("schema")
        var configVersion: Int = 2

        var name: String = "default"
    }

    class NameStep : IConfigMigrationStep {
        override fun fromVersion(): MigrationVersion = MigrationVersion("1")

        override fun toVersion(): MigrationVersion = MigrationVersion("2")

        override fun migrate(config: Config) {
            config.set<String>("name", "migrated")
        }
    }

    private val warnings = mutableListOf<NTConfigWarning>()

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerFormat(JsonFormat.fancyInstance(), "json")
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        ntConfig.setWarningHandler { warnings.add(it) }
        return ntConfig
    }

    private fun readKeys(path: Path): Map<String, Any?> = FileConfig.builder(path).sync().build().use { file ->
        file.load()
        file.valueMap().toMap()
    }

    @Test
    fun `save writes the version once under its kebab-case key`() {
        val path = tempDir.resolve("save.json")

        newNtConfig().save(path, KebabVersionConfig()).close()

        assertEquals(mapOf("config-version" to 2, "name" to "default"), readKeys(path))
        assertTrue(warnings.isEmpty())
    }

    @Test
    fun `migrateAndLoad reads and writes the kebab-case version key`() {
        val ntConfig = newNtConfig()
        ntConfig.registerMigrationSteps(KebabVersionConfig::class.java, NameStep())
        val path = tempDir.resolve("migrate.json")
        Files.writeString(path, """{"config-version": 1, "name": "old"}""")

        val result = ntConfig.migrateAndLoad(path, KebabVersionConfig::class.java, KebabVersionConfig())

        assertTrue(result.wasMigrated())
        assertEquals(MigrationVersion("1"), result.oldVersion())
        assertEquals("migrated", result.config().name)
        assertEquals(2, result.config().configVersion)
        assertEquals(mapOf("config-version" to 2, "name" to "migrated"), readKeys(path))
        assertTrue(result.unknownKeys().isEmpty())
        assertTrue(warnings.isEmpty())
    }

    @Test
    fun `loadAndUpdate migrates under the kebab-case version key`() {
        val ntConfig = newNtConfig()
        ntConfig.registerMigrationSteps(KebabVersionConfig::class.java, NameStep())
        val path = tempDir.resolve("update.json")
        Files.writeString(path, """{"config-version": 1, "name": "old"}""")

        val result = ntConfig.loadAndUpdate(path, KebabVersionConfig::class.java, KebabVersionConfig())

        assertTrue(result.wasMigrated())
        assertEquals("migrated", result.config().name)
        assertEquals(mapOf("config-version" to 2, "name" to "migrated"), readKeys(path))
        assertTrue(warnings.isEmpty())
    }

    @Test
    fun `an up to date file under the kebab-case key is not migrated`() {
        val ntConfig = newNtConfig()
        ntConfig.registerMigrationSteps(KebabVersionConfig::class.java, NameStep())
        val path = tempDir.resolve("current.json")
        Files.writeString(path, """{"config-version": 2, "name": "kept"}""")

        val result = ntConfig.migrateAndLoad(path, KebabVersionConfig::class.java, KebabVersionConfig())

        assertFalse(result.wasMigrated())
        assertEquals("kept", result.config().name)
        assertTrue(warnings.isEmpty())
    }

    @Test
    fun `a version under the raw field name still migrates and leaves no raw key`() {
        val ntConfig = newNtConfig()
        ntConfig.registerMigrationSteps(KebabVersionConfig::class.java, NameStep())
        val path = tempDir.resolve("legacy.json")
        Files.writeString(path, """{"configVersion": 1, "name": "old"}""")

        val result = ntConfig.migrateAndLoad(path, KebabVersionConfig::class.java, KebabVersionConfig())

        assertTrue(result.wasMigrated())
        assertEquals("migrated", result.config().name)
        assertEquals(mapOf("config-version" to 2, "name" to "migrated"), readKeys(path))
        assertTrue(warnings.isEmpty())
    }

    @Test
    fun `migrateAndLoad honours the SerdeKey of the version field`() {
        val ntConfig = newNtConfig()
        ntConfig.registerMigrationSteps(SerdeKeyVersionConfig::class.java, NameStep())
        val path = tempDir.resolve("serde-key.json")
        Files.writeString(path, """{"schema": 1, "name": "old"}""")

        val result = ntConfig.migrateAndLoad(path, SerdeKeyVersionConfig::class.java, SerdeKeyVersionConfig())

        assertTrue(result.wasMigrated())
        assertEquals("migrated", result.config().name)
        assertEquals(mapOf("schema" to 2, "name" to "migrated"), readKeys(path))
        assertTrue(warnings.isEmpty())
    }

    @Test
    fun `save honours the SerdeKey of the version field`() {
        val path = tempDir.resolve("serde-key-save.json")

        newNtConfig().save(path, SerdeKeyVersionConfig()).close()

        assertEquals(mapOf("schema" to 2, "name" to "default"), readKeys(path))
    }

    @Test
    fun `the raw VersionUtils overloads use the key of the naming strategy`() {
        val config = Config.inMemory()
        config.set<Int>(listOf("config-version"), 1)

        assertEquals(MigrationVersion("1"), VersionUtils.extractVersion(config, KebabVersionConfig::class.java, NamingStrategy.KEBAB_CASE))

        VersionUtils.setVersion(config, KebabVersionConfig::class.java, NamingStrategy.KEBAB_CASE, MigrationVersion("2"))

        assertEquals(mapOf<String, Any?>("config-version" to 2), config.valueMap().toMap())
    }

    @Test
    fun `the raw VersionUtils overloads honour the SerdeKey of the version field`() {
        val config = Config.inMemory()
        config.set<Int>(listOf("schema"), 1)

        assertEquals(MigrationVersion("1"), VersionUtils.extractVersion(config, SerdeKeyVersionConfig::class.java, NamingStrategy.KEBAB_CASE))

        VersionUtils.setVersion(config, SerdeKeyVersionConfig::class.java, NamingStrategy.KEBAB_CASE, MigrationVersion("2"))

        assertEquals(mapOf<String, Any?>("schema" to 2), config.valueMap().toMap())
    }
}
