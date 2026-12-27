# Quickstart: validate the editor schema end to end

Runnable checks that prove spec B works, from the automated suites to the manual check in VS Code. The API
is in [contracts/java-api.md](contracts/java-api.md), the files written in
[contracts/schema-reference.md](contracts/schema-reference.md).

## Prerequisites

- JDK 21 (Gradle toolchains download it).
- NTSchema 0.1.0 published (research R1), or a sibling checkout used through
  `-Pntschema.local=/absolute/path/to/NTSchema` (publication is refused while it is set).
- For the manual check: VS Code with the YAML extension (Red Hat, yaml-language-server).

## 1. Automated suites

```bash
./gradlew spotlessApply
./gradlew build
```

Expected: every test passes, among them:

| Suite | Proves |
|---|---|
| `modules/core` `SchemaGeneration*Test` | type mapping, bounds, defaults, comments, closed sections, recursion, warnings (US1, FR-001 to FR-011) |
| `modules/core` `SchemaKeySupersetTest` | the schema keys cover every saved key of every test model (FR-008, SC-002) |
| `modules/core` `ExampleModelSchemaGoldenTest` | the schema of the example model, draft-07 and 2020-12, byte for byte |
| `modules/core` `YamlSchemaReference*Test` | first line, header kept, one line after 10 cycles, versions and migration (US1-3, US2, SC-004) |
| `modules/core` `EditorProxyTest` | the NTSchema validator, as a proxy of the editor, flags a key typo, `3000000000`, an empty primitive, a value outside the enumeration, and accepts the saved default file (US1, SC-003) |
| `modules/core` `JsonSchemaReferenceTest` | `$schema` first, allowed by the schema, ignored on load, kept when disabled (US3) |
| `modules/yaml`, `modules/json` `*ModuleSchemaStyleTest` | each module registers its reference style |

To regenerate a golden file after an intended change: `./gradlew :modules:core:test -Dntconfig.golden.update=true`,
then review the diff (the run fails on purpose).

## 2. The example model, by hand

The root demo (`src/main/kotlin/Main.kt`) saves `config.yml` with a reference and writes the schema next
to it. The root project has no `run` task: run `re.neotamia.config.main.MainKt` from the IDE, in the
repository root, then:

```bash
head -n 3 config.yml
ls schemas/
```

Expected: the first line of `config.yml` is
`# yaml-language-server: $schema=schemas/config-v2.schema.json`, followed by the declared header; the
file `schemas/config-v2.schema.json` exists.

## 3. Manual check in VS Code (SC-001)

Open the folder holding `config.yml` and `schemas/` in VS Code with the YAML extension, then open
`config.yml`:

1. In an empty line at the root, trigger completion: every key of the model is offered.
2. Hover `name`, `nested`, `multiline`: the comments are shown, line breaks kept.
3. Rename `name` to `nmae`: the key is underlined (property not allowed).
4. Set `toto: 3000000000`: underlined (maximum of a 32-bit integer).
5. Set `test: UWUX`: underlined, the completion offers `UWU` and `OWO`.
6. Empty `toto:`: underlined; empty a nullable field: not underlined.
7. Remove the `decimals` key: no diagnostic (a missing key is filled with its default).

## 4. Versions (US2)

With the `ServerConfig` model at version 2 of the demo: keep a `server.json` at version 1, load it
without migration and save it, then with `migrateAndLoad` and save it. The reference goes from
`server-v1.schema.json` to `server-v2.schema.json`, and the file always holds one `$schema`.

## 5. TOML (US3, research R17)

Save the example model as `config.toml`: no directive is written. Associate the schema in the editor
settings as shown in [contracts/schema-reference.md](contracts/schema-reference.md#toml-schemareferencestylenone),
and check completion as in step 3.
