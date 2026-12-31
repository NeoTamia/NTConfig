package re.neotamia.config

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import re.neotamia.schema.Schemas
import java.lang.reflect.Field
import java.lang.reflect.Type
import java.math.BigDecimal
import java.math.BigInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Suppress("unused")
class BoundsModel {
    var aByte: Byte = 0
    var aShort: Short = 0
    var anInt: Int = 0
    var aLong: Long = 0
    var aFloat: Float = 0f
    var aDouble: Double = 0.0
    var aBigInteger: BigInteger = BigInteger.ZERO
    var aBigDecimal: BigDecimal = BigDecimal.ZERO
    var byteWrapper: Byte? = 0
    var shortWrapper: Short? = 0
    var intWrapper: Int? = 0
    var longWrapper: Long? = 0
    var floatWrapper: Float? = 0f
}

class SchemaFieldContributorsTest {
    private fun field(name: String): Field = BoundsModel::class.java.getDeclaredField(name)

    private fun capacity(name: String): NumericBounds {
        val field = field(name)
        return SchemaFieldContributors.bounds(field, field.genericType)
    }

    private fun assertBounds(
        min: Any?,
        max: Any?,
        bounds: NumericBounds,
    ) {
        assertEquals(min?.let { BigDecimal(it.toString()) }, bounds.minimum().orElse(null))
        assertEquals(max?.let { BigDecimal(it.toString()) }, bounds.maximum().orElse(null))
    }

    @Test
    fun `integer types and their wrappers get the capacity of their type`() {
        assertBounds(-128, 127, capacity("aByte"))
        assertBounds(-128, 127, capacity("byteWrapper"))
        assertBounds(Short.MIN_VALUE, Short.MAX_VALUE, capacity("aShort"))
        assertBounds(Short.MIN_VALUE, Short.MAX_VALUE, capacity("shortWrapper"))
        assertBounds(Int.MIN_VALUE, Int.MAX_VALUE, capacity("anInt"))
        assertBounds(Int.MIN_VALUE, Int.MAX_VALUE, capacity("intWrapper"))
        assertBounds(Long.MIN_VALUE, Long.MAX_VALUE, capacity("aLong"))
        assertBounds(Long.MIN_VALUE, Long.MAX_VALUE, capacity("longWrapper"))
    }

    @Test
    fun `a float is bounded by its largest finite value, as its decimal text`() {
        // Float.toString, as SchemaJsonValues and NTSchema convert a Float: the exact binary expansion
        // is smaller than 3.4028235E+38, which would put Float.MAX_VALUE itself out of range.
        val max = BigDecimal(Float.MAX_VALUE.toString())
        for (name in listOf("aFloat", "floatWrapper")) {
            val bounds = capacity(name)
            assertEquals(max.negate(), bounds.minimum().get())
            assertEquals(max, bounds.maximum().get())
        }
    }

    @Test
    fun `the largest float defaults lie inside the float bounds`() {
        val bounds = capacity("aFloat")
        for (value in listOf(Float.MAX_VALUE, -Float.MAX_VALUE)) {
            val json = SchemaJsonValues.toJson(value) as BigDecimal
            assertTrue(json >= bounds.minimum().get() && json <= bounds.maximum().get(), "$value -> $json")
        }
    }

    @Test
    fun `rounding inwards for an integer can empty the bounds, refused with the owner`() {
        val error =
            assertThrows<IllegalStateException> {
                NumericBounds.of(BigDecimal("0.2"), BigDecimal("0.8")).applyTo(Schemas.integer(), "the field x")
            }
        assertTrue(error.message!!.contains("the field x"), error.message)
    }

    @Test
    fun `bounds compare by numeric value`() {
        assertEquals(NumericBounds.of(BigDecimal("1.0"), BigDecimal("2")), NumericBounds.of(BigDecimal("1"), BigDecimal("2.00")))
        assertEquals(
            NumericBounds.of(BigDecimal("1.0"), null).hashCode(),
            NumericBounds.of(BigDecimal("1"), null).hashCode(),
        )
    }

    @Test
    fun `double and the arbitrary-precision numbers are unbounded`() {
        for (name in listOf("aDouble", "aBigInteger", "aBigDecimal")) {
            val bounds = capacity(name)
            assertFalse(bounds.minimum().isPresent, name)
            assertFalse(bounds.maximum().isPresent, name)
        }
    }

    @Test
    fun `intersect keeps the intersection`() {
        val intBounds = capacity("anInt")
        assertBounds(1, 65535, intBounds.intersect(NumericBounds.of(BigDecimal.ONE, BigDecimal(65535)), "port"))
        assertBounds(0, Int.MAX_VALUE, intBounds.intersect(NumericBounds.of(BigDecimal.ZERO, BigDecimal("5000000000")), "count"))
        assertBounds(5, null, NumericBounds.unbounded().intersect(NumericBounds.of(BigDecimal(5), null), "x"))
        assertBounds(null, 7, NumericBounds.of(null, BigDecimal(7)).intersect(NumericBounds.unbounded(), "x"))
        assertBounds(5, 7, NumericBounds.of(BigDecimal(5), null).intersect(NumericBounds.of(null, BigDecimal(7)), "x"))
    }

    @Test
    fun `contributors run in list order, each receiving the previous bounds`() {
        val seen = mutableListOf<String>()
        val first =
            SchemaFieldContributors.Contributor { _: Field, _: Type, current: NumericBounds ->
                seen += "first ${current.minimum().orElse(null)}"
                current.intersect(NumericBounds.of(BigDecimal(10), null), "anInt")
            }
        val second =
            SchemaFieldContributors.Contributor { _: Field, _: Type, current: NumericBounds ->
                seen += "second ${current.minimum().orElse(null)}"
                current.intersect(NumericBounds.of(null, BigDecimal(20)), "anInt")
            }
        val field = field("anInt")

        val bounds = SchemaFieldContributors.bounds(listOf(first, second), field, field.genericType)

        assertEquals(listOf("first null", "second 10"), seen)
        assertBounds(10, 20, bounds)
    }

    @Test
    fun `the capacity contributor comes first in the default list`() {
        val field = field("anInt")
        val after =
            SchemaFieldContributors.Contributor { _: Field, _: Type, current: NumericBounds ->
                assertEquals(BigDecimal(Int.MAX_VALUE), current.maximum().get())
                current
            }
        val bounds = SchemaFieldContributors.bounds(SchemaFieldContributors.DEFAULT + after, field, field.genericType)
        assertBounds(Int.MIN_VALUE, Int.MAX_VALUE, bounds)
    }

    @Test
    fun `an empty intersection is refused with the field`() {
        val field = field("anInt")
        val declared =
            SchemaFieldContributors.Contributor { f: Field, _: Type, current: NumericBounds ->
                current
                    .intersect(NumericBounds.of(BigDecimal(10), null), SchemaFieldContributors.describe(f))
                    .intersect(NumericBounds.of(null, BigDecimal(5)), SchemaFieldContributors.describe(f))
            }

        val error =
            assertThrows<IllegalStateException> {
                SchemaFieldContributors.bounds(listOf(declared), field, field.genericType)
            }
        assertTrue(error.message!!.contains("anInt"), error.message)
        assertTrue(error.message!!.contains("BoundsModel"), error.message)
    }
}
