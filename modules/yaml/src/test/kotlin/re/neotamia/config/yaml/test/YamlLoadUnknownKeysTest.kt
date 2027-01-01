package re.neotamia.config.yaml.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigException
import re.neotamia.config.NTConfigWarning
import re.neotamia.config.annotation.ConfigVersion
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.yaml.registerYaml
import re.neotamia.nightconfig.core.file.FileConfig
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readBytes
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Every load reports the unknown keys of the file, and leaves the file as it is. */
class YamlLoadUnknownKeysTest {
    @TempDir
    lateinit var tempDir: Path

    class BasicConfig {
        var name: String = "default"
    }

    class VersionedConfig {
        @ConfigVersion(defaultVersion = "1")
        var version: Int = 1
        var name: String = "default"
    }

    private val warnings = mutableListOf<NTConfigWarning>()

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerYaml()
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        ntConfig.setWarningHandler { warnings.add(it) }
        return ntConfig
    }

    private fun typoFile(name: String, content: String = "name: custom\nnmae: typo\n"): Path {
        val path = tempDir.resolve(name)
        Files.writeString(path, content)
        return path
    }

    /** Spec 002: a load, migrateAndLoad included, reports its unknown keys in a VALIDATION warning. */
    private fun assertReportedWithoutRemoval(
        path: Path,
        vararg keys: String,
        kind: NTConfigWarning.Kind = NTConfigWarning.Kind.VALIDATION,
    ) {
        val warning = warnings.single()
        assertEquals(kind, warning.kind())
        assertEquals(path, warning.file())
        assertEquals(keys.toList(), warning.unknownKeys())
        assertFalse(warning.removing())
        assertNull(warning.backupPath())
        assertTrue(warning.message().contains("next save"), warning.message())
        assertFalse(Files.exists(tempDir.resolve("backups")))
    }

    @Test
    fun `load into a class reports the unknown keys and leaves the file`() {
        val ntConfig = newNtConfig()
        val path = typoFile("class.yml")
        val original = path.readBytes()

        val config = ntConfig.load(path, BasicConfig::class.java)

        assertEquals("custom", config.name)
        assertReportedWithoutRemoval(path, "$.nmae")
        assertContentEquals(original, path.readBytes())
    }

    @Test
    fun `load into an instance reports the unknown keys`() {
        val ntConfig = newNtConfig()
        val path = typoFile("instance.yml")

        ntConfig.load(path, BasicConfig())

        assertReportedWithoutRemoval(path, "$.nmae")
    }

    @Test
    fun `load from a FileConfig reports the unknown keys`() {
        val ntConfig = newNtConfig()
        val path = typoFile("file-config.yml")

        FileConfig.of(path).use { ntConfig.load(it, BasicConfig::class.java) }

        assertReportedWithoutRemoval(path, "$.nmae")
    }

    @Test
    fun `migrateAndLoad that does not write reports the unknown keys`() {
        val ntConfig = newNtConfig()
        val path = typoFile("no-write.yml", "version: 1\nname: custom\nnmae: typo\n")
        val original = path.readBytes()

        val result = ntConfig.migrateAndLoad(path, VersionedConfig::class.java, VersionedConfig())

        assertFalse(result.wasMigrated())
        assertEquals(listOf("$.nmae"), result.unknownKeys())
        assertReportedWithoutRemoval(path, "$.nmae")
        assertContentEquals(original, path.readBytes())
    }

    @Test
    fun `loadAndUpdate reports the unknown keys once, as removed`() {
        val ntConfig = newNtConfig()
        val path = typoFile("update.yml", "version: 1\nname: custom\nnmae: typo\n")

        val result = ntConfig.loadAndUpdate(path, VersionedConfig::class.java, VersionedConfig())

        assertEquals(listOf("$.nmae"), result.unknownKeys())
        // Spec 002 (research R10): the load reports the key (VALIDATION), then the save removes it.
        assertEquals(listOf(NTConfigWarning.Kind.VALIDATION, NTConfigWarning.Kind.UNKNOWN_KEYS), warnings.map { it.kind() })
        val warning = warnings.last()
        assertTrue(warning.removing())
        assertEquals(listOf("$.nmae"), warning.unknownKeys())
    }

    @Test
    fun `strict load fails and leaves the instance and the file untouched`() {
        val ntConfig = newNtConfig()
        ntConfig.setStrictMode(true)
        val path = typoFile("strict.yml")
        val original = path.readBytes()
        val instance = BasicConfig()

        val exception = assertFailsWith<NTConfigException> { ntConfig.load(path, instance) }

        assertTrue(requireNotNull(exception.message).contains("$.nmae"), exception.message)
        assertEquals("default", instance.name)
        assertTrue(warnings.isEmpty(), warnings.toString())
        assertContentEquals(original, path.readBytes())
    }

    @Test
    fun `strict load into a class fails`() {
        val ntConfig = newNtConfig()
        ntConfig.setStrictMode(true)
        val path = typoFile("strict-class.yml")

        assertFailsWith<NTConfigException> { ntConfig.load(path, BasicConfig::class.java) }
    }

    @Test
    fun `strict migrateAndLoad that does not write fails`() {
        val ntConfig = newNtConfig()
        ntConfig.setStrictMode(true)
        val path = typoFile("strict-migrate.yml", "version: 1\nname: custom\nnmae: typo\n")
        val original = path.readBytes()

        assertFailsWith<NTConfigException> {
            ntConfig.migrateAndLoad(path, VersionedConfig::class.java, VersionedConfig())
        }

        assertContentEquals(original, path.readBytes())
        assertFalse(Files.exists(tempDir.resolve("backups")))
    }

    @Test
    fun `a clean file reports nothing on load`() {
        val ntConfig = newNtConfig()
        val path = typoFile("clean.yml", "name: custom\n")

        ntConfig.load(path, BasicConfig::class.java)

        assertTrue(warnings.isEmpty(), warnings.toString())
    }
}
