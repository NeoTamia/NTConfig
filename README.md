# NTConfig

Java configuration library built on [NeoTamia's NightConfig fork](https://github.com/NeoTamia/night-config):
serialization of POJOs, comments, backups and versioned migrations, with JSON, TOML and YAML
formats available as separate modules.

Requires Java 21.

## Modules

| Artifact | Content |
|---|---|
| `re.neotamia.config:ntconfig-core` | `NTConfig`, serialization, migrations, backups, format registry |
| `re.neotamia.config:ntconfig-json` | JSON format module |
| `re.neotamia.config:ntconfig-toml` | TOML format module |
| `re.neotamia.config:ntconfig-yaml` | YAML format module |

Every module publishes plain JARs: dependencies are declared in the POM and never bundled, so the
usual dependency resolution applies.

## Installation

The artifacts are published to the NeoTamia repository. Replace `<version>` with a released
version (see the [releases](https://github.com/NeoTamia/NTConfig/releases)).

The NightConfig fork NTConfig depends on (`re.neotamia.night-config`) is published to Maven Central
and to the NeoTamia `releases` repository.

`ntconfig-core` also depends on NTSchema core (`re.neotamia.schema:ntschema-core`, the schema model of the
editor schema), published to the NeoTamia `releases` repository only: keep that repository in the build
of a project that uses NTConfig. It is a plain JAR with no dependency of its own.

```kotlin
repositories {
    mavenCentral()
    maven("https://repo.neotamia.re/releases")
}

dependencies {
    // Each format module brings `ntconfig-core` as an `api` dependency.
    implementation("re.neotamia.config:ntconfig-json:<version>")
    implementation("re.neotamia.config:ntconfig-yaml:<version>")
}
```

## Registering formats

A Java project registers each format module through its `XModule.register` method:

```java
import re.neotamia.config.NTConfig;
import re.neotamia.config.json.JsonModule;
import re.neotamia.config.yaml.YamlModule;

final NTConfig ntConfig = new NTConfig();
JsonModule.register(ntConfig);
YamlModule.register(ntConfig);
```

## Validation

Every load checks the file against the schema of the model before it fills anything, and reports every
problem at once, with its path. A file with errors is refused with an `NTConfigValidationException`;
warnings (an unknown key, a key filled with its default value, an implicit conversion) reach the warning
handler in one report:

```text
config.yml is not a valid configuration: 3 error(s)
ERROR $.servers[2].port [wrong-type] Expected integer, found "abc".
ERROR $.difficulty [not-in-enum] Expected one of: "EASY", "NORMAL", "HARD", found "easy"; did you mean "EASY"?
ERROR $.port [missing-value] Expected integer, found null; remove the key to use the default value, or accept null with @Nullable.
WARNING $.prot [unknown-key] Unknown key "prot"; did you mean "port"?
```

`ntConfig.validate(path, MyConfig.class)` gives the same report without loading. See
[docs/configuration.md](docs/configuration.md#validation).

## Kotlin extensions (optional)

The format modules ship optional Kotlin extensions for projects written in Kotlin:

```kotlin
import re.neotamia.config.NTConfig
import re.neotamia.config.json.registerJson
import re.neotamia.config.yaml.registerYaml

val ntConfig = NTConfig()
ntConfig.registerJson()
ntConfig.registerYaml()
```

They are a convenience only. The Kotlin standard library is a `compileOnly` dependency of the
format modules, so it never appears in their POM: it is the calling Kotlin project that provides
it. A Java project uses `JsonModule.register`, `TomlModule.register` and `YamlModule.register`
instead, and needs no Kotlin runtime at all.

The extensions are compiled with Kotlin `languageVersion` and `apiVersion` 2.1, so they require
**Kotlin 2.1 or newer** (compiler and standard library) in the consuming project.

## Building

Build logic lives in `buildSrc` as convention plugins; see [AGENTS.md](AGENTS.md) for their
responsibilities and for the coding rules.

```
./gradlew build
./gradlew publishToMavenLocal
```
