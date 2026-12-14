package kubi.tooling

import kubi.codegen.KotlinGenerator
import kubi.framework.Analyzer
import kubi.framework.BlockRegistry
import kubi.framework.CoreBlocks
import kubi.project.ProjectFiles
import kubi.language.FunctionCall
import kubi.language.FunctionDeclaration
import kubi.language.ExpressionStatement
import kubi.language.KubiType
import kubi.language.PrintStatement
import kubi.language.Program
import kubi.language.SourceId
import kubi.language.StringLiteral
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ExamplesIntegrationTest {
    private val registry = BlockRegistry(CoreBlocks.library)
    private val runner = RunController(BuildService(Toolchain.current()))

    @AfterTest
    fun cleanUp() = runner.close()

    private fun runExample(name: String): String {
        val project = ProjectFiles().load(Path.of("../examples/$name.kubi"))
        val analysis = Analyzer(registry).analyze(project.document)
        assertTrue(analysis.canBuild, "$name diagnostics: ${analysis.diagnostics}")
        val source = KotlinGenerator.generate(analysis.program)
        assertTrue(source.isComplete)
        assertTrue(runner.start(source))
        assertTrue(runner.await(120_000))
        assertEquals(RunState.Finished(0), runner.state.value, runner.buildOutput.snapshot().text)
        return runner.programOutput.snapshot().text.trimEnd()
    }

    @Test
    fun `add two numbers example prints 30`() {
        assertEquals("30", runExample("add-two-numbers"))
    }

    @Test
    fun `score example prints You win`() {
        assertEquals("You win!", runExample("score"))
    }

    @Test
    fun `double function example prints 42`() {
        assertEquals("42", runExample("double"))
    }

    @Test
    fun `a Unit function can be called as an action`() {
        val id = SourceId("x")
        val call = FunctionCall(SourceId("fn"), "greet", emptyList(), KubiType.UNIT, SourceId("call"))
        val fn = FunctionDeclaration(
            SourceId("fn"), "greet", emptyList(), KubiType.UNIT,
            listOf(PrintStatement(StringLiteral("hi", id), id)), SourceId("fn"),
        )
        val source = KotlinGenerator.generate(Program(listOf(ExpressionStatement(call, SourceId("call"))), id, listOf(fn)))

        assertTrue(runner.start(source))
        assertTrue(runner.await(120_000))
        assertEquals(RunState.Finished(0), runner.state.value)
        assertEquals("hi", runner.programOutput.snapshot().text.trim())
    }
}
