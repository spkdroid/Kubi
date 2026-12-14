package kubi.codegen

import kubi.language.BinaryExpression
import kubi.language.BinaryOperator
import kubi.language.Expression
import kubi.language.IntLiteral
import kubi.language.MissingExpression
import kubi.language.PrintStatement
import kubi.language.Program
import kubi.language.SourceId
import kubi.language.StringLiteral
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KotlinGeneratorTest {
    private val programId = SourceId("program")

    private fun print(value: Expression, id: String = "print") = PrintStatement(value, SourceId(id))

    private fun number(value: Int, id: String = "n$value") = IntLiteral(value, SourceId(id))

    private fun add(left: Expression, right: Expression, id: String = "add") =
        BinaryExpression(BinaryOperator.ADD, left, right, SourceId(id))

    private fun generate(vararg values: Expression) =
        KotlinGenerator.generate(Program(values.map { print(it) }, programId))

    private fun line(value: Expression) = generate(value).code.lines()[1].trim()

    @Test
    fun `generates the first example`() {
        val result = generate(add(number(10), number(20)))

        assertEquals("fun main() {\n    println(10 + 20)\n}\n", result.code)
        assertTrue(result.isComplete)
    }

    @Test
    fun `parentheses keep the order of evaluation`() {
        val one = number(1)
        val two = number(2)
        val three = number(3)

        assertEquals("println(1 + 2 + 3)", line(add(add(one, two), three)))
        assertEquals("println(1 + (2 + 3))", line(add(one, add(two, three))))
    }

    @Test
    fun `negative and extreme numbers are valid Kotlin`() {
        assertEquals("println(-1 + (-2))", line(add(number(-1), number(-2))))
        assertEquals("println(Int.MIN_VALUE + Int.MIN_VALUE)", line(add(number(Int.MIN_VALUE), number(Int.MIN_VALUE))))
    }

    @Test
    fun `text is escaped and never becomes code`() {
        val hostile = "a\"); error(\"x\") // \${1+1} \\ \n\t\u0007 é"

        assertEquals(
            "println(\"a\\\"); error(\\\"x\\\") // \\\${1+1} \\\\ \\n\\t\\u0007 é\")",
            line(StringLiteral(hostile, SourceId("t"))),
        )
    }

    @Test
    fun `gaps are visible and marked incomplete`() {
        val result = generate(add(MissingExpression(SourceId("add")), number(2)))

        assertEquals("println(/* missing */ + 2)", result.code.lines()[1].trim())
        assertFalse(result.isComplete)
    }

    @Test
    fun `output is deterministic`() {
        val build = { generate(add(number(10), number(20)), number(3)).code }

        assertEquals(build(), build())
    }

    @Test
    fun `positions map back to the innermost source`() {
        val map = generate(add(number(10, "ten"), number(20, "twenty"))).sourceMap

        // Line 2 is "    println(10 + 20)".
        assertEquals(SourceId("print"), map.sourceAt(2, 5))
        assertEquals(SourceId("ten"), map.sourceAt(2, 13))
        assertEquals(SourceId("ten"), map.sourceAt(2, 14))
        assertEquals(SourceId("add"), map.sourceAt(2, 16))
        assertEquals(SourceId("twenty"), map.sourceAt(2, 18))
        assertEquals(programId, map.sourceAt(1, 1))
        assertEquals(null, map.sourceAt(9, 1))
    }
}
