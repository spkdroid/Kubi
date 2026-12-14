package kubi.ide

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kubi.blocks.canvas.CanvasBlocks
import kubi.blocks.greetings.GreetingsLibrary
import kubi.framework.BlockRegistry
import kubi.framework.CoreBlocks
import kubi.ide.ui.App
import kubi.ide.ui.KubiTheme
import kubi.project.AutosaveStore
import kubi.tooling.BuildService
import kubi.tooling.RunController
import kubi.tooling.Toolchain
import java.nio.file.Path
import javax.swing.Timer
import javax.swing.UIManager

/** Starts the IDE, opening the project file named by the first argument if there is one. */
fun main(args: Array<String>) {
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
    val runner = RunController(BuildService(Toolchain.current()))
    // A running program must not outlive the IDE.
    Runtime.getRuntime().addShutdownHook(Thread { runner.close() })

    application {
        val state = remember {
            val registry = BlockRegistry(CoreBlocks.library, GreetingsLibrary.library, CanvasBlocks.library)
            IdeState(runner, SwingFileChooser(), registry = registry, autosaves = AutosaveStore()).also { state ->
                val initial = args.firstOrNull()
                if (initial != null) state.open(Path.of(initial).toAbsolutePath()) else state.checkForRecovery()
            }
        }
        DisposableEffect(state) {
            val refresh = Timer(100) { state.refreshRun() }
            val autosave = Timer(15_000) { state.autosaveNow() }
            refresh.start()
            autosave.start()
            onDispose {
                refresh.stop()
                autosave.stop()
            }
        }
        Window(
            onCloseRequest = { state.whenSafe(::exitApplication) },
            title = state.windowTitle,
            state = rememberWindowState(size = DpSize(1360.dp, 860.dp)),
            onKeyEvent = { handleShortcut(state, it) },
        ) {
            KubiTheme { App(state) }
        }
    }
}

/** Keyboard shortcuts. Only keys that no focused control used arrive here. */
internal fun handleShortcut(state: IdeState, event: KeyEvent): Boolean {
    // While a question is on screen, keys must not act on what is behind it.
    if (event.type != KeyEventType.KeyDown || state.pendingAction != null || state.recoverable != null) return false
    val command = event.isCtrlPressed || event.isMetaPressed
    when {
        command && event.key == Key.Z && event.isShiftPressed -> state.redo()
        command && event.key == Key.Z -> state.undo()
        command && event.key == Key.Y -> state.redo()
        command && event.key == Key.S && event.isShiftPressed -> state.saveAs()
        command && event.key == Key.S -> state.save()
        command && event.key == Key.O -> state.openProject()
        command && event.key == Key.N -> state.newProject()
        !state.isTyping && command && event.key == Key.C -> state.copy()
        !state.isTyping && command && event.key == Key.X -> state.cut()
        !state.isTyping && command && event.key == Key.V -> state.paste()
        event.key == Key.F5 && event.isShiftPressed -> state.stop()
        event.key == Key.F5 -> state.run()
        event.isAltPressed && event.key == Key.DirectionUp -> state.moveSelected(-1)
        event.isAltPressed && event.key == Key.DirectionDown -> state.moveSelected(1)
        !state.isTyping && (event.key == Key.Delete || event.key == Key.Backspace) -> state.delete()
        event.key == Key.Escape -> state.clearSelection()
        else -> return false
    }
    return true
}
