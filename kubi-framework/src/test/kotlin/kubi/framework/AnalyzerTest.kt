package kubi.framework

import kubi.language.BinaryExpression
import kubi.language.DiagnosticCodes
import kubi.language.IntLiteral
import kubi.language.PrintStatement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AnalyzerTest {
    private val analyzer = Analyzer(registry)

    @Test
    fun `a complete program translates to the language model`() {
        val analysis = analyzer.analyze(document(print("p", add("a", number("x", "10"), number("y", "20")))))

        assertTrue(analysis.canBuild)
        assertTrue(analysis.diagnostics.isEmpty())
        val statement = assertIs<PrintStatement>(analysis.program.body.single())
        val sum = assertIs<BinaryExpression>(statement.value)
        assertEquals(IntLiteral(10, id("x")), sum.left)
        assertEquals(IntLiteral(20, id("y")), sum.right)
    }

    @Test
    fun `an empty slot is reported on the block that has it`() {
        val analysis = analyzer.analyze(document(print("p", add("a", number("x")))))

        assertFalse(analysis.canBuild)
        val diagnostic = analysis.diagnostics.single()
        assertEquals(DiagnosticCodes.MISSING_INPUT, diagnostic.code)
        assertEquals(id("a"), diagnostic.source)
        assertEquals("right", diagnostic.input)
        assertEquals("Add needs a second number.", diagnostic.message)
    }

    @Test
    fun `number fields are validated`() {
        fun messageFor(text: String) =
            analyzer.analyze(document(print("p", number("n", text)))).diagnostics.single().message

        assertEquals("This number block needs a value.", messageFor("  "))
        assertTrue("isn't a whole number" in messageFor("ten"))
        assertTrue("isn't a whole number" in messageFor("1.5"))
        assertTrue("too big" in messageFor("2147483648"))
        assertTrue(analyzer.analyze(document(print("p", number("n", " -2147483648 ")))).canBuild)
    }

    @Test
    fun `an unknown block is reported and blocks the build`() {
        val mystery = Block(id("m"), kind = "acme.robot:beep", version = 2, properties = mapOf("tone" to "high"))

        val analysis = analyzer.analyze(document(mystery))

        assertFalse(analysis.canBuild)
        val diagnostic = analysis.diagnostics.single()
        assertEquals(DiagnosticCodes.UNKNOWN_BLOCK, diagnostic.code)
        assertTrue("acme.robot" in diagnostic.message)
    }

    @Test
    fun `a block saved by another library version is reported`() {
        val analysis = analyzer.analyze(document(print("p", number("n")).copy(version = 9)))

        assertEquals(DiagnosticCodes.UNSUPPORTED_BLOCK_VERSION, analysis.diagnostics.single().code)
    }

    @Test
    fun `slot types are enforced even for documents built by hand`() {
        val text = registry.newBlock(TestTextBlock.kind, id("t"))

        val analysis = analyzer.analyze(document(print("p", add("a", number("n"), text))))

        assertEquals(DiagnosticCodes.TYPE_MISMATCH, analysis.diagnostics.single().code)
    }

    @Test
    fun `an empty program is only a warning`() {
        val analysis = analyzer.analyze(document())

        assertTrue(analysis.canBuild)
        assertEquals(DiagnosticCodes.EMPTY_PROGRAM, analysis.diagnostics.single().code)
    }
}
