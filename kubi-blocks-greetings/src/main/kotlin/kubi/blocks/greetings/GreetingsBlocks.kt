package kubi.blocks.greetings

import kubi.framework.Block
import kubi.framework.BlockCategory
import kubi.framework.BlockLibrary
import kubi.framework.PropertyKind
import kubi.framework.PropertySpec
import kubi.framework.TranslationContext
import kubi.framework.ValueBlock
import kubi.language.Expression
import kubi.language.KubiType
import kubi.language.StringLiteral

/** A small example block library that lives outside Kubi's core modules. */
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

object Farewell : ValueBlock {
    override val kind = "example.greetings:farewell"
    override val label = "Farewell"
    override val category = BlockCategory.TEXT
    override val help = "Says goodbye to someone."
    override val outputType = KubiType.STRING
    override val properties = listOf(PropertySpec("name", "Name", PropertyKind.TEXT, "friend"))

    override fun toExpression(block: Block, context: TranslationContext): Expression =
        StringLiteral("Goodbye, ${block.properties["name"].orEmpty()}!", block.id)
}

object GreetingsLibrary {
    val library = BlockLibrary(
        id = "example.greetings",
        version = 1,
        name = "Greetings",
        blocks = listOf(Greeting, Farewell),
    )
}
