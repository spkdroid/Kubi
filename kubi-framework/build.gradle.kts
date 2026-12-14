plugins {
    alias(libs.plugins.kotlin.jvm)
}

dependencies {
    api(project(":kubi-language"))
    testImplementation(kotlin("test"))
}
