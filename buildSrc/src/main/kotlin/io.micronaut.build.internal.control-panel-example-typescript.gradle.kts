plugins {
    id("io.micronaut.build.internal.control-panel-example-base")
    id("io.micronaut.build.internal.typescript")
}

val mn = versionCatalogs.named("mn")

dependencies {
    implementation("io.micronaut:micronaut-context-typescript")
    testImplementation(mn.findLibrary("micronaut-http-client").get())
}
