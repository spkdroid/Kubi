@file:OptIn(ExperimentalTestApi::class)

package kubi.ide

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import kubi.framework.Block
import kubi.framework.BlockCategory
import kubi.framework.BlockId
import kubi.framework.BlockLibrary
import kubi.framework.BlockRegistry
import kubi.framework.TranslationContext
import kubi.framework.ValueBlock
import kubi.language.KubiType
import kubi.language.StringLiteral
import kubi.codegen.KotlinSource
import kubi.codegen.SourceMap
import kubi.framework.CoreBlocks
import kubi.framework.Place
import kubi.tooling.BuildService
import kubi.tooling.RunController
import kubi.tooling.RunState
import kubi.tooling.Toolchain
import kubi.ide.ui.App
import kubi.ide.ui.KubiTheme
import java.io.File
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A block from outside the core library, registered the way an application would. */
private object Greeting : ValueBlock {
    override val kind = "test.greetings:greeting"
    override val label = "Greeting"
    override val category = BlockCategory.TEXT
    override val help = "Says hello."
    override val outputType = KubiType.STRING

    override fun toExpression(block: Block, context: TranslationContext) = StringLiteral("hello", block.id)
}

private const val PRINT = "palette:${CoreBlocks.LIBRARY_ID}:print"
private const val NUMBER = "palette:${CoreBlocks.LIBRARY_ID}:int"
private const val ADD = "palette:${CoreBlocks.LIBRARY_ID}:add"

/** Drives the real window: palette, editor, Run button and dialogs. */
class IdeSmokeTest {
    private val directory = createTempDirectory("kubi ide test ")
    private val runner = RunController(BuildService(Toolchain.current()))

    private val chooser = object : FileChooser {
        var target: Path? = directory.resolve("example.kubi")
        override fun chooseProjectToOpen() = target
        override fun chooseProjectToSave(suggestedName: String) = target
        override fun chooseExportFolder(): Path = directory.resolve("exports")
    }

    private var nextId = 0
    private val state = IdeState(runner, chooser, newId = { "b${++nextId}" })

    @AfterTest
    fun cleanUp() {
        runner.close()
        directory.toFile().deleteRecursively()
    }

    private fun window(state: IdeState = this.state, test: ComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest(width = 1360, height = 860) {
            // Stands in for the window's key handler: it sees the keys no control used.
            setContent {
                KubiTheme { Box(Modifier.onKeyEvent { handleShortcut(state, it) }) { App(state) } }
            }
            test()
        }

    // Slots sit inside clickable blocks, so their tags only show in the unmerged tree.
    private fun ComposeUiTest.click(tag: String) {
        val node = onNodeWithTag(tag, useUnmergedTree = true)
        runCatching { node.performScrollTo() }
        waitForIdle()
        node.performClick()
        waitForIdle()
    }

    /** Builds "print 10 + 20" by clicking. New blocks are numbered b1 to b4 in order. */
    private fun ComposeUiTest.assembleExample() {
        click(PRINT)
        click(ADD)
        click(NUMBER)
        click(NUMBER)
        onNodeWithTag("field:b3:value").performTextReplacement("10")
        onNodeWithTag("field:b4:value").performTextReplacement("20")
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
    fun `the example can be assembled, previewed and run`() = window {
        screenshot("1-empty")
        assembleExample()

        onNodeWithTag("kotlin").assertTextContains("println(10 + 20)", substring = true)
        runAndWait()

        assertEquals(RunState.Finished(0), state.runState, state.buildOutput.text)
        assertEquals("30", state.programOutput.text.trim())
        onNodeWithTag("output").assertTextContains("30", substring = true)
        onNodeWithTag("status").assertTextContains("Finished", substring = true)
        screenshot("2-ran")
    }

    @Test
    fun `the example project file opens and generates the expected Kotlin`() {
        state.open(Path.of("../examples/add-two-numbers.kubi"))

        assertNull(state.notice)
        assertTrue(state.analysis.canBuild)
        assertEquals("fun main() {\n    println(10 + 20)\n}\n", state.generated.code)
    }

    @Test
    fun `a block from a missing library is shown, kept and blocks running`() = window {
        val example = File("../examples/add-two-numbers.kubi").readText()
        val path = directory.resolve("robot.kubi")
        path.toFile().writeText(example.replace("kubi.core:add", "acme.robot:add"))

        state.open(path)
        waitForIdle()

        onNodeWithTag("block:add", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithTag("block:twenty", useUnmergedTree = true).assertIsDisplayed()
        click("run")
        assertEquals(RunState.Idle, state.runState)
        assertEquals("add", state.selectedBlock?.value)

        chooser.target = path
        assertTrue(state.save())
        assertContains(path.toFile().readText(), "acme.robot:add")
        screenshot("6-unknown-block")
    }

    @Test
    fun `long output is shown down to its last line`() = window {
        // Stands in for a long-running program: enough lines to need scrolling.
        val code = "fun main() {\n    for (i in 1..300) println(\"line \$i\")\n}\n"
        runner.start(KotlinSource(code, SourceMap(emptyList()), isComplete = true))
        waitUntil(timeoutMillis = 120_000) {
            state.refreshRun()
            state.runState is RunState.Finished
        }
        waitForIdle()

        onNodeWithTag("output").assertTextContains("line 300", substring = true)
        screenshot("7-long-output")
    }

    @Test
    fun `an added block library works in the IDE and its types are enforced`() {
        val registry = BlockRegistry(CoreBlocks.library, BlockLibrary("test.greetings", 1, "Greetings", listOf(Greeting)))
        var id = 0
        val extended = IdeState(runner, chooser, registry, newId = { "b${++id}" })

        window(extended) {
            val greeting = "palette:${Greeting.kind}"
            click(PRINT)
            click(ADD)
            click(greeting)
            onNodeWithTag("notice")
                .assertTextContains("Add needs a whole number or a decimal number here, but Greeting gives text.", substring = true)
                .assertIsDisplayed()
            screenshot("8-type-mismatch")

            // With Add gone, Print takes the text. Click Add's title, not its empty slot.
            onNodeWithTag("block:b2", useUnmergedTree = true).performMouseInput {
                moveTo(Offset(24f, 14f))
                press()
                release()
            }
            waitForIdle()
            assertEquals(BlockId("b2"), extended.selectedBlock)
            click("delete")
            click("slot:b1:value")
            click(greeting)
            onNodeWithTag("kotlin").assertTextContains("println(\"hello\")", substring = true)
        }
    }

    @Test
    fun `the whole example stays visible`() = window {
        assembleExample()

        val canvas = onNodeWithTag("canvas").fetchSemanticsNode().boundsInRoot
        for (tag in listOf("block:program", "block:b1", "block:b2", "block:b3", "block:b4")) {
            val block = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
            val right = block.positionInRoot.x + block.size.width
            assertTrue(block.positionInRoot.x >= canvas.left && right <= canvas.right, "$tag is cut off")
        }
    }

    @Test
    fun `blocks can be added and removed with the keyboard`() = window {
        fun focus(tag: String) {
            onNodeWithTag(tag, useUnmergedTree = true).performSemanticsAction(SemanticsActions.RequestFocus)
            waitForIdle()
        }
        fun press(tag: String, key: Key) {
            onNodeWithTag(tag, useUnmergedTree = true).performKeyInput { pressKey(key) }
            waitForIdle()
        }

        focus(PRINT)
        press(PRINT, Key.Enter)
        focus(NUMBER)
        press(NUMBER, Key.Enter)
        onNodeWithTag("kotlin").assertTextContains("println(0)", substring = true)

        // While typing in a field, Delete and Backspace belong to the text.
        focus("inspector-note")
        press("inspector-note", Key.Delete)
        press("inspector-note", Key.Backspace)
        assertNotNull(state.document.find(BlockId("b2")))

        focus("block:b2")
        press("block:b2", Key.Enter)
        press("block:b2", Key.Delete)
        assertNull(state.document.find(BlockId("b2")))

        onNodeWithTag("block:b1").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) } }
        focus("block:b1")
        press("block:b1", Key.Enter)
        onNodeWithTag("block:b1").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) } }
        waitForIdle()
        assertNotNull(state.document.find(BlockId("b2")))
    }

    @Test
    fun `the Stop button cancels a run`() = window {
        assembleExample()

        click("run")
        click("stop")
        waitUntil(timeoutMillis = 120_000) {
            state.refreshRun()
            !state.runState.isActive
        }

        assertEquals(RunState.Stopped, state.runState)
        onNodeWithTag("status").assertTextContains("Stopped", substring = true)
    }

    @Test
    fun `a failed build is shown and traced to its block`() {
        // A toolchain without a standard library cannot compile println.
        val broken = Toolchain.current().copy(stdlib = directory.resolve("no-stdlib.jar"))
        val brokenRunner = RunController(BuildService(broken))
        var id = 0
        val brokenState = IdeState(brokenRunner, chooser, newId = { "b${++id}" })
        try {
            window(brokenState) {
                click(PRINT)
                click(NUMBER)

                click("run")
                waitUntil(timeoutMillis = 120_000) {
                    brokenState.refreshRun()
                    !brokenState.runState.isActive
                }
                waitForIdle()

                assertIs<RunState.BuildFailed>(brokenState.runState)
                assertEquals(BottomTab.BUILD, brokenState.bottomTab)
                assertNotNull(brokenState.selectedBlock, "the failing block should be selected")
                onNodeWithTag("build-errors").assertIsDisplayed()
                onNodeWithTag("notice").assertTextContains("couldn't build", substring = true)
                screenshot("5-build-failed")
            }
        } finally {
            brokenRunner.close()
        }
    }

    @Test
    fun `an incompatible placement is refused with an explanation`() = window {
        click(PRINT)
        // Choose the value slot of Print, then try to put another action into it.
        click("slot:b1:value")
        assertEquals(Place.Input(BlockId("b1"), "value"), state.selectedPlace)
        click(PRINT)

        onNodeWithTag("notice").assertTextContains("Print is an action", substring = true)
        assertEquals(1, state.document.program.walk().count { it.kind.endsWith(":print") })
        screenshot("3-rejected")
    }

    @Test
    fun `insertion and property changes can be undone and redone`() = window {
        onNodeWithTag("undo").assertIsNotEnabled()
        click(PRINT)
        click(NUMBER)
        onNodeWithTag("field:b2:value").performTextReplacement("41")
        waitForIdle()

        click("undo")
        onNodeWithTag("kotlin").assertTextContains("println(0)", substring = true)
        click("undo")
        onNodeWithTag("kotlin").assertTextContains("println(/* missing */)", substring = true)
        click("redo")
        click("redo")
        onNodeWithTag("kotlin").assertTextContains("println(41)", substring = true)
        onNodeWithTag("redo").assertIsNotEnabled()
        onNodeWithTag("undo").assertIsEnabled()
    }

    @Test
    fun `selecting a problem focuses its block and Run refuses until fixed`() = window {
        click(PRINT)
        click(ADD)
        click("block:program")

        click("run")
        assertEquals(RunState.Idle, state.runState)
        onNodeWithTag("notice").assertTextContains("Fix these before running.", substring = true)

        click("block:program")
        click("tab-problems")
        click("problem:0")

        assertEquals("b2", state.selectedBlock?.value)
        onNodeWithTag("block:b2").assertIsDisplayed()
        screenshot("4-problem")
    }

    @Test
    fun `a saved project reopens with its program and presentation`() = window {
        assembleExample()
        click("block:b2")
        onNodeWithTag("inspector-note").performTextReplacement("the sum")
        click("show-kotlin")
        click("save")
        val saved = state.document
        assertTrue(!state.isModified)

        click("new")
        assertTrue(state.document.program.walk().count() == 1)
        click("open")

        assertEquals(saved, state.document)
        assertEquals(false, state.view.showKotlin)
        assertTrue(!state.isModified)
        onNodeWithTag("block:b2").assertIsDisplayed()
    }

    @Test
    fun `unsaved work is not replaced without asking`() = window {
        click(PRINT)

        click("new")
        click("dialog-cancel")
        assertNotNull(state.document.find(BlockId("b1")))

        // A cancelled file dialog must keep the work too.
        chooser.target = null
        click("new")
        click("dialog-save")
        assertNotNull(state.document.find(BlockId("b1")))

        click("new")
        click("dialog-discard")
        assertNull(state.document.find(BlockId("b1")))
    }

    @Test
    fun `blocks can be dragged from the palette and between slots`() = window {
        drag(from = PRINT, to = "insert:program:body:0")
        assertNotNull(state.document.find(BlockId("b1")))

        drag(from = NUMBER, to = "slot:b1:value")
        onNodeWithTag("kotlin").assertTextContains("println(0)", substring = true)

        // A value dropped between actions is refused, and nothing changes.
        val before = state.document
        drag(from = NUMBER, to = "insert:program:body:1")
        assertEquals(before, state.document)
        assertContains(state.notice!!.text, "is a value")

        drag(from = PRINT, to = "insert:program:body:1")
        assertEquals(2, state.document.program.regions.getValue("body").size)
    }

    private fun ComposeUiTest.drag(from: String, to: String) {
        val sourceNode = onNodeWithTag(from)
        val targetNode = onNodeWithTag(to, useUnmergedTree = true)
        runCatching { sourceNode.performScrollTo() }
        runCatching { targetNode.performScrollTo() }
        val source = sourceNode.fetchSemanticsNode().boundsInRoot
        val target = targetNode.fetchSemanticsNode().boundsInRoot
        val start = Offset(source.width / 2, source.height / 2)
        val end = target.center - source.topLeft
        onNodeWithTag(from).performMouseInput {
            moveTo(start)
            press()
            moveTo(start + Offset(30f, 0f))
            moveTo((start + end) / 2f)
            moveTo(end)
            release()
        }
        waitForIdle()
    }
}
