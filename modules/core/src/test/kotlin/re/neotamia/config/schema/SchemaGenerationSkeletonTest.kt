package re.neotamia.config.schema

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigException
import re.neotamia.nightconfig.core.serde.NamingStrategy
import re.neotamia.nightconfig.yaml.YamlFormat
import re.neotamia.schema.AnySchema
import re.neotamia.schema.ObjectSchema
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SchemaGenerationSkeletonTest {
    private val yaml: YamlFormat = YamlFormat.defaultInstance()

    private fun ntConfig(): NTConfig = NTConfig().also { it.registerFormat(yaml, "yml") }

    private fun root(schema: GeneratedSchema): ObjectSchema = assertIs<ObjectSchema>(schema.document().root())

    @Test
    fun `one property per key, in the rendered order, with the keys of the naming strategy`() {
        val root = root(ntConfig().generateSchema(PlainModel::class.java, yaml))
        assertEquals(listOf("name", "port", "max-players", "enabled"), root.properties().keys.toList())

        val snake = ntConfig().also { it.setNamingStrategy(YamlFormat::class.java, NamingStrategy.SNAKE_CASE) }
        val snakeRoot = root(snake.generateSchema(PlainModel::class.java, yaml))
        assertEquals(listOf("name", "port", "max_players", "enabled"), snakeRoot.properties().keys.toList())
    }

    @Test
    fun `renamed fields keep their fixed keys`() {
        val root = root(ntConfig().generateSchema(RenamedModel::class.java, yaml))
        assertEquals(listOf("server-name", "isEnabled", "max-players"), root.properties().keys.toList())
    }

    @Test
    fun `each property's default is the rendered value`() {
        val defaults = PlainModel().also { it.port = 1234 }
        val root = root(ntConfig().generateSchema(PlainModel::class.java, defaults, yaml))
        val values = root.properties().mapValues { (_, shape) -> shape.metadata().defaultValue() }
        assertEquals(mapOf("name" to "server", "port" to 1234, "max-players" to 20L, "enabled" to true), values)
        assertTrue(root.properties().values.all { it.metadata().hasDefault() })
    }

    @Test
    fun `the root is closed and nothing is required`() {
        val root = root(ntConfig().generateSchema(ScalarModel::class.java, yaml))
        assertIs<ObjectSchema.Additional.Closed>(root.additional())
        assertTrue(root.required().isEmpty())
        assertTrue(root.extraNames().isEmpty())
    }

    @Test
    fun `a type no row maps is any, with no warning`() {
        val schema = ntConfig().generateSchema(UnmappedModel::class.java, yaml)
        assertIs<AnySchema>(root(schema).properties()["pair"])
        assertTrue(schema.warnings().isEmpty())
    }

    @Test
    fun `a class without a public no-argument constructor is refused, named`() {
        val error = assertThrows<NTConfigException> { ntConfig().generateSchema(Fixed::class.java, yaml) }
        assertTrue(error.message!!.contains(Fixed::class.java.name), error.message)
    }
}
