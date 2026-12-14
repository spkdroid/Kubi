package kubi.framework

import kubi.language.Expression
import kubi.language.KubiType
import kubi.language.StringLiteral

/** A block library defined outside the core, as a framework user would write one. */
object TestTextBlock : ValueBlock {
    override val kind = "test.text:text"
    override val label = "Text"
    override val category = BlockCategory.TEXT
    override val help = "Some text."
    override val outputType = KubiType.STRING
    override val properties = listOf(PropertySpec("value", "Text", PropertyKind.TEXT, "hello"))

    override fun toExpression(block: Block, context: TranslationContext): Expression =
        StringLiteral(block.properties["value"].orEmpty(), block.id)
}

val testTextLibrary = BlockLibrary("test.text", 3, "Test text", listOf(TestTextBlock))

val registry = BlockRegistry(CoreBlocks.library, testTextLibrary)

fun id(value: String) = BlockId(value)

fun number(id: String, value: String = "0") =
    registry.newBlock(CoreBlocks.Number.kind, id(id)).copy(properties = mapOf("value" to value))

fun add(id: String, left: Block? = null, right: Block? = null) =
    registry.newBlock(CoreBlocks.Add.kind, id(id)).copy(
        inputs = listOfNotNull(left?.let { "left" to it }, right?.let { "right" to it }).toMap(),
    )

fun print(id: String, value: Block? = null) =
    registry.newBlock(CoreBlocks.Print.kind, id(id)).copy(
        inputs = value?.let { mapOf("value" to it) }.orEmpty(),
    )

fun document(vararg statements: Block): KubiDocument {
    val empty = registry.newDocument("project-1", "Test", id("program"))
    val program = empty.program.copy(regions = mapOf(ProgramBlock.BODY to statements.toList()))
    return registry.withRequiredLibraries(empty.copy(program = program))
}

fun body(index: Int) = Place.Sequence(id("program"), ProgramBlock.BODY, index)

fun KubiDocument.statementIds() = program.regions.getValue(ProgramBlock.BODY).map { it.id.value }
