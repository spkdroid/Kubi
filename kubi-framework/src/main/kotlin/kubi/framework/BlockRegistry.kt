package kubi.framework

/** A named, versioned set of blocks registered by application code. */
data class BlockLibrary(
    val id: String,
    val version: Int,
    val name: String,
    val blocks: List<BlockDefinition>,
)

/** All the block kinds an application knows about. */
class BlockRegistry(val libraries: List<BlockLibrary>) {

    constructor(vararg libraries: BlockLibrary) : this(libraries.toList())

    private val definitionsByKind: Map<String, BlockDefinition>

    init {
        val byKind = LinkedHashMap<String, BlockDefinition>()
        for (library in libraries) {
            for (definition in library.blocks) {
                require(definition.kind.startsWith("${library.id}:")) {
                    "Block kind '${definition.kind}' must start with '${library.id}:'"
                }
                require(byKind.put(definition.kind, definition) == null) {
                    "Block kind '${definition.kind}' is registered twice"
                }
            }
        }
        definitionsByKind = byKind
    }

    val definitions: Collection<BlockDefinition> get() = definitionsByKind.values

    /** Null when no registered library provides [kind]. */
    fun find(kind: String): BlockDefinition? = definitionsByKind[kind]

    /** A new block of [kind] with default property values and empty slots. */
    fun newBlock(kind: String, id: BlockId): Block {
        val definition = requireNotNull(find(kind)) { "Unknown block kind '$kind'" }
        return Block(
            id = id,
            kind = kind,
            version = definition.version,
            properties = definition.properties.associate { it.name to it.defaultValue },
            regions = definition.regions.associate { it.name to emptyList() },
        )
    }

    /** A new, empty program. */
    fun newDocument(projectId: String, name: String, programId: BlockId): KubiDocument {
        val program = newBlock(ProgramBlock.kind, programId)
        return withRequiredLibraries(KubiDocument(projectId, name, program))
    }

    /**
     * [document] with its library list matching the blocks it uses. Versions of
     * libraries that are not installed are kept as recorded.
     */
    fun withRequiredLibraries(document: KubiDocument): KubiDocument {
        val installed = libraries.associateBy { it.id }
        val required = document.program.walk()
            .map { it.libraryId }
            .distinct()
            .sorted()
            .mapNotNull { id ->
                val version = installed[id]?.version ?: document.libraries[id]
                version?.let { id to it }
            }
            .toMap()
        return document.copy(libraries = required)
    }
}
