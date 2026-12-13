package re.neotamia.config.yaml.test

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigWarning
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.migration.hook.MigrationHook
import re.neotamia.config.migration.version.MigrationVersion
import re.neotamia.config.yaml.registerYaml
import java.nio.file.Files
import java.nio.file.Path
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.io.path.readText
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** FR-020 to FR-022: one receiver for every warning, the JDK log by default, never failing. */
class YamlWarningHandlerTest {
    @TempDir
    lateinit var tempDir: Path

    class BasicConfig {
        var name: String = "default"
    }

    class VersionedConfig {
        @ConfigVersion(defaultVersion = "2")
        var version: Int = 2
        var name: String = "default"
    }

    class FailingHook : MigrationHook {
        override fun beforeMigration(
            configPath: Path,
            oldVersion: MigrationVersion?,
            newVersion: MigrationVersion,
            strategy: re.neotamia.config.migration.core.MergeStrategy
        ) {
            throw IllegalStateException("hook exploded")
        }
    }

    private val records = mutableListOf<LogRecord>()
    private val logger: Logger = Logger.getLogger("re.neotamia.config")
    private val captor = object : Handler() {
        override fun publish(record: LogRecord) {
            records.add(record)
        }

        override fun flush() {}

        override fun close() {}
    }

    @BeforeEach
    fun captureLog() {
        logger.addHandler(captor)
    }

    @AfterEach
    fun releaseLog() {
        logger.removeHandler(captor)
    }

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerYaml()
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        return ntConfig
    }

    @Test
    fun `unknown keys reach the receiver with the file`() {
        val ntConfig = newNtConfig()
        val warnings = mutableListOf<NTConfigWarning>()
        ntConfig.setWarningHandler { warnings.add(it) }
        val path = tempDir.resolve("unknown.yml")
        Files.writeString(path, "name: custom\nnmae: typo\n")

        ntConfig.save(path, BasicConfig()).close()

        val warning = warnings.single()
        assertEquals(NTConfigWarning.Kind.UNKNOWN_KEYS, warning.kind())
        assertEquals(path, warning.file())
        assertEquals(listOf("$.nmae"), warning.unknownKeys())
        assertTrue(warning.removing())
        assertNotNull(warning.backupPath())
    }

    @Test
    fun `an unreadable file reaches the receiver with its parsing error`() {
        val ntConfig = newNtConfig()
        val warnings = mutableListOf<NTConfigWarning>()
        ntConfig.setWarningHandler { warnings.add(it) }
        val path = tempDir.resolve("broken.yml")
        Files.writeString(path, "name: [unclosed\n")

        ntConfig.save(path, BasicConfig()).close()

        val warning = warnings.single()
        assertEquals(NTConfigWarning.Kind.UNREADABLE_FILE, warning.kind())
        assertEquals(path, warning.file())
        assertTrue(warning.unknownKeys().isEmpty())
        assertNotNull(warning.backupPath())
        assertNotNull(warning.cause())
        assertTrue(warning.message().contains(warning.backupPath().toString()), warning.message())
    }

    @Test
    fun `a failing migration hook reaches the receiver of the instance`() {
        val ntConfig = newNtConfig()
        ntConfig.addMigrationHook(FailingHook())
        val warnings = mutableListOf<NTConfigWarning>()
        ntConfig.setWarningHandler { warnings.add(it) }
        val path = tempDir.resolve("hook.yml")
        Files.writeString(path, "version: 1\nname: custom\n")

        val result = ntConfig.migrateAndLoad(path, VersionedConfig::class.java, VersionedConfig())

        assertTrue(result.wasMigrated())
        val warning = warnings.single { it.kind() == NTConfigWarning.Kind.MIGRATION_HOOK_FAILED }
        assertEquals(path, warning.file())
        assertEquals("hook exploded", warning.cause()?.message)
        assertFalse(warning.removing())
    }

    @Test
    fun `without a receiver a failing migration hook is logged at WARNING`() {
        val ntConfig = newNtConfig()
        ntConfig.addMigrationHook(FailingHook())
        val path = tempDir.resolve("hook-log.yml")
        Files.writeString(path, "version: 1\nname: custom\n")

        ntConfig.migrateAndLoad(path, VersionedConfig::class.java, VersionedConfig())

        val record = records.single { it.thrown?.message == "hook exploded" }
        assertEquals(Level.WARNING, record.level)
        assertTrue(record.message.contains(path.toString()), record.message)
    }

    @Test
    fun `a receiver that throws never fails the save`() {
        val ntConfig = newNtConfig()
        ntConfig.setWarningHandler { throw IllegalStateException("receiver exploded") }
        val path = tempDir.resolve("throwing.yml")
        Files.writeString(path, "name: custom\nnmae: typo\n")

        ntConfig.save(path, BasicConfig()).close()

        assertFalse(path.readText().contains("nmae"), path.readText())
        val record = records.single { it.thrown?.message == "receiver exploded" }
        assertEquals(Level.WARNING, record.level)
    }

    @Test
    fun `a receiver that throws never fails the migration`() {
        val ntConfig = newNtConfig()
        ntConfig.addMigrationHook(FailingHook())
        ntConfig.setWarningHandler { throw IllegalStateException("receiver exploded") }
        val path = tempDir.resolve("throwing-migration.yml")
        Files.writeString(path, "version: 1\nname: custom\nnmae: typo\n")

        val result = ntConfig.migrateAndLoad(path, VersionedConfig::class.java, VersionedConfig())

        assertTrue(result.wasMigrated())
        assertEquals("custom", result.config.name)
        assertFalse(path.readText().contains("nmae"), path.readText())
    }

    @Test
    fun `a throwing handler given to migrateRaw never fails the migration`() {
        val manager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        manager.addHook(FailingHook())
        val path = tempDir.resolve("raw.yml")
        Files.writeString(path, "version: 1\nname: custom\n")
        val tree = re.neotamia.nightconfig.core.Config.inMemory()
        tree.set<Int>("version", 1)

        val result = manager.migrateRaw(path, tree, VersionedConfig::class.java, VersionedConfig(), null, null) {
            throw IllegalStateException("receiver exploded")
        }

        assertTrue(result.wasMigrated())
        assertTrue(records.any { it.thrown?.message == "receiver exploded" }, records.toString())
    }

    @Test
    fun `a receiver that throws never fails a load`() {
        val ntConfig = newNtConfig()
        ntConfig.setWarningHandler { throw IllegalStateException("receiver exploded") }
        val path = tempDir.resolve("throwing-load.yml")
        Files.writeString(path, "name: custom\nnmae: typo\n")

        val config = ntConfig.load(path, BasicConfig::class.java)

        assertEquals("custom", config.name)
        assertTrue(records.any { it.thrown?.message == "receiver exploded" }, records.toString())
    }

    @Test
    fun `a receiver that throws never fails a migrateAndLoad that does not write`() {
        val ntConfig = newNtConfig()
        ntConfig.setWarningHandler { throw IllegalStateException("receiver exploded") }
        val path = tempDir.resolve("throwing-no-write.yml")
        Files.writeString(path, "version: 2\nname: custom\nnmae: typo\n")

        val result = ntConfig.migrateAndLoad(path, VersionedConfig::class.java, VersionedConfig())

        assertFalse(result.wasMigrated())
        assertEquals("custom", result.config.name)
        assertEquals(listOf("$.nmae"), result.unknownKeys())
        assertTrue(path.readText().contains("nmae"), path.readText())
    }
}
