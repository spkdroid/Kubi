plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose)
}

dependencies {
    implementation(project(":kubi-framework"))
    implementation(project(":kubi-codegen-kotlin"))
    implementation(project(":kubi-project"))
    implementation(project(":kubi-tooling"))
    implementation(project(":kubi-blocks-greetings"))
    implementation(project(":kubi-blocks-canvas"))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.kotlinx.coroutines.swing)
    testImplementation(kotlin("test"))
    testImplementation(libs.compose.ui.test)
}

compose.desktop {
    application {
        mainClass = "kubi.ide.MainKt"
        nativeDistributions {
            targetFormats(
                org.jetbrains.compose.desktop.application.dsl.TargetFormat.Dmg,
                org.jetbrains.compose.desktop.application.dsl.TargetFormat.Msi,
                org.jetbrains.compose.desktop.application.dsl.TargetFormat.Deb,
            )
            packageName = "Kubi"
            packageVersion = "1.0.0"
            description = "Little blocks. Big ideas. A visual coding playground powered by Kotlin/JVM."
            vendor = "Kubi"
        }
    }
}

// So that paths given with --args are relative to the repository.
tasks.withType<JavaExec>().configureEach {
    workingDir = rootDir
}

tasks.test {
    // These tests compile and run real programs, which can take minutes on a busy machine.
    // (The UI test runner's own testTimeout argument does not change this limit.)
    systemProperty("kotlinx.coroutines.test.default_timeout", "5m")
    // UI tests save screenshots here when asked to: -PscreenshotDir=...
    providers.gradleProperty("screenshotDir").orNull?.let { systemProperty("kubi.screenshotDir", it) }
}
