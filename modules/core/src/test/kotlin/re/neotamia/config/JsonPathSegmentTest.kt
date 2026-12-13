package re.neotamia.config

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class JsonPathSegmentTest {
    @Test
    fun `plain keys keep the dot notation`() {
        assertEquals(".port", UnknownKeyDetector.segment("port"))
        assertEquals(".server-port", UnknownKeyDetector.segment("server-port"))
        assertEquals("._private", UnknownKeyDetector.segment("_private"))
        assertEquals(".v2", UnknownKeyDetector.segment("v2"))
    }

    @Test
    fun `other keys use the bracket notation`() {
        assertEquals("['a.b']", UnknownKeyDetector.segment("a.b"))
        assertEquals("['my key']", UnknownKeyDetector.segment("my key"))
        assertEquals("['a[0]']", UnknownKeyDetector.segment("a[0]"))
        assertEquals("['1st']", UnknownKeyDetector.segment("1st"))
        assertEquals("['-flag']", UnknownKeyDetector.segment("-flag"))
        assertEquals("['']", UnknownKeyDetector.segment(""))
        assertEquals("['clé']", UnknownKeyDetector.segment("clé"))
    }

    @Test
    fun `quotes and backslashes are escaped`() {
        assertEquals("""['it\'s']""", UnknownKeyDetector.segment("it's"))
        assertEquals("""['back\\slash']""", UnknownKeyDetector.segment("""back\slash"""))
    }
}
