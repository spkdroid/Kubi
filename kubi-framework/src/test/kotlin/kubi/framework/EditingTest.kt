package kubi.framework

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EditingTest {

    private fun session(document: KubiDocument = document()) = EditorSession(document, registry)

    private fun EditorSession.apply(command: EditCommand) = assertIs<EditResult.Applied>(execute(command))

    private fun EditorSession.rejection(command: EditCommand): String {
        val before = document
        val result = assertIs<EditResult.Rejected>(execute(command))
        assertEquals(before, document, "a rejected command must not change the document")
        return result.message
    }

    @Test
    fun `a program can be assembled and undone step by step`() {
        val session = session()
        session.apply(EditCommand.Insert(print("p"), body(0)))
        session.apply(EditCommand.Insert(add("a"), Place.Input(id("p"), "value")))
        session.apply(EditCommand.Insert(number("x"), Place.Input(id("a"), "left")))
        val complete = session.document

        assertTrue(session.undo())
        assertNull(session.document.find(id("x")))
        assertTrue(session.undo())
        assertTrue(session.undo())
        assertEquals(document(), session.document)
        assertFalse(session.undo())

        repeat(3) { assertTrue(session.redo()) }
        assertEquals(complete, session.document)
        assertFalse(session.redo())
    }

    @Test
    fun `typing in one field is a single undo step`() {
        val session = session(document(print("p", number("n", "0"))))

        session.apply(EditCommand.SetProperty(id("n"), "value", "1"))
        session.apply(EditCommand.SetProperty(id("n"), "value", "10"))
        session.undo()

        assertEquals("0", session.document.find(id("n"))?.properties?.get("value"))
        assertFalse(session.canUndo)
    }

    @Test
    fun `leaving a field starts a new undo step`() {
        val session = session(document(print("p", number("n", "0"))))

        session.apply(EditCommand.SetProperty(id("n"), "value", "1"))
        session.endMerge()
        session.apply(EditCommand.SetProperty(id("n"), "value", "10"))
        session.undo()

        assertEquals("1", session.document.find(id("n"))?.properties?.get("value"))
    }

    @Test
    fun `a new edit discards redo history`() {
        val session = session()
        session.apply(EditCommand.Insert(print("p"), body(0)))
        session.undo()
        session.apply(EditCommand.Insert(print("q"), body(0)))

        assertFalse(session.canRedo)
    }

    @Test
    fun `values and actions cannot be swapped`() {
        val session = session(document(print("p")))

        assertTrue("is a value" in session.rejection(EditCommand.Insert(number("n"), body(0))))
        assertTrue(
            "is an action" in session.rejection(EditCommand.Insert(print("q"), Place.Input(id("p"), "value"))),
        )
    }

    @Test
    fun `an incompatible type is rejected with an explanation`() {
        val session = session(document(print("p", add("a"))))
        val text = registry.newBlock(TestTextBlock.kind, id("t"))

        val message = session.rejection(EditCommand.Insert(text, Place.Input(id("a"), "left")))

        assertEquals("Add needs a whole number or a decimal number here, but Text gives text.", message)
    }

    @Test
    fun `the program block cannot be deleted or moved`() {
        val session = session(document(print("p")))

        session.rejection(EditCommand.Delete(id("program")))
        session.rejection(EditCommand.Move(id("program"), body(0)))
    }

    @Test
    fun `a block cannot be moved inside itself`() {
        val session = session(document(print("p", add("outer", add("inner")))))

        val message = session.rejection(EditCommand.Move(id("outer"), Place.Input(id("inner"), "left")))

        assertEquals("A block can't go inside itself.", message)
    }

    @Test
    fun `moving a statement keeps the others in order`() {
        val session = session(document(print("a"), print("b"), print("c")))

        session.apply(EditCommand.Move(id("a"), body(3)))
        assertEquals(listOf("b", "c", "a"), session.document.statementIds())

        session.apply(EditCommand.Move(id("a"), body(0)))
        assertEquals(listOf("a", "b", "c"), session.document.statementIds())

        // Dropping a block just before or just after itself changes nothing.
        val before = session.document
        session.apply(EditCommand.Move(id("b"), body(1)))
        session.apply(EditCommand.Move(id("b"), body(2)))
        assertEquals(before, session.document)
    }

    @Test
    fun `deleting a statement leaves the statements after it`() {
        val session = session(document(print("a"), print("b"), print("c")))

        val result = session.apply(EditCommand.Delete(id("b")))

        assertEquals(listOf("a", "c"), session.document.statementIds())
        assertNull(result.notice)
    }

    @Test
    fun `deleting a block with contents says so`() {
        val session = session(document(print("p", add("a", number("x"), number("y")))))

        val result = session.apply(EditCommand.Delete(id("p")))

        assertEquals("Removed Print and the 3 blocks inside it. Press Undo to bring it back.", result.notice)
    }

    @Test
    fun `deleting a value empties its slot`() {
        val session = session(document(print("p", number("n"))))

        session.apply(EditCommand.Delete(id("n")))

        assertEquals(emptyMap(), session.document.find(id("p"))?.inputs)
    }

    @Test
    fun `replacing a value is announced`() {
        val session = session(document(print("p", number("old"))))

        val result = session.apply(EditCommand.Insert(number("new"), Place.Input(id("p"), "value")))

        assertEquals("Replaced Number. Press Undo to bring it back.", result.notice)
        assertNull(session.document.find(id("old")))
    }

    @Test
    fun `the required libraries follow the blocks in use`() {
        val session = session(document(print("p")))
        assertEquals(mapOf("kubi.core" to 1), session.document.libraries)

        session.apply(EditCommand.Insert(registry.newBlock(TestTextBlock.kind, id("t")), Place.Input(id("p"), "value")))

        assertEquals(mapOf("kubi.core" to 1, "test.text" to 3), session.document.libraries)
    }
}
