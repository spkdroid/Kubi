package kubi.language

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TypeCheckerTest {
    private val id = SourceId("x")

    private fun program(value: Expression) = Program(listOf(PrintStatement(value, id)), id)

    private fun add(left: Expression, right: Expression) =
        BinaryExpression(BinaryOperator.ADD, left, right, SourceId("add"))

    @Test
    fun `adding two whole numbers is valid`() {
        assertTrue(TypeChecker.check(program(add(IntLiteral(10, id), IntLiteral(20, id)))).isEmpty())
    }

    @Test
    fun `adding text to a number reports the offending input`() {
        val diagnostics = TypeChecker.check(program(add(IntLiteral(1, id), StringLiteral("two", id))))

        val diagnostic = diagnostics.single()
        assertEquals(DiagnosticCodes.TYPE_MISMATCH, diagnostic.code)
        assertEquals("right", diagnostic.input)
        assertEquals(SourceId("add"), diagnostic.source)
    }

    @Test
    fun `a hole is not reported twice`() {
        val incomplete = program(add(add(MissingExpression(id), IntLiteral(1, id)), IntLiteral(2, id)))

        assertTrue(TypeChecker.check(incomplete).isEmpty())
    }
}
