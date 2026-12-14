package kubi.language

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ControlFlowAndFunctionsTest {
    private fun id(value: String) = SourceId(value)

    private fun int(value: Int, source: String = "int-$value") = IntLiteral(value, id(source))

    private fun ref(target: String, name: String = target, source: String = "ref-$target") =
        VariableReference(id(target), name, id(source))

    private fun declare(
        variable: String,
        name: String = variable,
        type: KubiType = KubiType.INT,
        initial: Expression = int(0),
    ) = VariableDeclaration(id(variable), name, type, initial, id("decl-$variable"))

    private fun set(target: String, value: Expression, name: String = target) =
        Assignment(id(target), name, value, id("set-$target"))

    private fun print(value: Expression) = PrintStatement(value, id("print"))

    private fun codes(program: Program) = TypeChecker.check(program).map { it.code }

    private fun add(left: Expression, right: Expression) =
        BinaryExpression(BinaryOperator.ADD, left, right, id("add"))

    private fun compare(left: Expression, right: Expression) =
        BinaryExpression(BinaryOperator.GREATER_EQUAL, left, right, id("compare"))

    @Test
    fun `the score program has no diagnostics`() {
        val program = Program(
            listOf(
                declare("score", initial = int(0)),
                RepeatStatement(
                    int(5),
                    listOf(set("score", add(ref("score"), int(2)))),
                    id("repeat"),
                ),
                IfStatement(
                    compare(ref("score"), int(10)),
                    listOf(print(StringLiteral("You win!", id("win")))),
                    listOf(print(StringLiteral("Try again.", id("lose")))),
                    id("if"),
                ),
            ),
            id("program"),
        )

        assertEquals(emptyList(), TypeChecker.check(program))
    }

    @Test
    fun `reading a variable before its declaration is out of scope`() {
        val program = Program(listOf(print(ref("x", "x")), declare("x")), id("program"))

        val diagnostic = TypeChecker.check(program).single()
        assertEquals(DiagnosticCodes.VARIABLE_OUT_OF_SCOPE, diagnostic.code)
        assertEquals(id("ref-x"), diagnostic.source)
    }

    @Test
    fun `a variable declared in one branch is not visible in its sibling`() {
        val program = Program(
            listOf(
                IfStatement(
                    BooleanLiteral(true, id("cond")),
                    listOf(declare("inner")),
                    listOf(print(ref("inner"))),
                    id("if"),
                ),
            ),
            id("program"),
        )

        assertEquals(listOf(DiagnosticCodes.VARIABLE_OUT_OF_SCOPE), codes(program))
    }

    @Test
    fun `a use whose declaration was deleted is unknown`() {
        val program = Program(listOf(print(ref("gone", "score"))), id("program"))

        val diagnostic = TypeChecker.check(program).single()
        assertEquals(DiagnosticCodes.UNKNOWN_VARIABLE, diagnostic.code)
        assertEquals(true, "removed" in diagnostic.message)
    }

    @Test
    fun `shadowing is rejected but sibling scopes may reuse a name`() {
        val shadowed = Program(
            listOf(
                declare("a", name = "x"),
                IfStatement(
                    BooleanLiteral(true, id("c")),
                    listOf(declare("b", name = "x")),
                    emptyList(),
                    id("if"),
                ),
            ),
            id("program"),
        )
        assertEquals(listOf(DiagnosticCodes.DUPLICATE_DECLARATION), codes(shadowed))

        val siblings = Program(
            listOf(
                IfStatement(
                    BooleanLiteral(true, id("c")),
                    listOf(declare("b1", name = "x")),
                    listOf(declare("b2", name = "x")),
                    id("if"),
                ),
            ),
            id("program"),
        )
        assertEquals(emptyList(), codes(siblings))
    }

    @Test
    fun `functions see parameters and their own locals but not main locals`() {
        val double = FunctionDeclaration(
            function = id("fn-double"),
            name = "double",
            parameters = listOf(Parameter(id("p"), "number", KubiType.INT)),
            returnType = KubiType.INT,
            body = listOf(
                ReturnStatement(
                    BinaryExpression(BinaryOperator.MULTIPLY, ref("p", "number"), int(2), id("mul")),
                    id("ret"),
                ),
            ),
            source = id("fn"),
        )
        val valid = Program(
            body = listOf(print(FunctionCall(id("fn-double"), "double", listOf(int(21)), KubiType.INT, id("call")))),
            source = id("program"),
            functions = listOf(double),
        )
        assertEquals(emptyList(), codes(valid))

        val capturesMain = double.copy(
            body = listOf(ReturnStatement(add(ref("p", "number"), ref("global", "global")), id("ret"))),
        )
        val invalid = Program(
            body = listOf(declare("global", name = "global")),
            source = id("program"),
            functions = listOf(capturesMain),
        )
        assertEquals(listOf(DiagnosticCodes.VARIABLE_OUT_OF_SCOPE), codes(invalid))
    }

    @Test
    fun `assignment must match the declared type and variables cannot be Unit`() {
        val wrongType = Program(
            listOf(declare("x", type = KubiType.STRING, initial = StringLiteral("a", id("s"))), set("x", int(1))),
            id("program"),
        )
        assertEquals(listOf(DiagnosticCodes.TYPE_MISMATCH), codes(wrongType))

        val unitVar = Program(listOf(declare("u", type = KubiType.UNIT)), id("program"))
        assertTrue(DiagnosticCodes.TYPE_MISMATCH in codes(unitVar))
    }

    @Test
    fun `conditions must be boolean and mixed numeric arithmetic is rejected`() {
        val badIf = Program(listOf(IfStatement(int(1), emptyList(), emptyList(), id("if"))), id("program"))
        assertEquals(listOf(DiagnosticCodes.TYPE_MISMATCH), codes(badIf))

        val badWhile = Program(listOf(WhileStatement(StringLiteral("yes", id("s")), emptyList(), id("while"))), id("program"))
        assertEquals(listOf(DiagnosticCodes.TYPE_MISMATCH), codes(badWhile))

        val mixed = Program(listOf(print(add(int(1), DoubleLiteral(2.0, id("d"))))), id("program"))
        assertEquals(listOf(DiagnosticCodes.TYPE_MISMATCH), codes(mixed))
    }

    @Test
    fun `int division by literal zero is an error while double division by zero is allowed`() {
        val intDiv = Program(listOf(print(BinaryExpression(BinaryOperator.DIVIDE, int(1), int(0), id("div")))), id("program"))
        assertEquals(listOf(DiagnosticCodes.DIVISION_BY_ZERO), codes(intDiv))

        val doubleDiv = Program(
            listOf(print(BinaryExpression(BinaryOperator.DIVIDE, DoubleLiteral(1.0, id("d")), DoubleLiteral(0.0, id("z")), id("div")))),
            id("program"),
        )
        assertEquals(emptyList(), codes(doubleDiv))
    }

    @Test
    fun `a negative repeat count is a warning only`() {
        val program = Program(listOf(RepeatStatement(int(-1), listOf(print(int(1))), id("repeat"))), id("program"))

        val diagnostic = TypeChecker.check(program).single()
        assertEquals(DiagnosticCodes.NEGATIVE_REPEAT_COUNT, diagnostic.code)
        assertEquals(Severity.WARNING, diagnostic.severity)
    }

    @Test
    fun `non unit functions must return on every path and return is scoped to functions`() {
        val missing = FunctionDeclaration(
            id("fn"), "f", emptyList(), KubiType.INT,
            listOf(IfStatement(BooleanLiteral(true, id("c")), listOf(ReturnStatement(int(1), id("r"))), emptyList(), id("if"))),
            id("fn-src"),
        )
        val outside = Program(listOf(ReturnStatement(int(1), id("r2"))), id("program"), listOf(missing))

        assertEquals(
            listOf(DiagnosticCodes.MISSING_RETURN, DiagnosticCodes.RETURN_OUTSIDE_FUNCTION),
            codes(outside),
        )

        val bothBranches = missing.copy(
            body = listOf(
                IfStatement(
                    BooleanLiteral(true, id("c")),
                    listOf(ReturnStatement(int(1), id("r1"))),
                    listOf(ReturnStatement(int(2), id("r2"))),
                    id("if"),
                ),
            ),
        )
        assertEquals(emptyList(), codes(Program(emptyList(), id("program"), listOf(bothBranches))))
    }

    @Test
    fun `function calls check argument count and types`() {
        val fn = FunctionDeclaration(
            id("fn"), "f", listOf(Parameter(id("p"), "x", KubiType.INT)), KubiType.INT,
            listOf(ReturnStatement(ref("p", "x"), id("r"))), id("fn-src"),
        )
        val wrongType = FunctionCall(id("fn"), "f", listOf(StringLiteral("no", id("s"))), KubiType.INT, id("call"))
        val wrongCount = FunctionCall(id("fn"), "f", emptyList(), KubiType.INT, id("call2"))

        assertEquals(listOf(DiagnosticCodes.TYPE_MISMATCH), codes(Program(listOf(print(wrongType)), id("p"), listOf(fn))))
        assertEquals(listOf(DiagnosticCodes.TYPE_MISMATCH), codes(Program(listOf(print(wrongCount)), id("p"), listOf(fn))))
    }

    @Test
    fun `direct and mutual recursion are rejected`() {
        val selfCall = FunctionCall(id("self"), "self", emptyList(), KubiType.INT, id("self-call"))
        val self = FunctionDeclaration(id("self"), "self", emptyList(), KubiType.INT, listOf(ReturnStatement(selfCall, id("r"))), id("self-src"))

        val direct = TypeChecker.check(Program(listOf(print(selfCall.copy(source = id("main-call")))), id("p"), listOf(self)))
        assertEquals(listOf(DiagnosticCodes.RECURSIVE_CALL), direct.map { it.code })
        assertEquals(id("self-call"), direct.single().source)

        val callB = FunctionCall(id("b"), "b", emptyList(), KubiType.UNIT, id("a-to-b"))
        val callA = FunctionCall(id("a"), "a", emptyList(), KubiType.UNIT, id("b-to-a"))
        val a = FunctionDeclaration(id("a"), "a", emptyList(), KubiType.UNIT, listOf(ExpressionStatement(callB, id("pa"))), id("sa"))
        val b = FunctionDeclaration(id("b"), "b", emptyList(), KubiType.UNIT, listOf(ExpressionStatement(callA, id("pb"))), id("sb"))

        assertEquals(
            listOf(DiagnosticCodes.RECURSIVE_CALL, DiagnosticCodes.RECURSIVE_CALL),
            codes(Program(emptyList(), id("p"), listOf(a, b))),
        )
    }
}
