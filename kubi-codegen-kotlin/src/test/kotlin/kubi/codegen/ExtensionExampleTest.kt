package kubi.codegen

import kubi.framework.Analyzer
import kubi.framework.Block
import kubi.framework.BlockCategory
import kubi.framework.BlockId
import kubi.framework.BlockLibrary
import kubi.framework.BlockRegistry
import kubi.framework.CoreBlocks
import kubi.framework.DocumentEditor
import kubi.framework.EditCommand
import kubi.framework.EditResult
import kubi.framework.Place
import kubi.framework.ProgramBlock
import kubi.framework.PropertyKind
import kubi.framework.PropertySpec
import kubi.framework.TranslationContext
import kubi.framework.ValueBlock
import kubi.language.Expression
import kubi.language.KubiType
import kubi.language.StringLiteral
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

// The example in docs/extending.md. Keep the two in step.

object Greeting : ValueBlock {
    override val kind = "example.greetings:greeting"
    override val label = "Greeting"
    override val category = BlockCategory.TEXT
    override val help = "Says hello to someone."
    override val outputType = KubiType.STRING
    override val properties = listOf(PropertySpec("name", "Name", PropertyKind.TEXT, "friend"))

    override fun toExpression(block: Block, context: TranslationContext): Expression =
        StringLiteral("Hello, ${block.properties["name"].orEmpty()}!", block.id)
}

val greetings = BlockLibrary(id = "example.greetings", version = 1, name = "Greetings", blocks = listOf(Greeting))

class ExtensionExampleTest {

    @Test
    fun `a library block can be assembled, validated and generated without the IDE`() {
        val registry = BlockRegistry(CoreBlocks.library, greetings)
        val editor = DocumentEditor(registry)
        var document = registry.newDocument("demo", "Greetings", BlockId("program"))

        fun edit(command: EditCommand) {
            document = assertIs<EditResult.Applied>(editor.apply(document, command)).document
        }

        val print = registry.newBlock(CoreBlocks.Print.kind, BlockId("print"))
        edit(EditCommand.Insert(print, Place.Sequence(document.program.id, ProgramBlock.BODY, 0)))
        edit(EditCommand.Insert(registry.newBlock(Greeting.kind, BlockId("hello")), Place.Input(print.id, "value")))

        val analysis = Analyzer(registry).analyze(document)
        val kotlin = KotlinGenerator.generate(analysis.program)

        assertTrue(analysis.canBuild)
        assertEquals("fun main() {\n    println(\"Hello, friend!\")\n}\n", kotlin.code)
    }
}
