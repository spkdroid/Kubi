plugins {
    alias(libs.plugins.kotlin.jvm)
}

dependencies {
    api(project(":kubi-language"))
    testImplementation(project(":kubi-framework"))
    testImplementation(kotlin("test"))
}
