# Changelog

## [0.2.0](https://github.com/NeoTamia/NTConfig/compare/v0.1.1...v0.2.0) (2026-12-20)


### ⚠ BREAKING CHANGES

* **core:** getSerdeContext() returns the context of the default naming strategy and is no longer the only context: each naming strategy has its own, built on first use. The builders given to NTConfig(ObjectSerializerBuilder, ObjectDeserializerBuilder) are kept and mutated, their naming strategy replaced, to build one context per strategy. NTConfig(SerdeContext) and NTConfig(ObjectSerializer, ObjectDeserializer) refuse a format naming strategy that differs from the default with IllegalStateException.
* **core:** tell in MigrationResult whether the call wrote the file
* **core:** refuse an unparseable file in migrateAndLoad and loadAndUpdate
* **core:** drop the public NTConfigWarningHandler.deliver helper
* **core:** rename strict mode and let each call override it
* **core:** report every warning through one NTConfigWarningHandler
* **core:** Saveable.save/load now take Config/UnmodifiableConfig, and SaveableCommented.save/load take CommentedConfig/ UnmodifiableCommentedConfig. Replace the FileConfig/CommentedFileConfig parameter types; drop any save()/load() call on them, file I/O is NTConfig's job.

### ✨ Features

* **core:** Add ConfigMigrationHelpers.renameKeys to change the naming convention ([a180b5f](https://github.com/NeoTamia/NTConfig/commit/a180b5f67de5505f1cf4bfc3e5ee9544916bb7b0))
* **core:** Rename strict mode and let each call override it ([b5ea2e9](https://github.com/NeoTamia/NTConfig/commit/b5ea2e974c7baf9b57357ce6c02a24d5114addcb))
* **core:** Report every warning through one NTConfigWarningHandler ([c538f70](https://github.com/NeoTamia/NTConfig/commit/c538f7066ea8b9fac6228b508e7f5849c867f025))
* **core:** Set a naming strategy per format ([557ac58](https://github.com/NeoTamia/NTConfig/commit/557ac58b7385a0d990ca01b36bcd23c288c662a7))
* **core:** Tell in MigrationResult whether the call wrote the file ([f380345](https://github.com/NeoTamia/NTConfig/commit/f380345c12328a32fedfcd1fc8d2d2890874cff6))


### 🐛 Bug Fixes

* **build:** Catch Kotlin stdlib leaks through the published API ([9952239](https://github.com/NeoTamia/NTConfig/commit/9952239db8b5c5b3a9478c2ef9d63e5e7499a187))
* **core:** Avoid backup name collisions with a content hash ([fa1a477](https://github.com/NeoTamia/NTConfig/commit/fa1a4775dea8f4dae94f53383f938cb82e68c770))
* **core:** Back up and report unknown keys before the write removes them ([780573c](https://github.com/NeoTamia/NTConfig/commit/780573c89ebdd7976c883bb1e9c35ac2a8951d03))
* **core:** Close the internal FileConfig when a save fails ([fb25cf0](https://github.com/NeoTamia/NTConfig/commit/fb25cf02c22b14eea8dc91b6b53208775fc8cba3))
* **core:** Compare backup contents byte for byte, not by hash ([f2ad88f](https://github.com/NeoTamia/NTConfig/commit/f2ad88fcff6172ba512204a8bf93351572944099))
* **core:** Discover format modules from NTConfig's own class loader ([b86a839](https://github.com/NeoTamia/NTConfig/commit/b86a839439b8682e0592f2590fd694fa246c8f59))
* **core:** Do not report removed map entries as unknown keys ([923edc9](https://github.com/NeoTamia/NTConfig/commit/923edc90ea790d5cf7ce05b3b1df702462f882d3))
* **core:** Drop the stale comments of a reused FileConfig before writing ([d59914f](https://github.com/NeoTamia/NTConfig/commit/d59914f8e1f362f3233bae4db83ec1c891b37083))
* **core:** Escape control characters in bracketed JSONPath keys ([30af91e](https://github.com/NeoTamia/NTConfig/commit/30af91e47210f22b1da8b52651dec1c9f43210d2))
* **core:** Escape JSONPath keys and report keys set in memory on save(FileConfig) ([c15b08b](https://github.com/NeoTamia/NTConfig/commit/c15b08b0d7cf19c96aaf60407942d09b1c08b969))
* **core:** Find a @ConfigVersion field declared in a superclass ([c493d0c](https://github.com/NeoTamia/NTConfig/commit/c493d0c395dc7b8a561da83bc957c17fd6eac8ae))
* **core:** Find the version of a file written under another naming convention ([6a76e72](https://github.com/NeoTamia/NTConfig/commit/6a76e72c03e1bba695610ba3f36be77d7ee8069d))
* **core:** Fold the comments of a resized section list above its key ([7203564](https://github.com/NeoTamia/NTConfig/commit/7203564dd5a0ec349aedac7a9602b470b6610b69))
* **core:** Hand Saveable objects an in-memory tree, not a FileConfig ([37cf180](https://github.com/NeoTamia/NTConfig/commit/37cf180182d59154cab94480b16f67a253050fcc))
* **core:** Handle an unreadable file in migrateAndLoad and loadAndUpdate like save ([ae83a3c](https://github.com/NeoTamia/NTConfig/commit/ae83a3cc506960e6377af06b9d2d51a3f92f5996))
* **core:** Keep end-of-line, footer and list item comments on save ([a32e370](https://github.com/NeoTamia/NTConfig/commit/a32e37095fe96951730145b58cf5e3dbe3501ef7))
* **core:** Keep user comments when a config file is rewritten ([3d37243](https://github.com/NeoTamia/NTConfig/commit/3d37243865f1df2cd147f4594bbfbd7d70fd9534))
* **core:** Never run a Saveable's save or a private constructor during a load ([213c94b](https://github.com/NeoTamia/NTConfig/commit/213c94b2f4683cd6199e0118ecf68479cabf3e53))
* **core:** Never take the key of another field for a version variant ([b9b2a95](https://github.com/NeoTamia/NTConfig/commit/b9b2a95e167f28b981702cb70a878b07e641bba4))
* **core:** No backup and no removal wording for keys only set in memory ([3b4ab2a](https://github.com/NeoTamia/NTConfig/commit/3b4ab2ad8a85845fe4865705cae74d89302d0f3b))
* **core:** Publish backups atomically with a hard link ([30e8a1e](https://github.com/NeoTamia/NTConfig/commit/30e8a1e80f8ca3ab0a958911c9e0966deabc254e))
* **core:** Read and write the version under the key the serializer uses ([d95b295](https://github.com/NeoTamia/NTConfig/commit/d95b295bb0838073b43a84763649752ef14785e4))
* **core:** Refuse an unparseable file in migrateAndLoad and loadAndUpdate ([f6de2e2](https://github.com/NeoTamia/NTConfig/commit/f6de2e2a9a7e9b61b3eaaad649155a0a460c41be))
* **core:** Reject a null Strictness instead of reading it as DEFAULT ([11b2d44](https://github.com/NeoTamia/NTConfig/commit/11b2d44263910d32c0454c2b1a3b0c7e9cb9fc84))
* **core:** Report a file NTConfig cannot write as an NTConfigException ([c77ef71](https://github.com/NeoTamia/NTConfig/commit/c77ef71e3d4bc5d761c0292bda5276813b3045a3))
* **core:** Report unknown keys on every load and inside omitted sections ([03e3071](https://github.com/NeoTamia/NTConfig/commit/03e307111406620c1cad8fb572ad13a94b88d853))
* **core:** Report unknown keys only after the file is written ([7b8cdde](https://github.com/NeoTamia/NTConfig/commit/7b8cdde527dbcaa574249c961f9b5f4b6ffb52d5))
* **core:** Stop silently losing typos and user comments when a config is saved ([c42a371](https://github.com/NeoTamia/NTConfig/commit/c42a37184dab331b08dcd016175aa1cf858318ad))
* **core:** Treat types written by a type adapter as leaves in declared shapes ([57d7802](https://github.com/NeoTamia/NTConfig/commit/57d7802b85a60f1528b7a1e4037bf2d236881aa6))
* **core:** Unwrap the wildcards of nested Kotlin containers ([aeec55a](https://github.com/NeoTamia/NTConfig/commit/aeec55a6c4903e7711afd745fbb73bd55799831c))
* **core:** Warn about unknown keys and back up before dropping them ([80571c9](https://github.com/NeoTamia/NTConfig/commit/80571c9ff490e6bc745e26e841b0164079b8221e))
* **core:** Write config files atomically ([427c93b](https://github.com/NeoTamia/NTConfig/commit/427c93b3ba421be8d95593d9f697ea6b711ed1d4))


### 📚 Documentation

* **agents:** Root spotlessApply already formats buildSrc ([eea26e2](https://github.com/NeoTamia/NTConfig/commit/eea26e252f1ed43e1a944d15243c6c54cf401333))
* **configuration:** Describe the key resolution of night-config 3.12.0 ([58b361a](https://github.com/NeoTamia/NTConfig/commit/58b361a530939a1439d537eae1c996bdb1d73908))
* **configuration:** Describe the naming strategy per format and renameKeys ([5952be7](https://github.com/NeoTamia/NTConfig/commit/5952be72dd09d5f76af377159e7ad69859cbb239))
* **configuration:** Say where the version variant lookup applies ([6ab2818](https://github.com/NeoTamia/NTConfig/commit/6ab28187da571c9ae797921725417330fb62d3de))
* **constitution:** Amend to v1.1.0, optional Kotlin extensions and opt-in publishing ([0b8a312](https://github.com/NeoTamia/NTConfig/commit/0b8a3122a4d569b22f53ea89fec499a6c8c684d4))
* **constitution:** Describe the Spotless steps actually configured ([5c9887e](https://github.com/NeoTamia/NTConfig/commit/5c9887e6c8696292cc4ef505ed9ed74af3c53f77))
* **constitution:** List the four convention plugins ([430eb15](https://github.com/NeoTamia/NTConfig/commit/430eb15bb7906897c91a4dce38bc7882cce51901))
* **constitution:** Report unknown keys and back up before dropping them ([2d3ef84](https://github.com/NeoTamia/NTConfig/commit/2d3ef84cecf07f0196065f69f4efe1d27e814581))
* **core:** Describe how CAMEL_CASE names a key ([a935eb6](https://github.com/NeoTamia/NTConfig/commit/a935eb67a3957d16616c2ee729a45b65b27d7007))
* **core:** List the overloads that take a Strictness ([26b2eb8](https://github.com/NeoTamia/NTConfig/commit/26b2eb836698248e3a26dafb403a70acb49e414e))
* **core:** Prefer IDENTITY for camelCase keys and tell where the old version key goes ([47c15e4](https://github.com/NeoTamia/NTConfig/commit/47c15e40ea26792e399001466db16e7e2ea46602))
* **core:** Say that a strict load cannot check a root Saveable ([d3efe5d](https://github.com/NeoTamia/NTConfig/commit/d3efe5d3b8f8dc5a2bb8c8b2a1b6501b6ab9c2a7))
* Describe the optional Kotlin extensions ([16848e9](https://github.com/NeoTamia/NTConfig/commit/16848e98962f891d756fe97d422d02d50ec94e46))
* Document unknown key reporting and comment preservation ([0c724f9](https://github.com/NeoTamia/NTConfig/commit/0c724f9366c9c8dfe22bde757b6af99d0051652c))
* Explain comment precedence and when unknown keys are checked ([e889d46](https://github.com/NeoTamia/NTConfig/commit/e889d468c0535c6f607b1ec2ea0c91cfb88240c4))
* **github:** Use Kotlin 2.1+ in the template version examples ([038e671](https://github.com/NeoTamia/NTConfig/commit/038e671e70245058b035180c6018c55b4b6f0401))
* Link the NeoTamia night-config fork ([660c3e0](https://github.com/NeoTamia/NTConfig/commit/660c3e06d7a018acd4f2d7e742215718efc4f774))
* **readme:** Add installation, Java registration and Kotlin minimum ([99fd2e8](https://github.com/NeoTamia/NTConfig/commit/99fd2e82df34a88ac621184b5065bebeb4dc7829))
* **readme:** List the snapshots repository required by night-config ([67aefc7](https://github.com/NeoTamia/NTConfig/commit/67aefc77017929dfa457e09f9e158b7f0d5a3aa8))
* **roadmap:** End-of-line, footer and list item comments are kept on save ([e9643c4](https://github.com/NeoTamia/NTConfig/commit/e9643c472c1f98364c69ff7d181e20fff6da38c7))
* **roadmap:** Mark the unknown-keys fix as delivered by [#45](https://github.com/NeoTamia/NTConfig/issues/45) and [#48](https://github.com/NeoTamia/NTConfig/issues/48) ([b4cbb9f](https://github.com/NeoTamia/NTConfig/commit/b4cbb9f9b99a14fd60377d4a3a79cd5211999790))
* Spec-kit setup, constitution, specs and roadmap ([c5f123b](https://github.com/NeoTamia/NTConfig/commit/c5f123b874c2b9db084f92126d66ad10b24111c6))
* **specs:** Add editor schema, validation and serialization engine specs ([c73cf89](https://github.com/NeoTamia/NTConfig/commit/c73cf896609ce3bf9a2ccbac07bd8451913d1440))
* **specs:** Align NTConfig specs with the clarified NTSchema contract ([a6aca0c](https://github.com/NeoTamia/NTConfig/commit/a6aca0ce71a29cabb898d842aff3ed6104630b63))
* **specs:** Bump the constitution to a minor version ([#53](https://github.com/NeoTamia/NTConfig/issues/53)) ([0c59b09](https://github.com/NeoTamia/NTConfig/commit/0c59b09be5dd448e4962e3384b1de3d9124041eb))
* **specs:** Fix the English wording of the specs ([7130a3b](https://github.com/NeoTamia/NTConfig/commit/7130a3b3caaa0795c91f126846acf882bee94ada))
* **specs:** Move the Gson and Jackson engines to night-config ([cf85289](https://github.com/NeoTamia/NTConfig/commit/cf8528932be8c5d92be7b1d8fc649d5ab0231064))
* **specs:** Write the specs, roadmap and constitution in English ([9d04573](https://github.com/NeoTamia/NTConfig/commit/9d04573fd046a10d9472035835ebde831f980594))
* **specs:** Write the specs, roadmap and constitution in English ([b36eb4b](https://github.com/NeoTamia/NTConfig/commit/b36eb4b18f5fe35670fb91d0834826315701aa4d))


### ♻️ Code Refactoring

* **core:** Drop the public NTConfigWarningHandler.deliver helper ([9006ade](https://github.com/NeoTamia/NTConfig/commit/9006ade2623132f90ae6fe42b5f915dab9588b59))
* **core:** Keep the serde contexts when a type adapter is registered ([cfc5a83](https://github.com/NeoTamia/NTConfig/commit/cfc5a8350c5d28b6d5a7e08200882468f5d8ac7c))
* **core:** Update migration step interfaces and simplify configuration migration framework ([349c115](https://github.com/NeoTamia/NTConfig/commit/349c115d5aae24638a30ed8f0431b19c0e2dd9a0))
* **migration:** Replace ConfigMigrationStep with IConfigMigrationStep in migration classes ([77afe6d](https://github.com/NeoTamia/NTConfig/commit/77afe6d96c9d9fdb32a298d7d8c759dcd3711920))


### 🧪 Tests

* **core:** Cover a throwing warning handler during a load and a migrateAndLoad ([b0a6175](https://github.com/NeoTamia/NTConfig/commit/b0a61757d572cababd341d4a85645d650a556f78))
* **core:** Cover the key resolution of night-config 3.12.0 ([f2f2d04](https://github.com/NeoTamia/NTConfig/commit/f2f2d04e1eb6bbd4a026be3c3326107ea18f959d))
* **core:** Cover the remaining branch of the key resolution ([92e28dc](https://github.com/NeoTamia/NTConfig/commit/92e28dc966d8a4ae06e8fd3dac075d90efb59bea))
* **core:** Pin the camelCase key of a name that is already camelCase ([1fb5dd9](https://github.com/NeoTamia/NTConfig/commit/1fb5dd9fb627e528c165b477a0dc74ef5bb67a28))
* **core:** Pin the strategy of the format at each conversion call site ([b087a33](https://github.com/NeoTamia/NTConfig/commit/b087a33ddb38a13b3c77dff53d0ded3755eab31e))
* Cover the Kotlin extension overloads per format module ([444352b](https://github.com/NeoTamia/NTConfig/commit/444352bf5bb66845397e5dad9b350cc7c56f28fc))
* **json:** Read back a key skipped on save as its implied value ([5d5932a](https://github.com/NeoTamia/NTConfig/commit/5d5932ab9411b55dab2e3c85d412bd96c12fcaad))
* **json:** Use assertContains instead of assert ([ac0f317](https://github.com/NeoTamia/NTConfig/commit/ac0f317864a9105faf8c009e128714142e3ac022))
* **toml:** Read back a key skipped on save as its implied value ([f7a3c75](https://github.com/NeoTamia/NTConfig/commit/f7a3c75f9892b10a5fcfc0bbdd1cf86df54c071b))
* **yaml:** Read back a key skipped on save as its implied value ([242e23a](https://github.com/NeoTamia/NTConfig/commit/242e23a3630d1813cb9cba4e4c5ff0ad4cd8159d))


### 🔧 Build System

* **deps:** Bump Kotlin version to 2.3.21 in build configuration ([3652a38](https://github.com/NeoTamia/NTConfig/commit/3652a38f0fcf030016c55777d3e79dd10df249b5))
* **deps:** Bump Shadow plugin version to 9.4.1 in build configuration ([fdabf0a](https://github.com/NeoTamia/NTConfig/commit/fdabf0aed89ff3aeaf9893d559ee5dfac82f3eea))
* **deps:** Update dependency com.gradleup.shadow:shadow-gradle-plugin to v9.3.2 ([#27](https://github.com/NeoTamia/NTConfig/issues/27)) ([a85a929](https://github.com/NeoTamia/NTConfig/commit/a85a9299d89ca1a06ac2372350e82b9b672fa518))
* **deps:** Update dependency com.gradleup.shadow:shadow-gradle-plugin to v9.4.2 ([#36](https://github.com/NeoTamia/NTConfig/issues/36)) ([473b7bf](https://github.com/NeoTamia/NTConfig/commit/473b7bf1169d46f2eb8316ff72c4a98ba0447dfd))
* **deps:** Update dependency org.jetbrains.kotlin.jvm to v2.3.20 ([#32](https://github.com/NeoTamia/NTConfig/issues/32)) ([243a394](https://github.com/NeoTamia/NTConfig/commit/243a394e6699715e9f922539a185d877be7269e2))
* **deps:** Update gradle to v9.4.1 ([#29](https://github.com/NeoTamia/NTConfig/issues/29)) ([5bbfa20](https://github.com/NeoTamia/NTConfig/commit/5bbfa20a9407e35d3fe9910898da8fa236a08fab))
* **deps:** Update gradle to v9.5.1 ([#35](https://github.com/NeoTamia/NTConfig/issues/35)) ([a326546](https://github.com/NeoTamia/NTConfig/commit/a326546687d225c7f8e16279c760526534b30d5d))
* **deps:** Update night-config to 3.12.0 ([4ec8e46](https://github.com/NeoTamia/NTConfig/commit/4ec8e46a5b13db22fb0df5eaca2aa00e90aae700))
* **deps:** Upgrade night-config to 3.11.0 and drop the workarounds it replaces ([7f98102](https://github.com/NeoTamia/NTConfig/commit/7f98102338b68991c2f24de91246ae8fa2ec809f))
* **kotlin:** Compile the extensions for Kotlin 1.9 consumers ([29cf070](https://github.com/NeoTamia/NTConfig/commit/29cf0704d92b0facad9f2b0bc8e591893c56ad1e))
* **kotlin:** Target Kotlin 2.1 to keep the build free of deprecation warnings ([a54ea2e](https://github.com/NeoTamia/NTConfig/commit/a54ea2eaefe699d0a5ca4d0f99ca08208a42a67a))
* Optional Kotlin extensions, plain JARs without the Kotlin runtime ([9967a0d](https://github.com/NeoTamia/NTConfig/commit/9967a0ddcc40203df3ee0f410c003b28f4c18493))
* **publish:** Check the published POM, module metadata and variants for Kotlin leaks ([8b3d3a3](https://github.com/NeoTamia/NTConfig/commit/8b3d3a3cfa323fb2d6e59a83b8f06fe6ec80deb3))
* **publish:** Gate every publication on the leak check of all modules ([e6417a0](https://github.com/NeoTamia/NTConfig/commit/e6417a016cb11689046472ff39fb648701270775))
* Split the convention plugins and publish plain JARs ([c652d0c](https://github.com/NeoTamia/NTConfig/commit/c652d0c5e6135d363e0cde9d8a4a81f6ecbb12fa))
* Stop realizing every task for the Spotless ordering ([8baa517](https://github.com/NeoTamia/NTConfig/commit/8baa5170c1a77c6ece21dd7090c34c574cb15a5c))


### 👷 Continuous Integration

* Upload test coverage to Codecov ([b51a7c8](https://github.com/NeoTamia/NTConfig/commit/b51a7c89dc7ec3ae9db7f68d0248222896d4d277))
* Upload test coverage to Codecov ([1d5a5c1](https://github.com/NeoTamia/NTConfig/commit/1d5a5c162f50782ddef6f98c694c00c89194a0e0))

## [0.1.1](https://github.com/NeoTamia/NTConfig/compare/v0.1.0...v0.1.1) (2026-02-08)


### ♻️ Code Refactoring

* Cleanup imports ([304e504](https://github.com/NeoTamia/NTConfig/commit/304e504e2fb27545357cbf5ce5d6e5f2bc5a5b83))
* **core:** Optimize version handling and format registration ([f2cb68c](https://github.com/NeoTamia/NTConfig/commit/f2cb68cff7830985435abbfe41dc5acce0eb2bda))
* **core:** Simplify migration manager initialization and remove redundant methods ([7b80d4f](https://github.com/NeoTamia/NTConfig/commit/7b80d4f6b68aea605d50d4c4fc8911e944a437c0))


### 🔧 Build System

* **deps:** Update dependency com.diffplug.spotless:spotless-plugin-gradle to v8.2.1 ([#20](https://github.com/NeoTamia/NTConfig/issues/20)) ([907252d](https://github.com/NeoTamia/NTConfig/commit/907252dba6bffddeba4f104fde09f6ad75b1593a))
* **deps:** Update dependency org.jetbrains.kotlin.jvm to v2.3.10 ([#24](https://github.com/NeoTamia/NTConfig/issues/24)) ([f974859](https://github.com/NeoTamia/NTConfig/commit/f974859f55f09f55daaa455804707bc40f4d2677))
* **deps:** Update gradle to v9.3.1 ([#21](https://github.com/NeoTamia/NTConfig/issues/21)) ([0330efa](https://github.com/NeoTamia/NTConfig/commit/0330efaf52c12f1283a8de70f1e0dae22f5b9b2c))

## [0.1.0](https://github.com/NeoTamia/NTConfig/compare/v0.0.1...v0.1.0) (2026-02-04)


### ✨ Features

* Add comment support for YAML and TOML serializers ([42bdafd](https://github.com/NeoTamia/NTConfig/commit/42bdafd6c540097133b6cb8709bc5798054df6cf))
* Add GitHub Actions workflows for CI/CD ([669ba34](https://github.com/NeoTamia/NTConfig/commit/669ba347327fdd1f5a645539f112f45d38c92902))
* Add GitHub issue and pull request templates ([68e8fd1](https://github.com/NeoTamia/NTConfig/commit/68e8fd16859dc255d14480c93d9e2983ccd47c85))
* **build:** Initialize Gradle build system with Kotlin JVM, plugins, and dependencies ([70d2d11](https://github.com/NeoTamia/NTConfig/commit/70d2d11104aa60f2991a31d60299ac514c81163a))
* **core:** Add `ConfigMigrationHelpers` for raw config migration utilities ([a2bd952](https://github.com/NeoTamia/NTConfig/commit/a2bd952cda343afeec5b59515a2f009d9d62b98e))
* **core:** Add `ConfigMigrationRegistry` for managing config migration steps ([152b2e6](https://github.com/NeoTamia/NTConfig/commit/152b2e66ec3fa5b11061cbeddb9906fff02a025e))
* **core:** Add `ConfigTreeMerger` utility for merging NightConfig trees ([54a1f6b](https://github.com/NeoTamia/NTConfig/commit/54a1f6bfcc4a5d66ee63697b023bfb2df8c76529))
* **core:** Add `FormatModule` and `FormatModules` for extensible config format registration ([db5c6f2](https://github.com/NeoTamia/NTConfig/commit/db5c6f27da2011562e20358606237d1fa076826d))
* **core:** Add `NamingStrategy` and support for custom naming conventions ([ee2066d](https://github.com/NeoTamia/NTConfig/commit/ee2066d0da2b66439f3e39348277b0e5bddf59ae))
* **core:** Add `save` and `load` methods with String path support and register `TypeAdapter` in `TypeAdapterRegistry` ([f127eae](https://github.com/NeoTamia/NTConfig/commit/f127eae840c90e15d6ab1c8212c10ed5bb461c95))
* **core:** Add `Saveable` and `SaveableCommented` interfaces with support in `NTConfig` ([545593f](https://github.com/NeoTamia/NTConfig/commit/545593f5c31a47f0f63ff979eb202b4bc706f286))
* **core:** Add migration methods to NTConfig ([9fdebbe](https://github.com/NeoTamia/NTConfig/commit/9fdebbe5d90692ea5af7bd8a92326c1ebf6a2333))
* **core:** Add YAML, JSON, and TOML format modules and registration utilities ([4f30b77](https://github.com/NeoTamia/NTConfig/commit/4f30b775db3818da229c8f502a6bdec73dfb8ae4))
* **core:** Enhance (de)serialization with adapter context and serializer refactor ([620e9da](https://github.com/NeoTamia/NTConfig/commit/620e9da3fc6e04a63a512007bab6b9e2df812cba))
* **core:** Implement serializer framework with modular support for JSON, TOML, and YAML ([5ba8d51](https://github.com/NeoTamia/NTConfig/commit/5ba8d511b26f649632954f24c9fe01f05ffeddf5))
* **core:** Improve error handling for serialization and deserialization in `NTConfig` ([a39b1ef](https://github.com/NeoTamia/NTConfig/commit/a39b1efa636e1c77c069d6c4dd0be46fab26ea71))
* **core:** Introduce unified configuration management system ([773511d](https://github.com/NeoTamia/NTConfig/commit/773511db14e74c1550f94a29007792ab8be6d292))
* **core:** Simplify TypeAdapter methods by removing AdapterContext parameter ([27c5094](https://github.com/NeoTamia/NTConfig/commit/27c5094b6877880598ce11474bcbf698866b9a06))
* **migration:** Implement configuration versioning and migration management ([80f1a92](https://github.com/NeoTamia/NTConfig/commit/80f1a9263fe4822fadb2ca53a7b87d9c417bb631))
* **project:** Modularize codebase and add JSON, TOML, and YAML support ([57936b9](https://github.com/NeoTamia/NTConfig/commit/57936b9a2f7b5aeb7e29b1cc059dbab13c2a38f3))


### 🐛 Bug Fixes

* Annotation issues ([03c64a2](https://github.com/NeoTamia/NTConfig/commit/03c64a2e137a91c56858efe2efc60aaf0ab959a8))
* **core:** Support for header comments in `CommentedFileConfig` ([27e9516](https://github.com/NeoTamia/NTConfig/commit/27e9516bfd2b7663eed41aa9fe0f7e8e161a7261))
* Ensure file handles are closed after saving configuration ([5764b3c](https://github.com/NeoTamia/NTConfig/commit/5764b3c6eca67d5777c782d6bca7f05db17960ea))
* Float deserialisation ([b44077e](https://github.com/NeoTamia/NTConfig/commit/b44077e8d2d8261839eaefe62fe881676ea3cfdc))


### 📚 Documentation

* Add `CODE_OF_CONDUCT.md` and `CONTRIBUTING.md` ([5179058](https://github.com/NeoTamia/NTConfig/commit/51790588feab8c98b7662cb2817425eea5e98663))
* **core:** Add javadoc for NTConfigException.java ([e51e603](https://github.com/NeoTamia/NTConfig/commit/e51e603af7e69402e18f42058af4dd46f24ba272))


### ♻️ Code Refactoring

* **build:** Convert implementation dependencies to api in build scripts ([939e7a3](https://github.com/NeoTamia/NTConfig/commit/939e7a3c1657181fb4d9bef6ba4f3eb6dcfda51a))
* **build:** Streamline module dependencies and publishing config (dev) ([a54b485](https://github.com/NeoTamia/NTConfig/commit/a54b48572196d20056c7608ae5388c405b358dec))
* Convert classes to data classes and remove redundant methods ([3c685f6](https://github.com/NeoTamia/NTConfig/commit/3c685f65d528a45ad828f06e5a4e82ef2d274b29))
* **core:** Extract serde error formatting logic into `SerdeErrorFormatter` ([150ea9a](https://github.com/NeoTamia/NTConfig/commit/150ea9a63426101a70c112e724aa2ffd750acca0))
* **core:** Integrate `SerdeContext` into `NTConfig` ([839a4bf](https://github.com/NeoTamia/NTConfig/commit/839a4bf5a6c32339ee5296d63faf9bea46a0c521))
* **core:** Remove `ConfigMerger` and old `ConfigMigrationManager` classes ([b4a005c](https://github.com/NeoTamia/NTConfig/commit/b4a005c4025beb8ae1501994e1c7ac279ddcc2da))
* **core:** Remove obsolete config annotations and serializers ([cf9f9f0](https://github.com/NeoTamia/NTConfig/commit/cf9f9f02047a2a5fd5d8658b9da9c4fdb1e9e89c))
* **core:** Remove unused enums, data classes, and TypeAdapters in `Main.kt` ([08127a5](https://github.com/NeoTamia/NTConfig/commit/08127a5d6c55dbb75fa3252d02ba0180ea0fb474))
* **core:** Rename ConfigVersion to MigrationVersion and update references ([0fab121](https://github.com/NeoTamia/NTConfig/commit/0fab121bd8a26e0f5a0f7185af9d2831f4ea609d))
* **core:** Reorganize migration packages and add javadocs ([af4f8a2](https://github.com/NeoTamia/NTConfig/commit/af4f8a262191fec6b13e0c9b7a0016e2d178a81f))
* **core:** Replace `ConfigMigrationTest` with `RawConfigMigrationTest` ([d950e01](https://github.com/NeoTamia/NTConfig/commit/d950e01be15af84c37bec832648da169789feea0))
* **core:** Simplify backup file name generation in `BackupManager` ([573ad04](https://github.com/NeoTamia/NTConfig/commit/573ad04ae8b76edf8d9d655dd304806038c00a98))
* **main:** Fix ktlint imports ([1deb543](https://github.com/NeoTamia/NTConfig/commit/1deb5438705bd6bd4d2e58fdad6602b685f9c5b8))
* Relocate Main.kt to re.neotamia.config package ([9d8c862](https://github.com/NeoTamia/NTConfig/commit/9d8c862c03e1948445051eee828ad21141431f44))
* Remove unused merge strategies and add migration tests ([6c1231d](https://github.com/NeoTamia/NTConfig/commit/6c1231d28e7831c32ab27a03a198fccdce0b500f))
* Simplify version comparison logic in ConfigMigrationManager ([535a2f2](https://github.com/NeoTamia/NTConfig/commit/535a2f2c81082db517213291ac89087bf2b8acc6))
* **spotless:** Fix imports ([ecf9bc5](https://github.com/NeoTamia/NTConfig/commit/ecf9bc524ae2fef9c2c20496a94444c3f97bfd47))
* **tests:** Apply code formatting improvements in `ConfigMigrationTest` ([b55b55d](https://github.com/NeoTamia/NTConfig/commit/b55b55d3e62feb6bdaded6f44758cb98aa8da859))
* **tests:** Replace `[@formatter](https://github.com/formatter):off` with `spotless:off` in `ConfigMigrationTest` ([93ae33b](https://github.com/NeoTamia/NTConfig/commit/93ae33b8babb62b5cb70d23d6731480cd9329cbf))
* Update TypeAdapter interface to support generic serialization/deserialization ([8291bbe](https://github.com/NeoTamia/NTConfig/commit/8291bbe557e8507fd9b94528e33bcfd8517d82d6))


### 🧪 Tests

* Add tests directories ([008a140](https://github.com/NeoTamia/NTConfig/commit/008a140e332e3bac16a88fe655d45ca4fadb9507))


### 🔧 Build System

* Add Release Please configuration ([9e8ad80](https://github.com/NeoTamia/NTConfig/commit/9e8ad80ed39cfb680fdfdca3077fe4fbe897fd63))
* Add Renovate configuration file for dependency management ([18d96f1](https://github.com/NeoTamia/NTConfig/commit/18d96f165a479684ab882b492888bb7c41c9907e))
* **deps:** Add BoostedYaml support ([a51d90d](https://github.com/NeoTamia/NTConfig/commit/a51d90d60b3f3f7f3a8bffb7019269b1c9ecdaca))
* **deps:** Add kotlinx.serialization.json and kaml for YAML support ([d0978f8](https://github.com/NeoTamia/NTConfig/commit/d0978f8cb4f6b79c72c07dd0448b9e2be9466942))
* **deps:** Add NightConfig library and update build configuration ([07513ce](https://github.com/NeoTamia/NTConfig/commit/07513ce5542c2852c3efa2d7987a945c4013ee1a))
* **deps:** Cleanup unused dependencies ([87690a4](https://github.com/NeoTamia/NTConfig/commit/87690a4dd80a798909adaeec296dd318919a92dd))
* **deps:** Update dependency com.diffplug.spotless:spotless-plugin-gradle to v8.2.0 ([#19](https://github.com/NeoTamia/NTConfig/issues/19)) ([57afbad](https://github.com/NeoTamia/NTConfig/commit/57afbad8d16330de38aaa6777c5cee000354abae))
* **deps:** Update dependency com.gradleup.shadow:shadow-gradle-plugin to v9.3.1 ([#14](https://github.com/NeoTamia/NTConfig/issues/14)) ([f1ff246](https://github.com/NeoTamia/NTConfig/commit/f1ff24611eae2e71bdbe01fcd9394e8d1bde4b0b))
* **deps:** Update gradle to v9.3.0 ([#16](https://github.com/NeoTamia/NTConfig/issues/16)) ([5f33853](https://github.com/NeoTamia/NTConfig/commit/5f338539a5785517f5f459337d2ffe8ff71d6cde))
* **deps:** Update NightConfig to version 3.10.0 ([5056d31](https://github.com/NeoTamia/NTConfig/commit/5056d31f79c5032ced8fa2cb8abc567b63349134))
* **deps:** Update NightConfig to version 3.10.1 ([b44077e](https://github.com/NeoTamia/NTConfig/commit/b44077e8d2d8261839eaefe62fe881676ea3cfdc))
* **deps:** Update NightConfig to version 3.9.0 and add .editorconfig ([47a17b3](https://github.com/NeoTamia/NTConfig/commit/47a17b332d784b71bafc23889cc41644593c322c))
* **deps:** Update NightConfig to version 3.9.1 and change module paths ([22dce53](https://github.com/NeoTamia/NTConfig/commit/22dce53215f4f94bae165aa08aa1b0f75c76d06d))
* **deps:** Upgrade `nightConfig` to 3.10.5 ([c184b8b](https://github.com/NeoTamia/NTConfig/commit/c184b8b110b8eae5427dc1060767b255aa0a2bb4))
* **deps:** Upgraded `nightConfig` to version 3.10.4. ([839a4bf](https://github.com/NeoTamia/NTConfig/commit/839a4bf5a6c32339ee5296d63faf9bea46a0c521))
* **editorconfig:** Update file pattern rules and format renovate.json5 file ([0426f09](https://github.com/NeoTamia/NTConfig/commit/0426f093e371b6884dd030ace9c8903d9e7c4932))
* **gradle:** Add Spotless plugin for code formatting ([c20f25b](https://github.com/NeoTamia/NTConfig/commit/c20f25be613d65af2904d7ae6593602e74b89306))
* **gradle:** Enable conditional publishing for modules ([242691a](https://github.com/NeoTamia/NTConfig/commit/242691aba4286e26f2612f190b98c25839cd7e6d))
* **gradle:** Exclude `src/test` directory from code cleanup tasks ([3234f37](https://github.com/NeoTamia/NTConfig/commit/3234f37a0137a8220308791e092523ce82b8331e))
* **gradle:** Remove `kotlin.code.style` property from `gradle.properties` ([bfea842](https://github.com/NeoTamia/NTConfig/commit/bfea842fe5e1ada02bc99aa809854b338e8ab492))
* **gradle:** Remove `mavenJava` publication from publishing configuration ([8169845](https://github.com/NeoTamia/NTConfig/commit/8169845e307eb53ca6df8c7891c904490af9266c))
* **gradle:** Remove stripped prefix for main jar ([1503cbb](https://github.com/NeoTamia/NTConfig/commit/1503cbbe12cd1124ac26411205119a745f903ef3))
* **gradle:** Unify module group names and set artifactId using kebab-case ([342ed87](https://github.com/NeoTamia/NTConfig/commit/342ed8710c0e1c009e9822818caafa6863ed1f72))
* **gradle:** Update `nightConfig` to version 3.10.2 ([31315b8](https://github.com/NeoTamia/NTConfig/commit/31315b82effacfe8a607dfec5e55da01d7e72205))
* Migrate to new project structure and update Gradle configuration ([d3f638a](https://github.com/NeoTamia/NTConfig/commit/d3f638a82a642ec6b6dca7c857c565a3290cd32d))
* Update Kotlin stdlib usage and add runtime dependency ([faa235f](https://github.com/NeoTamia/NTConfig/commit/faa235f9c2a030ba128f483456e1ccb5228072b0))


### 👷 Continuous Integration

* **project-setup:** Remove workflow ([303be84](https://github.com/NeoTamia/NTConfig/commit/303be84e2a541108f57cf89396c4d5a699a4bf09))
