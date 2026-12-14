package kubi.codegen

import kubi.language.Assignment
import kubi.language.BinaryExpression
import kubi.language.BinaryOperator
import kubi.language.BooleanLiteral
import kubi.language.ConversionExpression
import kubi.language.ConversionKind
import kubi.language.DoubleLiteral
import kubi.language.FunctionCall
import kubi.language.FunctionDeclaration
import kubi.language.IfStatement
import kubi.language.IntLiteral
import kubi.language.KubiType
import kubi.language.Parameter
import kubi.language.PrintStatement
import kubi.language.Program
import kubi.language.RepeatStatement
import kubi.language.ReturnStatement
import kubi.language.SourceId
import kubi.language.StringLiteral
import kubi.language.UnaryExpression
import kubi.language.UnaryOperator
import kubi.language.VariableDeclaration
import kubi.language.VariableReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KotlinGeneratorControlFlowTest {
    private fun id(value: String) = SourceId(value)

    private fun int(value: Int) = IntLiteral(value, id("int-$value"))

    private fun ref(target: String) = VariableReference(id(target), target, id("ref-$target"))

    private fun binary(op: BinaryOperator, left: kubi.language.Expression, right: kubi.language.Expression) =
        BinaryExpression(op, left, right, id("op-${op.name}-${left.source.value}-${right.source.value}"))

    @Test
    fun `generates the score example`() {
        val program = Program(
            listOf(
                VariableDeclaration(id("score"), "score", KubiType.INT, int(0), id("decl")),
                RepeatStatement(
                    int(5),
                    listOf(Assignment(id("score"), "score", binary(BinaryOperator.ADD, ref("score"), int(2)), id("set"))),
                    id("repeat"),
                ),
                IfStatement(
                    binary(BinaryOperator.GREATER_EQUAL, ref("score"), int(10)),
                    listOf(PrintStatement(StringLiteral("You win!", id("win")), id("p1"))),
                    listOf(PrintStatement(StringLiteral("Try again.", id("lose")), id("p2"))),
                    id("if"),
                ),
            ),
            id("program"),
        )

        val expected = """
            fun main() {
                var score = 0
                repeat(5) {
                    score = score + 2
                }
                if (score >= 10) {
                    println("You win!")
                } else {
                    println("Try again.")
                }
            }
        """.trimIndent() + "\n"

        val result = KotlinGenerator.generate(program)
        assertTrue(result.isComplete)
        assertEquals(expected, result.code)
    }

    @Test
    fun `generates the double function example`() {
        val double = FunctionDeclaration(
            function = id("fn-double"),
            name = "double",
            parameters = listOf(Parameter(id("param"), "number", KubiType.INT)),
            returnType = KubiType.INT,
            body = listOf(
                ReturnStatement(
                    binary(BinaryOperator.MULTIPLY, ref("param"), int(2)),
                    id("ret"),
                ),
            ),
            source = id("fn-double"),
        )
        val program = Program(
            listOf(PrintStatement(FunctionCall(id("fn-double"), "double", listOf(int(21)), KubiType.INT, id("call")), id("print"))),
            id("program"),
            listOf(double),
        )

        val expected = """
            fun double(number: Int): Int {
                return number * 2
            }

            fun main() {
                println(double(21))
            }
        """.trimIndent() + "\n"

        val result = KotlinGenerator.generate(program)
        assertTrue(result.isComplete)
        assertEquals(expected, result.code)
        assertEquals(id("fn-double"), result.sourceMap.sourceAt(1, 5))
        assertEquals(id("param"), result.sourceMap.sourceAt(1, 12))
    }

    @Test
    fun `keywords spaces digits and sibling collisions become valid Kotlin names`() {
        val program = Program(
            listOf(
                VariableDeclaration(id("v1"), "when", KubiType.INT, int(1), id("d1")),
                VariableDeclaration(id("v2"), "my score", KubiType.INT, int(2), id("d2")),
                VariableDeclaration(id("v3"), "2nd place", KubiType.INT, int(3), id("d3")),
                IfStatement(
                    BooleanLiteral(true, id("c")),
                    listOf(VariableDeclaration(id("s1"), "when", KubiType.INT, int(4), id("ds1"))),
                    listOf(VariableDeclaration(id("s2"), "when", KubiType.INT, int(5), id("ds2"))),
                    id("if"),
                ),
            ),
            id("program"),
        )

        val lines = KotlinGenerator.generate(program).code.lines()
        assertEquals("    val when_ = 1", lines[1])
        assertEquals("    val my_score = 2", lines[2])
        assertEquals("    val _2nd_place = 3", lines[3])
        assertEquals("        val when_2 = 4", lines[5])
        assertEquals("        val when_3 = 5", lines[7])
    }

    @Test
    fun `a function named main does not clash with the entry point`() {
        val fn = FunctionDeclaration(
            id("fn"), "main", emptyList(), KubiType.UNIT, listOf(ReturnStatement(null, id("r"))), id("fn-src"),
        )
        val program = Program(emptyList(), id("program"), listOf(fn))

        assertTrue(KotlinGenerator.generate(program).code.startsWith("fun main_() {\n    return\n}\n\nfun main() {"))
    }

    @Test
    fun `val is used when a variable is never reassigned and var when it is`() {
        val program = Program(
            listOf(
                VariableDeclaration(id("fixed"), "fixed", KubiType.INT, int(1), id("d1")),
                VariableDeclaration(id("changing"), "changing", KubiType.INT, int(2), id("d2")),
                Assignment(id("changing"), "changing", int(3), id("set")),
            ),
            id("program"),
        )

        val lines = KotlinGenerator.generate(program).code.lines()
        assertEquals("    val fixed = 1", lines[1])
        assertEquals("    var changing = 2", lines[2])
        assertEquals("    changing = 3", lines[3])
    }

    @Test
    fun `operator precedence and conversions keep their meaning`() {
        val a = int(1)
        val b = int(2)
        val c = int(3)

        fun line(expression: kubi.language.Expression) =
            KotlinGenerator.generate(Program(listOf(PrintStatement(expression, id("p"))), id("prog"))).code.lines()[1].trim()

        assertEquals("println(1 + 2 * 3)", line(binary(BinaryOperator.ADD, a, binary(BinaryOperator.MULTIPLY, b, c))))
        assertEquals("println((1 + 2) * 3)", line(binary(BinaryOperator.MULTIPLY, binary(BinaryOperator.ADD, a, b), c)))
        assertEquals("println(3 - (2 - 1))", line(binary(BinaryOperator.SUBTRACT, c, binary(BinaryOperator.SUBTRACT, b, a))))
        assertEquals("println(3 / (2 * 1))", line(binary(BinaryOperator.DIVIDE, c, binary(BinaryOperator.MULTIPLY, b, a))))
        assertEquals(
            "println(!(true && false))",
            line(UnaryExpression(UnaryOperator.NOT, binary(BinaryOperator.AND, BooleanLiteral(true, id("t")), BooleanLiteral(false, id("f"))), id("not"))),
        )
        assertEquals(
            "println((1 + 2).toString())",
            line(ConversionExpression(ConversionKind.TO_STRING, binary(BinaryOperator.ADD, a, b), id("conv"))),
        )
        assertEquals("println(1.0 + (-2.5))", line(binary(BinaryOperator.ADD, DoubleLiteral(1.0, id("d1")), DoubleLiteral(-2.5, id("d2")))))
    }

    @Test
    fun `a program with type errors is marked incomplete`() {
        val invalid = binary(BinaryOperator.ADD, int(1), DoubleLiteral(2.0, id("d")))

        assertFalse(KotlinGenerator.generate(Program(listOf(PrintStatement(invalid, id("p"))), id("prog"))).isComplete)
    }
}
