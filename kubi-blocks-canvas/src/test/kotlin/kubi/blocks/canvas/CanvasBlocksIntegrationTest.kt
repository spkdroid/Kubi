package kubi.blocks.canvas

import kubi.codegen.KotlinGenerator
import kubi.framework.Analyzer
import kubi.framework.BlockId
import kubi.framework.BlockRegistry
import kubi.framework.CoreBlocks
import kubi.framework.DocumentEditor
import kubi.framework.EditCommand
import kubi.framework.EditResult
import kubi.framework.Place
import kubi.framework.PlacementResult
import kubi.framework.PlacementRules
import kubi.framework.ProgramBlock
import kubi.language.DiagnosticCodes
import kubi.project.ProjectFiles
import kubi.tooling.ApplicationBuilder
import kubi.tooling.BuildService
import kubi.tooling.ProjectExporter
import kubi.tooling.RunController
import kubi.tooling.RunState
import kubi.tooling.Toolchain
import java.nio.file.Files
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CanvasBlocksIntegrationTest {
    private val registry = BlockRegistry(CoreBlocks.library, CanvasBlocks.library)
    private val toolchain = Toolchain.current()
    private val runner = RunController(BuildService(toolchain))
    private val directories = mutableListOf<java.nio.file.Path>()

    @AfterTest
    fun cleanUp() {
        runner.close()
        directories.forEach { it.toFile().deleteRecursively() }
    }

    @Test
    fun `runtime discovery finds the canvas runtime`() {
        assertTrue(toolchain.runtimeLibraries.isNotEmpty(), "expected kubi-runtime-canvas to be discovered")
        assertTrue(toolchain.runtimeLibraries.any { it.toString().contains("kubi-runtime-canvas") })
    }

    @Test
    fun `a canvas program validates generates and runs with the runtime`() {
        val editor = DocumentEditor(registry)
        var document = registry.newDocument("canvas-demo", "Canvas demo", BlockId("program"))

        fun edit(command: EditCommand) {
            document = assertIs<EditResult.Applied>(editor.apply(document, command)).document
        }

        fun block(kind: String, id: String) = registry.newBlock(kind, BlockId(id))

        edit(EditCommand.Insert(block(CanvasBlocks.Open.kind, "open"), Place.Sequence(document.program.id, ProgramBlock.BODY, 0)))
        edit(EditCommand.Insert(block(CanvasBlocks.Clear.kind, "clear"), Place.Sequence(document.program.id, ProgramBlock.BODY, 1)))
        edit(
            EditCommand.Insert(
                block(CanvasBlocks.NamedColor.kind, "white").copy(properties = mapOf("color" to "white")),
                Place.Input(BlockId("clear"), "color"),
            ),
        )
        edit(EditCommand.Insert(block(CanvasBlocks.Circle.kind, "circle"), Place.Sequence(document.program.id, ProgramBlock.BODY, 2)))
        edit(
            EditCommand.Insert(
                block(CanvasBlocks.NamedColor.kind, "blue").copy(properties = mapOf("color" to "blue")),
                Place.Input(BlockId("circle"), "color"),
            ),
        )
        for ((input, value) in listOf("x" to "60", "y" to "60", "radius" to "20")) {
            edit(
                EditCommand.Insert(
                    block(CoreBlocks.Decimal.kind, "circle-$input").copy(properties = mapOf("value" to value)),
                    Place.Input(BlockId("circle"), input),
                ),
            )
        }
        edit(EditCommand.Insert(block(CanvasBlocks.Close.kind, "close"), Place.Sequence(document.program.id, ProgramBlock.BODY, 3)))
        edit(EditCommand.Insert(block(CoreBlocks.Print.kind, "print"), Place.Sequence(document.program.id, ProgramBlock.BODY, 4)))
        edit(
            EditCommand.Insert(
                block(CoreBlocks.Text.kind, "done").copy(properties = mapOf("value" to "Drawn")),
                Place.Input(BlockId("print"), "value"),
            ),
        )

        val analysis = Analyzer(registry).analyze(document)
        assertTrue(analysis.canBuild, analysis.diagnostics.toString())
        val source = KotlinGenerator.generate(analysis.program)
        assertTrue(source.isComplete)
        assertEquals(listOf("kubi.runtime.canvas.Canvas", "kubi.runtime.canvas.namedColor"), source.imports)
        assertEquals(
            """
            import kubi.runtime.canvas.Canvas
            import kubi.runtime.canvas.namedColor

            fun main() {
                val canvas = Canvas(400, 400, "My scene")
                canvas.clear(namedColor("white"))
                canvas.circle(60.0, 60.0, 20.0, namedColor("blue"))
                canvas.close()
                println("Drawn")
            }
            """.trimIndent() + "\n",
            source.code,
        )

        assertTrue(runner.start(source))
        assertTrue(runner.await(120_000))
        assertEquals(RunState.Finished(0), runner.state.value, runner.buildOutput.snapshot().text)
        assertEquals("Drawn", runner.programOutput.snapshot().text.trim())
    }

    @Test
    fun `drawing before opening a canvas and non-color slots are refused`() {
        val empty = registry.newDocument("p", "P", BlockId("program"))
        val rules = PlacementRules(registry)
        val clear = registry.newBlock(CanvasBlocks.Clear.kind, BlockId("clear")).copy(properties = mapOf("canvas" to "missing"))
        val rejected = assertIs<PlacementResult.Rejected>(rules.check(empty, clear, Place.Sequence(documentBody(empty), ProgramBlock.BODY, 0)))
        assertTrue("Open a canvas" in rejected.message)

        val editor = DocumentEditor(registry)
        var document = assertIs<EditResult.Applied>(
            editor.apply(empty, EditCommand.Insert(registry.newBlock(CanvasBlocks.Open.kind, BlockId("open")), Place.Sequence(documentBody(empty), ProgramBlock.BODY, 0))),
        ).document
        document = assertIs<EditResult.Applied>(
            editor.apply(document, EditCommand.Insert(registry.newBlock(CanvasBlocks.Clear.kind, BlockId("clear")), Place.Sequence(documentBody(document), ProgramBlock.BODY, 1))),
        ).document
        val intInColor = assertIs<EditResult.Rejected>(
            editor.apply(document, EditCommand.Insert(registry.newBlock(CoreBlocks.Number.kind, BlockId("n")), Place.Input(BlockId("clear"), "color"))),
        )
        assertTrue("a color" in intInColor.message)
    }

    @Test
    fun `the bouncing ball example compiles and packages with its runtime`() {
        val project = ProjectFiles().load(java.nio.file.Path.of("../examples/bouncing-ball.kubi"))
        val analysis = Analyzer(registry).analyze(project.document)
        assertTrue(analysis.canBuild, analysis.diagnostics.toString())
        val source = KotlinGenerator.generate(analysis.program)
        assertTrue(source.isComplete)
        assertTrue("canvas.animate(30)" in source.code)
        assertTrue("canvas.onKey(\"Right\")" in source.code)

        val parent = createTempDirectory("kubi canvas export ").also { directories.add(it) }
        val exported = ProjectExporter(runtimeLibraries = toolchain.runtimeLibraries).export(source, "Bounce", parent)
        assertTrue(Files.size(exported.resolve("libs/kubi-runtime-canvas.jar")) > 0)
        assertTrue("fileTree(\"libs\")" in Files.readString(exported.resolve("build.gradle.kts")))

        val app = ApplicationBuilder(toolchain).build(source, "Bounce", parent)
        assertTrue(Files.size(app.resolve("lib/kubi-runtime-canvas.jar")) > 0)
    }

    @Test
    fun `deleting the canvas block flags drawing blocks as needing a canvas`() {
        val editor = DocumentEditor(registry)
        var document = registry.newDocument("p", "P", BlockId("program"))
        document = assertIs<EditResult.Applied>(
            editor.apply(document, EditCommand.Insert(registry.newBlock(CanvasBlocks.Open.kind, BlockId("open")), Place.Sequence(document.program.id, ProgramBlock.BODY, 0))),
        ).document
        document = assertIs<EditResult.Applied>(
            editor.apply(document, EditCommand.Insert(registry.newBlock(CanvasBlocks.Close.kind, BlockId("close")).copy(properties = mapOf("canvas" to "open")), Place.Sequence(document.program.id, ProgramBlock.BODY, 1))),
        ).document
        assertTrue(Analyzer(registry).analyze(document).canBuild)

        document = assertIs<EditResult.Applied>(editor.apply(document, EditCommand.Delete(BlockId("open")))).document
        val analysis = Analyzer(registry).analyze(document)
        assertFalse(analysis.canBuild)
        assertEquals(DiagnosticCodes.UNKNOWN_VARIABLE, analysis.diagnostics.first { it.source == BlockId("close") }.code)
    }

    private fun documentBody(document: kubi.framework.KubiDocument) = document.program.id
}
