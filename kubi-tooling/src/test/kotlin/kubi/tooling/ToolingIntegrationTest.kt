package kubi.tooling

import kubi.codegen.KotlinGenerator
import kubi.codegen.KotlinSource
import kubi.codegen.SourceMap
import kubi.codegen.SourceSpan
import kubi.language.BinaryExpression
import kubi.language.BinaryOperator
import kubi.language.IntLiteral
import kubi.language.PrintStatement
import kubi.language.Program
import kubi.language.Severity
import kubi.language.SourceId
import kubi.language.StringLiteral
import java.nio.file.Files
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.fail

/** Compiles and runs real programs. */
class ToolingIntegrationTest {
    private val controller = RunController(BuildService(Toolchain.current()), consoleLimit = 10_000)
    private val id = SourceId("x")

    @AfterTest
    fun cleanUp() = controller.close()

    private fun raw(code: String) = KotlinSource(code, SourceMap(emptyList()), isComplete = true)

    private fun run(source: KotlinSource): RunState {
        assertTrue(controller.start(source))
        assertTrue(controller.await(TIMEOUT), "the run did not finish")
        return controller.state.value
    }

    private fun waitFor(description: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + TIMEOUT
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) {
                fail("Timed out waiting for $description; state ${controller.state.value}, " +
                    controller.buildOutput.snapshot().text)
            }
            Thread.sleep(50)
        }
    }

    private val output get() = controller.programOutput.snapshot().text

    @Test
    fun `adding 10 and 20 prints 30`() {
        val sum = BinaryExpression(BinaryOperator.ADD, IntLiteral(10, id), IntLiteral(20, id), id)

        val state = run(KotlinGenerator.generate(Program(listOf(PrintStatement(sum, id)), id)))

        assertEquals(RunState.Finished(0), state, controller.buildOutput.snapshot().text)
        assertEquals("30", output.trim())
    }

    @Test
    fun `statements run once each in order and text survives intact`() {
        val tricky = "quote \" dollar \${x} back \\ tab\t café ✓"
        val program = Program(
            listOf(
                PrintStatement(StringLiteral("first", id), id),
                PrintStatement(StringLiteral(tricky, id), id),
                PrintStatement(
                    BinaryExpression(
                        BinaryOperator.ADD,
                        IntLiteral(Int.MAX_VALUE, id),
                        IntLiteral(1, id),
                        id,
                    ),
                    id,
                ),
                PrintStatement(IntLiteral(Int.MIN_VALUE, id), id),
            ),
            id,
        )

        val state = run(KotlinGenerator.generate(program))

        assertEquals(RunState.Finished(0), state, controller.buildOutput.snapshot().text)
        assertEquals(
            listOf("first", tricky, "-2147483648", "-2147483648"),
            output.trimEnd().lines(),
        )
    }

    @Test
    fun `a compiler error is traced back to its block`() {
        val code = "fun main() {\n    println(missingThing)\n}\n"
        val source = KotlinSource(
            code,
            SourceMap(listOf(SourceSpan(2, 5, 2, 26, SourceId("print-block")))),
            isComplete = true,
        )

        val state = assertIs<RunState.BuildFailed>(run(source))

        val error = state.messages.first { it.severity == Severity.ERROR }
        assertEquals(2, error.line)
        assertEquals(SourceId("print-block"), error.source)
        assertContains(error.text, "missingThing")
    }

    @Test
    fun `a runtime failure is reported with its exit code and message`() {
        val state = run(raw("fun main() {\n    val zero = 0\n    println(1 / zero)\n}\n"))

        val finished = assertIs<RunState.Finished>(state)
        assertTrue(finished.exitCode != 0)
        assertContains(output, "ArithmeticException")
    }

    @Test
    fun `stop ends a running program and its child processes`() {
        // The program starts a child JVM that sleeps, then prints both process IDs and waits.
        val code = """
            fun main(args: Array<String>) {
                if (args.isNotEmpty()) {
                    Thread.sleep(600_000)
                    return
                }
                val java = ProcessHandle.current().info().command().get()
                val classpath = System.getProperty("java.class.path")
                val child = ProcessBuilder(java, "-cp", classpath, "MainKt", "child").start()
                println("pids ${'$'}{ProcessHandle.current().pid()} ${'$'}{child.pid()}")
                System.out.flush()
                Thread.sleep(600_000)
            }
        """.trimIndent()
        assertTrue(controller.start(raw(code)))
        waitFor("the program to start") { output.contains("pids ") && output.endsWith("\n") }
        val pids = output.trim().removePrefix("pids ").split(" ").map { it.toLong() }
        val handles = pids.map { ProcessHandle.of(it).get() }

        assertFalse(controller.start(raw(code)), "runs must not overlap")
        controller.stop()

        assertTrue(controller.await(TIMEOUT))
        assertEquals(RunState.Stopped, controller.state.value)
        waitFor("both processes to end") { handles.none { it.isAlive } }
    }

    @Test
    fun `stop cancels a build`() {
        assertTrue(controller.start(raw("fun main() {}\n")))
        assertEquals(RunState.Building, controller.state.value)

        controller.stop()

        assertTrue(controller.await(TIMEOUT))
        assertEquals(RunState.Stopped, controller.state.value)
    }

    @Test
    fun `endless printing is stopped and its retained output stays bounded`() {
        assertTrue(controller.start(raw("fun main() {\n    while (true) println(\"again and again\")\n}\n")))
        waitFor("output to be trimmed") { controller.programOutput.snapshot().truncated }

        controller.stop()

        assertTrue(controller.await(TIMEOUT))
        assertEquals(RunState.Stopped, controller.state.value)
        assertTrue(output.length <= 10_000)
    }

    @Test
    fun `an exported project has everything Gradle needs`() {
        val parent = createTempDirectory("kubi export test ")
        try {
            val source = KotlinGenerator.generate(Program(listOf(PrintStatement(IntLiteral(1, id), id)), id))
            val exporter = ProjectExporter()

            val first = exporter.export(source, "My \"Game\" \${x}!", parent)
            val second = exporter.export(source, "My \"Game\" \${x}!", parent)

            assertEquals("my-game-x", first.fileName.toString())
            assertEquals("my-game-x-2", second.fileName.toString())
            assertEquals(source.code, Files.readString(first.resolve("src/main/kotlin/Main.kt")))
            assertEquals("rootProject.name = \"my-game-x\"\n", Files.readString(first.resolve("settings.gradle.kts")))
            for (file in listOf("build.gradle.kts", "README.md", "gradlew", "gradlew.bat",
                "gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties")) {
                assertTrue(Files.size(first.resolve(file)) > 0, file)
            }
        } finally {
            parent.toFile().deleteRecursively()
        }
    }

    // Slow, and needs the network the first time: ./gradlew :kubi-tooling:test -PverifyExport
    @Test
    fun `an exported project builds and runs with its own Gradle wrapper`() {
        if (System.getProperty("kubi.verifyExport") == null) return
        val parent = createTempDirectory("kubi export build ")
        try {
            val sum = BinaryExpression(BinaryOperator.ADD, IntLiteral(10, id), IntLiteral(20, id), id)
            val source = KotlinGenerator.generate(Program(listOf(PrintStatement(sum, id)), id))
            val directory = ProjectExporter().export(source, "Exported example", parent)
            val windows = System.getProperty("os.name").startsWith("Windows")
            val wrapper = if (windows) listOf("cmd.exe", "/c", ".\\gradlew.bat") else listOf("./gradlew")
            val log = StringBuffer()

            val process = ManagedProcess.start(
                // No daemon, so that nothing keeps the temporary folder open afterwards.
                wrapper + listOf("run", "--quiet", "--console=plain", "--no-daemon"),
                directory,
                mapOf("JAVA_HOME" to System.getProperty("java.home")),
            ) { _, text -> log.append(text) }
            val exitCode = process.await()

            assertEquals(0, exitCode, log.toString())
            assertContains(log.toString().lines(), "30", log.toString())
        } finally {
            parent.toFile().deleteRecursively()
        }
    }

    private companion object {
        const val TIMEOUT = 120_000L
    }
}
