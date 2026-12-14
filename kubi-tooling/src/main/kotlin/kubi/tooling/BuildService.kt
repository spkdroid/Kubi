package kubi.tooling

import kubi.codegen.SourceMap
import kubi.language.Severity
import kubi.language.SourceId
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

/** One message from the Kotlin compiler, traced back to a block where possible. */
data class CompilerMessage(
    val severity: Severity,
    val line: Int?,
    val column: Int?,
    val text: String,
    val source: SourceId?,
)

/** Compiles generated Kotlin with the toolchain's compiler, in its own process. */
class BuildService(val toolchain: Toolchain) {

    /** Writes [code] into [directory] and starts compiling it. */
    fun startCompile(code: String, directory: Path, onOutput: (String) -> Unit): ManagedProcess {
        val sourceFile = directory.resolve("src/main/kotlin/$SOURCE_NAME")
        Files.createDirectories(sourceFile.parent)
        Files.writeString(sourceFile, code)
        val command = listOf(
            toolchain.javaExecutable.toString(),
            "-Xmx512m",
            "-XX:+UseSerialGC",
            "-XX:TieredStopAtLevel=1",
            *UTF8_OPTIONS,
            "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
            "-no-stdlib",
            "-no-reflect",
            "-classpath", toolchain.programClasspath.joinToString(File.pathSeparator),
            "-jvm-target", toolchain.jvmTarget,
            "-d", classesDirectory(directory).toString(),
            sourceFile.toString(),
        )
        // The compiler's classpath goes in the environment to stay clear of command-length limits.
        val environment = mapOf("CLASSPATH" to toolchain.compilerClasspath.joinToString(File.pathSeparator))
        return ManagedProcess.start(command, directory, environment) { _, text -> onOutput(text) }
    }

    /** The command that runs a program previously compiled into [directory]. */
    fun runCommand(directory: Path): List<String> = listOf(
        toolchain.javaExecutable.toString(),
        *UTF8_OPTIONS,
        "-cp",
        (listOf(classesDirectory(directory)) + toolchain.programClasspath).joinToString(File.pathSeparator),
        "MainKt",
    )

    private fun classesDirectory(directory: Path): Path = directory.resolve("classes")

    companion object {
        private const val SOURCE_NAME = "Main.kt"

        private val UTF8_OPTIONS =
            arrayOf("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8")

        private val MESSAGE = Regex("""^(?:.*?Main\.kt:(\d+):(\d+):\s+)?(error|warning):\s+(.*)$""")

        /** Reads compiler output. Lines that follow a message belong to it. */
        fun parseMessages(output: String, sourceMap: SourceMap): List<CompilerMessage> {
            val messages = mutableListOf<CompilerMessage>()
            var open = false
            for (line in output.lineSequence()) {
                val match = MESSAGE.find(line)
                if (match != null) {
                    val (lineText, columnText, severity, text) = match.destructured
                    val lineNumber = lineText.toIntOrNull()
                    val column = columnText.toIntOrNull()
                    messages += CompilerMessage(
                        severity = if (severity == "error") Severity.ERROR else Severity.WARNING,
                        line = lineNumber,
                        column = column,
                        text = text,
                        source = if (lineNumber != null && column != null) sourceMap.sourceAt(lineNumber, column) else null,
                    )
                    open = true
                } else if (open && line.isNotBlank()) {
                    val last = messages.last()
                    messages[messages.lastIndex] = last.copy(text = last.text + "\n" + line)
                }
            }
            return messages
        }
    }
}
