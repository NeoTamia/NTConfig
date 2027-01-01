package re.neotamia.config

import re.neotamia.config.schema.SchemaReferenceStyle
import re.neotamia.config.validation.BadDefaultModel
import re.neotamia.config.validation.Root
import re.neotamia.config.validation.TokenAdapter
import re.neotamia.nightconfig.core.serde.NamingStrategy
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert
import re.neotamia.nightconfig.json.JsonFormat
import re.neotamia.nightconfig.yaml.YamlFormat
import re.neotamia.schema.validate.Category
import re.neotamia.schema.validate.Severity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
import kotlin.test.assertSame

/** The cache of the validation models of an NTConfig instance (research R14, R15 of spec 002). */
class ValidationModelsTest {
    private val yaml = YamlFormat.defaultInstance()
    private val json = JsonFormat.fancyInstance()

    private fun ntConfig(): NTConfig {
        val ntConfig = NTConfig()
        ntConfig.registerFormat(yaml, "yml")
        ntConfig.registerFormat(json, "json")
        return ntConfig
    }

    private fun NTConfig.model(
        type: Class<*> = Root::class.java,
        format: re.neotamia.nightconfig.core.ConfigFormat<*> = yaml,
    ): ValidationModels.Model = validationModels().get(type, format, null)

    @Test
    fun twoGetsOfTheSameClassAndFormatReturnTheSameEntry() {
        val ntConfig = ntConfig()

        assertSame(ntConfig.model(), ntConfig.model())
    }

    @Test
    fun anotherFormatGetsAnotherEntry() {
        val ntConfig = ntConfig()

        assertNotSame(ntConfig.model(), ntConfig.model(format = json))
    }

    @Test
    fun everyChangeOfWhatTheGenerationReadsDropsTheEntries() {
        val changes: List<Pair<String, (NTConfig) -> Unit>> =
            listOf(
                "registerTypeAdapter" to { it.registerTypeAdapter(TokenAdapter()) },
                "setNamingStrategy" to { it.setNamingStrategy(NamingStrategy.KEBAB_CASE) },
                "setNamingStrategy(format)" to { it.setNamingStrategy(YamlFormat::class.java, NamingStrategy.KEBAB_CASE) },
                "clearNamingStrategy" to { it.clearNamingStrategy(YamlFormat::class.java) },
                "registerFormat" to { it.registerFormat(yaml, "yaml") },
                "registerFormat(style)" to { it.registerFormat(yaml, SchemaReferenceStyle.none(), "yaml") },
            )
        for ((name, change) in changes) {
            val ntConfig = ntConfig()
            // clearNamingStrategy changes something only when a strategy was set.
            if (name == "clearNamingStrategy") ntConfig.setNamingStrategy(YamlFormat::class.java, NamingStrategy.IDENTITY)
            val before = ntConfig.model()

            change(ntConfig)

            assertNotSame(before, ntConfig.model(), name)
        }
    }

    @Test
    fun theNormalValidatorWarnsOnAnUnknownKeyAndTheStrictOneRefusesIt() {
        val model = ntConfig().model()
        val tree = mapOf("prot" to 25565)

        val normal = model.normal().validate(tree).anomalies().single { it.category() == Category.UNKNOWN_KEY }
        val strict = model.strict().validate(tree).anomalies().single { it.category() == Category.UNKNOWN_KEY }

        assertEquals(Severity.WARNING, normal.severity())
        assertEquals(Severity.ERROR, strict.severity())
    }

    @Test
    fun aDefaultTheSchemaRefusesDoesNotRefuseTheModel() {
        val model = ntConfig().model(BadDefaultModel::class.java)

        assertEquals(true, model.normal().validate(mapOf("site" to "https://example.com")).isSuccess)
    }

    /** A default the render refuses: an empty name under a `NOT_EMPTY` assertion of both phases. */
    class EmptyNameModel {
        @SerdeAssert(SerdeAssert.AssertThat.NOT_EMPTY)
        var name: String = ""
    }

    @Test
    fun aDefaultTheRenderRefusesDoesNotRefuseTheModel() {
        val model = ntConfig().model(EmptyNameModel::class.java)

        assertEquals(true, model.normal().validate(mapOf("name" to "x")).isSuccess)
        assertEquals(false, model.normal().validate(mapOf("name" to 1)).isSuccess)
    }

    /** A model whose first construction asks the cache for its own model: the build reenters the cache. */
    class ReentrantModel {
        var name: String = "reentrant"

        init {
            val ntConfig = reentrantNtConfig
            if (ntConfig != null) {
                reentrantNtConfig = null
                reentered = ntConfig.validationModels().get(ReentrantModel::class.java, YamlFormat.defaultInstance(), null)
            }
        }

        companion object {
            var reentrantNtConfig: NTConfig? = null
            var reentered: Any? = null
        }
    }

    /** A model whose first construction registers a type adapter: the state changes during the build. */
    class ClearingModel {
        var name: String = "clearing"

        init {
            val ntConfig = clearingNtConfig
            if (ntConfig != null) {
                clearingNtConfig = null
                ntConfig.registerTypeAdapter(TokenAdapter())
            }
        }

        companion object {
            var clearingNtConfig: NTConfig? = null
        }
    }

    @Test
    fun aBuildThatReentersTheCacheGetsItsModel() {
        val ntConfig = ntConfig()
        ReentrantModel.reentrantNtConfig = ntConfig

        val model = ntConfig.model(ReentrantModel::class.java)

        assertSame(ReentrantModel.reentered, model)
        assertSame(model, ntConfig.model(ReentrantModel::class.java))
    }

    @Test
    fun aBuildDuringWhichTheStateChangesIsNotKept() {
        val ntConfig = ntConfig()
        ClearingModel.clearingNtConfig = ntConfig

        val first = ntConfig.model(ClearingModel::class.java)
        val second = ntConfig.model(ClearingModel::class.java)

        assertNotSame(first, second)
        assertSame(second, ntConfig.model(ClearingModel::class.java))
    }

    /** A generic section. */
    class Box<T> {
        var value: T? = null
    }

    /** The same generic section under two type arguments. */
    class Boxes {
        var texts: Box<String> = Box()
        var numbers: Box<Int> = Box()
    }

    @Test
    fun aGenericSectionKeepsTheArgumentsOfEachUse() {
        val sections = ntConfig().model(Boxes::class.java).plan().sections()

        val boxes = sections.filterKeys { SchemaTypes.rawClass(it) == Box::class.java }
        assertEquals(
            setOf<Any?>(String::class.java, Integer::class.java),
            boxes.values.map { members -> members.single().type() }.toSet(),
        )
    }

    @Test
    fun aGenericClassHoldingItselfUnderOtherArgumentsEnds() {
        val sections = ntConfig().model(ModelValueWalkerTest.NodeHolder::class.java).plan().sections()

        val nodes = sections.keys.filter { SchemaTypes.rawClass(it) == ModelValueWalkerTest.Node::class.java }
        assertEquals(setOf("re.neotamia.config.ModelValueWalkerTest\$Node<java.lang.String>", "re.neotamia.config.ModelValueWalkerTest\$Node"), nodes.map { it.typeName }.toSet())
    }

    /** A model whose constructor fails with an error of the virtual machine, as an endless reentry does. */
    class OverflowingModel {
        var name: String = "overflow"

        init {
            if (overflow) throw StackOverflowError("endless constructor")
        }

        companion object {
            var overflow = false
        }
    }

    @Test
    fun anErrorOfAConstructorIsNeverTakenForAMissingConstructor() {
        val ntConfig = ntConfig()
        OverflowingModel.overflow = true
        try {
            assertFailsWith<StackOverflowError> { ntConfig.model(OverflowingModel::class.java) }
        } finally {
            OverflowingModel.overflow = false
        }
    }

    @Test
    fun theModelKeepsTheSchemaOfSpecB() {
        val ntConfig = ntConfig()

        assertEquals(ntConfig.generateSchema(Root::class.java, yaml).document(), ntConfig.model().schema())
    }
}
