package re.neotamia.config.yaml.test

import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigException
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.yaml.registerYaml
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class YamlUnknownKeysTest {
    @TempDir
    lateinit var tempDir: Path

    class BasicConfig {
        var port: Int = 8080
    }

    class ServerEntry {
        var name: String = "unnamed"
        var port: Int = 25565
    }

    class ServersConfig {
        var servers: List<ServerEntry> = listOf(ServerEntry(), ServerEntry(), ServerEntry())
    }

    class SectionConfig {
        var server: ServerEntry = ServerEntry()
    }

    private fun newNtConfig(backupDirectory: Path): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerYaml()
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(backupDirectory))
        return ntConfig
    }

    @Test
    fun `typo key is reported, backed up and removed`() {
        val backupDirectory = tempDir.resolve("backups")
        val ntConfig = newNtConfig(backupDirectory)
        val path = tempDir.resolve("config.yml")
        Files.writeString(path, "port: 9090\nprot: 8080\n")
        val original = path.readBytes()

        val reported = mutableListOf<List<String>>()
        var backup: Path? = null
        ntConfig.setWarningHandler { warning ->
            reported.add(warning.unknownKeys())
            backup = warning.backupPath()
        }

        ntConfig.save(path, BasicConfig()).close()

        assertEquals(listOf(listOf("$.prot")), reported)
        val backupPath = requireNotNull(backup)
        assertTrue(Files.exists(backupPath))
        assertContentEquals(original, backupPath.readBytes())
        assertFalse(path.readText().contains("prot"))
    }

    @Test
    fun `unknown key in a list element is reported with its index`() {
        val ntConfig = newNtConfig(tempDir.resolve("backups"))
        val path = tempDir.resolve("servers.yml")
        Files.writeString(
            path,
            """
            servers:
              - name: first
                port: 1
              - name: second
                nmae: typo
            """.trimIndent()
        )

        val reported = mutableListOf<List<String>>()
        ntConfig.setWarningHandler { reported.add(it.unknownKeys()) }

        ntConfig.save(path, ServersConfig()).close()

        assertEquals(listOf(listOf("$.servers[1].nmae")), reported)
    }

    @Test
    fun `unknown key in a section is reported with its path`() {
        val ntConfig = newNtConfig(tempDir.resolve("backups"))
        val path = tempDir.resolve("section.yml")
        Files.writeString(path, "server:\n  name: main\n  prot: 8080\n")

        val reported = mutableListOf<List<String>>()
        ntConfig.setWarningHandler { reported.add(it.unknownKeys()) }

        ntConfig.save(path, SectionConfig()).close()

        assertEquals(listOf(listOf("$.server.prot")), reported)
    }

    @Test
    fun `strict mode throws, leaves the file untouched and creates no backup`() {
        val backupDirectory = tempDir.resolve("backups")
        val ntConfig = newNtConfig(backupDirectory)
        ntConfig.setStrictMode(true)
        val path = tempDir.resolve("strict.yml")
        Files.writeString(path, "port: 9090\nprot: 8080\n")
        val original = path.readBytes()

        val exception = assertFailsWith<NTConfigException> { ntConfig.save(path, BasicConfig()) }

        assertTrue(requireNotNull(exception.message).contains("$.prot"))
        assertContentEquals(original, path.readBytes())
        assertFalse(Files.exists(backupDirectory))
    }

    @Test
    fun `new file is written without warning or backup`() {
        val backupDirectory = tempDir.resolve("backups")
        val ntConfig = newNtConfig(backupDirectory)
        var handlerCalled = false
        ntConfig.setWarningHandler { handlerCalled = true }
        val path = tempDir.resolve("new.yml")

        ntConfig.save(path, BasicConfig()).close()

        assertFalse(handlerCalled)
        assertFalse(Files.exists(backupDirectory))
        assertTrue(path.readText().contains("port"))
    }

    @Test
    fun `disabled backups still back the file up before removing unknown keys`() {
        val ntConfig = NTConfig()
        ntConfig.registerYaml()
        ntConfig.migrationManager = ConfigMigrationManager(BackupManager(tempDir.resolve("backups"), false))
        val path = tempDir.resolve("nobackup.yml")
        Files.writeString(path, "port: 9090\nprot: 8080\n")
        val original = path.readBytes()
        var backup: Path? = null
        ntConfig.setWarningHandler { warning -> backup = warning.backupPath() }

        ntConfig.save(path, BasicConfig()).close()

        val backupPath = requireNotNull(backup)
        assertTrue(backupPath.fileName.toString().contains("_unknown-keys_"), backupPath.toString())
        assertContentEquals(original, backupPath.readBytes())
        assertFalse(path.readText().contains("prot"))
    }

    @Test
    fun `unknown keys are reported with their backup before the file is written`() {
        val ntConfig = newNtConfig(tempDir.resolve("backups"))
        val path = tempDir.resolve("order.yml")
        Files.writeString(path, "port: 9090\nprot: 8080\n")
        var contentAtReport: String? = null
        var backupExisted = false
        var removing = false
        ntConfig.setWarningHandler { warning ->
            contentAtReport = path.readText()
            backupExisted = warning.backupPath()?.let { Files.exists(it) } ?: false
            removing = warning.removing()
        }

        ntConfig.save(path, BasicConfig()).close()

        assertTrue(requireNotNull(contentAtReport).contains("prot"), contentAtReport)
        assertTrue(backupExisted)
        assertTrue(removing)
        assertFalse(path.readText().contains("prot"))
    }

    @Test
    fun `unknown keys are reported before a write that then fails`() {
        val backupDirectory = tempDir.resolve("backups")
        val ntConfig = newNtConfig(backupDirectory)
        val path = tempDir.resolve("readonly.yml")
        Files.writeString(path, "port: 9090\nprot: 8080\n")
        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("r--r--r--"))
        assumeFalse(Files.isWritable(path), "running with permissions that ignore read-only files")
        var called = false
        ntConfig.setWarningHandler { called = true }

        val failure = runCatching { ntConfig.save(path, BasicConfig()).close() }.exceptionOrNull()

        assertNotNull(failure)
        assertTrue(called)
        assertTrue(path.readText().contains("prot"))
        assertTrue(Files.exists(backupDirectory))
    }

    @Test
    fun `keys that are not plain identifiers are reported with the bracket notation`() {
        val ntConfig = newNtConfig(tempDir.resolve("backups"))
        val path = tempDir.resolve("brackets.yml")
        Files.writeString(
            path,
            """
            server:
              name: main
              "a.b": 1
            "my key": 2
            "it's": 3
            1st: 4
            """.trimIndent()
        )
        val reported = mutableListOf<List<String>>()
        ntConfig.setWarningHandler { reported.add(it.unknownKeys()) }

        ntConfig.save(path, SectionConfig()).close()

        assertEquals(listOf(listOf("$.server['a.b']", "$['my key']", "$['it\\'s']", "$['1st']")), reported)
    }
}
