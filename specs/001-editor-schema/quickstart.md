# Quickstart: validate the editor schema end to end

Runnable checks that prove spec B works, from the automated suites to the manual check in VS Code. The API
is in [contracts/java-api.md](contracts/java-api.md), the files written in
[contracts/schema-reference.md](contracts/schema-reference.md).

## Prerequisites

- JDK 21 (Gradle toolchains download it).
- NTSchema 0.1.0, resolved from `repo.neotamia.re/releases` (research R1); to work against NTSchema `dev`,
  a checkout used through `-Pntschema.local=/absolute/path/to/NTSchema` (publication is refused while it is
  set).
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
| `modules/core` `SchemaGenerationAddressFormatTest` | `URL` strict by default (`https://example.com/a b` refused), `setAddressFormat(LENIENT)`, `@ConfigAddressFormat` both ways and on collection elements, a refused default made lenient with a warning (US1 scenarios 10 and 11, FR-012) |
| `modules/core` `SchemaKeySupersetTest` | the schema keys cover every saved key of every test model (FR-008, SC-002) |
| `modules/core` `ExampleModelSchemaGoldenTest` | the schema of the example model, draft-07 and 2020-12, byte for byte |
| `modules/core` `YamlSchemaReference*Test` | first line, header kept, one line after 10 cycles, versions and migration (US1-3, US2, SC-003, SC-004) |
| `modules/core` `EditorProxyTest` | the NTSchema validator, as a proxy of the editor, flags a key typo, `3000000000`, an empty primitive, a value outside the enumeration, and accepts the saved default file (US1, SC-001 automated part) |
| `modules/core` `RootKeySchemaReferenceTest` | JSON and TOML: `$schema` first, allowed by the schema, ignored on load, no warning nor backup on save, kept when disabled (US3) |
| `modules/yaml`, `modules/json`, `modules/toml` `*ModuleSchemaStyleTest` | each module registers its reference style |

To regenerate a golden file after an intended change: `./gradlew :modules:core:test -Dntconfig.golden.update=true`,
then review the diff against [data-model.md](data-model.md) (the run fails on purpose).

## 2. The example model, by hand

The root demo (`src/main/kotlin/Main.kt`) saves `config.yml` (model `Config`, YAML) and `server.json`
(model `ServerConfig`, JSON, migrated from version 1) with a reference, and writes each schema, generated
for the format of its file, to `schemas/`. The `runDemo` task (added by phase 7, T069) runs it in
`build/demo/`:

```bash
./gradlew runDemo
head -n 3 build/demo/config.yml
head -n 2 build/demo/server.json
ls build/demo/schemas/
```

Expected: the first line of `config.yml` is
`# yaml-language-server: $schema=schemas/config-v2.schema.json`, followed by the declared header;
the first key of `server.json` is `"$schema": "schemas/server-v2.schema.json"`; `schemas/` holds
`config-v2.schema.json` and `server-v2.schema.json`.

## 3. Manual check in VS Code (SC-001)

Open `build/demo/` (it holds `config.yml` and `schemas/`) in VS Code with the YAML extension, then open
`config.yml`:

1. In an empty line at the root, trigger completion: every key of the model is offered.
2. Hover `name`, `nested`, `multiline`: the comments are shown, and the two lines of the comment of
   `multiline` stay two lines.
3. Rename `name` to `nmae`: the key is underlined (property not allowed).
4. Set `toto: 3000000000`: underlined (maximum of a 32-bit integer).
5. Set `test: UWUX`: underlined, the completion offers `UWU` and `OWO`.
6. Empty `toto:`: underlined. Then add a line `motd:` at the root (the only nullable key of the model; the
   save omits it while it is null): not underlined.
7. Remove the `decimals` key: no diagnostic (a missing key is filled with its default).

## 4. Versions (US2)

Automated: `YamlSchemaReferenceVersionTest` (an untouched v2 file keeps its v2 reference; once rewritten,
after a migration or not, it references v3 and validates against the v3 schema). By hand, after section 2:
run `./gradlew runDemo` a second time, then `grep -c '"\$schema"' build/demo/server.json` prints `1` (the
legacy file was migrated from version 1 by the first run and its reference names version 2, the current
version of `ServerConfig`).

## 5. TOML (US3, research R17)

Automated: the TOML leg of `RootKeySchemaReferenceTest` (`"$schema"` first key, reserved on load and on
save). By hand (optional): with Even Better TOML, a TOML file whose first key is
`"$schema" = "<absolute URL of a published schema>"` gets completion and diagnostics as in section 3; with
Tombi, associate the schema in `tombi.toml` as shown in
[contracts/schema-reference.md](contracts/schema-reference.md).
