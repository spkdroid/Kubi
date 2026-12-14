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
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NativePackagerTest {
    private val directories = mutableListOf<java.nio.file.Path>()

    @AfterTest
    fun cleanUp() {
        directories.forEach { it.toFile().deleteRecursively() }
    }

    @Test
    fun `jpackage builds a self-contained app image with a native launcher`() {
        val parent = createTempDirectory("kubi native test ").also { directories.add(it) }
        val id = SourceId("print")
        val source = KotlinGenerator.generate(Program(listOf(PrintStatement(IntLiteral(7, id), id)), id))

        val image = NativePackager(Toolchain.current()).build(source, "Tiny App", parent)

        assertEquals("tiny-app", image.fileName.toString())
        val windows = System.getProperty("os.name").startsWith("Windows")
        val launcher = image.resolve(if (windows) "tiny-app.exe" else "bin/tiny-app")
        assertTrue(Files.exists(launcher), "missing native launcher at $launcher")
        assertTrue(Files.isDirectory(image.resolve("runtime")), "expected a bundled Java runtime")
    }
}
