plugins {
    id("ntconfig-kotlin")
    id("ntconfig-publish")
}

dependencies {
    api(projects.modules.core)
    api(libs.bundles.tomlModule)
}
