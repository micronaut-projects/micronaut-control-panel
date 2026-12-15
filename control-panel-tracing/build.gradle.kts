plugins {
    io.micronaut.build.internal.`control-panel-module`
}

// Micronaut Tracing 8.4.0 is built against Micronaut Core 5.3, while this build is on Micronaut Core 5.2. The inspector's
// generated bean metadata cannot load on Micronaut Core 5.2, so the tests use only its API classes (records and
// interfaces) with a stub inspector. Replace with a regular test dependency once the build moves to Micronaut Core 5.3.
val inspectorApi: Configuration by configurations.creating {
    isTransitive = false
}

val inspectorApiJar by tasks.registering(Jar::class) {
    archiveBaseName.set("micronaut-tracing-opentelemetry-inspector-api")
    destinationDirectory.set(layout.buildDirectory.dir("inspector-api"))
    from({ inspectorApi.map { zipTree(it) } }) {
        val inspectorPackage = "io/micronaut/tracing/opentelemetry/inspector"
        include(
            "$inspectorPackage/TraceInspector.class",
            "$inspectorPackage/TraceQuery*.class",
            "$inspectorPackage/TraceSummary.class",
            "$inspectorPackage/InspectedTrace.class",
            "$inspectorPackage/InspectedSpan*.class"
        )
    }
}

dependencies {
    api(projects.micronautControlPanelCore)

    // Only the inspector API is needed to compile; applications add the inspector themselves
    compileOnly(libs.micronaut.tracing.opentelemetry.inspector) {
        isTransitive = false
    }

    inspectorApi(libs.micronaut.tracing.opentelemetry.inspector)
    testImplementation(files(inspectorApiJar))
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
val playwrightInstall by tasks.registering(JavaExec::class) {
    mainClass.set("com.microsoft.playwright.CLI")
    classpath = sourceSets.test.get().runtimeClasspath
    args("install", "--with-deps", "chromium")
}

tasks.named<Test>("test") {
    dependsOn(playwrightInstall)
}

micronautBuild {
    binaryCompatibility.enabledAfter("2.3.0")
}
