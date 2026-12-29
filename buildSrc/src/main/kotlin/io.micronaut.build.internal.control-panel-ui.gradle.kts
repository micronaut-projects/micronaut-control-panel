plugins {
    java
    id("com.github.node-gradle.node")
}

val jsDir = project.layout.projectDirectory.dir("src/main/javascript")
val generatedResourcesDir = layout.buildDirectory.dir("generated/node-resources")

node {
    download = true
    // A repository of the project would replace those of the settings, which declare the one for Node.js
    distBaseUrl = null
    nodeProjectDir = jsDir
}

sourceSets {
    main {
        resources.srcDir(tasks.named("npm_run_build").map { generatedResourcesDir.get() })
    }
}

tasks.named("npm_run_build") {
    inputs.dir(jsDir)
    outputs.dir(generatedResourcesDir)
}

tasks.named("spotlessJavaMisc") {
    enabled = false
}
