package kubi.project

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kubi.framework.Analyzer
import kubi.framework.Block
import kubi.framework.BlockId
import kubi.framework.BlockRegistry
import kubi.framework.CoreBlocks
import kubi.framework.ProgramBlock
import kubi.framework.ViewState
import kubi.language.DiagnosticCodes
import java.nio.file.Files
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ProjectFilesTest {
    private val registry = BlockRegistry(CoreBlocks.library)
    private val directory = createTempDirectory("kubi project test ")
    private val codec = ProjectCodec()

    @AfterTest
    fun cleanUp() {
        directory.toFile().deleteRecursively()
    }

    private fun sample(): KubiProject {
        val number = registry.newBlock(CoreBlocks.Number.kind, BlockId("n"))
            .copy(properties = mapOf("value" to "10"), comment = "ten \"quoted\" ✎")
        val print = registry.newBlock(CoreBlocks.Print.kind, BlockId("p")).copy(inputs = mapOf("value" to number))
        // A block from a library that this application does not have.
        val mystery = Block(
            id = BlockId("m"),
            kind = "acme.robot:move",
            version = 4,
            properties = mapOf("speed" to "fast"),
            inputs = mapOf("distance" to registry.newBlock(CoreBlocks.Number.kind, BlockId("d"))),
            regions = mapOf("then" to listOf(registry.newBlock(CoreBlocks.Print.kind, BlockId("inner")))),
        )
        val empty = registry.newDocument("project-1", "My \"first\" program", BlockId("program"))
        val document = empty.copy(
            program = empty.program.copy(regions = mapOf(ProgramBlock.BODY to listOf(print, mystery))),
            libraries = mapOf("acme.robot" to 2, "kubi.core" to 1),
        )
        return KubiProject(
            registry.withRequiredLibraries(document),
            ViewState(collapsed = setOf(BlockId("m")), showKotlin = false, showInspector = false),
        )
    }

    @Test
    fun `a saved project reopens exactly`() {
        val path = directory.resolve("sample.kubi")
        val files = ProjectFiles()

        files.save(path, sample())

        assertEquals(sample(), files.load(path))
    }

    @Test
    fun `saving again replaces the file and leaves no temporary files`() {
        val path = directory.resolve("sample.kubi")
        val files = ProjectFiles()
        files.save(path, sample())

        val renamed = sample().let { it.copy(document = it.document.copy(name = "Renamed")) }
        files.save(path, renamed)

        assertEquals("Renamed", files.load(path).document.name)
        assertEquals(listOf("sample.kubi"), Files.list(directory).map { it.fileName.toString() }.toList())
    }

    @Test
    fun `blocks from a missing library are preserved and explained`() {
        val reopened = codec.decode(codec.encode(sample()))

        assertEquals(2, reopened.document.libraries["acme.robot"])
        assertEquals(sample().document.program, reopened.document.program)
        val diagnostic = Analyzer(registry).analyze(reopened.document).diagnostics
            .single { it.code == DiagnosticCodes.UNKNOWN_BLOCK }
        assertContains(diagnostic.message, "acme.robot")
    }

    @Test
    fun `encoding is deterministic`() {
        assertEquals(codec.encode(sample()), codec.encode(codec.decode(codec.encode(sample()))))
    }

    @Test
    fun `a newer schema version is refused`() {
        val newer = codec.encode(sample()).replace("\"schemaVersion\": 1", "\"schemaVersion\": 2")

        val failure = assertFailsWith<ProjectException> { codec.decode(newer) }

        assertContains(failure.message!!, "newer version of Kubi")
    }

    @Test
    fun `damaged files give a clear message`() {
        val good = codec.encode(sample())
        val damaged = listOf(
            "",
            "not json",
            "[]",
            good.dropLast(40),
            good.replace("\"projectId\"", "\"projectIdentifier\""),
            good.replace("\"id\": \"inner\"", "\"id\": \"p\""),
            good.replace("kubi.core:program", "kubi.core:print"),
            "{\"format\":\"kubi-project\",\"x\":" + "[".repeat(100_000),
        )

        for (text in damaged) {
            val failure = assertFailsWith<ProjectException>(text.take(60)) { codec.decode(text) }
            assertContains(failure.message!!, "damaged and can't be opened", message = text.take(60))
        }
    }

    @Test
    fun `migrations run in order before decoding`() {
        // Pretend that schema 1 called the project name "title".
        val old = codec.encode(sample()).replace("\"name\": \"My", "\"title\": \"My")
        val migrating = ProjectCodec(
            schemaVersion = 2,
            migrations = listOf(
                SchemaMigration(from = 1) { root ->
                    JsonObject(root - "title" + ("name" to (root["title"] ?: JsonPrimitive(""))))
                },
            ),
        )

        assertEquals("My \"first\" program", migrating.decode(old).document.name)
    }

    @Test
    fun `a missing file is reported without a crash`() {
        assertFailsWith<ProjectException> { ProjectFiles().load(directory.resolve("nothing.kubi")) }
    }
}
