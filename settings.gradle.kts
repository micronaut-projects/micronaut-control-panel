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
    id("io.micronaut.build.shared.settings") version "8.2.10"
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

include("doc-examples:example-java")
include("test-suite-thymeleaf")
include("doc-examples:example-kotlin")
include("doc-examples:example-groovy")
include("doc-examples:example-python")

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
}

dependencyResolutionManagement {
    repositories {
        maven {
            name = providers.gradleProperty("mavenCentralMirrorName").get()
            url = uri(providers.gradleProperty("mavenCentralMirrorUrl").get())
        }
        maven("https://packages.confluent.io/maven/") {
            content {
                includeGroup("io.confluent")
            }
        }
        mavenCentral()
    }
}
