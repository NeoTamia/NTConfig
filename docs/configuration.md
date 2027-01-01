# Configuration

## Naming strategies

The naming strategy turns the field names of the model into the keys of the file. It is
`NamingStrategy.KEBAB_CASE` by default, for every format: `serverName` is written `server-name`.

`setNamingStrategy(NamingStrategy)` changes the default. `setNamingStrategy(Class, NamingStrategy)`
gives the files of one format their own strategy, the other formats keep the default:

```java
final NTConfig ntConfig = new NTConfig();
YamlModule.register(ntConfig);
JsonModule.register(ntConfig);
// YAML stays in kebab-case (server-name), JSON uses the field names as they are (serverName).
ntConfig.setNamingStrategy(JsonFormat.class, NamingStrategy.IDENTITY);
```

The format is named by its type and the strategy applies to every format of that type: the fancy
and the minimal JSON formats, the YAML format of any thread. The format of a file is the one
registered for its extension, or the one of the `FileConfig` given to `save(FileConfig, ...)` and
`load(FileConfig, ...)`. For the field names as they are, `IDENTITY` is the strategy that never
changes a key; `CAMEL_CASE` keeps a name that is already camelCase (`serverURL`, `useSSL`, `posX`)
but rewrites a name written with separators or in capitals (`max_players` becomes `maxPlayers`).
`clearNamingStrategy(Class)` removes the strategy of a format,
`getNamingStrategy()` returns the default one and `getNamingStrategy(ConfigFormat)` the one a format
uses.

The strategy of the file is used everywhere the file is converted: save, load, the template of
`migrateAndLoad`, the version key, `ConfigMigrationManager.migrateRaw` and the unknown key
detection. The key of a field is chosen in this order: the non-blank `key` of `@SerdeConfig`, then
`@SerdeKey`, then the words of `@SerdeWords` joined by the strategy, then the strategy applied to
the field name. A blank `@SerdeConfig` key does not fix the key: the field takes the key of its
`@SerdeKey` or of its `@SerdeWords`, and otherwise the strategy applies to its name.

`@SerdeWords` is what a model needs when its words cannot be split automatically: the strategy joins
the words in the convention of the format, so one model is `max-hp-value` in the kebab-case of YAML
and `maxHpValue` in the camelCase of JSON.

```java
class Settings {
    @SerdeWords({"max", "hp", "value"})
    int maxHPValue;   // max-hp-value, max_hp_value, maxHpValue, MaxHpValue
}
```

The strategy also owns the splitting of a field name: `maxHPValue` is `max-hp-value` in kebab-case
and `max_hp_value` in snake-case, `HTTPServer` is `http-server`, `userIDs` is `user-ids`, and
`CAMEL_CASE` keeps a name that is already camelCase as it is. NTConfig applies the strategy of
night-config and never splits nor joins a key itself.

Each naming strategy gets its own serializer and deserializer, so one `NTConfig` converts YAML and
JSON files from several threads at the same time without mixing their keys. `new NTConfig()` and
`new NTConfig(ObjectSerializerBuilder, ObjectDeserializerBuilder)` build them from the builders,
once per strategy in use; the type adapters registered with `registerTypeAdapter` apply to all of
them. `new NTConfig(SerdeContext)` and `new NTConfig(ObjectSerializer, ObjectDeserializer)` use the
single context given for every file, set to the default strategy: it cannot be copied with another
strategy, so a format strategy that differs from the default throws `IllegalStateException`. Set the
strategies and register the adapters before the instance is used.

### The version key

The version of a file is read and written under the key the serializer writes for the field
annotated with `@ConfigVersion`: its `@SerdeKey`, else the strategy of the file applied to its name
(`configVersion` is `config-version` in kebab-case). When that key is missing, the version is read
under a variant of the field name: the raw field name, which older versions of NTConfig used, or the
field name in another built-in strategy (`KEBAB_CASE`, `SNAKE_CASE`, `CAMEL_CASE`, `PASCAL_CASE`),
so a file written before a change of convention keeps its version and only the steps after it run.
Only the variant the file actually holds is used. It is moved to the right key: the next write puts
the version under that key and removes the old one, without a warning, and the variant is never
reported as an unknown key. The variant lookup only applies to `migrateAndLoad` and `loadAndUpdate`:
a plain `load` of a file holding the version only under a variant fails with "Missing configuration
entry", like any other missing key. A variant that is the key of another field of the model is that
field, never the version. When several variants hold different versions, NTConfig cannot tell
which one is right: `migrateAndLoad` and `loadAndUpdate` throw an `NTConfigException` naming them,
before any step runs, and the file is left as it is. A variant found beside the right key is a
leftover, reported as an unknown key.

### Changing the naming convention

`ConfigMigrationHelpers.renameKeys(config, Model.class, from, to)` renames the keys of a file from
one strategy to the other, following the fields of the model, and returns the number of keys
renamed. Run it in a migration step to move existing files to a new convention:

```java
// Version 1 was written in camelCase, version 2 is kebab-case.
ntConfig.registerMigrationSteps(Settings.class, new ConfigMigrationStep("1", "2",
        config -> ConfigMigrationHelpers.renameKeys(config, Settings.class,
                NamingStrategy.IDENTITY, NamingStrategy.KEBAB_CASE, ntConfig::hasTypeAdapter),
        "camelCase to kebab-case"));
```

```yaml
# before                     # after
configVersion: 1             config-version: 2
serverName: lobby            server-name: lobby
mainServer:                  main-server:
  hostName: example.org        host-name: example.org
```

- It walks nested sections, lists of sections, and the values of a map whose value type is a model
  class. The keys of a map are data, never renamed.
- The comments of a renamed key follow it, and the values are untouched.
- A field whose key an annotation fixes, `@SerdeKey` or a non-blank `@SerdeConfig` key, keeps it; a
  `transient` field or a field skipped by `@SerdeSkip` (always) is ignored, as the serializer does; a
  field whose declared type is an interface, an abstract class or a JDK type is renamed but its value
  is not walked. The key of a field with `@SerdeWords`, or with a blank `@SerdeConfig` key, is
  renamed as any other: the strategy builds both keys.
- The value of a type written by a type adapter holds the keys of the adapter: pass
  `ntConfig::hasTypeAdapter` (or any `Predicate<Type>`) so that it is left as it is.
- A key is never overwritten: when the target key already exists, the target wins and the source
  stays, to be reported as an unknown key, and backed up, by the save that follows.
- The keys no field names, the unknown keys, are left for that save to report.
- It uses the current model: register its step last, or rename by hand (`ConfigMigrationHelpers.rename`)
  the fields whose name changed since the file was written.
- Give the strategy the file was really written with. For a file whose keys are the field names, that
  is `IDENTITY`, the strategy that never changes a key. `CAMEL_CASE` reads such a file too, since it
  keeps a name that is already camelCase as it is (`serverURL`, `useSSL`, `posX`), but it rewrites a
  name written with separators or in capitals (`max_players` becomes `maxPlayers`, `MAX_PLAYERS`
  `maxPlayers` too).

## Unknown keys

NTConfig never keeps a key it does not know. When a write target already exists and contains a key
that the model does not produce (`prot: 8080` instead of `port: 8080`, a leftover from an old
version, ...), the file is backed up, the key is reported, and then the file is written without it.

Detection compares the tree read from the file with the tree the model renders, recursively through
sections. Paths are reported in JSONPath form, the notation of the paths of NTSchema, the same on a
load and on a save: `$.prot`, `$.server.prot`, `$.servers[2].nmae`. A key that is not a name uses the
bracket notation with a quoted name, where `'` and `\` are escaped with a `\` and the control
characters below U+0020 become `\b`, `\f`, `\n`, `\r`, `\t` or `\u00XX`: `$['my key']`,
`$.server['a.b']`, `$['1st']`, `$['it\'s']`. A hyphen takes the brackets too, so the kebab-case keys
NTConfig writes by default read `$['server-port']` (before spec 002 a save wrote `$.server-port`). The version key of the model
is never reported: neither the key the serializer writes for the version field nor, when the file
lacks it, the variant of the field name it holds instead (see [The version key](#the-version-key)),
which the write moves to the right key.

With `save(FileConfig)`, the keys the caller put in memory on the `FileConfig` count too: a key the
model does not know is an unknown key like one read from the file. It is reported (with the keys of
the file, in one warning), removed from the `FileConfig` before the write, and strict mode refuses
the save without touching the `FileConfig`. A key that only the memory held was never in the file:
when no key of the file is unknown, nothing is backed up, the warning has `removing` unset and no
backup, and its message says the keys are not written rather than removed from the file.

Every load detects the unknown keys too, against the model it fills, after the migration chain
when there is one: `load` (into an instance, a class or from a `FileConfig`) and `migrateAndLoad`
when it does not write the file. They are reported as a warning of kind `UNKNOWN_KEYS` with
`removing` unset and no backup, whose message says the next save removes them: the load leaves the
file as it is. In strict mode such a load throws an `NTConfigException` and changes nothing: a
`load` into an instance checks a fresh instance of the same class first, created through its public
no-argument constructor, so the given instance is not touched. A class without a public no-argument
constructor is checked on the instance itself, which is then already filled: NTConfig never opens a
private constructor with `setAccessible`.

To know the keys of the model, a load renders the loaded instance in memory with the serializer,
as a save does, without writing anything. A `Saveable` or `SaveableCommented` model is not checked
by a load: its keys are written by its own `save`, and a load never runs it. Its unknown keys are
reported, backed up and removed by the next save, where running `save` is expected. A `Saveable`
nested in a field of another model is serialized field by field, like any other value, so this only
concerns the model itself. When `migrateAndLoad` writes the file (a migration ran, missing values were
merged, or the strategy is `OVERRIDE`) and with `loadAndUpdate`, which always writes, the keys are
detected once, by the save, and reported as removed. `MigrationResult.unknownKeys()` lists them in
both cases, and `MigrationResult.wasWritten()` tells which one happened. Every public load method
has a model to render; only a root `Saveable` model skips the detection, as said above.

`MigrationResult.wasWritten()` is true whenever the call wrote the file: a migration, a merge of
missing values, an `OVERRIDE`, a missing file created from the template, or the save that
`loadAndUpdate` always does. `wasMigrated()` only covers a change of content (migration, merge or
`OVERRIDE`), so it stays false when `loadAndUpdate` rewrites an up to date file or when
`migrateAndLoad` creates a missing one.

Lists of sections are not matched by position. The shape of a list is the union, at every depth, of
the shapes of all its rendered elements: a key of a file element is unknown only when no rendered
element has it. Reordering the list reports nothing, the elements the model removed are not unknown
keys, and a section or a free key map that only some elements carry is not reported either. The
reported path carries the index of the element in the file. A list that the model renders empty was
emptied on purpose, so its elements are not unknown keys; when the declared element type of the
field is a model class (`List<Server>`), the keys of each element of the file are still checked
against that type, and a typo is reported with its index (`$.servers[0].nmae`). A list of a type
that is not a model class (`List<String>`, an interface) reports nothing.

The keys of a `Map` field are chosen by the code, so they are never unknown: an entry that the file
has and the model no longer holds (`homes.remove("alice")`) was removed on purpose and is dropped
without a warning or a backup, in strict mode too. Only the entries present on both sides are
explored, through nested maps and lists, so a typo inside a remaining entry
(`$.homes.bob.yy`) is still reported.

A key that the model declares is known, even when the render omits it: a field skipped by
`@SerdeSkipSerializingIf` (`IS_EMPTY`, `IS_NULL`, ...) still names a key of the file. The key of a
field follows the same rules as the serializer: the non-blank `@SerdeConfig` key, then `@SerdeKey`,
then the words of `@SerdeWords` joined by the naming strategy, then the naming strategy applied to
the field name. The keys of the values of a map are known inside each entry of the map.

A key left out on save by such a condition is read back as the value the condition implies: `null`
for `IS_NULL`, an empty string, list, map or array for `IS_EMPTY`, the current value of the instance
for a custom condition. A missing key whose value the serializer could never have skipped, the key of
a primitive or of a boxed number for instance, is a genuinely missing key and fails as before. The
reload reports no unknown key and makes no backup.

Fields that serde ignores both when reading and when writing are not declared keys: a `transient`
field (the default serializer honours the modifier) or a field skipped by `@SerdeSkip` with `ALWAYS`
is never looked at, so a file key naming it is reported and dropped.

A key declared but omitted by the render (a `null` section skipped by `@SerdeSkipSerializingIf`, an
empty list...) is known, and its content is checked against the declared type of the field: a
model class gives the keys of its fields, with the same rules as above, a `List<Server>` or an array
the keys of its elements, a `Map<String, Server>` the keys of each of its entries. A typo nested
inside a skipped section is therefore reported (`$.server.prot`) before the section is dropped. A
field whose type is an interface, an abstract class, a JDK or Kotlin type is not explored. A type
written by a `TypeAdapter` registered with `ntConfig.registerTypeAdapter` is not explored either:
its keys are the ones the adapter writes, which only the render shows. An adapter registered
elsewhere (on the `SerdeContext` or the serializer builders given to the constructor) is not known
to the detection, so the keys of its type would be derived from its fields: register adapters
through `NTConfig`.

A save runs in this order: detect the unknown keys, apply the strict mode, back the file up, report
the keys, write the file. The keys are reported to the warning handler of the instance (see
[Warnings](#warnings)) before they leave the file, with the backup that holds them: a warning of
kind `UNKNOWN_KEYS`, with `removing` set, that lists every path, states that the keys are being
removed and gives the backup path. If the write fails after the report, the file is left as it was
and the backup is kept.

The backup is created with the `BackupManager` configured on the `ConfigMigrationManager`, with the
`unknown-keys` suffix. It is made even when the backup manager is disabled
(`new BackupManager(dir, false)`): a key never leaves a file without a copy of it, so disabling
backups only turns off the migration backups. When the same operation already migrated the file, the
migration backup is reused: a single backup covers the operation.

### Strict mode

Strict mode is off by default. `ntConfig.setStrictMode(true)` turns it on for every call of the
instance: unknown keys, on a save as on a load, and an unreadable file that a save would overwrite
then throw a `NTConfigException` listing the paths (or the parsing error) and nothing is written:
the file stays byte for byte identical and the caller's `FileConfig`, if any, is not touched. When
the very same operation also ran a migration, the backup that the migration took before it detected
the keys is kept: it is harmless and lets you inspect what was there.

A load does not check the unknown keys of a root `Saveable` or `SaveableCommented` model, since that
would run its `save` (see above): a strict load of such a model succeeds whatever keys the file
holds. The next save, strict too, refuses them.

The main save and load methods have an overload taking a `Strictness` as last parameter (listed
below), which changes the strict mode for that call only: `STRICT` and `LENIENT` win over the setting of the instance, `DEFAULT` follows it.
A `null` strictness is rejected with a `NullPointerException`. The overloads without a `Strictness`
use `DEFAULT`.

```java
ntConfig.setStrictMode(true);
// This call only warns, whatever the instance says.
Settings settings = ntConfig.load(path, Settings.class, Strictness.LENIENT);
// This one fails on unknown keys even on a lenient instance.
ntConfig.save(path, settings, Strictness.STRICT);
```

The overloads are `save(Path, T, Strictness)`, `save(FileConfig, T, Strictness)`,
`load(Path, T, Strictness)`, `load(Path, Class, Strictness)`, `load(FileConfig, Class, Strictness)`,
`migrateAndLoad(Path, Class, T, MergeStrategy, Strictness)` and
`loadAndUpdate(Path, Class, T, MergeStrategy, Strictness)`. The other overloads have none and always
use the setting of the instance: `save(String, T)`, `load(String, T)`, and `migrateAndLoad` /
`loadAndUpdate` without a merge strategy (pass `null` as the strategy to get the default one with a
`Strictness`).

### Unreadable files

A file that exists but cannot be parsed is the worst case for a save, so it is never overwritten
silently: the file is backed up with the `unreadable` suffix, even when backups are disabled, then a
warning of kind `UNREADABLE_FILE` gives the parsing error (its `cause`) and the backup path, and only
then the file is overwritten. In strict mode a `NTConfigException` is thrown and nothing is written.
Only a save overwrites an unreadable file. `migrateAndLoad` and `loadAndUpdate` load the file first,
and a load never resets a configuration it cannot read: in lenient and strict mode alike they throw
an `NTConfigException` that names the file and carries the parsing error (night-config's
`ParsingException`) as its cause. Nothing is written, backed up or reported; the user fixes or
removes the file.

## Warnings

Every warning of an `NTConfig` instance goes to one receiver, its `NTConfigWarningHandler`. A warning
is an `NTConfigWarning` record that names the file concerned:

| Component     | Meaning                                                                                  |
|---------------|------------------------------------------------------------------------------------------|
| `file`        | the configuration file                                                                   |
| `kind`        | `UNKNOWN_KEYS`, `UNREADABLE_FILE` or `MIGRATION_HOOK_FAILED`                             |
| `unknownKeys` | the unknown key paths, in JSONPath form; empty for the other kinds                       |
| `backupPath`  | the backup of the file taken before the change, or `null`                                |
| `removing`    | `true` when the content is being removed from the file, `false` when it is only reported |
| `message`     | a human-readable description, with the file and every path                               |
| `cause`       | the error behind the warning (parsing error, exception of a hook), or `null`             |

```java
ntConfig.setWarningHandler(warning -> {
    switch (warning.kind()) {
        case UNKNOWN_KEYS -> logger.warning("Unknown keys " + warning.unknownKeys() + " in " + warning.file());
        default -> logger.warning(warning.message());
    }
});
```

Without a handler of its own, or after `setWarningHandler(null)`, the instance logs every warning
with `System.Logger` (logger `re.neotamia.config`) at `WARNING`, with its cause.

A migration hook that throws does not fail the migration: the failure is a `MIGRATION_HOOK_FAILED`
warning sent to the handler of the instance that runs the migration (`migrateAndLoad`,
`loadAndUpdate`). A `ConfigMigrationManager` used on its own logs it, or reports it to the handler
given to `migrateRaw`.

A handler that throws never makes a save, a load or a migration fail, whether the file was already
written or not: the exception is caught and logged with `System.Logger` at `WARNING`.

## Saveable objects

A class implementing `Saveable` or `SaveableCommented` writes and reads its own keys instead of being
serialized field by field. It only fills an in-memory tree (`save(Config)`,
`save(CommentedConfig)`) and reads a read-only view of the loaded tree (`load(UnmodifiableConfig)`,
`load(UnmodifiableCommentedConfig)`): it never receives a `FileConfig`, so it cannot write the file
itself. The tree it renders goes through the same steps as any model: unknown keys are reported
against it, the file is backed up, and only then NTConfig writes the file.

```java
public class ManualConfig implements SaveableCommented {
    private String value = "default";

    @Override
    public void save(CommentedConfig config) {
        config.set("manual-value", value);
        config.setComment("manual-value", "Set by hand");
    }

    @Override
    public void load(UnmodifiableCommentedConfig config) {
        value = config.getOrElse("manual-value", "default");
    }
}
```

Up to 0.1.1 these methods took a `FileConfig` / `CommentedFileConfig`. To migrate, change the
parameter types as above; the calls on the tree (`set`, `get`, `setComment`, `setTyped`,
`getTyped`, ...) stay the same, and calls such as `save()` or `load()` on the file configuration
must go: file I/O is NTConfig's job.

## Atomic writes

The files NTConfig writes itself (`save(Path)`, `save(String)`, `migrateAndLoad`, `loadAndUpdate`)
are replaced atomically, with night-config's `WritingMode.REPLACE_ATOMIC`: the content goes to a
temporary file of its own in the same directory (`config.new.<random>.tmp.yml` for `config.yml`),
which is then renamed over the file. A crash or a kill during a save leaves either the old file or
the new one, never a truncated one; at worst a `*.tmp.*` file is left behind, which no later save
reuses or removes.

A rename replaces the file instead of rewriting it, so night-config keeps what the old file carried:

- the POSIX permissions: the temporary file is created with the permissions of the file before the
  first byte is written, so a `rw-------` file is never readable by others, not even during the save;
- symbolic links: the link is followed and the file it points to is replaced, next to it, so the link
  stays a link;
- read-only files: a file that cannot be written is refused, although the rename alone would only
  need the directory to be writable.

The replaced file belongs to the user that writes it, and a hard link to the old file keeps the old
content. When the file system cannot rename atomically, the save fails and the old file is left
untouched. A save that cannot write the file, a read-only file or a cycle of symbolic links for
instance, fails with an `NTConfigException` whose cause tells why.

`save(FileConfig)` writes with the settings of the given configuration, its `WritingMode` included:
build it with `writingMode(WritingMode.REPLACE_ATOMIC)` to get the same guarantees. Later saves on
the `FileConfig` returned by `save(Path)` write the same way.

## Backups

`BackupManager(dir, false)` disables the migration backups only. The backups taken before a save
removes content, unknown keys or an unreadable file, are always made (`createSafetyBackup`).

Backups are named `<name>_<suffix?>_<date>_<hash><extension>` (`config_v1_2024-05-01_12-00-00_1a2b3c4d.yml`).
The hash is the first 8 hexadecimal characters of the SHA-256 of the content, so two backups of
different contents taken in the same second never collide.

The content is first written to a temporary file in the backup directory, with the permissions of
the original file, then published under the backup name with a hard link, which fails when the name
is taken: a backup is never overwritten, not even by a concurrent writer, and no empty or truncated
file ever appears under a backup name, even if the process is killed (at worst a `.backup*.tmp` file
is left behind). On a file system without hard links, the temporary file is moved without replacing
an existing file.

When the file found at the name already holds the same bytes it is reused as is, and when it holds
something else (hash collision, corrupted file, a directory) the backup goes to `<name>-1`,
`<name>-2`, ... The full content is compared, never just the hash.

## Comments

When a comments-capable format (YAML, TOML) is written over an existing file, the comments read from
the file are reported on the same keys, and the header of the file replaces `@ConfigHeader`. Every
kind of comment that night-config reads is kept, recursively through sections:

- the comment above a key;
- the comment at the end of the line of a key or of a value (`port: 80 # inline`), and the comments
  after an entry;
- the blank lines before an entry;
- the comments of list items, above an item or at the end of its line. YAML writes them back per
  item while the list still holds the items they were read with; TOML has no comment per item, so
  night-config folds them above the key of the list;
- the footer of the file and of each section: the comments after its last entry.

The comment of the file wins over the comment of the model: `@SerdeComment` only applies to keys that
have no comment in the file, typically new keys.

The comments written are the ones of the file as it is on disk when the save starts, and the ones
of the model. With `save(FileConfig)`, the comments that the `FileConfig` holds in memory, from an
earlier load or save or set by hand, are dropped before the write: a `FileConfig` reused after the
user deleted a comment from the file does not bring it back.

Since the file wins, keep in mind that:

- changing the text of a `@SerdeComment` does not update existing files. Only new files and keys
  without a comment get the new text, unless a migration step drops the comment of the file with
  `ConfigMigrationHelpers.resetComment` (see below);
- a comment the user deleted comes back: the key has no comment in the file any more, so the
  `@SerdeComment` of the model applies again at the next save;
- a header present in the file shadows `@ConfigHeader`, so a changed `@ConfigHeader` does not reach
  existing files. When the user deleted the header, `@ConfigHeader` comes back.

The header is the leading block of `#` lines when it is separated from the content by a blank line,
which is the shape NTConfig writes. The parsers read it as the header of the file, not as the
comment of the first key, so it is written once, with the indentation of its lines.

With a migration, the comments of the migrated tree reach the written file. A migration step can
change a comment:

```java
public class ResetCommentStep implements ICommentedConfigMigrationStep {
    @Override
    public void migrate(CommentedConfig config) {
        ConfigMigrationHelpers.rename(config, "old-name", "new-name");
        // Drop the comment of the file so that @SerdeComment applies again.
        ConfigMigrationHelpers.resetComment(config, "new-name");
        // Or force a comment, which wins over @SerdeComment.
        ConfigMigrationHelpers.setComment(config, "value", "Now counts seconds");
    }
}
```

`rename` and `move` carry every comment of the value along (above, at the end of the line, on its
list items, the blank lines before it); `copy` and `wrapValue` carry the comment above the key.

Limitations:

- the comment of an unknown key is dropped with the key, it stays in the backup;
- comments of sections inside a list are only carried over by position when the list has the same
  size in the file and in the rendered tree. As soon as the model adds or removes an element, the
  positions no longer match: the comments inside the elements of the file (above their keys, at the
  end of their lines, their footers) are then folded above the key of the list, in the order of the
  file, after the comment the key already has. They are not lost, but they no longer sit next to
  their element. The comment of TOML after the last `[[table]]` of the file is the footer of the
  last element, so it is folded the same way when that list changed size.

## TOML and the schema reference

With a schema reference set (`setSchemaReference`, see the editor schema), a TOML file registered through
`TomlModule` carries the reference as its first root key, quoted since `$` is not allowed in a bare key:

```toml
"$schema" = "https://example.org/schemas/myplugin-v3.schema.json"
name = "Config"
version = 3

[nested]
count = 10
```

For a model that does not declare the key, the key is reserved: a load maps it to no field and never
reports it as unknown (a `Saveable` still sees it in the tree its `load` receives, as every key), and a
save never reports nor backs it up. Without a reference, a `$schema` written
by hand is kept, and a comment written on the key stays with it. A `Saveable` whose default instance does
not write the key does not own it: a `$schema` its current save writes is replaced by the reference, else
by the value of the file, else by the value the caller's `FileConfig` holds in memory, and is dropped when
there is none of them.

A model that declares the key (a root field whose key is `$schema`, through `@SerdeKey`, `@SerdeConfig(key)`
or a naming strategy), or a `Saveable` whose default instance writes it, owns it: it is an ordinary key,
loaded into the model, saved from it, and reported and backed up as unknown when the model omits it; such a
model cannot be saved with a reference in JSON or TOML (the save fails, nothing is written).

- **Taplo** (Even Better TOML, the usual VS Code extension) reads this key "as an URL": use an absolute
  location (`https://...`) for TOML files; a relative one is not guaranteed to work through the key.
- **Tombi** does not read the key. Associate the schema in the configuration of the tool instead, for
  example a `tombi.toml` beside the configuration files:

  ```toml
  [[schemas]]
  path = "https://example.org/schemas/myplugin-v3.schema.json"
  include = ["config.toml"]
  ```

- The `#:schema <reference>` directive, which Taplo and Tombi both read (relative locations included), is
  not written yet: the TOML writer of the night-config fork always writes `# ` before a header line, and
  its reader turns a hand-written `#:schema` into `# :schema` on the next save. Once the fork writes a
  header line verbatim (a spec of the night-config repository), the TOML module writes the directive too.

## Editor schema

NTConfig generates, from a model, a JSON Schema that editors use to complete the keys of a configuration
file, show their comments, and underline a typo, a value of the wrong type or out of range, or a value
outside an enumeration. Each saved file can reference the schema of the current version of its model.

### Enabling the reference

```java
final NTConfig ntConfig = new NTConfig();
YamlModule.register(ntConfig);

final SchemaReference reference = SchemaReference.of("https://example.org/schemas", "myplugin");
ntConfig.setSchemaReference(MyConfig.class, reference);
ntConfig.save(Path.of("config.yml"), new MyConfig());
```

The location is an absolute URI or a relative path (`schemas`, `../schemas`, resolved by the editor against
the configuration file); the base name starts the names of the schema files. A model without a public
no-argument constructor gives its default instance: `setSchemaReference(MyConfig.class, defaults,
reference)`. `setSchemaReference(MyConfig.class, null)` disables the reference.

### Writing and publishing the schema at each release

```java
final GeneratedSchema schema = ntConfig.generateSchema(MyConfig.class, YamlFormat.defaultInstance());
schema.writeTo(Path.of("build/schemas"), reference);   // myplugin-v3.schema.json, draft-07
```

Publish the written files at the location of the reference. A schema is generated for one format: publish,
under a base name, the schema generated for the format of the files that reference it. `toJson(Dialect)`
and `writeTo(directory, reference, Dialect.DRAFT_2020_12)` write JSON Schema 2020-12 instead of draft-07.

### Versions and earlier files

The schema file name carries the version of the model (`@ConfigVersion`): `myplugin-v3.schema.json`, or
`myplugin.schema.json` for a model without a version. A saved file names the schema of the current version
of the model that writes it, after a migration as without one. A file an earlier release wrote and that was
never rewritten keeps naming the schema of its version: keep publishing the earlier schema files, NTConfig
never rebuilds them. An earlier schema that is not published makes the editor report it missing; it has no
effect at runtime.

### YAML, JSON and TOML

- YAML: the reference is the first line, `# yaml-language-server: $schema=<reference>`, above the header
  the model declares (`@ConfigHeader`) or the one the file holds. It is replaced on each save, never
  duplicated; without a reference, a hand-written one is kept.
- JSON: the reference is the first root key, `"$schema"`. It is reserved: never passed to the model, never
  reported as unknown. A model that declares a root key `$schema` owns it, and cannot be saved with a
  reference in JSON or TOML.
- TOML: the same root key, quoted (`"$schema" = "..."`), see [TOML and the schema reference](#toml-and-the-schema-reference).

### Which keys accept an empty value

A key accepts an empty value (`port:` in YAML) when its field is not primitive and either its default is
`null` or it carries a runtime `@Nullable` (JSpecify, Jakarta, `javax.annotation`). Kotlin nullable types
are invisible at runtime: in Kotlin, give a null default, or annotate the field (`@field:Nullable`) with a
runtime annotation; JSpecify's type-use `@Nullable` is only seen with `-Xemit-jvm-type-annotations`.

### Adapters and warnings

A type converted by a type adapter is described by the form its default is written in (a text, an integer,
a list...). Keys the generation cannot describe precisely (an interface, `Object`, an unresolved type
variable, an adapter with no written default, a type no row maps) are described as any value, and
`GeneratedSchema.warnings()` names each one with its path; `writeTo` logs them. A default the schema itself
refuses is left out, with a `DEFAULT_REFUSED` warning.

### Addresses

A `URL` field, the items of a collection of `URL` and the values of a map of `URL` included, is described
with the `uri` format, which the load also enforces (`new URI(value).toURL()`): `https://example.com/a b`
is underlined, `https://example.com/a%20b` is not. A default `URL` the format refuses is left out, with a
warning, since a file saved from it would not load. A `URI` field is a plain text until NTSchema ships the
`uri-reference` format (it may be relative).

### Saveable models

A `Saveable` (or `SaveableCommented`) model writes its keys itself, so it has no fields to describe: its
schema is inferred from the tree its default instance writes. Texts, integers (with no bound), numbers,
booleans and arbitrary-precision numbers get their kind, sections are closed, and the items of a list are
the merge of all its items (two kinds at one place give any value). A key the default instance does not
write is refused by the schema, and `warnings()` holds one `INFERRED_FROM_SAVEABLE` warning at the root.

### Traps

- YAML 1.2 booleans: only `true` and `false` are booleans; `yes`, `on` are texts, underlined on a boolean
  key.
- `25565.0` on an integer key is underlined by the editor, and accepted at runtime.
- One reference per model class: a model whose files use two formats needs two base names, hence two
  `NTConfig` instances.

### Recipe

1. Register the formats, and set the reference of each model: `setSchemaReference(MyConfig.class, reference)`.
2. At each release, generate the schema of each model for the format of its files and `writeTo` the
   directory you publish.
3. Publish the files at the location of the reference, keeping the earlier ones.
4. Save the configuration files as usual: each one references the schema of the current version.
5. Open a file in an editor with a JSON Schema service (VS Code with the YAML extension, Even Better TOML):
   completion, hover and diagnostics follow the model.
