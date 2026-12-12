package re.neotamia.config.toml

import re.neotamia.config.NTConfig
import re.neotamia.nightconfig.toml.TomlFormat

/**
 * Registers the default TOML format with default extensions.
 *
 * Optional Kotlin extension: the Kotlin stdlib is a `compileOnly` dependency of this module, so
 * it is only available when the calling project is a Kotlin project that brings its own stdlib.
 * A Java project calls [TomlModule.register] instead.
 */
fun NTConfig.registerToml() {
    TomlModule.register(this)
}

/**
 * Registers a custom TOML format and extensions.
 *
 * If no extensions are provided, the default extensions are used.
 *
 * Optional Kotlin extension: a Java project calls [TomlModule.register] instead.
 */
fun NTConfig.registerToml(format: TomlFormat, vararg extensions: String) {
    if (extensions.isEmpty()) {
        TomlModule.register(this, format, *TomlModule.DEFAULT_EXTENSIONS)
    } else {
        TomlModule.register(this, format, *extensions)
    }
}
