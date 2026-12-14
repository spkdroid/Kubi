package kubi.project

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kubi.framework.Block
import kubi.framework.BlockId
import kubi.framework.KubiDocument
import kubi.framework.ProgramBlock
import kubi.framework.ViewState

/** Upgrades the JSON of a project file from schema version [from] to `from + 1`. */
class SchemaMigration(val from: Int, val migrate: (JsonObject) -> JsonObject)

/**
 * Converts projects to and from the `.kubi` text format described in
 * docs/project-format.md.
 *
 * Blocks are stored generically, so blocks from libraries that are not installed
 * survive a load and save unchanged.
 */
@OptIn(ExperimentalSerializationApi::class)
class ProjectCodec(
    private val schemaVersion: Int = SCHEMA_VERSION,
    private val migrations: List<SchemaMigration> = emptyList(),
) {
    private val json = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
        ignoreUnknownKeys = false
    }

    fun encode(project: KubiProject): String {
        val document = project.document
        val file = ProjectFile(
            format = FORMAT,
            schemaVersion = schemaVersion,
            languageVersion = LANGUAGE_VERSION,
            projectId = document.projectId,
            name = document.name,
            libraries = document.libraries.entries.sortedBy { it.key }.map { LibraryEntry(it.key, it.value) },
            program = document.program.toEntry(),
            editor = project.view.let { view ->
                EditorEntry(
                    collapsed = view.collapsed.map { it.value }.sorted(),
                    showKotlin = view.showKotlin,
                    showPalette = view.showPalette,
                    showInspector = view.showInspector,
                    showConsole = view.showConsole,
                )
            },
        )
        return json.encodeToString(ProjectFile.serializer(), file) + "\n"
    }

    fun decode(text: String): KubiProject {
        checkDepth(text)
        val root = try {
            json.parseToJsonElement(text) as? JsonObject ?: throw corrupt("The top level is not a JSON object.")
        } catch (e: SerializationException) {
            throw corrupt(e.message ?: "Invalid JSON.", e)
        }
        if ((root["format"] as? JsonPrimitive)?.content != FORMAT) {
            throw ProjectException("This file isn't a Kubi project.", "Missing \"format\": \"$FORMAT\".")
        }
        val file = try {
            json.decodeFromJsonElement(ProjectFile.serializer(), migrate(root))
        } catch (e: SerializationException) {
            throw corrupt(e.message ?: "Unexpected structure.", e)
        } catch (e: IllegalArgumentException) {
            throw corrupt(e.message ?: "Unexpected value.", e)
        }
        if (file.languageVersion > LANGUAGE_VERSION) {
            throw newer("language version ${file.languageVersion}")
        }

        val program = file.program.toBlock()
        if (program.kind != ProgramBlock.kind) throw corrupt("The top block is '${program.kind}', not a program.")
        val duplicate = program.walk().groupBy { it.id }.entries.firstOrNull { it.value.size > 1 }
        if (duplicate != null) throw corrupt("Block ID '${duplicate.key}' is used more than once.")

        return KubiProject(
            document = KubiDocument(
                projectId = file.projectId,
                name = file.name,
                program = program,
                libraries = file.libraries.associate { it.id to it.version },
            ),
            view = file.editor.let { editor ->
                ViewState(
                    collapsed = editor.collapsed.map { BlockId(it) }.toSet(),
                    showKotlin = editor.showKotlin,
                    showPalette = editor.showPalette,
                    showInspector = editor.showInspector,
                    showConsole = editor.showConsole,
                )
            },
        )
    }

    private fun migrate(root: JsonObject): JsonObject {
        var version = (root["schemaVersion"] as? JsonPrimitive)?.intOrNull
            ?: throw corrupt("\"schemaVersion\" is missing or not a whole number.")
        if (version > schemaVersion) throw newer("schema version $version")

        var current = root
        while (version < schemaVersion) {
            val migration = migrations.firstOrNull { it.from == version }
                ?: throw ProjectException(
                    "Kubi can't open this older project.",
                    "No migration from schema version $version.",
                )
            version++
            current = JsonObject(migration.migrate(current) + ("schemaVersion" to JsonPrimitive(version)))
        }
        return current
    }

    /** Refuses absurdly nested input, which would otherwise overflow the stack. */
    private fun checkDepth(text: String) {
        var depth = 0
        var inString = false
        var escaped = false
        for (char in text) {
            when {
                escaped -> escaped = false
                inString && char == '\\' -> escaped = true
                char == '"' -> inString = !inString
                inString -> Unit
                char == '{' || char == '[' -> if (++depth > MAX_DEPTH) throw corrupt("The file is nested too deeply.")
                char == '}' || char == ']' -> depth--
            }
        }
    }

    private fun corrupt(detail: String, cause: Throwable? = null) =
        ProjectException("This project file is damaged and can't be opened.", detail, cause)

    private fun newer(what: String) = ProjectException(
        "This project was made with a newer version of Kubi. Update Kubi to open it.",
        "The file uses $what, which this version does not support.",
    )

    private fun Block.toEntry(): BlockEntry = BlockEntry(
        id = id.value,
        kind = kind,
        version = version,
        comment = comment,
        properties = properties.toSortedMap(),
        inputs = inputs.toSortedMap().mapValues { it.value.toEntry() },
        regions = regions.toSortedMap().mapValues { region -> region.value.map { it.toEntry() } },
    )

    private fun BlockEntry.toBlock(): Block = Block(
        id = BlockId(id),
        kind = kind,
        version = version,
        comment = comment,
        properties = properties,
        inputs = inputs.mapValues { it.value.toBlock() },
        regions = regions.mapValues { region -> region.value.map { it.toBlock() } },
    )

    @Serializable
    private data class ProjectFile(
        val format: String,
        val schemaVersion: Int,
        val languageVersion: Int,
        val projectId: String,
        val name: String,
        val libraries: List<LibraryEntry>,
        val program: BlockEntry,
        @EncodeDefault val editor: EditorEntry = EditorEntry(),
    )

    @Serializable
    private data class LibraryEntry(val id: String, val version: Int)

    @Serializable
    private data class BlockEntry(
        val id: String,
        val kind: String,
        val version: Int,
        val comment: String = "",
        val properties: Map<String, String> = emptyMap(),
        val inputs: Map<String, BlockEntry> = emptyMap(),
        val regions: Map<String, List<BlockEntry>> = emptyMap(),
    )

    @Serializable
    private data class EditorEntry(
        @EncodeDefault val collapsed: List<String> = emptyList(),
        @EncodeDefault val showKotlin: Boolean = true,
        @EncodeDefault val showPalette: Boolean = true,
        @EncodeDefault val showInspector: Boolean = true,
        @EncodeDefault val showConsole: Boolean = true,
    )

    companion object {
        const val FORMAT = "kubi-project"
        const val SCHEMA_VERSION = 1
        const val LANGUAGE_VERSION = 1
        private const val MAX_DEPTH = 500
    }
}
