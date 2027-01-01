package re.neotamia.config.json.test

import org.junit.jupiter.api.Test
import re.neotamia.config.NTConfig
import re.neotamia.config.json.JsonModule
import re.neotamia.config.json.registerJson
import re.neotamia.config.schema.SchemaReferenceStyle
import re.neotamia.nightconfig.json.JsonFormat
import kotlin.test.assertEquals

class JsonModuleSchemaStyleTest {
    private val expected = SchemaReferenceStyle.rootKey("\$schema")

    @Test
    fun `the module registers JSON with the root-key style`() {
        val ntConfig = NTConfig()
        JsonModule.register(ntConfig)
        assertEquals(expected, ntConfig.getSchemaReferenceStyle(JsonFormat.fancyInstance()))
        assertEquals(expected, ntConfig.getSchemaReferenceStyle(JsonFormat.minimalInstance()))
    }

    @Test
    fun `the Kotlin extension registers the same style`() {
        val ntConfig = NTConfig()
        ntConfig.registerJson()
        assertEquals(expected, ntConfig.getSchemaReferenceStyle(JsonFormat.fancyInstance()))
    }
}
