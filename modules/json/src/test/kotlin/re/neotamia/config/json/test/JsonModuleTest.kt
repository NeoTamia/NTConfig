package re.neotamia.config.json.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.NTConfig
import re.neotamia.config.format.FormatModules
import re.neotamia.config.json.registerJson
import re.neotamia.config.schema.SchemaReferenceStyle
import re.neotamia.nightconfig.core.ConfigFormat
import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContains
import kotlin.test.assertTrue

class JsonModuleTest {
    @TempDir
    lateinit var tempDir: Path

    class SampleConfig {
        var name: String = "value"
    }

    @Test
    fun `register saves json file`() {
        val ntConfig = NTConfig()
        ntConfig.registerJson()

        val path = tempDir.resolve("sample.json")
        val saved = ntConfig.save(path, SampleConfig())
        saved.close()

        assertTrue(Files.exists(path))
        assertTrue(Files.readString(path).contains("name"))
    }

    @Test
    fun `service loader registers json format`() {
        val ntConfig = NTConfig()
        FormatModules.registerAvailable(ntConfig)

        val path = tempDir.resolve("auto.json")
        val saved = ntConfig.save(path, SampleConfig())
        saved.close()

        assertTrue(Files.exists(path))
        assertTrue(Files.readString(path).contains("name"))
    }

    @Test
    fun `service loader finds json format when the context class loader cannot see it`() {
        // Plugin loaders (Paper, Bukkit) run plugin code with a context class loader that does not
        // see the plugin's own JAR: discovery must not depend on it.
        val thread = Thread.currentThread()
        val previous = thread.contextClassLoader
        thread.contextClassLoader = URLClassLoader(arrayOf(), ClassLoader.getPlatformClassLoader())
        try {
            // The format registry also feeds night-config's global FormatDetector, which other tests
            // have already filled: observe the registrations themselves rather than a save.
            val registered = mutableListOf<String>()
            val ntConfig =
                object : NTConfig() {
                    override fun registerFormat(
                        form: ConfigFormat<*>,
                        vararg extensions: String,
                    ) {
                        registered += extensions
                        super.registerFormat(form, *extensions)
                    }

                    // The modules register their format with its schema reference style.
                    override fun registerFormat(
                        format: ConfigFormat<*>,
                        style: SchemaReferenceStyle,
                        vararg extensions: String,
                    ) {
                        registered += extensions
                        super.registerFormat(format, style, *extensions)
                    }
                }
            FormatModules.registerAvailable(ntConfig)

            assertContains(registered, "json")
        } finally {
            thread.contextClassLoader = previous
        }
    }
}
