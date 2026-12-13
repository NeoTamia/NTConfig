package re.neotamia.config

import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertContains
import kotlin.test.assertFalse

class UnknownKeysMessageTest {
    private val configPath: Path = Path.of("config.yml")
    private val unknownPaths = listOf("$.prot", "$.server.prot")

    @Test
    fun `message lists the paths and the backup`() {
        val backup = Path.of("backups/config_unknown-keys_2024-01-01_00-00-00_deadbeef.yml")

        val message = NTConfig.describeUnknownKeys(configPath, unknownPaths, listOf(), backup)

        assertContains(message, "$.prot")
        assertContains(message, "$.server.prot")
        assertContains(message, backup.toString())
        assertContains(message, "being removed")
    }

    @Test
    fun `keys set in memory only are not said to be removed from the file`() {
        val message = NTConfig.describeUnknownKeys(configPath, listOf(), listOf("$.extra"), null)

        assertContains(message, "$.extra")
        assertContains(message, "not written")
        assertFalse(message.contains("removed from the file"), message)
        assertFalse(message.contains("backup"), message)
    }

    @Test
    fun `keys of the file and of memory are both described`() {
        val backup = Path.of("backups/config_unknown-keys.yml")

        val message = NTConfig.describeUnknownKeys(configPath, listOf("$.prot"), listOf("$.extra"), backup)

        assertContains(message, "$.prot. They are being removed from the file")
        assertContains(message, backup.toString())
        assertContains(message, "set in memory for config.yml: $.extra")
    }
}
