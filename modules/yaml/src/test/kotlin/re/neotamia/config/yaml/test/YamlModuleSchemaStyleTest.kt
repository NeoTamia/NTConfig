package re.neotamia.config.yaml.test

import org.junit.jupiter.api.Test
import re.neotamia.config.NTConfig
import re.neotamia.config.schema.SchemaReferenceStyle
import re.neotamia.config.yaml.YamlModule
import re.neotamia.config.yaml.registerYaml
import re.neotamia.nightconfig.yaml.YamlFormat
import kotlin.test.assertEquals

class YamlModuleSchemaStyleTest {
    private val expected = SchemaReferenceStyle.headerLine("yaml-language-server: \$schema=")

    @Test
    fun `the module registers YAML with the header-line style`() {
        val ntConfig = NTConfig()
        YamlModule.register(ntConfig)
        assertEquals(expected, ntConfig.getSchemaReferenceStyle(YamlFormat.defaultInstance()))
    }

    @Test
    fun `the Kotlin extension registers the same style`() {
        val ntConfig = NTConfig()
        ntConfig.registerYaml()
        assertEquals(expected, ntConfig.getSchemaReferenceStyle(YamlFormat.defaultInstance()))
    }
}
