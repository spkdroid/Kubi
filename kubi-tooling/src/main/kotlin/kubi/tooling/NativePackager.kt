package kubi.tooling

import kubi.codegen.KotlinSource
import java.nio.file.Files
import java.nio.file.Path

class NativePackagingException(message: String, val output: String = "") : Exception(message)

/**
 * Packages a compiled program with the JDK's `jpackage` tool.
 *
 * The default `app-image` type produces a self-contained folder with a native
 * launcher (`<name>.exe` on Windows, `<name>.app` on macOS, a launcher binary on
 * Linux) and a bundled Java runtime, so the target computer needs no separate
 * Java installation. Platform installer types (`exe`, `msi`, `dmg`, `pkg`,
 * `deb`, `rpm`) can be requested when the OS packaging tools are installed.
 */
class NativePackager(private val toolchain: Toolchain) {

    fun build(
        source: KotlinSource,
        projectName: String,
        parent: Path,
        type: String = "app-image",
        onOutput: (String) -> Unit = {},
    ): Path {
        require(source.isComplete) { "An unfinished program cannot be packaged." }
        val jpackage = locateJpackage()
            ?: throw NativePackagingException("Kubi couldn't find jpackage in this JDK (bin/jpackage).")
        val name = ProjectExporter().folderName(projectName)
        Files.createDirectories(parent)
        val destination = generateSequence(1) { it + 1 }
            .map { parent.resolve(if (it == 1) name else "$name-$it") }
            .first { !Files.exists(it) }

        val work = Files.createTempDirectory("kubi-jpackage-")
        try {
            val log = StringBuilder()
            fun record(text: String) {
                synchronized(log) { if (log.length < MAX_LOG) log.append(text) }
                onOutput(text)
            }

            val compiler = BuildService(toolchain).startCompile(source.code, work) { record(it) }
            if (compiler.await() != 0) {
                throw NativePackagingException("The program could not be compiled.", synchronized(log) { log.toString() })
            }

            val input = work.resolve("input")
            Files.createDirectories(input)
            jarClasses(work.resolve("classes"), input.resolve("$name.jar"))
            Files.copy(toolchain.stdlib, input.resolve("kotlin-stdlib.jar"))
            for (library in toolchain.runtimeLibraries) {
                Toolchain.stageRuntimeLibrary(library, input)
            }

            val imageParent = work.resolve("image")
            Files.createDirectories(imageParent)
            val command = listOf(
                jpackage.toString(),
                "--type", type,
                "--name", name,
                "--input", input.toString(),
                "--main-jar", "$name.jar",
                "--main-class", "MainKt",
                "--dest", imageParent.toString(),
                "--vendor", "Kubi",
            )
            val packager = ManagedProcess.start(command, work) { _, text -> record(text) }
            if (packager.await() != 0) {
                throw NativePackagingException(
                    "jpackage could not build the $type package.",
                    synchronized(log) { log.toString() },
                )
            }

            val built = generateSequence(1) { it + 1 }
                .map { destination.resolveSibling(if (it == 1) name else "$name-$it") }
                .first { !Files.exists(it) }
            Files.move(imageParent.resolve(name), built)
            return built
        } finally {
            work.toFile().deleteRecursively()
        }
    }

    private fun locateJpackage(): Path? {
        val bin = Path.of(System.getProperty("java.home"), "bin")
        val candidates = listOf(bin.resolve("jpackage"), bin.resolve("jpackage.exe"))
        return candidates.firstOrNull { Files.isRegularFile(it) }
            ?: toolchain.javaExecutable.parent?.let { dir ->
                listOf(dir.resolve("jpackage"), dir.resolve("jpackage.exe")).firstOrNull { Files.isRegularFile(it) }
            }
    }

    private fun jarClasses(classesDirectory: Path, target: Path) {
        java.util.jar.JarOutputStream(Files.newOutputStream(target)).use { jar ->
            Files.walk(classesDirectory).use { paths ->
                paths.filter { Files.isRegularFile(it) }.sorted().forEach { file ->
                    jar.putNextEntry(java.util.jar.JarEntry(classesDirectory.relativize(file).joinToString("/")))
                    Files.copy(file, jar)
                    jar.closeEntry()
                }
            }
        }
    }

    private companion object {
        const val MAX_LOG = 1_000_000
    }
}
