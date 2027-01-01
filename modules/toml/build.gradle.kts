plugins {
    id("ntconfig-kotlin-provided")
    id("ntconfig-publish")
}

dependencies {
    api(projects.modules.core)
    api(libs.bundles.tomlModule)
}
