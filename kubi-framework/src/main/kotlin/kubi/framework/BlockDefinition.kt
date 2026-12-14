package kubi.framework

import kubi.language.Diagnostic
import kubi.language.Expression
import kubi.language.FunctionDeclaration
import kubi.language.KubiType
import kubi.language.Parameter
import kubi.language.Statement
import kubi.language.SymbolTable

/** A palette group. [symbol] identifies it without relying on color. */
data class BlockCategory(val id: String, val label: String, val symbol: String) {
    companion object {
        val PROGRAM = BlockCategory("program", "Program", "▶")
        val VALUES = BlockCategory("values", "Values", "◆")
        val MATH = BlockCategory("math", "Math", "±")
        val TEXT = BlockCategory("text", "Text", "✎")
        val LOGIC = BlockCategory("logic", "Logic", "?")
        val VARIABLES = BlockCategory("variables", "Variables", "▤")
        val LOOPS = BlockCategory("loops", "Loops", "↻")
        val FUNCTIONS = BlockCategory("functions", "Functions", "ƒ")
        val CANVAS = BlockCategory("canvas", "Canvas", "▣")
    }
}

/** How a property is edited. */
enum class PropertyKind { WHOLE_NUMBER, DECIMAL_NUMBER, TEXT, CHOICE, VARIABLE, FUNCTION, BLOCK_REFERENCE }

/** One option for a choice property. */
data class PropertyChoice(val value: String, val label: String)

/** An editable value stored in [Block.properties]. */
data class PropertySpec(
    val name: String,
    val label: String,
    val kind: PropertyKind,
    val defaultValue: String = "",
    val choices: List<PropertyChoice> = emptyList(),
)

/** A required, typed value slot. */
data class InputSpec(
    val name: String,
    val label: String,
    val accepts: Set<KubiType>,
    val missingMessage: String,
)

/** What a nested statement region holds. */
enum class RegionContent { STATEMENTS, FUNCTIONS, PARAMETERS }

/** A nested block sequence. */
data class RegionSpec(
    val name: String,
    val label: String,
    val accepts: RegionContent = RegionContent.STATEMENTS,
)

/** Read-only view of the document and registry, used for contextual blocks. */
data class BlockContext(
    val document: KubiDocument,
    val registry: BlockRegistry,
    val symbols: SymbolTable = SymbolTable.build(Analyzer(registry).analyze(document).program),
) {
    val variableTypes: Map<BlockId, KubiType> by lazy {
        buildMap {
            for (block in document.program.walk()) {
                val definition = registry.find(block.kind)
                if (definition is TypedSymbolBlock) put(block.id, definition.declaredType(block))
            }
        }
    }

    val functionReturnTypes: Map<BlockId, KubiType> by lazy {
        buildMap {
            for (block in document.program.walk()) {
                val definition = registry.find(block.kind)
                if (definition is FunctionBlock) put(block.id, definition.returnTypeOf(block))
            }
        }
    }

    fun find(id: BlockId): Block? = document.find(id)

    fun definitionOf(block: Block?): BlockDefinition? = block?.let { registry.find(it.kind) }

    /** The type a value block produces in this document, or null for non-values. */
    fun outputTypeOf(block: Block?): KubiType? {
        val definition = definitionOf(block) as? ValueBlock ?: return null
        return definition.outputTypeIn(block!!, this)
    }

    fun enclosingFunction(blockId: BlockId): Block? =
        document.ancestorsOf(blockId).firstOrNull { id ->
            document.find(id)?.let { block -> registry.find(block.kind) is FunctionBlock } == true
        }?.let { document.find(it) }
}

/**
 * Describes one kind of block. Implement [ValueBlock], [StatementBlock],
 * [FunctionBlock] or [ParameterBlock] to add blocks of your own.
 */
sealed interface BlockDefinition {
    /** Stable identifier of the form `libraryId:blockName`. */
    val kind: String
    val version: Int get() = 1
    val label: String
    val category: BlockCategory
    val help: String
    val properties: List<PropertySpec> get() = emptyList()
    val inputs: List<InputSpec> get() = emptyList()
    val regions: List<RegionSpec> get() = emptyList()

    /** Effective inputs of [block]; may depend on its properties or referenced function. */
    fun inputsIn(block: Block, context: BlockContext): List<InputSpec> = inputs

    /** Options for [property], or null when it is edited as free text. */
    fun choicesFor(block: Block, property: PropertySpec, context: BlockContext): List<PropertyChoice>? =
        property.choices.takeIf { it.isNotEmpty() }

    /** Extra placement rule for this block itself. Non-null rejects the placement. */
    fun checkPlacement(block: Block, place: Place, context: BlockContext): PlacementResult? = null

    /** Extra placement rule applied by a parent to a [child] placed inside it. */
    fun checkChildPlacement(parent: Block, child: Block, place: Place, context: BlockContext): PlacementResult? = null

    /** Checks property values and anything else specific to this block. */
    fun validate(block: Block): List<Diagnostic> = emptyList()
}

/** A block that produces a value and fits into a slot. */
interface ValueBlock : BlockDefinition {
    val outputType: KubiType

    /** False for a block whose value says it all, such as a number. The editor then shows only its symbol. */
    val showsLabel: Boolean get() = true

    /** The produced type for this instance, for blocks whose type depends on their inputs. */
    fun outputTypeIn(block: Block, context: BlockContext): KubiType = outputType

    fun toExpression(block: Block, context: TranslationContext): Expression
}

/** A block that performs an action and sits in a statement sequence. */
interface StatementBlock : BlockDefinition {
    fun toStatement(block: Block, context: TranslationContext): Statement
}

/** A block that introduces a named value (a variable declaration or parameter). */
interface TypedSymbolBlock : BlockDefinition {
    fun declaredType(block: Block): KubiType
}

/** A function declaration, which sits in a [RegionContent.FUNCTIONS] region. */
interface FunctionBlock : BlockDefinition {
    fun returnTypeOf(block: Block): KubiType

    fun toFunction(block: Block, context: TranslationContext): FunctionDeclaration
}

/** A function parameter, which sits in a [RegionContent.PARAMETERS] region. */
interface ParameterBlock : TypedSymbolBlock {
    fun toParameter(block: Block, context: TranslationContext): Parameter
}

/** Translates the parts of a block while its definition builds a language node. */
interface TranslationContext {
    val blockContext: BlockContext

    /** The value in [input]. An empty slot is reported and returned as a hole. */
    fun expression(block: Block, input: String): Expression

    /** The value in [input], or null when the slot is empty. */
    fun optionalExpression(block: Block, input: String): Expression?

    /** The statements in [region], in order. */
    fun statements(block: Block, region: String): List<Statement>

    /** The function declarations in [region], in order. */
    fun functions(block: Block, region: String): List<FunctionDeclaration>

    /** The parameters in [region], in order. */
    fun parameters(block: Block, region: String): List<Parameter>
}

/** The root of every program. There is exactly one, and only the framework defines it. */
data object ProgramBlock : BlockDefinition {
    const val BODY = "body"
    const val FUNCTIONS = "functions"

    override val kind = "kubi.core:program"
    override val label = "Program"
    override val category = BlockCategory.PROGRAM
    override val help = "Everything starts here. Actions run one after another, from top to bottom."
    override val regions = listOf(
        RegionSpec(BODY, "do"),
        RegionSpec(FUNCTIONS, "functions", RegionContent.FUNCTIONS),
    )
}
