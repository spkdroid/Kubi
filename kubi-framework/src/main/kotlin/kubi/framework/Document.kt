package kubi.framework

import kubi.language.SourceId

/** A block's identity. It stays the same when the block is moved, edited, saved and reopened. */
typealias BlockId = SourceId

/**
 * One block in a visual document.
 *
 * A block is plain data: what it means comes from the [BlockDefinition] registered
 * for its [kind]. That is why a block from a missing library survives untouched.
 *
 * @property inputs filled value slots by name. An absent name is an empty slot.
 * @property regions nested statement sequences by name.
 * @property comment a note for the reader. It never affects execution.
 */
data class Block(
    val id: BlockId,
    val kind: String,
    val version: Int = 1,
    val properties: Map<String, String> = emptyMap(),
    val inputs: Map<String, Block> = emptyMap(),
    val regions: Map<String, List<Block>> = emptyMap(),
    val comment: String = "",
) {
    val libraryId: String get() = kind.substringBefore(':')

    fun children(): List<Block> = inputs.values + regions.values.flatten()

    /** This block and everything inside it, parents before children. */
    fun walk(): Sequence<Block> = sequence {
        yield(this@Block)
        children().forEach { yieldAll(it.walk()) }
    }

    fun find(id: BlockId): Block? = walk().firstOrNull { it.id == id }
}

/** A position a block can occupy. */
sealed interface Place {
    val parent: BlockId

    /** A value slot. */
    data class Input(override val parent: BlockId, val name: String) : Place

    /** A position in a statement sequence; [index] is where the block would be inserted. */
    data class Sequence(override val parent: BlockId, val region: String, val index: Int) : Place
}

/**
 * The visual document: the block tree plus project identity.
 *
 * @property libraries versions of the block libraries the document was saved with,
 *   kept so that a missing library can be named.
 */
data class KubiDocument(
    val projectId: String,
    val name: String,
    val program: Block,
    val libraries: Map<String, Int> = emptyMap(),
) {
    fun find(id: BlockId): Block? = program.find(id)

    /** Where the block with [id] currently sits. Null for the program block and for unknown IDs. */
    fun placeOf(id: BlockId): Place? {
        for (parent in program.walk()) {
            parent.inputs.entries.firstOrNull { it.value.id == id }
                ?.let { return Place.Input(parent.id, it.key) }
            for ((region, blocks) in parent.regions) {
                val index = blocks.indexOfFirst { it.id == id }
                if (index >= 0) return Place.Sequence(parent.id, region, index)
            }
        }
        return null
    }

    /** IDs of the blocks that contain [id], outermost first. */
    fun ancestorsOf(id: BlockId): List<BlockId> {
        val result = mutableListOf<BlockId>()
        var place = placeOf(id)
        while (place != null) {
            result.add(0, place.parent)
            place = placeOf(place.parent)
        }
        return result
    }
}

/** Presentation that is saved with a project but has no effect on the program. */
data class ViewState(
    val collapsed: Set<BlockId> = emptySet(),
    val showKotlin: Boolean = true,
    val showPalette: Boolean = true,
    val showInspector: Boolean = true,
    val showConsole: Boolean = true,
)
