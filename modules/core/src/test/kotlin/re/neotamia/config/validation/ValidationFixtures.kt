package re.neotamia.config.validation

import re.neotamia.config.NTConfig
import re.neotamia.nightconfig.json.JsonFormat
import re.neotamia.nightconfig.toml.TomlFormat
import re.neotamia.nightconfig.yaml.YamlFormat
import java.nio.file.Files
import java.nio.file.Path

// Shared helpers of the validation tests: an NTConfig with the three formats, and the fixtures copied to a
// temporary directory.

/** The extensions of the three formats the fixtures exist in. */
val FORMATS = listOf("yml", "json", "toml")

/** An NTConfig with YAML, JSON and TOML registered, as the format modules register them. */
fun validationNtConfig(): NTConfig {
    val ntConfig = NTConfig()
    ntConfig.registerFormat(YamlFormat.defaultInstance(), "yml")
    ntConfig.registerFormat(JsonFormat.fancyInstance(), "json")
    ntConfig.registerFormat(TomlFormat.instance(), "toml")
    return ntConfig
}

/** The text of a fixture of `src/test/resources/validation`. */
fun fixture(name: String): String = NTConfig::class.java.getResource("/validation/$name")!!.readText()

/** Copies a fixture into [directory] and returns the copy. */
fun copyFixture(
    directory: Path,
    name: String,
): Path {
    val file = directory.resolve(name)
    Files.writeString(file, fixture(name))
    return file
}

/** Writes [text] to a file named [name] in [directory] and returns it. */
fun writeFile(
    directory: Path,
    name: String,
    text: String,
): Path {
    val file = directory.resolve(name)
    Files.writeString(file, text)
    return file
}
