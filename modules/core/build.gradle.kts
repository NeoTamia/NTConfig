plugins {
    id("ntconfig-kotlin-tests")
    id("ntconfig-publish")
}

dependencies {
    api(libs.nightConfigCore)
    // The public schema API returns NTSchema types (SchemaDocument, Dialect, Path), so it is `api`:
    // see research R2 of specs/001-editor-schema. Pinned in the catalog, published on
    // repo.neotamia.re/releases (research R1).
    api(libs.ntschemaCore)

    testImplementation(libs.nightConfigJson)
    testImplementation(libs.nightConfigYaml)
    testImplementation(libs.nightConfigToml)
}
