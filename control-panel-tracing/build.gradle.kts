plugins {
    io.micronaut.build.internal.`control-panel-module`
    io.micronaut.build.internal.`control-panel-playwright`
}

dependencies {
    api(projects.micronautControlPanelCore)

    // Only the inspector API is needed to compile; applications add the inspector themselves
    compileOnly(libs.micronaut.tracing.opentelemetry.inspector) {
        isTransitive = false
    }

    testImplementation(libs.micronaut.tracing.opentelemetry.inspector)
    testImplementation(libs.micronaut.tracing.opentelemetry.http)
    testImplementation(projects.micronautControlPanelUi)
    testImplementation(libs.playwright)
    testImplementation(mn.micronaut.http.server.netty)
    testImplementation(mn.micronaut.http.client)
    testImplementation(mnSerde.micronaut.serde.jackson)
    testImplementation(mnTest.micronaut.test.junit5)
    testRuntimeOnly(mnTest.junit.jupiter.engine)
    testRuntimeOnly(mn.snakeyaml)
    testRuntimeOnly(mn.micronaut.management)
    testAnnotationProcessor(mn.micronaut.inject.java)
}

// The detail view JavaScript is tested in headless Chromium
tasks.named<JavaExec>("playwrightInstall") {
    args("chromium")
}

micronautBuild {
    binaryCompatibility.enabledAfter("2.3.0")
}
