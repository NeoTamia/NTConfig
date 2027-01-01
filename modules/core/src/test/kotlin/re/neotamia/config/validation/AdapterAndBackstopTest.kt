package re.neotamia.config.validation

import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigCategories
import re.neotamia.config.NTConfigValidationException
import re.neotamia.nightconfig.core.serde.ObjectDeserializer
import re.neotamia.nightconfig.core.serde.ObjectDeserializerBuilder
import re.neotamia.nightconfig.core.serde.ObjectSerializer
import re.neotamia.nightconfig.core.serde.SerdeException
import re.neotamia.nightconfig.core.serde.ValueDeserializer
import re.neotamia.nightconfig.core.serde.ValueDeserializerProvider
import re.neotamia.nightconfig.json.JsonFormat
import re.neotamia.nightconfig.toml.TomlFormat
import re.neotamia.nightconfig.yaml.YamlFormat
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Adapter errors and a deserialization that refuses what the report accepted (R4, R8 of spec 002). */
class AdapterAndBackstopTest {
    @TempDir
    lateinit var tempDir: Path

    /** A value of a type no standard provider claims: a model section. */
    class Port {
        var value: Int = 1
    }

    class Item {
        var port: Port = Port()
    }

    /** A kebab-case key holding a list of items. */
    class ListModel {
        var serverList: List<Item> = listOf(Item(), Item())
    }

    /** A root field whose type the throwing provider claims. */
    class GadgetRoot {
        var gadget: Port = Port()
        var name: String = "n"
    }

    /** The same type in a nested section. */
    class GadgetSection {
        var section: GadgetRoot = GadgetRoot()
    }

    private fun ntConfig(builder: ObjectDeserializerBuilder): NTConfig {
        val ntConfig = NTConfig(ObjectSerializer.builder(), builder)
        ntConfig.registerFormat(YamlFormat.defaultInstance(), "yml")
        ntConfig.registerFormat(JsonFormat.fancyInstance(), "json")
        ntConfig.registerFormat(TomlFormat.instance(), "toml")
        return ntConfig
    }

    /** A provider whose deserializer of [Port] throws for the value 2, as [failure] gives it. */
    private fun throwingPort(failure: (Any?) -> Exception): ValueDeserializerProvider<Any, Any> =
        ValueDeserializerProvider { _, type ->
            if (type.satisfyingRawType.orElse(null) != Port::class.java) {
                null
            } else {
                ValueDeserializer<Any, Any> { value, _, _ -> throw failure(value) }
            }
        }

    @Test
    fun anAdapterThatRefusesTheValueGivesOneAnomalyPerField() {
        val file = writeFile(tempDir, "adapted.yml", "first: bad\nsecond: bad\n")
        val ntConfig = validationNtConfig().also { it.registerTypeAdapter(TokenAdapter()) }

        val exception = assertFailsWith<NTConfigValidationException> { ntConfig.load(file, AdaptedModel::class.java) }

        val errors = exception.report().errors()
        assertEquals(listOf("$.first", "$.second"), errors.map { it.path().toString() })
        assertTrue(errors.all { it.category() == NTConfigCategories.ADAPTER })
        assertTrue(errors.all { it.message().contains("the token adapter refuses \"bad\"") }, errors.toString())
    }

    @Test
    fun aFailedAssertionIsReportedByTheBackstopFirstFailureOnly() {
        // Interim state of phases 2 and 3 (research R9): night-config stops at the first failed assertion.
        val file = writeFile(tempDir, "asserted.yml", "first: \"\"\nsecond: \"\"\n")

        val exception = assertFailsWith<NTConfigValidationException> { validationNtConfig().load(file, AssertedModel::class.java) }

        val error = exception.report().errors().single()
        assertEquals(NTConfigCategories.ASSERTION, error.category())
        assertEquals("$.first", error.path().toString())
    }

    @Test
    fun aRefusedValueInAListIsReportedAtTheList() {
        val builder = ObjectDeserializer.builder().withDeserializerProvider(throwingPort { IllegalStateException("port refused") })
        val file = writeFile(tempDir, "list.yml", "server-list:\n  - port:\n      value: 1\n  - port:\n      value: 2\n")

        val exception = assertFailsWith<NTConfigValidationException> { ntConfig(builder).load(file, ListModel::class.java) }

        val error = exception.report().errors().single()
        assertEquals(NTConfigCategories.DESERIALIZATION, error.category())
        assertEquals("$['server-list']", error.path().toString())
        assertTrue(error.message().contains("port refused"), error.message())
    }

    @Test
    fun aChainThatCannotBeMappedIsReportedAtTheRoot() {
        val builder =
            ObjectDeserializer.builder().withDeserializerProvider(
                throwingPort { SerdeException("Error in field `com.example.Foreign.thing`") },
            )
        val file = writeFile(tempDir, "foreign.yml", "gadget:\n  value: 1\nname: n\n")

        val exception = assertFailsWith<NTConfigValidationException> { ntConfig(builder).load(file, GadgetRoot::class.java) }

        val error = exception.report().errors().single()
        assertEquals(NTConfigCategories.DESERIALIZATION, error.category())
        assertEquals("$", error.path().toString())
    }

    @Test
    fun aValueDeserializerThatThrowsIsReportedAtItsKey() {
        val builder = ObjectDeserializer.builder().withDeserializerProvider(throwingPort { IllegalArgumentException("no gadget") })
        val file = writeFile(tempDir, "gadget.yml", "gadget:\n  value: 1\nname: n\n")

        val exception = assertFailsWith<NTConfigValidationException> { ntConfig(builder).load(file, GadgetRoot::class.java) }

        val error = exception.report().errors().single()
        assertEquals(NTConfigCategories.DESERIALIZATION, error.category())
        assertEquals("$.gadget", error.path().toString())
    }

    /** A provider whose `provide` itself throws for [Port]: it runs outside the try of the field loop. */
    private val throwingProvide =
        ValueDeserializerProvider<Any, Any> { _, type ->
            check(type.satisfyingRawType.orElse(null) != Port::class.java) { "no provider for ports" }
            null
        }

    @Test
    fun aProviderThatThrowsForARootFieldIsReportedAtTheRoot() {
        val file = writeFile(tempDir, "provide.yml", "gadget:\n  value: 1\nname: n\n")

        val exception =
            assertFailsWith<NTConfigValidationException> {
                ntConfig(ObjectDeserializer.builder().withDeserializerProvider(throwingProvide)).load(file, GadgetRoot::class.java)
            }

        val error = exception.report().errors().single()
        assertEquals(NTConfigCategories.DESERIALIZATION, error.category())
        assertEquals("$", error.path().toString())
        assertTrue(error.message().contains("check the null values of the file"), error.message())
    }

    @Test
    fun aProviderThatThrowsForANestedFieldIsReportedAtItsSection() {
        val file = writeFile(tempDir, "nested.yml", "section:\n  gadget:\n    value: 1\n  name: n\n")

        val exception =
            assertFailsWith<NTConfigValidationException> {
                ntConfig(ObjectDeserializer.builder().withDeserializerProvider(throwingProvide)).load(file, GadgetSection::class.java)
            }

        val error = exception.report().errors().single()
        assertEquals(NTConfigCategories.DESERIALIZATION, error.category())
        assertEquals("$.section", error.path().toString())
    }

    @Test
    fun aFilledDefaultThatFailsItsAssertionIsReportedWithItsSource() {
        val file = writeFile(tempDir, "unnamed.yml", "port: 2\n")

        val exception =
            assertFailsWith<NTConfigValidationException> { validationNtConfig().load(file, DefaultFillTest.EmptyNameRoot::class.java) }

        val error = exception.report().errors().single()
        assertEquals(NTConfigCategories.ASSERTION, error.category())
        assertEquals("$.name", error.path().toString())
        assertTrue(error.message().contains("(from the defaults of EmptyNameRoot)"), error.message())
    }
}
