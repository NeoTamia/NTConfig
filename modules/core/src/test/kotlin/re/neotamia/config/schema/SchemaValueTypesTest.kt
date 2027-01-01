package re.neotamia.config.schema

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import re.neotamia.config.migration.version.MigrationVersion
import re.neotamia.schema.validate.Path
import java.lang.reflect.InvocationTargetException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SchemaValueTypesTest {
    @Test
    fun `a base name must be non-blank RFC 3986 unreserved characters`() {
        for (base in listOf("", "  ", "my#plugin", "my plugin", "a/b", "a\\b", "50%", "a?b", "é")) {
            assertThrows<IllegalArgumentException>("base <$base>") { SchemaReference.of("schemas", base) }
        }
        for (base in listOf("myplugin", "My-Plugin_2.x~")) {
            assertEquals(base, SchemaReference.of("schemas", base).baseName())
        }
    }

    @Test
    fun `a base name must not be a Windows device name`() {
        for (base in listOf("NUL", "con", "Prn", "aux", "COM0", "COM1", "com9", "LPT0", "lpt9", "nul.x")) {
            assertThrows<IllegalArgumentException>("base <$base>") { SchemaReference.of("schemas", base) }
        }
        for (base in listOf("nul2", "console", "com10", "auxiliary")) {
            assertEquals(base, SchemaReference.of("schemas", base).baseName())
        }
    }

    @Test
    fun `a location must be non-blank, without backslash, query nor fragment`() {
        for (location in listOf(
            "",
            "  ",
            "schemas\\v1",
            "https://x/y?v=1",
            "https://x/y#a",
            "https://x/y?",
            "https://x/y#",
            "https://example.org/my schemas",
            "https://x/50%",
            " schemas ",
            "schemas\nfoo",
        )) {
            assertThrows<IllegalArgumentException>("location <$location>") { SchemaReference.of(location, "p") }
        }
    }

    @Test
    fun `a one-letter scheme is a Windows drive, refused`() {
        for (location in listOf("C:/schemas", "c:", "d:schemas")) {
            val error = assertThrows<IllegalArgumentException>(location) { SchemaReference.of(location, "p") }
            assertTrue(error.message!!.contains("file:///"), error.message)
        }
        assertTrue(SchemaReference.of("file:///C:/schemas", "p").isAbsolute)
    }

    @Test
    fun `an encoded location is a valid URI reference`() {
        assertEquals("https://example.org/my%20schemas", SchemaReference.of("https://example.org/my%20schemas", "p").location())
    }

    @Test
    fun `absolute and relative locations`() {
        assertTrue(SchemaReference.of("https://x/y", "p").isAbsolute)
        assertFalse(SchemaReference.of("schemas", "p").isAbsolute)
        assertFalse(SchemaReference.of("../schemas", "p").isAbsolute)
        assertEquals("../schemas", SchemaReference.of("../schemas", "p").location())
    }

    @Test
    fun `file names carry the version`() {
        val reference = SchemaReference.of("schemas", "myplugin")
        assertEquals("myplugin.schema.json", reference.fileName(null))
        assertEquals("myplugin-v3.schema.json", reference.fileName(MigrationVersion(3)))
        assertEquals("myplugin-v1.2.0.schema.json", reference.fileName(MigrationVersion("1.2.0")))
    }

    @Test
    fun `resolve joins with exactly one slash`() {
        assertEquals(
            "https://example.org/schemas/myplugin-v3.schema.json",
            SchemaReference.of("https://example.org/schemas", "myplugin").resolve(MigrationVersion(3)),
        )
        assertEquals(
            "https://example.org/schemas/myplugin-v1.2.0.schema.json",
            SchemaReference.of("https://example.org/schemas/", "myplugin").resolve(MigrationVersion("1.2.0")),
        )
        assertEquals("../schemas/myplugin.schema.json", SchemaReference.of("../schemas", "myplugin").resolve(null))
    }

    @Test
    fun `references have value equality`() {
        assertEquals(SchemaReference.of("schemas", "p"), SchemaReference.of("schemas", "p"))
        assertEquals(SchemaReference.of("schemas", "p").hashCode(), SchemaReference.of("schemas", "p").hashCode())
        assertNotEquals(SchemaReference.of("schemas", "p"), SchemaReference.of("schemas", "q"))
        assertNotEquals(SchemaReference.of("schemas", "p"), SchemaReference.of("other", "p"))
    }

    @Test
    fun `reference styles refuse a blank argument and compare by value`() {
        assertThrows<IllegalArgumentException> { SchemaReferenceStyle.headerLine(" ") }
        assertThrows<IllegalArgumentException> { SchemaReferenceStyle.rootKey("") }
        assertThrows<IllegalArgumentException> { SchemaReferenceStyle.headerLine("a\nb=") }
        assertThrows<IllegalArgumentException> { SchemaReferenceStyle.headerLine("a\rb=") }
        assertEquals(SchemaReferenceStyle.none(), SchemaReferenceStyle.none())
        assertEquals(SchemaReferenceStyle.rootKey("\$schema"), SchemaReferenceStyle.rootKey("\$schema"))
        assertEquals("\$schema", (SchemaReferenceStyle.rootKey("\$schema") as SchemaReferenceStyle.RootKey).key())
        assertEquals("p=", (SchemaReferenceStyle.headerLine("p=") as SchemaReferenceStyle.HeaderLine).prefix())
    }

    @Test
    fun `a warning refuses null components`() {
        val path = Path.root()
        val reason = SchemaWarning.Reason.ABSTRACT_TYPE
        // Through reflection: the components are @NotNull, which Kotlin enforces at compile time.
        val constructor =
            SchemaWarning::class.java.getConstructor(Path::class.java, String::class.java, SchemaWarning.Reason::class.java, String::class.java)
        val valid = arrayOf<Any?>(path, "T", reason, "m")
        for (index in valid.indices) {
            val arguments = valid.copyOf()
            arguments[index] = null
            val error = assertThrows<InvocationTargetException> { constructor.newInstance(*arguments) }
            assertTrue(error.cause is NullPointerException, "component $index")
        }
        assertEquals(path, SchemaWarning(path, "T", reason, "m").path())
    }
}
