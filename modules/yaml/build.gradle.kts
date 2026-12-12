plugins {
    id("ntconfig-kotlin")
    id("ntconfig-publish")
}

dependencies {
    api(projects.modules.core)
    api(libs.bundles.yamlModule)

    // night-config only exposes snakeyaml-engine at runtime; the extension tests need it to build
    // a YamlFormat configured differently from the default one.
    testImplementation(libs.snakeyamlEngine)
}
