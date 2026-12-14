package kubi.framework

import kubi.language.DiagnosticCodes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ControlFlowEditingTest {
    private fun session(document: KubiDocument = document()) = EditorSession(document, registry)

    private fun EditorSession.apply(command: EditCommand) = assertIs<EditResult.Applied>(execute(command))

    @Test
    fun `functions parameters and returns go only in their own regions`() {
        val session = session()
        session.apply(EditCommand.Insert(registry.newBlock(CoreBlocks.Function.kind, id("fn")), Place.Sequence(id("program"), ProgramBlock.FUNCTIONS, 0)))
        session.apply(EditCommand.SetProperty(id("fn"), "returnType", "INT"))
        session.apply(EditCommand.Insert(registry.newBlock(CoreBlocks.Parameter.kind, id("p")), Place.Sequence(id("fn"), CoreBlocks.Function.PARAMETERS, 0)))
        session.apply(EditCommand.Insert(registry.newBlock(CoreBlocks.Return.kind, id("ret")), Place.Sequence(id("fn"), CoreBlocks.Function.BODY, 0)))

        val rejectedFunction = assertIs<EditResult.Rejected>(
            session.execute(EditCommand.Insert(registry.newBlock(CoreBlocks.Function.kind, id("fn2")), body(0))),
        )
        assertTrue("functions section" in rejectedFunction.message)

        val rejectedReturn = assertIs<EditResult.Rejected>(
            session.execute(EditCommand.Insert(registry.newBlock(CoreBlocks.Return.kind, id("ret2")), body(0))),
        )
        assertEquals("Return can only go inside a function.", rejectedReturn.message)

        val analysis = Analyzer(registry).analyze(session.document)
        assertTrue(DiagnosticCodes.MISSING_INPUT in analysis.diagnostics.map { it.code })
    }

    @Test
    fun `mixing whole and decimal numbers in arithmetic is refused with an explanation`() {
        val whole = number("n1", "1")
        val decimal = registry.newBlock(CoreBlocks.Decimal.kind, id("d1")).copy(properties = mapOf("value" to "2.5"))
        val session = session(document(print("p", add("a", whole))))

        val result = assertIs<EditResult.Rejected>(session.execute(EditCommand.Insert(decimal, Place.Input(id("a"), "right"))))

        assertTrue("two whole numbers or two decimals" in result.message)
    }

    @Test
    fun `a call block exposes the target function's parameters as typed slots`() {
        val session = session()
        session.apply(EditCommand.Insert(registry.newBlock(CoreBlocks.Function.kind, id("fn")), Place.Sequence(id("program"), ProgramBlock.FUNCTIONS, 0)))
        session.apply(EditCommand.SetProperty(id("fn"), "name", "double"))
        session.apply(EditCommand.SetProperty(id("fn"), "returnType", "INT"))
        session.apply(EditCommand.Insert(registry.newBlock(CoreBlocks.Parameter.kind, id("p")), Place.Sequence(id("fn"), CoreBlocks.Function.PARAMETERS, 0)))
        session.apply(EditCommand.SetProperty(id("p"), "name", "number"))
        session.apply(EditCommand.Insert(registry.newBlock(CoreBlocks.Return.kind, id("ret")), Place.Sequence(id("fn"), CoreBlocks.Function.BODY, 0)))
        session.apply(EditCommand.Insert(number("one", "1"), Place.Input(id("ret"), "value")))
        session.apply(EditCommand.Insert(print("print"), body(0)))
        session.apply(
            EditCommand.Insert(
                registry.newBlock(CoreBlocks.Call.kind, id("call")).copy(properties = mapOf("function" to "fn")),
                Place.Input(id("print"), "value"),
            ),
        )

        val text = registry.newBlock(TestTextBlock.kind, id("t"))
        val rejected = assertIs<EditResult.Rejected>(session.execute(EditCommand.Insert(text, Place.Input(id("call"), "p"))))
        assertTrue("whole number" in rejected.message)

        session.apply(EditCommand.Insert(number("n", "21"), Place.Input(id("call"), "p")))
        val analysis = Analyzer(registry).analyze(session.document)
        assertTrue(analysis.canBuild, analysis.diagnostics.toString())
    }

    @Test
    fun `duplicating a subtree gives fresh IDs and remaps internal variable references`() {
        val branch = Block(
            id = id("branch"),
            kind = CoreBlocks.IfElse.kind,
            inputs = mapOf("condition" to registry.newBlock(CoreBlocks.TrueFalse.kind, id("cond"))),
            regions = mapOf(
                CoreBlocks.IfElse.THEN to listOf(
                    registry.newBlock(CoreBlocks.Declare.kind, id("decl")).copy(properties = mapOf("name" to "x", "type" to "INT")),
                    Block(
                        id = id("set"),
                        kind = CoreBlocks.Set.kind,
                        properties = mapOf("variable" to "decl"),
                        inputs = mapOf("value" to number("one", "1")),
                    ),
                ),
                CoreBlocks.IfElse.ELSE to listOf(
                    Block(id = id("outer-set"), kind = CoreBlocks.Set.kind, properties = mapOf("variable" to "outside")),
                ),
            ),
        )
        var next = 0
        val copy = branch.duplicate(registry) { "new-${++next}" }

        assertEquals("new-1", copy.id.value)
        val thenBlocks = copy.regions.getValue(CoreBlocks.IfElse.THEN)
        val copiedDecl = thenBlocks[0]
        val copiedSet = thenBlocks[1]
        val externalSet = copy.regions.getValue(CoreBlocks.IfElse.ELSE).single()

        assertEquals("new-3", copiedDecl.id.value)
        assertEquals(copiedDecl.id.value, copiedSet.properties["variable"])
        assertEquals("outside", externalSet.properties["variable"])
        assertNotEquals(branch.find(id("decl")), copy.find(copiedDecl.id))
    }

    @Test
    fun `deleting a variable in use keeps its uses and reports them as unknown`() {
        val session = session()
        session.apply(EditCommand.Insert(registry.newBlock(CoreBlocks.Declare.kind, id("decl")), body(0)))
        session.apply(EditCommand.SetProperty(id("decl"), "name", "score"))
        session.apply(EditCommand.Insert(number("zero", "0"), Place.Input(id("decl"), "initial")))
        session.apply(EditCommand.Insert(registry.newBlock(CoreBlocks.Set.kind, id("set")), body(1)))
        session.apply(EditCommand.SetProperty(id("set"), "variable", "decl"))
        session.apply(EditCommand.Insert(number("one", "1"), Place.Input(id("set"), "value")))

        val result = session.apply(EditCommand.Delete(id("decl")))

        assertTrue("1 block still refers" in result.notice.orEmpty())
        assertFalse(Analyzer(registry).analyze(session.document).canBuild)
        assertEquals(DiagnosticCodes.UNKNOWN_VARIABLE, Analyzer(registry).analyze(session.document).diagnostics.first().code)
    }
}
