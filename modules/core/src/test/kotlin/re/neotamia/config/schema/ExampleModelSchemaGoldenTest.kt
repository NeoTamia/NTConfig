package re.neotamia.config.schema

import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import re.neotamia.config.NTConfig
import re.neotamia.nightconfig.yaml.YamlFormat
import re.neotamia.schema.write.Dialect
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.fail

/**
 * The schema of [ExampleModel] for YAML, pinned byte for byte in both dialects (FR-010, R13). After an
 * intended change, regenerate with `-Dntconfig.golden.update=true`, then review the diff.
 */
class ExampleModelSchemaGoldenTest {
    private val yaml: YamlFormat = YamlFormat.defaultInstance()
    private val goldenDir: Path = Path.of("src", "test", "resources", "schema")
    private val update = System.getProperty("ntconfig.golden.update").toBoolean()

    private fun ntConfig(): NTConfig =
        NTConfig().also {
            it.registerFormat(yaml, "yml")
            it.registerTypeAdapter(ResourceLocationTypeAdapter())
            adaptersOfAdaptedModel().forEach { adapter -> it.registerTypeAdapter(adapter) }
        }

    private fun checkGolden(
        name: String,
        actual: String,
    ) {
        val golden = goldenDir.resolve(name)
        val expected = if (Files.exists(golden)) Files.readString(golden) else null
        if (update) {
            Files.createDirectories(goldenDir)
            Files.writeString(golden, actual)
            fail("The golden file $golden was rewritten (-Dntconfig.golden.update=true): review the diff, then run without the flag.")
        }
        if (expected == null) fail("The golden file $golden is missing: generate it with -Dntconfig.golden.update=true, then review it.")
        if (expected != actual) {
            fail(
                "The schema differs from the golden file $golden. If the change is intended, regenerate it with " +
                    "-Dntconfig.golden.update=true and review the diff.\n--- expected\n$expected\n--- actual\n$actual",
            )
        }
    }

    @Test
    fun `the draft-07 schema of the example model equals its golden file`() {
        checkGolden("example-model.draft-07.json", ntConfig().generateSchema(ExampleModel::class.java, yaml).toJson())
    }

    @Test
    fun `the 2020-12 schema of the example model equals its golden file`() {
        checkGolden(
            "example-model.2020-12.json",
            ntConfig().generateSchema(ExampleModel::class.java, yaml).toJson(Dialect.DRAFT_2020_12),
        )
    }

    @TestFactory
    fun `every test model is written in both dialects`(): List<DynamicTest> =
        listOf(
            PlainModel(), ScalarModel(), CharModel(), VersionedModel(), SemanticVersionedModel(), TextFormatsModel(), SectionsModel(),
            DerivedModel(), HolderModel(), ContainersModel(), NonTextMapModel(), AddressModel(), RefusedAddressModel(),
            RefusedAddressListModel(), PermissiveModel(), GenericRoot<String>(), SelfNode(), MutualA(), GenericNodesModel(),
            GrowingModel(), SameNameModel(), AdaptedModel(), RenamedModel(), SkipModel(), MetadataModel(), NonFiniteModel(),
            UnmappedModel(), ExampleModel(),
        ).map { model ->
            DynamicTest.dynamicTest(model.javaClass.simpleName) {
                @Suppress("UNCHECKED_CAST")
                val schema = ntConfig().generateSchema(model.javaClass as Class<Any>, model, yaml)
                for (dialect in Dialect.entries) schema.toJson(dialect)
            }
        }
}
