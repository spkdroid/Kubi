package kubi.framework

/** Whether a block may go somewhere, and if not, why. */
sealed interface PlacementResult {
    data object Allowed : PlacementResult

    data class Rejected(val message: String, val detail: String) : PlacementResult
}

/**
 * The rules for where blocks may go. The same check serves drag feedback, the
 * palette and editor commands, so they cannot disagree.
 */
class PlacementRules(private val registry: BlockRegistry) {

    /** Checks putting [block] at [place]. [block] may be new or already in [document]. */
    fun check(document: KubiDocument, block: Block, place: Place): PlacementResult {
        if (block.id == document.program.id || block.kind == ProgramBlock.kind) {
            return reject(
                "The Program block is where everything starts, so it can't go inside another block.",
                "The entry block cannot be placed or moved.",
            )
        }
        val parent = document.find(place.parent)
            ?: return reject("That spot isn't there any more.", "No block with ID '${place.parent}'.")
        val existing = document.find(block.id)
        if (existing != null && existing.find(place.parent) != null) {
            return reject("A block can't go inside itself.", "The destination is inside the moved block.")
        }
        val parentDefinition = registry.find(parent.kind)
            ?: return reject(
                "Kubi doesn't know this block, so nothing can be added to it.",
                "No registered definition for '${parent.kind}'.",
            )
        val definition = registry.find(block.kind)
        val context = BlockContext(document, registry)

        val result = when (place) {
            is Place.Input -> checkInput(parent, parentDefinition, block, definition, place, context)
            is Place.Sequence -> checkSequence(document, parent, parentDefinition, block, definition, existing, place, context)
        }
        if (result is PlacementResult.Rejected) return result
        parentDefinition.checkChildPlacement(parent, block, place, context)?.let { return it }
        return definition?.checkPlacement(block, place, context) ?: PlacementResult.Allowed
    }

    private fun checkInput(
        parent: Block,
        parentDefinition: BlockDefinition,
        block: Block,
        definition: BlockDefinition?,
        place: Place.Input,
        context: BlockContext,
    ): PlacementResult {
        val input = parentDefinition.inputsIn(parent, context).firstOrNull { it.name == place.name }
            ?: return reject("There is no slot there.", "'${parent.kind}' has no input '${place.name}'.")
        if (definition == null) {
            return reject(
                "Kubi can't tell what this block produces, so it can't be moved there.",
                "No registered definition for '${block.kind}'.",
            )
        }
        if (definition !is ValueBlock) {
            return reject(
                "${definition.label} is an action. This spot needs a value, such as a number.",
                "Input '${place.name}' needs an expression; '${block.kind}' is a statement.",
            )
        }
        val output = definition.outputTypeIn(block, context)
        if (output !in input.accepts) {
            return reject(
                "${parentDefinition.label} needs ${input.accepts.joinToString(" or ") { it.friendlyName }} " +
                    "here, but ${definition.label} gives ${output.friendlyName}.",
                "Input '${place.name}' accepts ${input.accepts.joinToString { it.kotlinName }}; " +
                    "got ${output.kotlinName}.",
            )
        }
        return PlacementResult.Allowed
    }

    private fun checkSequence(
        document: KubiDocument,
        parent: Block,
        parentDefinition: BlockDefinition,
        block: Block,
        definition: BlockDefinition?,
        existing: Block?,
        place: Place.Sequence,
        context: BlockContext,
    ): PlacementResult {
        val blocks = parent.regions[place.region].orEmpty()
        val region = parentDefinition.regions.firstOrNull { it.name == place.region }
            ?: return reject("There is no space for blocks there.", "'${parent.kind}' has no region '${place.region}'.")
        if (place.index !in 0..blocks.size) {
            return reject("That spot isn't there any more.", "Index ${place.index} is outside 0..${blocks.size}.")
        }
        // A block from a missing library may still be reordered in statement sequences.
        val isUnknownStatement =
            definition == null && existing != null &&
                document.placeOf(block.id) is Place.Sequence &&
                region.accepts == RegionContent.STATEMENTS
        if (isUnknownStatement) return PlacementResult.Allowed
        if (definition == null) {
            return reject(
                "Kubi doesn't know this block, so it can't be placed there.",
                "No registered definition for '${block.kind}'.",
            )
        }
        val fits = when (region.accepts) {
            RegionContent.STATEMENTS -> definition is StatementBlock ||
                (definition is ValueBlock && definition.outputTypeIn(block, context) == kubi.language.KubiType.UNIT)
            RegionContent.FUNCTIONS -> definition is FunctionBlock
            RegionContent.PARAMETERS -> definition is ParameterBlock
        }
        if (fits) return PlacementResult.Allowed
        return when {
            definition is ValueBlock -> reject(
                "${definition.label} is a value. It goes into a slot of an action, such as Print.",
                "A ${region.accepts} sequence needs a block, not an expression; '${block.kind}' is a value.",
            )
            region.accepts == RegionContent.FUNCTIONS -> reject(
                "Functions go in the Program's functions section.",
                "Only function definitions can go in '${place.region}'.",
            )
            region.accepts == RegionContent.PARAMETERS -> reject(
                "Only parameters go in a function's parameter list.",
                "Only parameters can go in '${place.region}'.",
            )
            definition is FunctionBlock -> reject(
                "Functions go in the Program's functions section.",
                "Function '${block.kind}' cannot go in a statement sequence.",
            )
            definition is ParameterBlock -> reject(
                "Parameters go inside a function's parameter list.",
                "Parameter '${block.kind}' cannot go in a statement sequence.",
            )
            else -> reject(
                "${definition.label} can't go here.",
                "'${block.kind}' does not fit ${region.accepts} at '${place.region}'.",
            )
        }
    }

    private fun reject(message: String, detail: String) = PlacementResult.Rejected(message, detail)
}
