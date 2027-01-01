package re.neotamia.config.schema

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import org.junit.jupiter.api.assertThrows
import re.neotamia.config.NTConfig
import re.neotamia.config.NTConfigException
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig
import re.neotamia.nightconfig.core.serde.annotations.SerdeKey
import re.neotamia.nightconfig.core.Config
import re.neotamia.nightconfig.core.ConfigFormat
import re.neotamia.nightconfig.core.io.ConfigParser
import re.neotamia.nightconfig.core.io.ConfigWriter
import re.neotamia.nightconfig.json.JsonFormat
import re.neotamia.nightconfig.toml.TomlFormat
import re.neotamia.nightconfig.yaml.YamlFormat
import java.util.function.Supplier
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A model that declares the root key `$schema`. */
class DeclaresSchemaKeyModel {
    @SerdeKey("\$schema")
    var schema: String = "mine"
    var name: String = "n"
}

/** The same key through `@SerdeConfig(key)`. */
class DeclaresSchemaConfigKeyModel {
    @SerdeConfig(key = "\$schema")
    var schema: String = "mine"
}

/** The same annotation on a field serde ignores: no key declared. */
class TransientSchemaKeyModel {
    @Transient
    @SerdeKey("\$schema")
    var schema: String = "ignored"
    var name: String = "n"
}

/** A model that declares the root key `meta`. */
class DeclaresMetaKeyModel {
    @SerdeKey("meta")
    var meta: String = "m"
}

class SchemaReferenceStyleRegistrationTest {
    private val reference = SchemaReference.of("schemas", "plugin")

    @Test
    fun `a format registered with a style gives it back, one registered without gives none`() {
        val ntConfig = NTConfig()
        val yaml = YamlFormat.defaultInstance()
        ntConfig.registerFormat(yaml, SchemaReferenceStyle.headerLine("yaml-language-server: \$schema="), "yml")
        ntConfig.registerFormat(TomlFormat.instance(), "toml")
        assertEquals(SchemaReferenceStyle.headerLine("yaml-language-server: \$schema="), ntConfig.getSchemaReferenceStyle(yaml))
        assertEquals(SchemaReferenceStyle.none(), ntConfig.getSchemaReferenceStyle(TomlFormat.instance()))
        assertEquals(SchemaReferenceStyle.none(), ntConfig.getSchemaReferenceStyle(JsonFormat.fancyInstance()))
    }

    @Test
    fun `a style registered for a format is found for the other instances of its class hierarchy`() {
        val ntConfig = NTConfig()
        ntConfig.registerFormat(JsonFormat.fancyInstance(), SchemaReferenceStyle.rootKey("\$schema"), "json")
        assertEquals(SchemaReferenceStyle.rootKey("\$schema"), ntConfig.getSchemaReferenceStyle(JsonFormat.minimalInstance()))
        assertEquals(SchemaReferenceStyle.rootKey("\$schema"), ntConfig.getSchemaReferenceStyle(JsonFormat.emptyTolerantInstance()))
        val other = YamlFormat.configuredInstance(YamlFormat.LOAD_SETTINGS, YamlFormat.DUMP_SETTINGS)
        ntConfig.registerFormat(YamlFormat.defaultInstance(), SchemaReferenceStyle.headerLine("p="), "yml")
        assertEquals(SchemaReferenceStyle.headerLine("p="), ntConfig.getSchemaReferenceStyle(other))
    }

    @Test
    fun `a registration without a style keeps the style already registered, one with a style replaces it`() {
        val ntConfig = NTConfig()
        ntConfig.registerFormat(YamlFormat.defaultInstance(), SchemaReferenceStyle.headerLine("p="), "yml")
        ntConfig.registerFormat(YamlFormat.defaultInstance(), "yaml")
        assertEquals(SchemaReferenceStyle.headerLine("p="), ntConfig.getSchemaReferenceStyle(YamlFormat.defaultInstance()))
        ntConfig.registerFormat(YamlFormat.defaultInstance(), SchemaReferenceStyle.none(), "yaml")
        assertEquals(SchemaReferenceStyle.none(), ntConfig.getSchemaReferenceStyle(YamlFormat.defaultInstance()))
    }

    @Test
    fun `defaults must be an instance of the model class`() {
        val ntConfig = NTConfig()
        @Suppress("UNCHECKED_CAST")
        val erased = Fixed::class.java as Class<Any>
        assertThrows<IllegalArgumentException> { ntConfig.setSchemaReference(erased, PlainModel(), reference) }
    }

    @Test
    fun `a reference is set, read back and disabled`() {
        val ntConfig = NTConfig()
        assertFalse(ntConfig.getSchemaReference(PlainModel::class.java).isPresent)
        ntConfig.setSchemaReference(PlainModel::class.java, reference)
        assertEquals(reference, ntConfig.getSchemaReference(PlainModel::class.java).get())
        ntConfig.setSchemaReference(PlainModel::class.java, null)
        assertFalse(ntConfig.getSchemaReference(PlainModel::class.java).isPresent)
    }

    @Test
    fun `a class without a no-argument constructor needs the overload with defaults`() {
        val ntConfig = NTConfig()
        val error = assertThrows<NTConfigException> { ntConfig.setSchemaReference(Fixed::class.java, reference) }
        assertTrue(error.message!!.contains("setSchemaReference(Class, Object, SchemaReference)"), error.message)
        ntConfig.setSchemaReference(Fixed::class.java, Fixed("given"), reference)
        assertEquals(reference, ntConfig.getSchemaReference(Fixed::class.java).get())
        // Disabling needs no default instance.
        ntConfig.setSchemaReference(Fixed::class.java, null)
        assertFalse(ntConfig.getSchemaReference(Fixed::class.java).isPresent)
        ntConfig.setSchemaReference(Fixed::class.java, Fixed("given"), reference)
        ntConfig.setSchemaReference(Fixed::class.java, Fixed("given"), null)
        assertFalse(ntConfig.getSchemaReference(Fixed::class.java).isPresent)
    }

    @Test
    fun `a model that declares the root key of a registered style cannot have a reference`() {
        val ntConfig = NTConfig()
        ntConfig.registerFormat(JsonFormat.fancyInstance(), SchemaReferenceStyle.rootKey("\$schema"), "json")
        assertThrows<NTConfigException> { ntConfig.setSchemaReference(DeclaresSchemaKeyModel::class.java, reference) }
        assertThrows<NTConfigException> { ntConfig.setSchemaReference(DeclaresSchemaConfigKeyModel::class.java, reference) }
        assertFalse(ntConfig.getSchemaReference(DeclaresSchemaKeyModel::class.java).isPresent)
        assertDoesNotThrow { ntConfig.setSchemaReference(TransientSchemaKeyModel::class.java, reference) }
        assertDoesNotThrow { ntConfig.setSchemaReference(DeclaresSchemaKeyModel::class.java, null) }
    }

    @Test
    fun `only the keys of the registered root-key styles collide`() {
        val ntConfig = NTConfig()
        ntConfig.registerFormat(JsonFormat.fancyInstance(), SchemaReferenceStyle.rootKey("meta"), "meta")
        assertDoesNotThrow { ntConfig.setSchemaReference(DeclaresSchemaKeyModel::class.java, reference) }
        val error = assertThrows<NTConfigException> { ntConfig.setSchemaReference(DeclaresMetaKeyModel::class.java, reference) }
        assertTrue(error.message!!.contains("meta"), error.message)
    }

    @Test
    fun `an anonymous format implementing ConfigFormat directly keeps its style to itself`() {
        val custom =
            object : ConfigFormat<Config> {
                override fun createWriter(): ConfigWriter = JsonFormat.fancyInstance().createWriter()

                override fun createParser(): ConfigParser<Config> = JsonFormat.fancyInstance().createParser()

                override fun createConfig(mapCreator: Supplier<MutableMap<String, Any>>): Config = Config.of(mapCreator, this)

                override fun supportsComments(): Boolean = false
            }
        val ntConfig = NTConfig()
        ntConfig.registerFormat(custom, SchemaReferenceStyle.rootKey("\$custom"), "custom")
        assertEquals(SchemaReferenceStyle.rootKey("\$custom"), ntConfig.getSchemaReferenceStyle(custom))
        assertEquals(SchemaReferenceStyle.none(), ntConfig.getSchemaReferenceStyle(YamlFormat.defaultInstance()))
        assertEquals(SchemaReferenceStyle.none(), ntConfig.getSchemaReferenceStyle(JsonFormat.fancyInstance()))
        assertEquals(SchemaReferenceStyle.none(), ntConfig.getSchemaReferenceStyle(TomlFormat.instance()))
        // Its key is not a collision for a model saved in another format either.
        assertDoesNotThrow { ntConfig.setSchemaReference(DeclaresSchemaKeyModel::class.java, reference) }
    }
}
