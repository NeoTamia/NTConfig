package re.neotamia.config

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UserCommentsHeaderTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `header keeps the indentation of the comment lines`() {
        val path = tempDir.resolve("indented.yml")
        Files.writeString(path, "#   indented header\n\nname: value\n")

        assertEquals("  indented header", UserComments.readFileHeader(path))
    }

    @Test
    fun `header keeps the internal indentation of a multi line block`() {
        val path = tempDir.resolve("indented-block.yml")
        Files.writeString(path, "#   indented header\n# plain header\n\nname: value\n")

        assertEquals("  indented header\nplain header", UserComments.readFileHeader(path))
    }

    @Test
    fun `a leading block without a blank line is not a header`() {
        val path = tempDir.resolve("no-header.yml")
        Files.writeString(path, "# first key comment\nname: value\n")

        assertNull(UserComments.readFileHeader(path))
    }
}
