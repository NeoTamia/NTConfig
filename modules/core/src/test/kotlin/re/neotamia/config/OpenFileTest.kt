package re.neotamia.config

import org.junit.jupiter.api.io.TempDir
import re.neotamia.nightconfig.yaml.YamlFormat
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A validated load never creates a missing file, even one deleted after its existence check (spec 002, R27). */
class OpenFileTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun aFileDeletedBeforeTheReadIsReportedMissingAndNotCreated() {
        NTConfig().registerFormat(YamlFormat.defaultInstance(), "yml")
        val file = tempDir.resolve("gone.yml")

        val exception = assertFailsWith<NTConfigException> { NTConfig.openFile(file, true).use { NTConfig.readFile(it) } }

        assertTrue(exception.message!!.contains("does not exist"), exception.message)
        assertFalse(Files.exists(file))
    }
}
