package re.neotamia.config.schema

import org.junit.jupiter.api.Test
import re.neotamia.schema.SchemaDocument
import re.neotamia.schema.Schemas
import re.neotamia.schema.write.SchemaWriter
import kotlin.test.assertTrue

class NtSchemaDependencyTest {
    @Test
    fun `NTSchema core is on the classpath and writes a closed object`() {
        val document =
            SchemaDocument.of(
                Schemas
                    .`object`()
                    .property("port", Schemas.integer())
                    .closed()
                    .build(),
            )

        val json = SchemaWriter.draft07().toJson(document)

        assertTrue(json.contains("\"additionalProperties\": false"), json)
    }
}
