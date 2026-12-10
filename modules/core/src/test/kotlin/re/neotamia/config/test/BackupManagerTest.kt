package re.neotamia.config.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.backup.BackupManager
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class BackupManagerTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `two backups of different contents in the same second give two files`() {
        val backupDirectory = tempDir.resolve("backups")
        val manager = BackupManager(backupDirectory)
        val configPath = tempDir.resolve("config.yml")

        Files.writeString(configPath, "name: first\n")
        val first = requireNotNull(manager.createBackup(configPath, "unknown-keys"))

        Files.writeString(configPath, "name: second\n")
        val second = requireNotNull(manager.createBackup(configPath, "unknown-keys"))

        assertNotEquals(first, second)
        assertEquals(2, backupDirectory.listDirectoryEntries().size)
        assertEquals("name: first\n", first.readText())
        assertEquals("name: second\n", second.readText())
    }

    @Test
    fun `same content gives a single backup`() {
        val backupDirectory = tempDir.resolve("backups")
        val manager = BackupManager(backupDirectory)
        val configPath = tempDir.resolve("config.yml")

        Files.writeString(configPath, "name: same\n")
        val first = requireNotNull(manager.createBackup(configPath, "unknown-keys"))
        Files.writeString(configPath, "name: same\n")
        val second = requireNotNull(manager.createBackup(configPath, "unknown-keys"))

        assertEquals(first, second)
        assertEquals(1, backupDirectory.listDirectoryEntries().size)
    }

    @Test
    fun `backup name keeps the version suffix and adds a content hash`() {
        val manager = BackupManager(tempDir.resolve("backups"))
        val configPath = tempDir.resolve("config.yml")
        Files.writeString(configPath, "name: value\n")

        val backup = requireNotNull(manager.createBackup(configPath, "v1"))

        assertTrue(backup.fileName.toString().startsWith("config_v1_"))
        assertTrue(backup.fileName.toString().endsWith(".yml"))
    }

    @Test
    fun `disabled backups create no file`() {
        val backupDirectory = tempDir.resolve("backups")
        val manager = BackupManager(backupDirectory, false)
        val configPath = tempDir.resolve("config.yml")
        Files.writeString(configPath, "name: value\n")

        assertEquals(null, manager.createBackup(configPath, "unknown-keys"))
        assertTrue(Files.notExists(backupDirectory))
    }

    @Test
    fun `an existing backup whose content differs is never overwritten`() {
        val backupDirectory = tempDir.resolve("backups")
        val manager = BackupManager(backupDirectory)
        val configPath = tempDir.resolve("config.yml")

        Files.writeString(configPath, "name: value\n")
        val first = requireNotNull(manager.createBackup(configPath, "unknown-keys"))
        Files.writeString(first, "corrupted\n")

        val second = requireNotNull(manager.createBackup(configPath, "unknown-keys"))

        assertNotEquals(first, second)
        assertEquals("name: value\n", second.readText())
        assertEquals("corrupted\n", first.readText())
        assertEquals(2, backupDirectory.listDirectoryEntries().size)
    }

    @Test
    fun `a backup leaves no temporary file behind`() {
        val backupDirectory = tempDir.resolve("backups")
        val manager = BackupManager(backupDirectory)
        val configPath = tempDir.resolve("config.yml")
        Files.writeString(configPath, "name: value\n")

        val backup = requireNotNull(manager.createBackup(configPath, "unknown-keys"))

        assertEquals(listOf(backup), backupDirectory.listDirectoryEntries())
    }

    @Test
    fun `a pre-created backup is never overwritten and the suffix advances`() {
        val backupDirectory = tempDir.resolve("backups")
        val manager = BackupManager(backupDirectory)
        val configPath = tempDir.resolve("config.yml")
        Files.writeString(configPath, "name: value\n")

        val base = requireNotNull(manager.createBackup(configPath, "unknown-keys"))
        Files.writeString(base, "first\n")

        val next = requireNotNull(manager.createBackup(configPath, "unknown-keys"))
        assertEquals("name: value\n", next.readText())
        assertEquals("first\n", base.readText())
        assertEquals(base.fileName.toString().replace(".yml", "") + "-1.yml", next.fileName.toString())

        Files.writeString(next, "second\n")

        val third = requireNotNull(manager.createBackup(configPath, "unknown-keys"))
        assertEquals("name: value\n", third.readText())
        assertEquals("first\n", base.readText())
        assertEquals("second\n", next.readText())
    }

    @Test
    fun `a name held by something that is not a file advances the suffix`() {
        val backupDirectory = tempDir.resolve("backups")
        val manager = BackupManager(backupDirectory)
        val configPath = tempDir.resolve("config.yml")
        Files.writeString(configPath, "name: value\n")

        val first = requireNotNull(manager.createBackup(configPath, "unknown-keys"))
        Files.delete(first)
        Files.createDirectory(first)

        val second = requireNotNull(manager.createBackup(configPath, "unknown-keys"))

        assertNotEquals(first, second)
        assertEquals("name: value\n", second.readText())
        assertTrue(Files.isDirectory(first))
        assertEquals(setOf(first, second), backupDirectory.listDirectoryEntries().toSet())
    }

    /** Two different contents whose 8 hexadecimal hash characters are the same. */
    private fun collidingContents(): Pair<ByteArray, ByteArray> {
        val seen = HashMap<Int, ByteArray>()
        var index = 0
        while (true) {
            val content = "name: ${index++}\n".toByteArray()
            val digest = MessageDigest.getInstance("SHA-256").digest(content)
            val prefix = (digest[0].toInt() shl 24) or ((digest[1].toInt() and 0xff) shl 16) or
                ((digest[2].toInt() and 0xff) shl 8) or (digest[3].toInt() and 0xff)
            val previous = seen.putIfAbsent(prefix, content)
            if (previous != null) return previous to content
        }
    }

    @Test
    fun `a hash collision never reuses a backup of another content`() {
        val backupDirectory = tempDir.resolve("backups")
        val manager = BackupManager(backupDirectory)
        val configPath = tempDir.resolve("config.yml")
        val (first, second) = collidingContents()

        Files.write(configPath, first)
        val firstBackup = requireNotNull(manager.createBackup(configPath, "unknown-keys"))
        Files.write(configPath, second)
        val secondBackup = requireNotNull(manager.createBackup(configPath, "unknown-keys"))

        assertContentEquals(first, Files.readAllBytes(firstBackup))
        assertContentEquals(second, Files.readAllBytes(secondBackup))
        assertNotEquals(firstBackup, secondBackup)
    }
}
