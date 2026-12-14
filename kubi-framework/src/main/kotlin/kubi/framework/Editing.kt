package kubi.framework

/** One meaningful user action on a document. */
sealed interface EditCommand {
    data class Insert(val block: Block, val place: Place) : EditCommand

    /** [place] is described in terms of the document before the move. */
    data class Move(val blockId: BlockId, val place: Place) : EditCommand

    /** Removes a block and whatever is inside it. Nothing else is removed. */
    data class Delete(val blockId: BlockId) : EditCommand

    data class SetProperty(val blockId: BlockId, val name: String, val value: String) : EditCommand

    data class SetComment(val blockId: BlockId, val comment: String) : EditCommand

    data class Rename(val name: String) : EditCommand

    /** Several edits applied atomically as one undo step; if any is rejected, none are applied. */
    data class Batch(val commands: List<EditCommand>) : EditCommand

    /** Reorders one sequence to [orderedIds], which must be a permutation of its current block IDs. */
    data class Reorder(val parent: BlockId, val region: String, val orderedIds: List<BlockId>) : EditCommand
}

sealed interface EditResult {
    /** @property notice tells the user about anything that was removed along the way. */
    data class Applied(val document: KubiDocument, val notice: String? = null) : EditResult

    data class Rejected(val message: String, val detail: String) : EditResult
}

/** Applies commands to documents. It never changes a document in place. */
class DocumentEditor(private val registry: BlockRegistry) {

    private val rules = PlacementRules(registry)

    fun apply(document: KubiDocument, command: EditCommand): EditResult = when (command) {
        is EditCommand.Insert -> insert(document, command)
        is EditCommand.Move -> move(document, command)
        is EditCommand.Delete -> delete(document, command)
        is EditCommand.SetProperty -> update(document, command.blockId) {
            it.copy(properties = it.properties + (command.name to command.value))
        }
        is EditCommand.SetComment -> update(document, command.blockId) { it.copy(comment = command.comment) }
        is EditCommand.Rename -> EditResult.Applied(document.copy(name = command.name))
        is EditCommand.Batch -> batch(document, command.commands)
        is EditCommand.Reorder -> reorder(document, command)
    }

    private fun reorder(document: KubiDocument, command: EditCommand.Reorder): EditResult {
        val parent = document.find(command.parent) ?: return gone(command.parent)
        val current = parent.regions[command.region].orEmpty()
        if (current.map { it.id } == command.orderedIds) return EditResult.Applied(document)
        if (current.size != command.orderedIds.size || current.map { it.id }.toSet() != command.orderedIds.toSet()) {
            return EditResult.Rejected("That order doesn't match the blocks there.", "orderedIds is not a permutation.")
        }
        val byId = current.associateBy { it.id }
        val reordered = command.orderedIds.map { byId.getValue(it) }
        return EditResult.Applied(
            document.copy(program = document.program.transform(command.parent) {
                it.copy(regions = it.regions + (command.region to reordered))
            }),
        )
    }

    private fun batch(document: KubiDocument, commands: List<EditCommand>): EditResult {
        var current = document
        var notice: String? = null
        for (command in commands) {
            when (val result = apply(current, command)) {
                is EditResult.Applied -> {
                    current = result.document
                    if (result.notice != null) notice = result.notice
                }
                is EditResult.Rejected -> return result
            }
        }
        return EditResult.Applied(current, notice)
    }

    private fun insert(document: KubiDocument, command: EditCommand.Insert): EditResult {
        if (command.block.walk().any { document.find(it.id) != null }) {
            return EditResult.Rejected("That block is already in the program.", "Duplicate block ID.")
        }
        val block = bindBlockReferences(document, command.block)
        val check = rules.check(document, block, command.place)
        if (check is PlacementResult.Rejected) return EditResult.Rejected(check.message, check.detail)
        return place(document, block, command.place)
    }

    private fun bindBlockReferences(document: KubiDocument, block: Block): Block {
        val definition = registry.find(block.kind) ?: return block
        val context = BlockContext(document, registry)
        var updated = block
        for (property in definition.properties) {
            if (property.kind != PropertyKind.BLOCK_REFERENCE) continue
            if (updated.properties[property.name].orEmpty().isNotEmpty()) continue
            val first = definition.choicesFor(updated, property, context)?.firstOrNull() ?: continue
            updated = updated.copy(properties = updated.properties + (property.name to first.value))
        }
        return updated
    }

    private fun move(document: KubiDocument, command: EditCommand.Move): EditResult {
        val block = document.find(command.blockId) ?: return gone(command.blockId)
        val check = rules.check(document, block, command.place)
        if (check is PlacementResult.Rejected) return EditResult.Rejected(check.message, check.detail)
        val from = document.placeOf(block.id) ?: return gone(command.blockId)

        var to = command.place
        if (from == to) return EditResult.Applied(document)
        // Taking a block out of a sequence shifts the positions after it.
        if (from is Place.Sequence && to is Place.Sequence &&
            from.parent == to.parent && from.region == to.region && to.index > from.index
        ) {
            to = to.copy(index = to.index - 1)
        }
        val without = document.copy(program = document.program.without(block.id))
        return place(without, block, to)
    }

    private fun place(document: KubiDocument, block: Block, place: Place): EditResult {
        var notice: String? = null
        val program = document.program.transform(place.parent) { parent ->
            when (place) {
                is Place.Input -> {
                    parent.inputs[place.name]?.let {
                        notice = "Replaced ${describe(it)}. Press Undo to bring it back."
                    }
                    parent.copy(inputs = parent.inputs + (place.name to block))
                }
                is Place.Sequence -> {
                    val blocks = parent.regions[place.region].orEmpty().toMutableList()
                    blocks.add(place.index.coerceIn(0, blocks.size), block)
                    parent.copy(regions = parent.regions + (place.region to blocks))
                }
            }
        }
        return EditResult.Applied(registry.withRequiredLibraries(document.copy(program = program)), notice)
    }

    private fun delete(document: KubiDocument, command: EditCommand.Delete): EditResult {
        if (command.blockId == document.program.id) {
            return EditResult.Rejected(
                "The Program block is where everything starts, so it stays.",
                "The entry block cannot be deleted.",
            )
        }
        val block = document.find(command.blockId) ?: return gone(command.blockId)
        val inside = block.walk().count() - 1
        val brokenUses = block.walk()
            .flatMap { document.referencesTo(it.id, registry, excludeRoot = block.id).asSequence() }
            .map { it.id }
            .distinct()
            .count()
        val notice = when {
            brokenUses > 0 -> {
                val subject = if (brokenUses == 1) "1 block still refers" else "$brokenUses blocks still refer"
                "Removed ${describe(block)}. $subject to it and now needs attention. Press Undo to bring it back."
            }
            inside > 0 -> "Removed ${describe(block)}. Press Undo to bring it back."
            else -> null
        }
        val remaining = document.copy(program = document.program.without(block.id))
        return EditResult.Applied(registry.withRequiredLibraries(remaining), notice)
    }

    private fun describe(block: Block): String {
        val label = registry.find(block.kind)?.label ?: "an unknown block"
        return when (val inside = block.walk().count() - 1) {
            0 -> label
            1 -> "$label and the 1 block inside it"
            else -> "$label and the $inside blocks inside it"
        }
    }

    private fun update(document: KubiDocument, id: BlockId, change: (Block) -> Block): EditResult {
        if (document.find(id) == null) return gone(id)
        return EditResult.Applied(document.copy(program = document.program.transform(id, change)))
    }

    private fun gone(id: BlockId) =
        EditResult.Rejected("That block isn't there any more.", "No block with ID '$id'.")
}

/** This tree with the block [id] replaced by [change] of it. Unchanged branches are shared. */
private fun Block.transform(id: BlockId, change: (Block) -> Block): Block {
    if (this.id == id) return change(this)
    return copy(
        inputs = inputs.mapValues { it.value.transform(id, change) },
        regions = regions.mapValues { region -> region.value.map { it.transform(id, change) } },
    )
}

/** This tree with the block [id] taken out, leaving an empty slot or closing the gap. */
private fun Block.without(id: BlockId): Block = copy(
    inputs = inputs.filterValues { it.id != id }.mapValues { it.value.without(id) },
    regions = regions.mapValues { region -> region.value.filter { it.id != id }.map { it.without(id) } },
)

/**
 * The document being edited, with undo and redo.
 *
 * History keeps whole document values, which is cheap because unchanged blocks
 * are shared between them. Consecutive edits of one text field become a single
 * step.
 */
class EditorSession(
    initial: KubiDocument,
    registry: BlockRegistry,
    private val historyLimit: Int = 500,
) {
    private val editor = DocumentEditor(registry)
    private val undoStack = ArrayDeque<KubiDocument>()
    private val redoStack = ArrayDeque<KubiDocument>()
    private var mergeKey: Any? = null

    var document: KubiDocument = initial
        private set

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun execute(command: EditCommand): EditResult {
        val result = editor.apply(document, command)
        if (result !is EditResult.Applied || result.document == document) return result

        val key: Any? = when (command) {
            is EditCommand.SetProperty -> listOf("property", command.blockId, command.name)
            is EditCommand.SetComment -> listOf("comment", command.blockId)
            is EditCommand.Rename -> "rename"
            else -> null
        }
        if (key == null || key != mergeKey || undoStack.isEmpty()) {
            undoStack.addLast(document)
            if (undoStack.size > historyLimit) undoStack.removeFirst()
        }
        mergeKey = key
        redoStack.clear()
        document = result.document
        return result
    }

    /** Makes the next edit a separate undo step, for example after the user leaves a field. */
    fun endMerge() {
        mergeKey = null
    }

    fun undo(): Boolean {
        val previous = undoStack.removeLastOrNull() ?: return false
        redoStack.addLast(document)
        document = previous
        mergeKey = null
        return true
    }

    fun redo(): Boolean {
        val next = redoStack.removeLastOrNull() ?: return false
        undoStack.addLast(document)
        document = next
        mergeKey = null
        return true
    }
}
