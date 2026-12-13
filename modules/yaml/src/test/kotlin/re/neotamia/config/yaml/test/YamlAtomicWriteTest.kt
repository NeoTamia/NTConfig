package re.neotamia.config.yaml.test

import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigException
import re.neotamia.config.backup.BackupManager
import re.neotamia.config.migration.core.ConfigMigrationManager
import re.neotamia.config.yaml.registerYaml
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class YamlAtomicWriteTest {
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

    private fun assumePosix() {
        assumeTrue(tempDir.fileSystem.supportedFileAttributeViews().contains("posix"), "no POSIX permissions here")
    }

    private fun permissions(path: Path): String = PosixFilePermissions.toString(Files.getPosixFilePermissions(path))

    @Test
    fun `a rewritten file keeps its permissions`() {
        assumePosix()
        val directory = Files.createDirectory(tempDir.resolve("config"))
        for (mode in listOf("rw-------", "rw-r-----", "rw-rw-r--")) {
            val path = directory.resolve("secret.yml")
            Files.writeString(path, "port: 9090\n")
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(mode))

            newNtConfig().save(path, BasicConfig()).close()

            assertEquals(mode, permissions(path))
            assertEquals("port: 8080", path.readText().trim())
            assertEquals(listOf(path), directory.listDirectoryEntries(), "no temporary file is left behind")
        }
    }

    @Test
    fun `a leftover temporary file of an older version is left untouched`() {
        assumePosix()
        val directory = Files.createDirectory(tempDir.resolve("config"))
        val path = directory.resolve("secret.yml")
        Files.writeString(path, "port: 9090\n")
        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"))
        // What an interrupted save of an older version left behind, readable by everyone. Each
        // save now writes a temporary file of its own, so the leftover is never reused.
        val leftover = directory.resolve("secret.new.tmp.yml")
        Files.writeString(leftover, "half a fi")
        Files.setPosixFilePermissions(leftover, PosixFilePermissions.fromString("rw-rw-rw-"))

        newNtConfig().save(path, BasicConfig()).close()

        assertEquals("rw-------", permissions(path))
        assertEquals("port: 8080", path.readText().trim())
        assertEquals("half a fi", leftover.readText(), "the leftover is left as it is")
        assertEquals(setOf(path, leftover), directory.listDirectoryEntries().toSet())
    }

    @Test
    fun `a symbolic link is kept and the file it points to is replaced`() {
        assumePosix()
        val realDirectory = Files.createDirectory(tempDir.resolve("real"))
        val linkDirectory = Files.createDirectory(tempDir.resolve("links"))
        val target = realDirectory.resolve("config.yml")
        Files.writeString(target, "port: 9090\nprot: 8080\n")
        Files.setPosixFilePermissions(target, PosixFilePermissions.fromString("rw-r-----"))
        val link = Files.createSymbolicLink(linkDirectory.resolve("config.yml"), Path.of("../real/config.yml"))
        val reported = mutableListOf<List<String>>()
        val reportedFiles = mutableListOf<Path>()
        val ntConfig = newNtConfig()
        ntConfig.setWarningHandler { warning ->
            reportedFiles.add(warning.file())
            reported.add(warning.unknownKeys())
        }

        ntConfig.save(link, BasicConfig()).close()

        assertTrue(Files.isSymbolicLink(link), "the link must stay a link")
        assertEquals(Path.of("../real/config.yml"), Files.readSymbolicLink(link))
        assertEquals("port: 8080", target.readText().trim())
        assertEquals("rw-r-----", permissions(target))
        assertEquals(listOf(listOf("$.prot")), reported)
        assertEquals(listOf(link), reportedFiles, "the file is reported by the path it was saved at")
        assertEquals(listOf(link), linkDirectory.listDirectoryEntries())
        assertEquals(listOf(target), realDirectory.listDirectoryEntries())
    }

    @Test
    fun `later saves of the returned configuration keep the permissions`() {
        assumePosix()
        val directory = Files.createDirectory(tempDir.resolve("config"))
        val path = directory.resolve("secret.yml")
        Files.writeString(path, "port: 9090\n")
        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"))

        newNtConfig().save(path, BasicConfig()).use { fileConfig ->
            fileConfig.set<Int>("port", 1)
            fileConfig.save()
        }

        assertEquals("rw-------", permissions(path))
        assertEquals("port: 1", path.readText().trim())
        assertEquals(listOf(path), directory.listDirectoryEntries())
    }

    @Test
    fun `a read-only file is refused and left as it is`() {
        assumePosix()
        val directory = Files.createDirectory(tempDir.resolve("config"))
        val path = directory.resolve("readonly.yml")
        Files.writeString(path, "port: 9090\n")
        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("r--r--r--"))
        assumeFalse(Files.isWritable(path), "running with permissions that ignore read-only files")

        val failure = assertFailsWith<NTConfigException> { newNtConfig().save(path, BasicConfig()).close() }

        assertTrue(failure.message!!.contains(path.toString()), failure.message)
        assertIs<AccessDeniedException>(failure.cause?.cause, failure.stackTraceToString())
        assertEquals("port: 9090", path.readText().trim())
        assertEquals(listOf(path), directory.listDirectoryEntries(), "no temporary file is left behind")
    }

    @Test
    fun `a cycle of symbolic links is refused`() {
        assumePosix()
        val directory = Files.createDirectory(tempDir.resolve("config"))
        val first = directory.resolve("first.yml")
        val second = directory.resolve("second.yml")
        Files.createSymbolicLink(first, second.fileName)
        Files.createSymbolicLink(second, first.fileName)

        assertFailsWith<NTConfigException> { newNtConfig().save(first, BasicConfig()).close() }

        assertTrue(Files.isSymbolicLink(first) && Files.isSymbolicLink(second), "the links must stay links")
        assertEquals(setOf(first, second), directory.listDirectoryEntries().toSet())
    }

    @Test
    fun `migrateAndLoad writes through a symbolic link`() {
        assumePosix()
        val target = tempDir.resolve("real.yml")
        val link = Files.createSymbolicLink(tempDir.resolve("config.yml"), target)

        val result = newNtConfig().migrateAndLoad(link, BasicConfig::class.java, BasicConfig())

        assertEquals(8080, result.config().port)
        assertTrue(Files.isSymbolicLink(link), "the link must stay a link")
        assertEquals("port: 8080", target.readText().trim())
    }
}
