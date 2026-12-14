package kubi.ide.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kubi.framework.Place
import kubi.framework.ProgramBlock
import kubi.ide.IdeState
import kubi.language.Diagnostic
import kubi.language.Severity

@Composable
internal fun PanelHeader(title: String, hideTag: String, onHide: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = KubiColors.ink, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Text(
            "Hide",
            color = KubiColors.primary,
            fontSize = 12.sp,
            modifier = Modifier.testTag(hideTag).clickable(onClick = onHide).padding(4.dp),
        )
    }
}

/** A problem in plain words, with the technical wording one click away. */
@Composable
internal fun ProblemText(diagnostic: Diagnostic, modifier: Modifier = Modifier) {
    var showDetail by remember(diagnostic) { mutableStateOf(false) }
    val isError = diagnostic.severity == Severity.ERROR
    Column(modifier) {
        Text(
            (if (isError) "⚠ " else "ℹ ") + diagnostic.message,
            color = if (isError) KubiColors.problem else KubiColors.ink,
            fontSize = 13.sp,
        )
        diagnostic.suggestion?.let { Text(it, color = KubiColors.muted, fontSize = 12.sp) }
        Text(
            if (showDetail) "Hide details" else "Details",
            color = KubiColors.primary,
            fontSize = 12.sp,
            modifier = Modifier.clickable { showDetail = !showDetail },
        )
        if (showDetail) {
            SelectionContainer {
                Text("${diagnostic.code}: ${diagnostic.detail}", color = KubiColors.muted, fontSize = 12.sp)
            }
        }
    }
}

/** Properties, help and problems of the selected block. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Inspector(state: IdeState) {
    val block = state.selectedBlock?.let(state.document::find)
    Column(
        Modifier.width(250.dp).fillMaxHeight().background(KubiColors.surface).padding(12.dp)
            .testTag("inspector"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PanelHeader("Details", "hide-inspector") { state.updateView { it.copy(showInspector = false) } }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.selectedBlocks.size > 1) {
                Text("${state.selectedBlocks.size} blocks selected", color = KubiColors.ink, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                Text(
                    "Hold Ctrl and click to add or remove blocks, or Shift+Click to select a range. You can move, copy, cut or delete them together.",
                    color = KubiColors.muted,
                    fontSize = 13.sp,
                )
                return@Column
            }
            if (block == null) {
                val hint = if (state.selectedPlace != null) {
                    "Pick a block on the left to put in the highlighted spot."
                } else {
                    "Click a block to see what it does and change it. Ctrl+Click or Shift+Click selects several."
                }
                Text(hint, color = KubiColors.muted, fontSize = 13.sp)
                return@Column
            }

            val definition = state.registry.find(block.kind)
            Text(
                definition?.let { "${it.category.symbol} ${it.label}" } ?: "Unknown block",
                color = KubiColors.ink,
                fontWeight = FontWeight.SemiBold,
                fontSize = 18.sp,
            )
            Text(
                definition?.help ?: "This block's library isn't installed, so Kubi keeps it as it is.",
                color = KubiColors.ink,
                fontSize = 13.sp,
            )

            definition?.properties?.forEach { property ->
                Column {
                    Text(property.label, color = KubiColors.muted, fontSize = 12.sp)
                    PropertyEditor(
                        state = state,
                        block = block,
                        property = property,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            state.problemsFor(block.id).forEach { ProblemText(it, Modifier.testTag("inspector-problem")) }

            Column {
                Text("Note", color = KubiColors.muted, fontSize = 12.sp)
                PlainField(
                    state = state,
                    value = block.comment,
                    onChange = { state.setComment(block.id, it) },
                    modifier = Modifier.fillMaxWidth().testTag("inspector-note"),
                    singleLine = false,
                    placeholder = "Why is this here?",
                )
            }
        }

        if (block != null && block.kind != ProgramBlock.kind) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (state.document.placeOf(block.id) is Place.Sequence) {
                    ToolButton("↑ Up", { state.moveSelected(-1) }, "move-up")
                    ToolButton("↓ Down", { state.moveSelected(1) }, "move-down")
                }
                ToolButton("Copy", { state.copy() }, "copy")
                ToolButton("Cut", { state.cut() }, "cut")
                ToolButton("Delete", { state.delete() }, "delete")
            }
        }
    }
}
