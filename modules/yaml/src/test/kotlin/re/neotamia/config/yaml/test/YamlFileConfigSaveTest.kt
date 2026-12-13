package re.neotamia.config.yaml.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigException
import re.neotamia.config.NTConfigWarning
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.yaml.registerYaml
import re.neotamia.nightconfig.core.file.FileConfig
import re.neotamia.nightconfig.yaml.YamlFormat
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

class YamlFileConfigSaveTest {
    @TempDir
    lateinit var tempDir: Path

    class BasicConfig {
        var port: Int = 8080
    }

    private fun newNtConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerYaml()
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups")))
        return ntConfig
    }

    @Test
    fun `save on an autosave FileConfig still reports unknown keys and backs up`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("autosave.yml")
        Files.writeString(path, "port: 9090\nprot: 8080\n")
        val original = path.readBytes()
        val reported = mutableListOf<List<String>>()
        var backup: Path? = null
        ntConfig.setWarningHandler { warning ->
            reported.add(warning.unknownKeys())
            backup = warning.backupPath()
        }

        FileConfig.builder(path).sync().autosave().build().use { fileConfig ->
            ntConfig.save(fileConfig, BasicConfig())
        }

        assertEquals(listOf(listOf("$.prot")), reported)
        assertContentEquals(original, requireNotNull(backup).readBytes())
        assertFalse(path.readText().contains("prot"), path.readText())
    }

    @Test
    fun `save on a FileConfig without autosave reports unknown keys`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("plain.yml")
        Files.writeString(path, "port: 9090\nprot: 8080\n")
        val reported = mutableListOf<List<String>>()
        ntConfig.setWarningHandler { reported.add(it.unknownKeys()) }

        FileConfig.builder(path).sync().build().use { fileConfig ->
            ntConfig.save(fileConfig, BasicConfig())
        }

        assertEquals(listOf(listOf("$.prot")), reported)
        assertFalse(path.readText().contains("prot"), path.readText())
    }

    @Test
    fun `strict mode does not touch the provided FileConfig`() {
        val ntConfig = newNtConfig()
        ntConfig.setStrictMode(true)
        val path = tempDir.resolve("strict-autosave.yml")
        Files.writeString(path, "port: 9090\nprot: 8080\n")
        val original = path.readBytes()

        FileConfig.builder(path).sync().autosave().build().use { fileConfig ->
            assertFailsWith<NTConfigException> { ntConfig.save(fileConfig, BasicConfig()) }

            assertFalse(fileConfig.contains("port"), "the caller's config must not be filled")
            fileConfig.load()
            assertEquals(9090, fileConfig.getInt("port"))
        }

        assertContentEquals(original, path.readBytes())
        assertFalse(Files.exists(tempDir.resolve("backups")))
    }

    @Test
    fun `save works on a FileConfig whose extension is not registered`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("server.conf")
        Files.writeString(path, "port: 9090\nprot: 8080\n")
        val reported = mutableListOf<List<String>>()
        ntConfig.setWarningHandler { reported.add(it.unknownKeys()) }

        FileConfig.builder(path, YamlFormat.defaultInstance()).sync().build().use { fileConfig ->
            ntConfig.save(fileConfig, BasicConfig())
        }

        assertEquals(listOf(listOf("$.prot")), reported)
        assertTrue(path.readText().contains("port"))
        assertFalse(path.readText().contains("prot"))
    }

    @Test
    fun `a key put in memory on the FileConfig is reported and removed`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("extra.yml")
        val warnings = mutableListOf<NTConfigWarning>()
        ntConfig.setWarningHandler { warnings.add(it) }

        FileConfig.builder(path).sync().build().use { fileConfig ->
            fileConfig.set<String>("extra", "dropped")
            fileConfig.set<String>("nested.typo", "dropped")
            ntConfig.save(fileConfig, BasicConfig())
            assertFalse(fileConfig.contains("extra"))
        }

        val warning = warnings.single()
        assertEquals(listOf("$.extra", "$.nested"), warning.unknownKeys())
        // Only memory loses the keys: no file content is removed, nothing is backed up.
        assertFalse(warning.removing())
        assertEquals(null, warning.backupPath())
        assertFalse(warning.message().contains("removed from the file"), warning.message())
        assertTrue(warning.message().contains("not written"), warning.message())
        val content = path.readText()
        assertFalse(content.contains("extra"), content)
        assertTrue(content.contains("port: 8080"), content)
    }

    @Test
    fun `a key put in memory over an existing file is reported once with a backup`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("extra-existing.yml")
        Files.writeString(path, "port: 9090\nprot: 1\n")
        val original = path.readBytes()
        val warnings = mutableListOf<NTConfigWarning>()
        ntConfig.setWarningHandler { warnings.add(it) }

        FileConfig.builder(path).sync().build().use { fileConfig ->
            fileConfig.load()
            fileConfig.set<String>("extra", "dropped")
            ntConfig.save(fileConfig, BasicConfig())
        }

        val warning = warnings.single()
        assertEquals(listOf("$.prot", "$.extra"), warning.unknownKeys())
        assertContentEquals(original, requireNotNull(warning.backupPath()).readBytes())
        assertFalse(path.readText().contains("extra"), path.readText())
    }

    @Test
    fun `a key put in memory over a clean file takes no backup`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("extra-clean.yml")
        Files.writeString(path, "port: 9090\n")
        val warnings = mutableListOf<NTConfigWarning>()
        ntConfig.setWarningHandler { warnings.add(it) }

        FileConfig.builder(path).sync().build().use { fileConfig ->
            fileConfig.set<String>("extra", "dropped")
            ntConfig.save(fileConfig, BasicConfig())
        }

        val warning = warnings.single()
        assertEquals(listOf("$.extra"), warning.unknownKeys())
        assertFalse(warning.removing())
        assertEquals(null, warning.backupPath())
        assertFalse(warning.message().contains("removed from the file"), warning.message())
        assertFalse(Files.exists(tempDir.resolve("backups")))
    }

    @Test
    fun `strict mode refuses a key put in memory and writes nothing`() {
        val ntConfig = newNtConfig()
        ntConfig.setStrictMode(true)
        val path = tempDir.resolve("extra-strict.yml")

        FileConfig.builder(path).sync().build().use { fileConfig ->
            fileConfig.set<String>("extra", "refused")
            val exception = assertFailsWith<NTConfigException> { ntConfig.save(fileConfig, BasicConfig()) }
            assertTrue(requireNotNull(exception.message).contains("$.extra"), exception.message)
            assertFalse(fileConfig.contains("port"), "the caller's config must not be filled")
        }

        assertFalse(Files.exists(path))
    }

    @Test
    fun `a key loaded from the file and unknown is removed from the FileConfig`() {
        val ntConfig = newNtConfig()
        val path = tempDir.resolve("loaded.yml")
        Files.writeString(path, "port: 9090\nprot: 8080\n")

        FileConfig.builder(path).sync().build().use { fileConfig ->
            fileConfig.load()
            ntConfig.save(fileConfig, BasicConfig())
        }

        assertFalse(path.readText().contains("prot"), path.readText())
    }
}
