plugins {
    alias(libs.plugins.kotlin.jvm)
}

dependencies {
    api(project(":kubi-framework"))
    testImplementation(project(":kubi-codegen-kotlin"))
    testImplementation(project(":kubi-tooling"))
    testImplementation(kotlin("test"))
}
