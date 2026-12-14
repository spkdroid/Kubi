package kubi.blocks.greetings

import kubi.codegen.KotlinGenerator
import kubi.framework.Analyzer
import kubi.framework.BlockId
import kubi.framework.BlockRegistry
import kubi.framework.CoreBlocks
import kubi.framework.DocumentEditor
import kubi.framework.EditCommand
import kubi.framework.EditResult
import kubi.framework.Place
import kubi.framework.ProgramBlock
import kubi.tooling.BuildService
import kubi.tooling.RunController
import kubi.tooling.RunState
import kubi.tooling.Toolchain
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class GreetingsLibraryTest {
    private val runner = RunController(BuildService(Toolchain.current()))

    @AfterTest
    fun cleanUp() = runner.close()

    @Test
    fun `a program using the external library builds and runs without the IDE`() {
        val registry = BlockRegistry(CoreBlocks.library, GreetingsLibrary.library)
        val editor = DocumentEditor(registry)
        var document = registry.newDocument("greetings-demo", "Greetings", BlockId("program"))

        fun edit(command: EditCommand) {
            document = assertIs<EditResult.Applied>(editor.apply(document, command)).document
        }

        val print = registry.newBlock(CoreBlocks.Print.kind, BlockId("print"))
        edit(EditCommand.Insert(print, Place.Sequence(document.program.id, ProgramBlock.BODY, 0)))
        edit(
            EditCommand.Insert(
                registry.newBlock(Greeting.kind, BlockId("hello")).copy(properties = mapOf("name" to "Kubi")),
                Place.Input(print.id, "value"),
            ),
        )
        edit(EditCommand.Insert(registry.newBlock(CoreBlocks.Print.kind, BlockId("print2")), Place.Sequence(document.program.id, ProgramBlock.BODY, 1)))
        edit(EditCommand.Insert(registry.newBlock(Farewell.kind, BlockId("bye")), Place.Input(BlockId("print2"), "value")))

        val analysis = Analyzer(registry).analyze(document)
        assertTrue(analysis.canBuild, analysis.diagnostics.toString())
        val source = KotlinGenerator.generate(analysis.program)
        assertEquals("fun main() {\n    println(\"Hello, Kubi!\")\n    println(\"Goodbye, friend!\")\n}\n", source.code)

        assertTrue(runner.start(source))
        assertTrue(runner.await(120_000))
        assertEquals(RunState.Finished(0), runner.state.value)
        assertEquals(listOf("Hello, Kubi!", "Goodbye, friend!"), runner.programOutput.snapshot().text.trimEnd().lines())
    }
}
