package re.neotamia.config.json

import re.neotamia.config.NTConfig
import re.neotamia.nightconfig.json.JsonFormat

/**
 * Registers the default JSON format with default extensions.
 *
 * Optional Kotlin extension: the Kotlin stdlib is a `compileOnly` dependency of this module, so
 * it is only available when the calling project is a Kotlin project that brings its own stdlib.
 * A Java project calls [JsonModule.register] instead.
 */
fun NTConfig.registerJson() {
    JsonModule.register(this)
}

/**
 * Registers a custom JSON format and extensions.
 *
 * If no extensions are provided, the default extensions are used.
 *
 * Optional Kotlin extension: a Java project calls [JsonModule.register] instead.
 */
fun NTConfig.registerJson(format: JsonFormat<*>, vararg extensions: String) {
    if (extensions.isEmpty()) {
        JsonModule.register(this, format, *JsonModule.DEFAULT_EXTENSIONS)
    } else {
        JsonModule.register(this, format, *extensions)
    }
}
