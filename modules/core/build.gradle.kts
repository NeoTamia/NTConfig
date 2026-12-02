plugins {
    id("ntconfig-kotlin-tests")
    id("ntconfig-publish")
}

dependencies {
    api(libs.nightConfigCore)

    testImplementation(libs.nightConfigJson)
    testImplementation(libs.nightConfigYaml)
    testImplementation(libs.nightConfigToml)
}
