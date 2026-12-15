// Provisions the Playwright browsers that browser tests need before they run. Modules can append the browsers to install
// to the playwrightInstall task arguments; without any, Playwright installs all of them. The browsers' operating system
// packages, which need elevated privileges on Linux, are installed only on CI, where the environment provides them.
pluginManager.withPlugin("java") {
    val testRuntimeClasspath = the<SourceSetContainer>().named("test").map { it.runtimeClasspath }

    val playwrightInstall = tasks.register<JavaExec>("playwrightInstall") {
        mainClass.set("com.microsoft.playwright.CLI")
        classpath(testRuntimeClasspath)
        args("install")
        if (providers.environmentVariable("CI").isPresent) {
            args("--with-deps")
        }
    }

    tasks.withType<Test>().configureEach {
        dependsOn(playwrightInstall)
    }
}
