package kubi.tooling

import kubi.codegen.KotlinSource
import java.nio.file.Files
import java.nio.file.Path

/** Writes a program as an ordinary Gradle project that needs no part of Kubi. */
class ProjectExporter(
    private val kotlinVersion: String = Toolchain.bundledKotlinVersion,
    private val runtimeLibraries: List<Path> = emptyList(),
) {

    /**
     * Creates a new folder for the project inside [parent] and returns it. An
     * existing folder is never written into.
     */
    fun export(source: KotlinSource, projectName: String, parent: Path): Path {
        require(source.isComplete) { "An unfinished program cannot be exported." }
        val name = folderName(projectName)
        Files.createDirectories(parent)
        val directory = generateSequence(1) { it + 1 }
            .map { parent.resolve(if (it == 1) name else "$name-$it") }
            .first { !Files.exists(it) }
        Files.createDirectory(directory)

        write(directory, "settings.gradle.kts", settings(name))
        write(directory, "build.gradle.kts", buildScript(runtimeLibraries.isNotEmpty()))
        write(directory, "src/main/kotlin/Main.kt", source.code)
        write(directory, "README.md", readme(name))
        write(directory, ".gitignore", ".gradle/\n.kotlin/\nbuild/\n")
        for (library in runtimeLibraries) {
            Toolchain.stageRuntimeLibrary(library, directory.resolve("libs"))
        }
        for (file in WRAPPER_FILES) copyResource("wrapper/$file", directory.resolve(file))
        directory.resolve("gradlew").toFile().setExecutable(true)
        return directory
    }

    // The name ends up in a Kotlin build script, so only harmless characters are kept.
    internal fun folderName(projectName: String): String {
        val cleaned = projectName.lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(60)
            .trim('-')
        return when {
            cleaned.isEmpty() -> "kubi-project"
            cleaned in RESERVED_FILE_NAMES -> "$cleaned-project"
            else -> cleaned
        }
    }

    private fun settings(name: String) = "rootProject.name = \"$name\"\n"

    private fun buildScript(withRuntime: Boolean): String {
        val base = """
            plugins {
                kotlin("jvm") version "$kotlinVersion"
                application
            }

            repositories {
                mavenCentral()
            }

            kotlin {
                jvmToolchain(21)
            }
        """.trimIndent()
        val dependencies = if (withRuntime) "\ndependencies {\n    implementation(fileTree(\"libs\"))\n}\n" else ""
        return base + "\n" + dependencies + "\napplication {\n    mainClass.set(\"MainKt\")\n}\n"
    }

    private fun readme(name: String) = """
        # $name

        A Kotlin program exported from Kubi.

        You need a Java Development Kit (JDK), version 21. The first build downloads
        Gradle and Kotlin, so it needs an internet connection.

        Run it:

            ./gradlew run          (macOS and Linux)
            .\gradlew.bat run      (Windows)

        Build a distribution with start scripts:

            ./gradlew installDist

        The result is in `build/install/$name/`. It needs Java 21 on the computer
        that runs it.

        The program is in `src/main/kotlin/Main.kt`. Changes made there are not
        brought back into Kubi.
    """.trimIndent() + "\n"

    private fun write(directory: Path, relative: String, content: String) {
        val file = directory.resolve(relative)
        Files.createDirectories(file.parent)
        Files.writeString(file, content)
    }

    private fun copyResource(resource: String, target: Path) {
        Files.createDirectories(target.parent)
        val stream = checkNotNull(ProjectExporter::class.java.getResourceAsStream(resource)) {
            "Missing bundled file: $resource"
        }
        stream.use { Files.copy(it, target) }
    }

    private companion object {
        val WRAPPER_FILES = listOf(
            "gradlew",
            "gradlew.bat",
            "gradle/wrapper/gradle-wrapper.jar",
            "gradle/wrapper/gradle-wrapper.properties",
        )

        val RESERVED_FILE_NAMES = setOf("con", "prn", "aux", "nul") +
            (0..9).flatMap { listOf("com$it", "lpt$it") }
    }
}
