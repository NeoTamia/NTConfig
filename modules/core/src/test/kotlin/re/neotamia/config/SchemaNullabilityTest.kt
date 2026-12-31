package re.neotamia.config

import org.junit.jupiter.api.Test
import re.neotamia.config.typeuse.TypeUseNullableModel
import re.neotamia.nightconfig.core.NullObject
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Target(AnnotationTarget.FIELD)
@Retention(AnnotationRetention.RUNTIME)
annotation class Nullable

class NullabilityModel {
    @field:Nullable
    var primitiveAnnotated: Int = 1
    var wrapperWithDefault: Int? = 3
    var textWithNullDefault: String? = null

    @field:Nullable
    var annotatedField: String = "a"

    @field:org.jetbrains.annotations.Nullable
    var jetbrains: String? = "c"
}

class SchemaNullabilityTest {
    private fun field(name: String) = NullabilityModel::class.java.getDeclaredField(name)

    @Test
    fun `a primitive is never nullable, even annotated`() {
        assertFalse(SchemaNullability.acceptsNull(field("primitiveAnnotated"), 1))
        assertFalse(SchemaNullability.acceptsNull(field("primitiveAnnotated"), null))
    }

    @Test
    fun `a wrapper with a non-null default is not nullable`() {
        assertFalse(SchemaNullability.acceptsNull(field("wrapperWithDefault"), 3))
    }

    @Test
    fun `a null default is nullable`() {
        assertTrue(SchemaNullability.acceptsNull(field("textWithNullDefault"), null))
        assertTrue(SchemaNullability.acceptsNull(field("textWithNullDefault"), NullObject.NULL_OBJECT))
    }

    @Test
    fun `a runtime Nullable on the field makes it nullable`() {
        assertTrue(SchemaNullability.acceptsNull(field("annotatedField"), "a"))
    }

    @Test
    fun `a runtime Nullable on the type use makes it nullable`() {
        assertTrue(SchemaNullability.acceptsNull(TypeUseNullableModel::class.java.getDeclaredField("typeUse"), "b"))
    }

    @Test
    fun `the class-retained JetBrains Nullable is invisible`() {
        assertFalse(SchemaNullability.acceptsNull(field("jetbrains"), "c"))
    }
}
