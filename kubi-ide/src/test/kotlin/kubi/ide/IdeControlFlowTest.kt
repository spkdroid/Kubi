@file:OptIn(ExperimentalTestApi::class)

package kubi.ide

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.semantics.SemanticsActions
import kubi.blocks.greetings.GreetingsLibrary
import kubi.framework.BlockId
import kubi.framework.BlockRegistry
import kubi.framework.CoreBlocks
import kubi.framework.Place
import kubi.ide.ui.App
import kubi.ide.ui.KubiTheme
import kubi.project.AutosaveStore
import kubi.project.KubiProject
import kubi.tooling.BuildService
import kubi.tooling.RunController
import kubi.tooling.RunState
import kubi.tooling.Toolchain
import java.io.File
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val PALETTE = "palette:${CoreBlocks.LIBRARY_ID}:"

/** End-to-end checks for control flow, functions, dropdowns, clipboard and recovery. */
class IdeControlFlowTest {
    private val directory = createTempDirectory("kubi ide flow test ")
    private val runner = RunController(BuildService(Toolchain.current()))
    private val registry = BlockRegistry(CoreBlocks.library, GreetingsLibrary.library)

    private val chooser = object : FileChooser {
        var target: Path? = directory.resolve("flow.kubi")
        override fun chooseProjectToOpen() = target
        override fun chooseProjectToSave(suggestedName: String) = target
        override fun chooseExportFolder(): Path = directory.resolve("exports")
    }

    private var nextId = 0
    private val state = IdeState(registry = registry, runner = runner, chooser = chooser, newId = { "b${++nextId}" })

    @AfterTest
    fun cleanUp() {
        runner.close()
        directory.toFile().deleteRecursively()
    }

    private fun window(state: IdeState = this.state, test: ComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest(width = 1360, height = 860) {
            setContent {
                KubiTheme { Box(Modifier.onKeyEvent { handleShortcut(state, it) }) { App(state) } }
            }
            test()
        }

    private fun ComposeUiTest.click(tag: String) {
        val node = onNodeWithTag(tag, useUnmergedTree = true)
        runCatching { node.performScrollTo() }
        waitForIdle()
        node.performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.runAndWait() {
        click("run")
        waitUntil(timeoutMillis = 120_000) {
            state.refreshRun()
            !state.runState.isActive && state.runState != RunState.Idle
        }
        waitForIdle()
    }

    private fun ComposeUiTest.screenshot(name: String) {
        val folder = System.getProperty("kubi.screenshotDir") ?: return
        val file = File(folder, "$name.png").apply { parentFile.mkdirs() }
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", file)
    }

    @Test
    fun `the score example renders and runs from the real interface`() = window {
        state.open(Path.of("../examples/score.kubi"))
        waitForIdle()

        onNodeWithTag("kotlin").assertTextContains("var score = 0", substring = true)
        onNodeWithTag("kotlin").assertTextContains("if (score >= 10)", substring = true)
        screenshot("10-score-blocks")

        runAndWait()

        assertEquals(RunState.Finished(0), state.runState, state.buildOutput.text)
        assertEquals("You win!", state.programOutput.text.trim())
        onNodeWithTag("output").assertTextContains("You win!", substring = true)
        screenshot("11-score-ran")
    }

    @Test
    fun `the double function example renders and runs from the real interface`() = window {
        state.open(Path.of("../examples/double.kubi"))
        waitForIdle()

        onNodeWithTag("kotlin").assertTextContains("fun double(number: Int): Int", substring = true)
        onNodeWithTag("kotlin").assertTextContains("println(double(21))", substring = true)
        screenshot("12-double-blocks")

        runAndWait()

        assertEquals(RunState.Finished(0), state.runState, state.buildOutput.text)
        assertEquals("42", state.programOutput.text.trim())
        screenshot("13-double-ran")
    }

    @Test
    fun `a Unit function with a parameter can be assembled and run by clicking`() = window {
        // Add a function to the Program's functions section.
        click("insert:program:functions:0")
        click(PALETTE + "function")
        onNodeWithTag("field:b1:name").performTextReplacement("greet")
        onNodeWithTag("field:b1:returnType").performClick()
        waitForIdle()
        click("field:b1:returnType:Unit")

        // Add a String parameter.
        click("insert:b1:parameters:0")
        click(PALETTE + "parameter")
        onNodeWithTag("field:b2:name").performTextReplacement("who")
        click("field:b2:type")
        click("field:b2:type:STRING")

        // Body: Print Get variable (auto-bound to the parameter).
        click("insert:b1:body:0")
        click(PALETTE + "print")
        click(PALETTE + "read")

        // Main body: Call greet("Kubi").
        click("insert:program:body:0")
        click(PALETTE + "call")
        click("field:b5:function")
        click("field:b5:function:b1")
        onNodeWithTag("slot:b5:b2", useUnmergedTree = true).assertIsDisplayed()
        click("slot:b5:b2")
        click(PALETTE + "string")
        val textBlock = state.selectedBlock!!
        onNodeWithTag("field:${textBlock.value}:value").performTextReplacement("Kubi")

        onNodeWithTag("kotlin").assertTextContains("fun greet(who: String)", substring = true)
        onNodeWithTag("kotlin").assertTextContains("greet(\"Kubi\")", substring = true)
        screenshot("14-unit-function")

        runAndWait()
        assertEquals(RunState.Finished(0), state.runState, state.buildOutput.text)
        assertEquals("Kubi", state.programOutput.text.trim())
    }

    @Test
    fun `boolean dropdown and mixed numeric placement work in the editor`() = window {
        click(PALETTE + "print")
        click(PALETTE + "boolean")
        onNodeWithTag("kotlin").assertTextContains("println(true)", substring = true)
        click("field:b2:value")
        click("field:b2:value:false")
        onNodeWithTag("kotlin").assertTextContains("println(false)", substring = true)

        click("insert:program:body:1")
        click(PALETTE + "print")
        click(PALETTE + "add")
        click(PALETTE + "int")
        click(PALETTE + "double")
        onNodeWithTag("notice").assertTextContains("two whole numbers or two decimals", substring = true)
        assertTrue(state.analysis.diagnostics.none { it.code == "type-mismatch" })
    }

    @Test
    fun `copy cut and paste keep variable references working`() = window {
        state.open(Path.of("../examples/score.kubi"))
        waitForIdle()

        state.select(BlockId("repeat-five"))
        click("toolbar-copy")
        click("insert:program:body:2")
        click("toolbar-paste")

        assertEquals(4, state.document.program.regions.getValue("body").size)
        assertTrue(state.analysis.canBuild, state.analysis.diagnostics.toString())
        onNodeWithTag("kotlin").assertTextContains("score = score + 2", substring = true)

        // Cut the pasted loop via Ctrl+X and undo it back.
        onNodeWithTag("block:repeat-five").performSemanticsAction(SemanticsActions.RequestFocus)
        waitForIdle()
        onNodeWithTag("block:repeat-five").performKeyInput {
            withKeyDown(Key.CtrlLeft) { pressKey(Key.X) }
        }
        waitForIdle()
        assertEquals(3, state.document.program.regions.getValue("body").size)
        click("undo")
        assertEquals(4, state.document.program.regions.getValue("body").size)
    }

    @Test
    fun `an autosaved project is offered for recovery on startup`() {
        val store = AutosaveStore(directory.resolve("autosaves"))
        val recovering = IdeState(
            runner = runner,
            chooser = chooser,
            registry = registry,
            newId = { "r${++nextId}" },
            autosaves = store,
        )
        val saved = ProjectFilesHolder.loadScore()
        store.save(saved, directory.resolve("score.kubi"))

        window(recovering) {
            recovering.checkForRecovery()
            waitForIdle()
            onNodeWithTag("recover-autosave").assertIsDisplayed()
            click("recover-autosave")
            assertEquals("Score", recovering.document.name)
            assertNull(recovering.recoverable)
            assertNotNull(recovering.document.find(BlockId("repeat-five")))
        }
    }

    private object ProjectFilesHolder {
        fun loadScore() = kubi.project.ProjectFiles().load(Path.of("../examples/score.kubi"))
    }
}
