plugins {
    id("io.micronaut.build.internal.control-panel-example-typescript")
}

// The views of the documented control panel are the same in every language
tasks.processResources {
    from(rootProject.file("doc-examples/example-java/src/main/resources/views/my-application")) {
        into("views/my-application")
    }
}
