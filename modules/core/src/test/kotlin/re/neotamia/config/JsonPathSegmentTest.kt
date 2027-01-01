package re.neotamia.config

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/**
 * The segments of the unknown-key paths. Since spec 002 they are those of NTSchema's `Path`, so a key has
 * one notation on a load (the report) and on a save (the detector): a hyphen takes the brackets, a letter
 * outside ASCII does not.
 */
class JsonPathSegmentTest {
    @Test
    fun `plain keys keep the dot notation`() {
        assertEquals(".port", UnknownKeyDetector.segment("port"))
        assertEquals("._private", UnknownKeyDetector.segment("_private"))
        assertEquals(".v2", UnknownKeyDetector.segment("v2"))
        assertEquals(".clé", UnknownKeyDetector.segment("clé"))
    }

    @Test
    fun `a segment is the one of the path of NTSchema`() {
        for (key in listOf("port", "server-port", "a.b", "my key", "it's", "a\nb", "\$schema", "clé")) {
            assertEquals(re.neotamia.schema.validate.Path.root().key(key).toString().substring(1), UnknownKeyDetector.segment(key))
        }
    }

    @Test
    fun `other keys use the bracket notation`() {
        assertEquals("['server-port']", UnknownKeyDetector.segment("server-port"))
        assertEquals("['a.b']", UnknownKeyDetector.segment("a.b"))
        assertEquals("['my key']", UnknownKeyDetector.segment("my key"))
        assertEquals("['a[0]']", UnknownKeyDetector.segment("a[0]"))
        assertEquals("['1st']", UnknownKeyDetector.segment("1st"))
        assertEquals("['-flag']", UnknownKeyDetector.segment("-flag"))
        assertEquals("['']", UnknownKeyDetector.segment(""))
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
