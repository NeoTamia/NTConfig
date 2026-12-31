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
}
