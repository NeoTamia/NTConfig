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

## Kotlin extensions (optional)

The format modules ship optional Kotlin extensions for projects written in Kotlin:

```kotlin
val ntConfig = NTConfig()
ntConfig.registerJson()
ntConfig.registerYaml()
```

They are a convenience only. The Kotlin standard library is a `compileOnly` dependency of the
format modules, so it never appears in their POM: it is the calling Kotlin project that provides
it. A Java project uses `JsonModule.register`, `TomlModule.register` and `YamlModule.register`
instead, and needs no Kotlin runtime at all.

## Building

Build logic lives in `buildSrc` as convention plugins; see [AGENTS.md](AGENTS.md) for their
responsibilities and for the coding rules.

```
./gradlew build
./gradlew publishToMavenLocal
```
