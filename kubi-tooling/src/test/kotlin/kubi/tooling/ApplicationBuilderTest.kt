package kubi.tooling

import kubi.codegen.KotlinGenerator
import kubi.language.IntLiteral
import kubi.language.PrintStatement
import kubi.language.Program
import kubi.language.SourceId
import java.nio.file.Files
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ApplicationBuilderTest {
    private val toolchain = Toolchain.current()
    private val directories = mutableListOf<java.nio.file.Path>()

    @AfterTest
    fun cleanUp() {
        directories.forEach { it.toFile().deleteRecursively() }
    }

    @Test
    fun `a built application contains jars and launch scripts and runs with java`() {
        val parent = createTempDirectory("kubi app test ").also { directories.add(it) }
        val id = SourceId("print")
        val source = KotlinGenerator.generate(Program(listOf(PrintStatement(IntLiteral(42, id), id)), id))

        val app = ApplicationBuilder(toolchain).build(source, "My Game!", parent)

        assertEquals("my-game-app", app.fileName.toString())
        assertTrue(Files.size(app.resolve("lib/my-game.jar")) > 0)
        assertTrue(Files.size(app.resolve("lib/kotlin-stdlib.jar")) > 0)
        assertContains(Files.readString(app.resolve("run.bat")), "MainKt")
        assertContains(Files.readString(app.resolve("run.sh")), "MainKt")
        assertContains(Files.readString(app.resolve("README.md")), "Java 21")

        val windows = System.getProperty("os.name").startsWith("Windows")
        val java = toolchain.javaExecutable.toString()
        val classpath = app.resolve("lib").toString() + "/*"
        val process = ManagedProcess.start(listOf(java, "-cp", classpath, "MainKt"), app) { _, _ -> }
        val exitCode = process.await()
        assertEquals(0, exitCode, "launching via $java -cp $classpath failed (windows=$windows)")
    }
}
