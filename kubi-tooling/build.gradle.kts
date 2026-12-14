plugins {
    alias(libs.plugins.kotlin.jvm)
}

dependencies {
    api(project(":kubi-codegen-kotlin"))
    api(libs.kotlinx.coroutines.core)
    // The compiler runs as a separate process, so nothing here compiles against it.
    runtimeOnly(libs.kotlin.compiler.embeddable)
    testImplementation(project(":kubi-project"))
    testImplementation(kotlin("test"))
}

val kotlinVersion = libs.versions.kotlin.get()

// Exported projects need the Kotlin version Kubi was built with, and a Gradle wrapper.
val toolchainProperties = tasks.register("toolchainProperties") {
    val output = layout.buildDirectory.dir("generated/toolchain")
    val version = kotlinVersion
    inputs.property("kotlinVersion", version)
    outputs.dir(output)
    doLast {
        output.get().file("kubi/tooling/toolchain.properties").asFile.apply {
            parentFile.mkdirs()
            writeText("kotlinVersion=$version\n")
        }
    }
}

tasks.test {
    if (providers.gradleProperty("verifyExport").isPresent) systemProperty("kubi.verifyExport", "true")
}

tasks.processResources {
    from(toolchainProperties)
    into("kubi/tooling/wrapper") {
        from(rootProject.file("gradlew"), rootProject.file("gradlew.bat"))
        into("gradle/wrapper") {
            from(rootProject.file("gradle/wrapper"))
        }
    }
}
