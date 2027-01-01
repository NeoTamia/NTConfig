package re.neotamia.config.validation

import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigCategories
import re.neotamia.config.NTConfigException
import re.neotamia.config.NTConfigWarning
import re.neotamia.config.Strictness
import re.neotamia.config.saveable.Saveable
import re.neotamia.nightconfig.core.Config
import re.neotamia.nightconfig.core.UnmodifiableConfig
import re.neotamia.nightconfig.core.serde.DeserializerContext
import re.neotamia.nightconfig.core.serde.ObjectDeserializer
import re.neotamia.nightconfig.core.serde.ObjectSerializer
import re.neotamia.nightconfig.core.serde.SerializerContext
import re.neotamia.nightconfig.core.serde.TypeAdapter
import re.neotamia.nightconfig.core.serde.ValueDeserializer
import re.neotamia.nightconfig.core.serde.ValueDeserializerProvider
import re.neotamia.nightconfig.yaml.YamlFormat
import re.neotamia.schema.validate.Category
import re.neotamia.schema.validate.Severity
import java.lang.reflect.Type
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Validating a file without loading it (FR-001, contract java-api `validate`, R11, R18 of spec 002). */
class ValidateApiTest {
    @TempDir
    lateinit var tempDir: Path

    private val warnings = mutableListOf<NTConfigWarning>()

    private fun ntConfig(): NTConfig = validationNtConfig().also { it.setWarningHandler { warning -> warnings.add(warning) } }

    /** A model without a public no-argument constructor. */
    class NoDefaultCtorModel(
        var name: String,
    ) {
        var port: Int = 25565
    }

    /** A model whose no-argument constructor refuses a second instance. */
    class SingletonModel {
        var name: String = "single"

        init {
            check(!built) { "a second instance is refused" }
            built = true
        }

        companion object {
            var built = false
        }
    }

    /** A model whose only no-argument constructor is private. */
    class PrivateCtorModel private constructor() {
        var name: String = "private"

        companion object {
            fun create(): PrivateCtorModel = PrivateCtorModel()
        }
    }

    /** A Saveable root without a public no-argument constructor. */
    class NoCtorSaveable(
        var name: String,
    ) : Saveable {
        override fun save(config: Config) {
            config.set<Any>("name", name)
        }

        override fun load(config: UnmodifiableConfig) {
            name = config.getOrElse("name", name)
        }
    }

    /** A public record root. */
    @JvmRecord
    data class RecordRoot(
        val name: String,
        val port: Int,
    )

    @Test
    fun aValidFileGivesAnEmptySuccessfulReport() {
        val report = ntConfig().validate(copyFixture(tempDir, "valid.yml"), Root::class.java)

        assertTrue(report.isSuccess)
        assertEquals(listOf(), report.anomalies())
    }

    @Test
    fun anInvalidFileGivesItsErrorsWithoutThrowingWarningOrWriting() {
        val file = copyFixture(tempDir, "three-errors.yml")

        val report = ntConfig().validate(file, Root::class.java)

        assertEquals(listOf("$.servers[2].port", "$.difficulty", "$.port"), report.errors().map { it.path().toString() })
        assertTrue(warnings.isEmpty(), warnings.toString())
        assertEquals(fixture("three-errors.yml"), Files.readString(file))
    }

    @Test
    fun aMissingFileIsRefusedAndNotCreated() {
        val file = tempDir.resolve("absent.yml")

        assertFailsWith<NTConfigException> { ntConfig().validate(file, Root::class.java) }

        assertFalse(Files.exists(file))
    }

    @Test
    fun strictModeRefusesTheWarnings() {
        val file = copyFixture(tempDir, "lenient.yml")

        assertTrue(ntConfig().validate(file, Root::class.java).isSuccess)
        assertFalse(ntConfig().validate(file, Root::class.java, Strictness.STRICT).isSuccess)
    }

    @Test
    fun aSaveableRootGivesTheEmptyReport() {
        val file = writeFile(tempDir, "saveable.yml", "name: a\nextra: 1\n")

        assertEquals(listOf(), ntConfig().validate(file, SaveableRoot::class.java).anomalies())
        assertEquals(listOf(), ntConfig().validate(file, NoCtorSaveable::class.java).anomalies())
        assertEquals(listOf(), ntConfig().validate(file, NoCtorSaveable("x")).anomalies())
    }

    @Test
    fun theAbsentKeysAreFilledFromTheSourceOfTheCall() {
        val file = copyFixture(tempDir, "missing.yml")
        val instance = Root().also { it.port = 1234 }

        val fromClass = ntConfig().validate(file, Root::class.java)
        val fromInstance = ntConfig().validate(file, instance)

        val filled = fromClass.anomalies().filter { it.category() == NTConfigCategories.DEFAULT_FILLED }
        assertEquals(setOf("$.port", "$.names", "$.servers[1].port"), filled.map { it.path().toString() }.toSet())
        assertTrue(filled.single { it.path().toString() == "$.port" }.message().contains("25565"))
        val port = fromInstance.anomalies().single { it.path().toString() == "$.port" }
        assertTrue(port.message().contains("1234"), port.message())
        assertEquals(1234, instance.port)
        assertEquals(Root().names, instance.names)
    }

    @Test
    fun aClassWithoutAPublicConstructorNeedsAnInstance() {
        val file = writeFile(tempDir, "no-ctor.yml", "name: a\nport: 1\n")

        val exception = assertFailsWith<NTConfigException> { ntConfig().validate(file, NoDefaultCtorModel::class.java) }
        assertTrue(exception.message!!.contains("validate(Path, T)"), exception.message)

        val report = ntConfig().validate(file, NoDefaultCtorModel("x"))
        val warning = report.anomalies().single()
        assertEquals(NTConfigCategories.DESERIALIZATION, warning.category())
        assertEquals(Severity.WARNING, warning.severity())
        assertEquals("$", warning.path().toString())
        assertTrue(warning.message().contains("not checked"), warning.message())
    }

    @Test
    fun aScratchInstanceThatCannotBeBuiltIsAWarningNeverAnException() {
        val singleton = SingletonModel()
        val single = writeFile(tempDir, "single.yml", "name: a\n")
        val privateFile = writeFile(tempDir, "private.yml", "name: a\n")

        for (report in listOf(ntConfig().validate(single, singleton), ntConfig().validate(privateFile, PrivateCtorModel.create()))) {
            val warning = report.anomalies().single()
            assertEquals(NTConfigCategories.DESERIALIZATION, warning.category())
            assertEquals(Severity.WARNING, warning.severity())
            assertEquals("$", warning.path().toString())
        }
    }

    @Test
    fun aRecordRootCannotBeFilledByAnyLoad() {
        val file = writeFile(tempDir, "record.yml", "name: a\nport: 1\n")

        assertFailsWith<NTConfigException> { ntConfig().validate(file, RecordRoot::class.java) }
        for (strictness in listOf(Strictness.LENIENT, Strictness.STRICT)) {
            val error = ntConfig().validate(file, RecordRoot("x", 2), strictness).errors().single()
            assertEquals(NTConfigCategories.DESERIALIZATION, error.category())
            assertEquals("$", error.path().toString())
            assertTrue(error.message().contains("record"), error.message())
        }
    }

    /** Counts its conversions of [Root] and refuses them. */
    class RootAdapter : TypeAdapter<Root, String> {
        var calls = 0

        override fun canHandle(type: Type): Boolean = type == Root::class.java

        override fun serialize(
            value: Root,
            type: Type,
            ctx: SerializerContext,
        ): String {
            calls++
            throw IllegalStateException("the root adapter is called")
        }

        override fun deserialize(
            value: String,
            type: Type,
            ctx: DeserializerContext,
        ): Root {
            calls++
            throw IllegalStateException("the root adapter is called")
        }
    }

    @Test
    fun theScratchConversionNeverCallsAConverterOfTheRoot() {
        var provided = 0
        val provider =
            ValueDeserializerProvider<Any, Any> { _, type ->
                if (type.satisfyingRawType.orElse(null) == Root::class.java) provided++
                null
            }
        val ntConfig = NTConfig(ObjectSerializer.builder(), ObjectDeserializer.builder().withDeserializerProvider(provider))
        ntConfig.registerFormat(YamlFormat.defaultInstance(), "yml")
        val adapter = RootAdapter()
        ntConfig.registerTypeAdapter(adapter)

        val report = ntConfig.validate(copyFixture(tempDir, "valid.yml"), Root::class.java)

        assertTrue(report.isSuccess, report.toString())
        assertEquals(0, adapter.calls)
        assertEquals(0, provided)
    }

    @Test
    fun theScratchConversionReportsWhatOnlyALoadMeets() {
        val builder =
            ObjectDeserializer.builder().withDeserializerProvider(
                ValueDeserializerProvider<Any, Any> { _, type ->
                    if (type.satisfyingRawType.orElse(null) != AdapterAndBackstopTest.Port::class.java) {
                        null
                    } else {
                        ValueDeserializer<Any, Any> { _, _, _ -> throw IllegalArgumentException("no gadget") }
                    }
                },
            )
        val ntConfig = NTConfig(ObjectSerializer.builder(), builder)
        ntConfig.registerFormat(YamlFormat.defaultInstance(), "yml")
        val gadget = writeFile(tempDir, "gadget.yml", "gadget:\n  value: 1\nname: n\n")

        val error = ntConfig.validate(gadget, AdapterAndBackstopTest.GadgetRoot::class.java).errors().single()
        assertEquals(NTConfigCategories.DESERIALIZATION, error.category())
        assertEquals("$.gadget", error.path().toString())

        val asserted = writeFile(tempDir, "asserted.yml", "first: \"\"\nsecond: b\n")
        val assertion = ntConfig().validate(asserted, AssertedModel::class.java).errors().single()
        assertEquals(NTConfigCategories.ASSERTION, assertion.category())
        assertEquals("$.first", assertion.path().toString())
    }

    @Test
    fun anExplicitNullIsReportedByValidateToo() {
        val error = ntConfig().validate(copyFixture(tempDir, "explicit-null.yml"), NullableModel::class.java).errors().single()

        assertEquals(Category.MISSING_VALUE, error.category())
    }
}
