package kubi.project

import kubi.framework.BlockId
import kubi.framework.BlockRegistry
import kubi.framework.CoreBlocks
import kubi.framework.ProgramBlock
import kubi.framework.ViewState
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AutosaveStoreTest {
    private val directory = createTempDirectory("kubi autosave test ")
    private val store = AutosaveStore(directory.resolve("autosaves"))

    @AfterTest
    fun cleanUp() {
        directory.toFile().deleteRecursively()
    }

    @Test
    fun `an autosaved project can be listed, recovered and cleared`() {
        val registry = BlockRegistry(CoreBlocks.library)
        val document = registry.newDocument("proj-1", "Unsaved game", BlockId("program"))
        val project = KubiProject(document, ViewState(showKotlin = false))
        val original = directory.resolve("game.kubi")

        store.save(project, original)

        val entries = store.list()
        assertEquals(1, entries.size)
        assertEquals("proj-1", entries.single().projectId)
        assertEquals("Unsaved game", entries.single().name)
        assertEquals(original, entries.single().originalPath)
        assertEquals(project, store.load(entries.single()))

        store.save(project.copy(document = document.copy(name = "Renamed")), original)
        assertEquals(1, store.list().size)
        assertEquals("Renamed", store.list().single().name)

        store.clear("proj-1")
        assertTrue(store.list().isEmpty())
    }
}
