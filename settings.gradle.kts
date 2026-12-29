import io.micronaut.build.MicronautBuildSettingsExtension

pluginManagement {
    repositories {
        maven {
            name = providers.gradleProperty("mavenCentralMirrorName").get()
            url = uri(providers.gradleProperty("mavenCentralMirrorUrl").get())
        }
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    id("io.micronaut.build.shared.settings") version "8.4.0"
}

rootProject.name = "control-panel-parent"

include("control-panel-bom")
include("control-panel-core")
include("control-panel-management")
include("control-panel-object-storage")
include("control-panel-cache")
include("control-panel-datasource")
include("control-panel-flyway")
include("control-panel-hibernate")
include("control-panel-ui")
include("control-panel-kafka")
include("control-panel-langchain4j")
include("control-panel-pulsar")
include("control-panel-rabbitmq")
include("control-panel-oracle-cloud")
include("control-panel-testing")

include("doc-examples:example-java")
include("test-suite-thymeleaf")
include("doc-examples:example-kotlin")
include("doc-examples:example-groovy")
include("doc-examples:example-python")
include("doc-examples:example-typescript")

// May be a no-op or deprecated depending on Gradle version; kept to preserve behavior from Groovy DSL
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

configure<MicronautBuildSettingsExtension> {
    useStandardizedProjectNames.set(true)
    importMicronautCatalog()
    importMicronautCatalog("micronaut-views")
    importMicronautCatalog("micronaut-reactor")
    importMicronautCatalog("micronaut-serde")
    importMicronautCatalog("micronaut-micrometer")
    importMicronautCatalog("micronaut-object-storage")
    importMicronautCatalog("micronaut-cache")
    importMicronautCatalog("micronaut-sql")
    importMicronautCatalog("micronaut-data")
    importMicronautCatalog("micronaut-testresources")
    importMicronautCatalog("micronaut-openapi")
    importMicronautCatalog("micronaut-kafka")
    importMicronautCatalog("micronaut-langchain4j")
    importMicronautCatalog("micronaut-pulsar")
    importMicronautCatalog("micronaut-rabbitmq")
    importMicronautCatalog("micronaut-flyway")
    importMicronautCatalog("micronaut-oraclecloud")
    // until Micronaut Core 5.4.0 is released
    requiresDevelopmentVersion("micronaut-core", "claude/typescript-spike-tsc-api")
}

dependencyResolutionManagement {
    repositories {
        maven {
            name = providers.gradleProperty("mavenCentralMirrorName").get()
            url = uri(providers.gradleProperty("mavenCentralMirrorUrl").get())
        }
        mavenCentral()
        // Node.js for the user interface, as the Node Gradle plugin declares it
        ivy {
            name = "Node.js"
            url = uri("https://nodejs.org/dist")
            patternLayout {
                artifact("v[revision]/[artifact](-v[revision]-[classifier]).[ext]")
            }
            metadataSources {
                artifact()
            }
            content {
                includeModule("org.nodejs", "node")
            }
        }
    }
}
