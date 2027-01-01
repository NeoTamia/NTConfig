package re.neotamia.config

import org.junit.jupiter.api.Test
import re.neotamia.schema.Metadata
import re.neotamia.schema.Schemas
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class SchemaCommentsTest {
    private fun metadataOf(comment: String?): Metadata {
        val builder = Schemas.string()
        SchemaComments.apply(builder, comment)
        return builder.build().metadata()
    }

    @Test
    fun `a null or blank comment gives no description`() {
        for (comment in listOf(null, "", "   ", "\n \n")) {
            val metadata = metadataOf(comment)
            assertFalse(metadata.description().isPresent, "description of <$comment>")
            assertFalse(metadata.markdownDescription().isPresent, "markdown of <$comment>")
        }
    }

    @Test
    fun `one line gives the same description and markdown`() {
        val metadata = metadataOf("The name of the server")
        assertEquals("The name of the server", metadata.description().get())
        assertEquals("The name of the server", metadata.markdownDescription().get())
    }

    @Test
    fun `several lines keep their breaks, hard breaks in markdown`() {
        val metadata = metadataOf("first\nsecond\nthird")
        assertEquals("first\nsecond\nthird", metadata.description().get())
        assertEquals("first\\\nsecond\\\nthird", metadata.markdownDescription().get())
    }

    @Test
    fun `markdown punctuation is escaped in the markdown only`() {
        val text = """a*b_c`d[e]f#g<h>i\j"""
        val metadata = metadataOf(text)
        assertEquals(text, metadata.description().get())
        assertEquals("""a\*b\_c\`d\[e\]f\#g\<h\>i\\j""", metadata.markdownDescription().get())
    }

    @Test
    fun `trailing spaces of a line are dropped`() {
        val metadata = metadataOf("first  \nsecond \t")
        assertEquals("first\nsecond", metadata.description().get())
        assertEquals("first\\\nsecond", metadata.markdownDescription().get())
    }

    @Test
    fun `leading and trailing empty lines are dropped`() {
        val metadata = metadataOf("\n\nfirst\n\nsecond\n \n")
        assertEquals("first\n\nsecond", metadata.description().get())
        assertEquals("first\\\n\\\nsecond", metadata.markdownDescription().get())
    }

    @Test
    fun `carriage returns are line breaks`() {
        assertEquals("a\nb\nc", metadataOf("a\r\nb\rc").description().get())
    }

    @Test
    fun `entities and line-leading block markers are escaped in the markdown`() {
        assertEquals("""a \&amp; b""", metadataOf("a &amp; b").markdownDescription().get())
        assertEquals("""\- item""", metadataOf("- item").markdownDescription().get())
        assertEquals("""\+ item""", metadataOf("+ item").markdownDescription().get())
        assertEquals("""\===""", metadataOf("===").markdownDescription().get())
        assertEquals("""\# title""", metadataOf("# title").markdownDescription().get())
        assertEquals("""12\. step""", metadataOf("12. step").markdownDescription().get())
        assertEquals("""3\) step""", metadataOf("3) step").markdownDescription().get())
        assertEquals("in-line - and 1. stay", metadataOf("in-line - and 1. stay").markdownDescription().get())
        assertEquals("""\~\~\~""", metadataOf("~~~").markdownDescription().get())
        assertEquals("""\~\~struck\~\~""", metadataOf("~~struck~~").markdownDescription().get())
        assertEquals("""\|---\|""", metadataOf("|---|").markdownDescription().get())
    }

    @Test
    fun `leading spaces are trimmed in the markdown only, never a code block`() {
        val metadata = metadataOf("    indented")
        assertEquals("    indented", metadata.description().get())
        assertEquals("indented", metadata.markdownDescription().get())
        assertEquals("""\- x""", metadataOf("  - x").markdownDescription().get())
    }
}
