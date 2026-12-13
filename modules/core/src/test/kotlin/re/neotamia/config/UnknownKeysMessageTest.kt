package re.neotamia.config

import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UnknownKeysMessageTest {
    private val configPath: Path = Path.of("config.yml")
    private val unknownPaths = listOf("$.prot", "$.server.prot")

    @Test
    fun `message lists the paths and the backup`() {
        val backup = Path.of("backups/config_unknown-keys_2024-01-01_00-00-00_deadbeef.yml")

        val message = NTConfig.describeUnknownKeys(configPath, unknownPaths, backup)

        assertContains(message, "$.prot")
        assertContains(message, "$.server.prot")
        assertContains(message, backup.toString())
        assertContains(message, "being removed")
    }

    @Test
    fun `message without a backup says the file did not exist`() {
        val message = NTConfig.describeUnknownKeys(configPath, unknownPaths, null)

        assertContains(message, "$.prot")
        assertContains(message, "being removed")
        assertTrue(message.contains("does not exist"), message)
        assertFalse(message.contains("backup of the original"), message)
    }
}
