@file:OptIn(ExperimentalTestApi::class)

package kubi.ide

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import kubi.blocks.canvas.CanvasBlocks
import kubi.blocks.greetings.GreetingsLibrary
import kubi.framework.BlockId
import kubi.framework.BlockRegistry
import kubi.framework.CoreBlocks
import kubi.framework.ProgramBlock
import kubi.ide.ui.App
import kubi.ide.ui.KubiTheme
import kubi.tooling.BuildService
import kubi.tooling.RunController
import kubi.tooling.Toolchain
import java.io.File
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IdeCanvasAndMultiSelectTest {
    private val directory = createTempDirectory("kubi ide canvas test ")
    private val runner = RunController(BuildService(Toolchain.current()))
    private val registry = BlockRegistry(CoreBlocks.library, GreetingsLibrary.library, CanvasBlocks.library)

    private val chooser = object : FileChooser {
        override fun chooseProjectToOpen(): Path? = null
        override fun chooseProjectToSave(suggestedName: String): Path? = directory.resolve("canvas.kubi")
        override fun chooseExportFolder(): Path = directory.resolve("exports")
    }

    private val state = IdeState(runner, chooser, registry = registry)

    @AfterTest
    fun cleanUp() {
        runner.close()
        directory.toFile().deleteRecursively()
    }

    private fun window(test: ComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest(width = 1360, height = 860) {
            setContent {
                KubiTheme { Box(Modifier.onKeyEvent { handleShortcut(state, it) }) { App(state) } }
            }
            test()
        }

    private fun ComposeUiTest.click(tag: String) {
        val node = onNodeWithTag(tag, useUnmergedTree = true)
        val viewport = onNodeWithTag("canvas", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        if (!viewport.contains(node.fetchSemanticsNode().boundsInRoot.center)) {
            runCatching { node.performScrollTo() }
            waitForIdle()
        }
        node.performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.screenshot(name: String) {
        val folder = System.getProperty("kubi.screenshotDir") ?: return
        val file = File(folder, "$name.png").apply { parentFile.mkdirs() }
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", file)
    }

    @Test
    fun `ctrl click toggles selection and bulk move paste and delete are single undo steps`() = window {
        state.open(Path.of("../examples/score.kubi"))
        waitForIdle()
        fun bodyIds() = state.document.program.regions.getValue(ProgramBlock.BODY).map { it.id.value }

        // Verify modifier tracking, then Ctrl+Click adds to the selection.
        kubi.ide.ui.trackModifierKey(state, Key.CtrlLeft, true)
        assertTrue(state.ctrlPressed)
        kubi.ide.ui.trackModifierKey(state, Key.CtrlLeft, false)
        assertFalse(state.ctrlPressed)

        onNodeWithTag("block:declare-score", useUnmergedTree = true).performMouseInput {
            moveTo(Offset(24f, 16f))
            press()
            release()
        }
        waitForIdle()
        state.ctrlPressed = true
        onNodeWithTag("block:repeat-five", useUnmergedTree = true).performMouseInput {
            moveTo(Offset(24f, 16f))
            press()
            release()
        }
        state.ctrlPressed = false
        waitForIdle()

        assertEquals(setOf("declare-score", "repeat-five"), state.selectedBlocks.map { it.value }.toSet())
        assertEquals(2, state.selectedBlocks.size)

        click("move-down")
        assertEquals(listOf("check-score", "declare-score", "repeat-five"), bodyIds())
        click("undo")
        assertEquals(listOf("declare-score", "repeat-five", "check-score"), bodyIds())

        state.select(BlockId("declare-score"))
        state.select(BlockId("check-score"), range = true)
        assertEquals(3, state.selectedBlocks.size)
        click("delete")
        assertEquals(0, bodyIds().size)
        click("undo")
        assertEquals(3, bodyIds().size)

        // Copying the loop and branch (which use the outer score) into the same scope is valid.
        state.select(BlockId("repeat-five"))
        state.select(BlockId("check-score"), range = true)
        click("copy")
        assertEquals(2, state.clipboard.size)

        click("insert:program:body:3")
        click("toolbar-paste")
        assertEquals(5, bodyIds().size)
        assertTrue(state.analysis.canBuild, state.analysis.diagnostics.toString())
    }

    @Test
    fun `bouncing ball example previews canvas Kotlin and reports a missing canvas`() = window {
        state.open(Path.of("../examples/bouncing-ball.kubi"))
        waitForIdle()

        onNodeWithTag("kotlin").assertTextContains("val canvas = Canvas(400, 400, \"Bounce\")", substring = true)
        onNodeWithTag("kotlin").assertTextContains("canvas.animate(30)", substring = true)
        onNodeWithTag("kotlin").assertTextContains("namedColor(\"blue\")", substring = true)
        assertTrue(state.analysis.canBuild, state.analysis.diagnostics.toString())
        screenshot("15-canvas-blocks")

        click("block:open")
        click("delete")
        assertFalse(state.analysis.canBuild)

        click("run")
        onNodeWithTag("notice").assertTextContains("Fix these before running.", substring = true)
        assertTrue(state.problemsFor(BlockId("animate")).isNotEmpty() || state.problemsFor(BlockId("clear")).isNotEmpty())
        screenshot("16-canvas-missing")
    }
}
