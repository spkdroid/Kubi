plugins {
    alias(libs.plugins.kotlin.jvm)
}

dependencies {
    api(project(":kubi-framework"))
    api(project(":kubi-runtime-canvas"))
    testImplementation(project(":kubi-codegen-kotlin"))
    testImplementation(project(":kubi-project"))
    testImplementation(project(":kubi-tooling"))
    testImplementation(kotlin("test"))
}
