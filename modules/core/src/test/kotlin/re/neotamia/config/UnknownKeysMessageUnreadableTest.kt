package re.neotamia.config

import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertContains

class UnknownKeysMessageUnreadableTest {
    @Test
    fun `unreadable message gives the parse error and the backup`() {
        val configPath = Path.of("config.yml")
        val backup = Path.of("backups/config_unreadable_2024-01-01_00-00-00_deadbeef.yml")
        val error = IllegalArgumentException("YAML parsing with comments failed")

        val message = NTConfig.describeUnreadableFile(configPath, error, backup)

        assertContains(message, "config.yml")
        assertContains(message, "YAML parsing with comments failed")
        assertContains(message, backup.toString())
    }
}
