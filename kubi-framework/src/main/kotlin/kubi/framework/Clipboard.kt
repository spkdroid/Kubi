package kubi.framework

/**
 * Makes a copy of this block and everything inside it with fresh IDs.
 *
 * References to variables, parameters or functions inside the copied subtree are
 * redirected to the copies, so copying a loop or a function keeps it working.
 * References to blocks outside the subtree are kept unchanged.
 */
fun Block.duplicate(registry: BlockRegistry, newId: () -> String): Block {
    val mapping = walk().associate { it.id to BlockId(newId()) }
    return remap(mapping, registry)
}

private fun Block.remap(mapping: Map<BlockId, BlockId>, registry: BlockRegistry): Block {
    val referenceProperties = registry.find(kind)?.properties
        ?.filter {
            it.kind == PropertyKind.VARIABLE || it.kind == PropertyKind.FUNCTION || it.kind == PropertyKind.BLOCK_REFERENCE
        }
        ?.map { it.name }
        .orEmpty()
    return copy(
        id = mapping.getValue(id),
        properties = properties.mapValues { (name, value) ->
            if (name in referenceProperties) mapping[BlockId(value)]?.value ?: value else value
        },
        inputs = inputs.mapValues { it.value.remap(mapping, registry) },
        regions = regions.mapValues { region -> region.value.map { it.remap(mapping, registry) } },
    )
}

/** Blocks outside [excludeRoot] that refer to [target] as a variable, parameter or function. */
fun KubiDocument.referencesTo(target: BlockId, registry: BlockRegistry, excludeRoot: BlockId? = null): List<Block> {
    val result = mutableListOf<Block>()
    fun visit(block: Block) {
        if (block.id == excludeRoot) return
        val definition = registry.find(block.kind)
        val refers = definition?.properties.orEmpty().any { spec ->
            (spec.kind == PropertyKind.VARIABLE || spec.kind == PropertyKind.FUNCTION ||
                spec.kind == PropertyKind.BLOCK_REFERENCE) &&
                block.properties[spec.name] == target.value
        }
        if (refers) result += block
        block.children().forEach(::visit)
    }
    visit(program)
    return result
}
