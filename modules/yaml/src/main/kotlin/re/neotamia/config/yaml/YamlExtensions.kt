package re.neotamia.config.yaml

import re.neotamia.config.NTConfig
import re.neotamia.nightconfig.yaml.YamlFormat

/**
 * Registers the default YAML format with default extensions.
 *
 * Optional Kotlin extension: the Kotlin stdlib is a `compileOnly` dependency of this module, so
 * it is only available when the calling project is a Kotlin project that brings its own stdlib.
 * A Java project calls [YamlModule.register] instead.
 */
fun NTConfig.registerYaml() {
    YamlModule.register(this)
}

/**
 * Registers a custom YAML format and extensions.
 *
 * If no extensions are provided, the default extensions are used.
 *
 * Optional Kotlin extension: a Java project calls [YamlModule.register] instead.
 */
fun NTConfig.registerYaml(format: YamlFormat, vararg extensions: String) {
    if (extensions.isEmpty()) {
        YamlModule.register(this, format, *YamlModule.DEFAULT_EXTENSIONS)
    } else {
        YamlModule.register(this, format, *extensions)
    }
}
