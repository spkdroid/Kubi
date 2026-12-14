package kubi.ide.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kubi.framework.PlacementResult
import kubi.ide.DragPayload
import kubi.ide.IdeState
import kotlin.math.roundToInt

/** The whole window. */
@Composable
fun App(state: IdeState) {
    val drag = remember { DragController(state) }
    var origin by remember { mutableStateOf(Offset.Zero) }

    Box(
        Modifier
            .fillMaxSize()
            .background(KubiColors.canvas)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown || event.type == KeyEventType.KeyUp) {
                    trackModifierKey(state, event.key, event.type == KeyEventType.KeyDown)
                }
                false
            }
            .onGloballyPositioned { origin = it.positionInWindow() },
    ) {
        Column(Modifier.fillMaxSize()) {
            Toolbar(state)
            NoticeBar(state)
            Divider()
            Row(Modifier.weight(1f)) {
                if (state.view.showPalette) {
                    Palette(state, drag)
                    VerticalDivider()
                }
                Column(Modifier.weight(1f)) {
                    Row(Modifier.weight(1f)) {
                        EditorCanvas(state, drag, Modifier.weight(1f))
                        if (state.view.showKotlin) {
                            VerticalDivider()
                            CodePanel(state, Modifier.width(320.dp))
                        }
                    }
                    if (state.view.showConsole) {
                        Divider()
                        BottomPanel(state)
                    }
                }
                if (state.view.showInspector) {
                    VerticalDivider()
                    Inspector(state)
                }
            }
        }
        DragGhost(state, drag, origin)
    }

    if (state.pendingAction != null) UnsavedChangesDialog(state)
    if (state.recoverable != null) RecoveryDialog(state)
}

@Composable
private fun Divider() = Box(Modifier.fillMaxWidth().height(1.dp).background(KubiColors.line))

@Composable
private fun VerticalDivider() = Box(Modifier.fillMaxHeight().width(1.dp).background(KubiColors.line))

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Toolbar(state: IdeState) {
    FlowRow(
        Modifier.fillMaxWidth().background(KubiColors.surface).padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text("◆ Kubi", color = KubiColors.primary, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        PlainField(
            state = state,
            value = state.document.name,
            onChange = state::rename,
            modifier = Modifier.width(180.dp).testTag("project-name"),
            placeholder = "Project name",
        )
        ToolButton("New", { state.newProject() }, "new")
        ToolButton("Open", { state.openProject() }, "open")
        ToolButton("Save", { state.save() }, "save")
        ToolButton("Save as", { state.saveAs() }, "save-as")
        ToolButton("Undo", { state.undo() }, "undo", enabled = state.canUndo)
        ToolButton("Redo", { state.redo() }, "redo", enabled = state.canRedo)
        ToolButton("Copy", { state.copy() }, "toolbar-copy", enabled = state.canCopy)
        ToolButton("Cut", { state.cut() }, "toolbar-cut", enabled = state.canCopy)
        ToolButton("Paste", { state.paste() }, "toolbar-paste", enabled = state.canPaste)
        ToolButton("▶ Run", { state.run() }, "run", enabled = !state.runState.isActive, filled = true)
        ToolButton("■ Stop", { state.stop() }, "stop", enabled = state.runState.isActive)
        ToolButton(
            if (state.view.showKotlin) "Hide Kotlin" else "Show Kotlin",
            { state.updateView { it.copy(showKotlin = !it.showKotlin) } },
            "show-kotlin",
        )
        ToolButton("Export Kotlin project", { state.export() }, "export")
        ToolButton(
            if (state.buildingApplication) "Building app…" else "Build runnable app",
            { state.buildApplication() },
            "build-app",
            enabled = !state.buildingApplication && !state.buildingNativeApp,
        )
        ToolButton(
            if (state.buildingNativeApp) "Packaging…" else "Build native app",
            { state.buildNativeApplication() },
            "build-native-app",
            enabled = !state.buildingApplication && !state.buildingNativeApp,
        )
        if (!state.view.showPalette) {
            ToolButton("Show blocks", { state.updateView { it.copy(showPalette = true) } }, "show-palette")
        }
        if (!state.view.showInspector) {
            ToolButton("Show details", { state.updateView { it.copy(showInspector = true) } }, "show-inspector")
        }
        if (!state.view.showConsole) {
            ToolButton("Show output", { state.updateView { it.copy(showConsole = true) } }, "show-console")
        }
    }
}

@Composable
private fun NoticeBar(state: IdeState) {
    val notice = state.notice ?: return
    var showDetail by remember(notice) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(KubiColors.highlight).padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                (if (notice.isProblem) "⚠ " else "ℹ ") + notice.text,
                color = KubiColors.ink,
                fontSize = 14.sp,
                modifier = Modifier.weight(1f).testTag("notice"),
            )
            if (!notice.detail.isNullOrBlank()) {
                Text(
                    if (showDetail) "Hide details" else "Details",
                    color = KubiColors.primary,
                    fontSize = 12.sp,
                    modifier = Modifier.clickable { showDetail = !showDetail },
                )
            }
            Text(
                "Dismiss",
                color = KubiColors.primary,
                fontSize = 12.sp,
                modifier = Modifier.clickable { state.dismissNotice() },
            )
        }
        if (showDetail) Text(notice.detail.orEmpty(), color = KubiColors.ink, fontSize = 12.sp)
    }
}

/** A label that follows the pointer and says whether the block can go where it is. */
@Composable
private fun DragGhost(state: IdeState, drag: DragController, origin: Offset) {
    val payload = drag.payload ?: return
    val kind = when (payload) {
        is DragPayload.NewBlock -> payload.kind
        is DragPayload.ExistingBlock -> state.document.find(payload.id)?.kind ?: return
    }
    val label = state.registry.find(kind)?.label ?: "Unknown block"
    val feedback = drag.hovered?.let { state.placement(payload, it) }
    val position = drag.pointer - origin
    Column(
        Modifier
            .offset { IntOffset(position.x.roundToInt() + 14, position.y.roundToInt() + 14) }
            .widthIn(max = 280.dp)
            .background(KubiColors.surface, RoundedCornerShape(10.dp))
            .border(2.dp, KubiColors.ink, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("drag-ghost"),
    ) {
        Text(label, color = KubiColors.ink, fontWeight = FontWeight.SemiBold)
        when (feedback) {
            PlacementResult.Allowed -> Text("✓ Drop it here", color = KubiColors.good, fontSize = 12.sp)
            is PlacementResult.Rejected -> Text("✕ ${feedback.message}", color = KubiColors.problem, fontSize = 12.sp)
            null -> Unit
        }
    }
}

@Composable
private fun UnsavedChangesDialog(state: IdeState) {
    AlertDialog(
        onDismissRequest = { state.cancelPending() },
        title = { Text("Save your changes?") },
        text = { Text("“${state.document.name}” has changes that haven't been saved.") },
        confirmButton = {
            TextButton({ state.resolvePending(save = true) }, Modifier.testTag("dialog-save")) { Text("Save") }
        },
        dismissButton = {
            Row {
                TextButton({ state.resolvePending(save = false) }, Modifier.testTag("dialog-discard")) {
                    Text("Don't save")
                }
                TextButton({ state.cancelPending() }, Modifier.testTag("dialog-cancel")) { Text("Cancel") }
            }
        },
    )
}

@Composable
private fun RecoveryDialog(state: IdeState) {
    val entry = state.recoverable ?: return
    AlertDialog(
        onDismissRequest = { state.discardAutosave() },
        title = { Text("Recover unsaved work?") },
        text = {
            Text("Kubi found an autosaved copy of “${entry.name}” from an earlier session. Do you want to open it?")
        },
        confirmButton = {
            TextButton({ state.recoverAutosave() }, Modifier.testTag("recover-autosave")) { Text("Recover") }
        },
        dismissButton = {
            TextButton({ state.discardAutosave() }, Modifier.testTag("discard-autosave")) { Text("Discard") }
        },
    )
}

internal fun trackModifierKey(state: IdeState, key: Key, pressed: Boolean) {
    when (key) {
        Key.CtrlLeft, Key.CtrlRight, Key.MetaLeft, Key.MetaRight -> state.ctrlPressed = pressed
        Key.ShiftLeft, Key.ShiftRight -> state.shiftPressed = pressed
    }
}
