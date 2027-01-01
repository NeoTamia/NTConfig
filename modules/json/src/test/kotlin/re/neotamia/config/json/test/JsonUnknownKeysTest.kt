package re.neotamia.config.json.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.migration.core.MergeStrategy
import re.neotamia.nightconfig.json.JsonFormat
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JsonUnknownKeysTest {
    @TempDir
    lateinit var tempDir: Path

    class VersionedConfig {
        @ConfigVersion(defaultVersion = "1")
        var version: Int = 1

        var name: String = "default"
    }

    class KebabVersionConfig {
        @ConfigVersion(defaultVersion = "1")
        var configVersion: Int = 1

        var name: String = "default"
    }

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerFormat(JsonFormat.fancyInstance(), "json")
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        return ntConfig
    }

    @Test
    fun `version key is never reported as unknown`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("config.json")
        // The model renders "config-version", the hand written file has the raw field name, which
        // older versions read the version under: it is still read as the version, not reported.
        Files.writeString(path, """{"configVersion":1,"name":"custom"}""")
        val reported = mutableListOf<List<String>>()
        ntConfig.setWarningHandler { reported.add(it.unknownKeys()) }

        ntConfig.save(path, KebabVersionConfig()).close()

        assertTrue(reported.isEmpty(), reported.toString())
    }

    @Test
    fun `loadAndUpdate reports unknown keys once and keeps one backup`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("update.json")
        Files.writeString(path, """{"version":1,"name":"custom","prot":8080}""")
        val reported = mutableListOf<List<String>>()
        ntConfig.setWarningHandler { reported.add(it.unknownKeys()) }

        val result = ntConfig.loadAndUpdate(path, VersionedConfig::class.java, VersionedConfig(), MergeStrategy.MERGE_MISSING_ONLY)

        // Spec 002 (research R10): the key is reported by the load (VALIDATION), then by the save that removes it.
        assertEquals(listOf(listOf("$.prot"), listOf("$.prot")), reported)
        assertEquals(listOf("$.prot"), result.unknownKeys)
        assertEquals("custom", result.config.name)
        assertEquals(1, tempDir.resolve("backups").listDirectoryEntries().size)
        assertFalse(path.readText().contains("prot"))
    }

    @Test
    fun `existing file without unknown keys is untouched by the report`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("plain.json")
        Files.writeString(path, """{"version":1,"name":"custom"}""")
        var handlerCalled = false
        ntConfig.setWarningHandler { handlerCalled = true }

        val result = ntConfig.loadAndUpdate(path, VersionedConfig::class.java, VersionedConfig())

        assertFalse(handlerCalled)
        assertTrue(result.unknownKeys.isEmpty())
        assertTrue(path.readText().contains("custom"))
    }
}
