plugins {
    id("io.micronaut.build.internal.control-panel-example-base")
    scala
}

val libs = versionCatalogs.named("libs")
val scalaVersion = libs.findVersion("scala").get()
val micronautScalaVersion = libs.findVersion("micronaut-scala").get()

dependencies {
    // The compiler plugin does the work of the annotation processor. It is published once per full Scala version.
    scalaCompilerPlugins("io.micronaut.scala:micronaut-inject-scala_$scalaVersion:$micronautScalaVersion")
    implementation(libs.findLibrary("scala3-library").get())
    runtimeOnly(libs.findLibrary("micronaut-runtime-scala").get())
}

tasks.withType<ScalaCompile>().configureEach {
    // Without this Gradle asks for Java 8 bytecode, which Scala 3.9 rejects
    scalaCompileOptions.additionalParameters.add("-release:25")
    scalaCompileOptions.forkOptions.jvmArgs!!.add("--add-modules=java.compiler")
}
