package re.neotamia.config.toml.test

import org.junit.jupiter.api.Test
import re.neotamia.config.NTConfig
import re.neotamia.config.schema.SchemaReferenceStyle
import re.neotamia.config.toml.TomlModule
import re.neotamia.config.toml.registerToml
import re.neotamia.nightconfig.toml.TomlFormat
import kotlin.test.assertEquals

class TomlModuleSchemaStyleTest {
    private val expected = SchemaReferenceStyle.rootKey("\$schema")

    @Test
    fun `the module registers TOML with the root-key style`() {
        val ntConfig = NTConfig()
        TomlModule.register(ntConfig)
        assertEquals(expected, ntConfig.getSchemaReferenceStyle(TomlFormat.instance()))
    }

    @Test
    fun `the Kotlin extension registers the same style`() {
        val ntConfig = NTConfig()
        ntConfig.registerToml()
        assertEquals(expected, ntConfig.getSchemaReferenceStyle(TomlFormat.instance()))
    }
}
