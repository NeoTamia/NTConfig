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

    @Test
    fun `control characters are escaped`() {
        assertEquals("""['a\nb']""", UnknownKeyDetector.segment("a\nb"))
        assertEquals("""['a\tb']""", UnknownKeyDetector.segment("a\tb"))
        assertEquals("""['a\rb']""", UnknownKeyDetector.segment("a\rb"))
        assertEquals("""['a\bb']""", UnknownKeyDetector.segment("a\bb"))
        assertEquals("""['a\fb']""", UnknownKeyDetector.segment("a\u000Cb"))
        assertEquals("""['a\u0001b']""", UnknownKeyDetector.segment("a\u0001b"))
        assertEquals("""['a\u001fb']""", UnknownKeyDetector.segment("a\u001Fb"))
    }
}
