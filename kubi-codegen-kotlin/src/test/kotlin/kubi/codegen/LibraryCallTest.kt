package kubi.codegen

import kubi.language.ExpressionStatement
import kubi.language.IntLiteral
import kubi.language.KubiType
import kubi.language.LibraryCall
import kubi.language.LibraryStatement
import kubi.language.PrintStatement
import kubi.language.Program
import kubi.language.SourceId
import kubi.language.StringLiteral
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LibraryCallTest {
    private fun id(value: String) = SourceId(value)

    @Test
    fun `library declarations methods lambdas and sorted imports are generated`() {
        val open = LibraryStatement(
            function = "Canvas",
            arguments = listOf(IntLiteral(400, id("w")), IntLiteral(300, id("h")), StringLiteral("Demo", id("t"))),
            source = id("open"),
            declares = "canvas",
            imports = setOf("kubi.runtime.canvas.Canvas"),
        )
        val draw = ExpressionStatement(
            LibraryCall(
                function = "circle",
                arguments = listOf(IntLiteral(10, id("x"))),
                returnType = KubiType.UNIT,
                source = id("circle"),
                receiverSource = id("open"),
            ),
            id("draw"),
        )
        val animate = LibraryStatement(
            function = "animate",
            arguments = listOf(IntLiteral(30, id("fps"))),
            source = id("anim"),
            body = listOf(PrintStatement(StringLiteral("tick", id("msg")), id("p"))),
            receiverSource = id("open"),
            imports = setOf("kubi.runtime.canvas.animate"),
        )
        val source = KotlinGenerator.generate(Program(listOf(open, draw, animate), id("program")))

        assertTrue(source.isComplete)
        assertEquals(listOf("kubi.runtime.canvas.Canvas", "kubi.runtime.canvas.animate"), source.imports)
        assertEquals(
            """
            import kubi.runtime.canvas.Canvas
            import kubi.runtime.canvas.animate

            fun main() {
                val canvas = Canvas(400, 300, "Demo")
                canvas.circle(10)
                canvas.animate(30) {
                    println("tick")
                }
            }
            """.trimIndent() + "\n",
            source.code,
        )
        assertEquals(id("open"), source.sourceMap.sourceAt(5, 9))
        assertEquals(id("circle"), source.sourceMap.sourceAt(6, 5))
    }

    @Test
    fun `library calls without a prior declaration or with invalid identifiers are incomplete`() {
        val orphan = Program(
            listOf(
                ExpressionStatement(
                    LibraryCall("circle", emptyList(), KubiType.UNIT, id("c"), receiverSource = id("missing")),
                    id("s"),
                ),
            ),
            id("p"),
        )
        assertFalse(KotlinGenerator.generate(orphan).isComplete)

        val hostile = Program(
            listOf(
                LibraryStatement(
                    function = "Canvas(); evil(",
                    arguments = emptyList(),
                    source = id("bad"),
                    declares = "canvas",
                ),
            ),
            id("p"),
        )
        val generated = KotlinGenerator.generate(hostile)
        assertFalse(generated.isComplete)
        assertFalse("evil(" in generated.code)
    }
}
