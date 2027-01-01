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

// `-Dntconfig.golden.update=true` rewrites the golden schema files of ExampleModelSchemaGoldenTest (the
// run fails on purpose, so the diff is reviewed). Forwarded to the test JVM only when given.
providers.systemProperty("ntconfig.golden.update").orNull?.let { update ->
    tasks.test {
        systemProperty("ntconfig.golden.update", update)
    }
}
