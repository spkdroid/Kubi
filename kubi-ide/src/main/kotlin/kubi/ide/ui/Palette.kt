package kubi.ide.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kubi.framework.BlockCategory
import kubi.framework.BlockDefinition
import kubi.framework.PlacementResult
import kubi.framework.ProgramBlock
import kubi.framework.ValueBlock
import kubi.ide.DragPayload
import kubi.ide.IdeState

private val CATEGORY_ORDER = listOf(
    BlockCategory.VALUES,
    BlockCategory.MATH,
    BlockCategory.TEXT,
    BlockCategory.LOGIC,
    BlockCategory.VARIABLES,
    BlockCategory.LOOPS,
    BlockCategory.FUNCTIONS,
    BlockCategory.CANVAS,
).map { it.id }

/** The blocks that can be added, grouped by category. */
@Composable
internal fun Palette(state: IdeState, drag: DragController) {
    var search by remember { mutableStateOf("") }
    val words = search.trim()
    val groups = state.registry.definitions
        .filter { it != ProgramBlock }
        .filter {
            words.isEmpty() || it.label.contains(words, true) || it.help.contains(words, true) ||
                it.category.label.contains(words, true)
        }
        .groupBy { it.category }
        .entries
        .sortedBy { CATEGORY_ORDER.indexOf(it.key.id).takeIf { index -> index >= 0 } ?: Int.MAX_VALUE }

    Column(
        Modifier.width(210.dp).fillMaxHeight().background(KubiColors.surface).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PanelHeader("Blocks", "hide-palette") { state.updateView { it.copy(showPalette = false) } }
        PlainField(
            state = state,
            value = search,
            onChange = { search = it },
            modifier = Modifier.fillMaxWidth().testTag("palette-search"),
            placeholder = "Search blocks",
        )
        Column(
            Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (groups.isEmpty()) Text("No block matches “$words”.", color = KubiColors.muted, fontSize = 13.sp)
            for ((category, definitions) in groups) {
                Text(
                    "${category.symbol} ${category.label}",
                    color = KubiColors.ink,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 6.dp),
                )
                definitions.forEach { PaletteItem(state, drag, it) }
            }
            // Extra space so the last blocks can scroll well clear of the bottom edge.
            Spacer(Modifier.height(220.dp))
        }
    }
}

@Composable
private fun PaletteItem(state: IdeState, drag: DragController, definition: BlockDefinition) {
    val colors = colorsOf(definition.category)
    val shape = if (definition is ValueBlock) RoundedCornerShape(22.dp) else RoundedCornerShape(10.dp)
    val selected = state.selectedPlace
    val doesNotFit = selected != null &&
        state.placement(DragPayload.NewBlock(definition.kind), selected) is PlacementResult.Rejected
    Column(
        Modifier
            .fillMaxWidth()
            .testTag("palette:${definition.kind}")
            .dragSource(drag, DragPayload.NewBlock(definition.kind))
            .focusRing(shape)
            .clickable { state.chooseFromPalette(definition.kind) }
            .background(colors.fill, shape)
            .border(1.5.dp, colors.edge, shape)
            .semantics { contentDescription = "Add ${definition.label}. ${definition.help}" }
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(definition.label, color = KubiColors.ink, fontWeight = FontWeight.SemiBold)
        Text(definition.help, color = KubiColors.ink, fontSize = 12.sp)
        if (doesNotFit) {
            Text("✕ Doesn't fit the selected spot", color = KubiColors.problem, fontSize = 12.sp)
        }
    }
}
