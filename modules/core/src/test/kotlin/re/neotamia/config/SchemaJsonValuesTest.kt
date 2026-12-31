package re.neotamia.config

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import re.neotamia.nightconfig.core.Config
import re.neotamia.nightconfig.core.NullObject
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SchemaJsonValuesTest {
    @Test
    fun `a config becomes an ordered map, nested too`() {
        val config = Config.inMemory()
        config.set<Any>("zeta", 1)
        config.set<Any>("alpha", "a")
        val nested = Config.inMemory()
        nested.set<Any>("b", true)
        nested.set<Any>("a", 2L)
        config.set<Any>("nested", nested)

        val json = SchemaJsonValues.toJson(config)

        val map = json as Map<*, *>
        assertEquals(listOf("zeta", "alpha", "nested"), map.keys.toList())
        assertEquals(1, map["zeta"])
        assertEquals("a", map["alpha"])
        val nestedMap = map["nested"] as Map<*, *>
        assertEquals(listOf("b", "a"), nestedMap.keys.toList())
        assertEquals(true, nestedMap["b"])
        assertEquals(2L, nestedMap["a"])
    }

    @Test
    fun `a list stays a list, its items converted`() {
        val section = Config.inMemory()
        section.set<Any>("x", 'c')

        val json = SchemaJsonValues.toJson(listOf(1, "two", section, listOf(0.1f)))

        assertEquals(listOf(1, "two", mapOf("x" to "c"), listOf(BigDecimal("0.1"))), json)
    }

    @Test
    fun `null and the null object become null`() {
        assertNull(SchemaJsonValues.toJson(NullObject.NULL_OBJECT))
        assertNull(SchemaJsonValues.toJson(null))
        val config = Config.inMemory()
        config.set<Any>("empty", NullObject.NULL_OBJECT)
        val map = SchemaJsonValues.toJson(config) as Map<*, *>
        assertTrue(map.containsKey("empty"))
        assertNull(map["empty"])
    }

    @Test
    fun `a float goes through its decimal text`() {
        assertEquals(BigDecimal("0.1"), SchemaJsonValues.toJson(0.1f))
        assertEquals(BigDecimal("3.0"), SchemaJsonValues.toJson(3.0f))
    }

    @Test
    fun `a character becomes a one-character text`() {
        assertEquals("c", SchemaJsonValues.toJson('c'))
    }

    @Test
    fun `numbers, booleans and texts are kept`() {
        val values: List<Any> = listOf(1.toByte(), 2.toShort(), 3, 4L, 0.5, true, "text")
        for (value in values) {
            val json = SchemaJsonValues.toJson(value)
            assertEquals(value, json)
            assertEquals(value.javaClass, assertNotNull(json).javaClass)
        }
    }

    @Test
    fun `a non-finite number has no JSON value, alone or inside a section or a list`() {
        assertSame(SchemaJsonValues.NO_VALUE, SchemaJsonValues.toJson(Double.NaN))
        assertSame(SchemaJsonValues.NO_VALUE, SchemaJsonValues.toJson(Double.POSITIVE_INFINITY))
        assertSame(SchemaJsonValues.NO_VALUE, SchemaJsonValues.toJson(Float.NaN))
        assertSame(SchemaJsonValues.NO_VALUE, SchemaJsonValues.toJson(Float.NEGATIVE_INFINITY))

        val section = Config.inMemory()
        section.set<Any>("ok", 1)
        val inner = Config.inMemory()
        inner.set<Any>("bad", Double.POSITIVE_INFINITY)
        section.set<Any>("inner", inner)
        assertSame(SchemaJsonValues.NO_VALUE, SchemaJsonValues.toJson(section))

        assertSame(SchemaJsonValues.NO_VALUE, SchemaJsonValues.toJson(listOf(1.0, listOf(Double.NaN))))
    }

    @Test
    fun `the sentinel is not null`() {
        assertNotNull(SchemaJsonValues.NO_VALUE)
    }

    @Test
    fun `another object is refused with its class`() {
        val error = assertThrows<IllegalArgumentException> { SchemaJsonValues.toJson(StringBuilder("x")) }
        assertTrue(error.message!!.contains("java.lang.StringBuilder"), error.message)
    }
}
