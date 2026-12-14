package kubi.ide.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kubi.framework.Block
import kubi.framework.BlockDefinition
import kubi.framework.InputSpec
import kubi.framework.Place
import kubi.framework.PlacementResult
import kubi.framework.ProgramBlock
import kubi.framework.PropertyKind
import kubi.framework.RegionContent
import kubi.framework.ValueBlock
import kubi.ide.DragPayload
import kubi.ide.IdeState
import kubi.language.Severity

/** The program as nested blocks. Order on screen is order of execution. */
@Composable
internal fun EditorCanvas(state: IdeState, drag: DragController, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxSize()
            .background(KubiColors.canvas)
            .testTag("canvas")
            .verticalScroll(rememberScrollState())
            .horizontalScroll(rememberScrollState())
            .padding(20.dp),
    ) {
        BlockView(state, drag, state.document.program)
    }
}

@Composable
private fun BlockView(state: IdeState, drag: DragController, block: Block) {
    val definition = state.registry.find(block.kind)
    val isValue = definition is ValueBlock || (definition == null && state.document.placeOf(block.id) is Place.Input)
    val problems = state.problemsFor(block.id).filter { it.severity == Severity.ERROR }
    val selected = block.id in state.selectedBlocks
    val colors = colorsOf(definition?.category)
    // Actions are boxes and values are pills, so shape tells them apart without color.
    // A fixed radius keeps a tall value from turning into an ellipse.
    val shape = RoundedCornerShape(if (isValue) 22.dp else 10.dp)

    val focus = remember { FocusRequester() }
    val bringIntoView = remember { BringIntoViewRequester() }
    val reveal = state.reveal
    LaunchedEffect(reveal) {
        if (reveal?.block == block.id) {
            focus.requestFocus()
            bringIntoView.bringIntoView()
        }
    }

    var modifier = Modifier
        .testTag("block:${block.id}")
        .bringIntoViewRequester(bringIntoView)
    if (block.id != state.document.program.id) {
        modifier = modifier.dragSource(drag, DragPayload.ExistingBlock(block.id))
    }
    modifier = modifier
        .focusRequester(focus)
        .focusRing(shape)
        .clickable {
            focus.requestFocus()
            state.select(block.id, toggle = state.ctrlPressed, range = state.shiftPressed)
        }
        .background(colors.fill, shape)
        .border(
            width = if (selected) 3.dp else 1.5.dp,
            color = when {
                selected -> KubiColors.ink
                problems.isNotEmpty() -> KubiColors.problem
                else -> colors.edge
            },
            shape = shape,
        )
        .semantics {
            contentDescription = buildString {
                append(definition?.label ?: "Unknown block")
                append(if (isValue) " value" else " block")
                if (selected) append(", selected")
                if (problems.isNotEmpty()) append(", needs attention: ${problems.first().message}")
            }
        }
        .padding(horizontal = if (isValue) 14.dp else 12.dp, vertical = if (isValue) 6.dp else 8.dp)

    val collapsed = block.id in state.view.collapsed
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            BlockTitle(definition, block, problems.isNotEmpty())
            if (definition != null) {
                definition.properties.forEach { property ->
                    val value = block.properties[property.name].orEmpty()
                    PropertyEditor(
                        state = state,
                        block = block,
                        property = property,
                        // Only as wide as its text, so that nested blocks stay on screen.
                        modifier = if (property.kind == PropertyKind.TEXT || property.kind == PropertyKind.WHOLE_NUMBER ||
                            property.kind == PropertyKind.DECIMAL_NUMBER
                        ) {
                            Modifier.width((28 + 9 * value.length).coerceIn(64, 200).dp)
                                .semantics { contentDescription = property.label }
                        } else {
                            Modifier.semantics { contentDescription = property.label }
                        },
                        compact = true,
                    )
                }
                state.inputsFor(block).forEach { input -> SlotView(state, drag, block, input) }
            }
            if (definition?.regions?.isNotEmpty() == true && block.id != state.document.program.id) {
                Text(
                    if (collapsed) "▸ Show" else "▾ Hide",
                    color = KubiColors.ink,
                    fontSize = 12.sp,
                    modifier = Modifier.testTag("collapse:${block.id}").clickable { state.toggleCollapsed(block.id) },
                )
            }
        }
        if (block.comment.isNotBlank()) {
            Text("Note: ${block.comment}", color = KubiColors.muted, fontSize = 12.sp)
        }
        if (definition == null) UnknownContents(state, drag, block)
        if (collapsed) {
            val hidden = block.walk().count() - 1
            Text("$hidden block(s) hidden", color = KubiColors.muted, fontSize = 12.sp)
        } else {
            definition?.regions?.forEach { region ->
                if (block.id == state.document.program.id && region.name == ProgramBlock.BODY) {
                    SequenceView(state, drag, block, region.name)
                } else {
                    Column(Modifier.padding(start = if (block.id == state.document.program.id) 0.dp else 10.dp)) {
                        Text(
                            "${region.label}:",
                            color = KubiColors.ink,
                            fontWeight = if (region.accepts == RegionContent.FUNCTIONS) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        SequenceView(state, drag, block, region.name)
                    }
                }
            }
        }
    }
}

@Composable
private fun BlockTitle(definition: BlockDefinition?, block: Block, hasProblem: Boolean) {
    val title = when {
        definition == null -> "？ Unknown block: ${block.kind}"
        definition is ValueBlock && !definition.showsLabel -> definition.category.symbol
        else -> "${definition.category.symbol} ${definition.label}"
    }
    Text(
        if (hasProblem) "⚠ $title" else title,
        color = KubiColors.ink,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
    )
}

/** A block from a missing library still shows what is inside it. */
@Composable
private fun UnknownContents(state: IdeState, drag: DragController, block: Block) {
    Text("Library “${block.libraryId}” is not installed. Its data is kept.", color = KubiColors.ink, fontSize = 12.sp)
    block.properties.forEach { (name, value) -> Text("$name: $value", color = KubiColors.muted, fontSize = 12.sp) }
    block.inputs.forEach { (name, child) ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$name ", color = KubiColors.muted, fontSize = 12.sp)
            key(child.id) { BlockView(state, drag, child) }
        }
    }
    block.regions.values.flatten().forEach { child -> key(child.id) { BlockView(state, drag, child) } }
}

@Composable
private fun SlotView(state: IdeState, drag: DragController, parent: Block, input: InputSpec) {
    val place = Place.Input(parent.id, input.name)
    val child = parent.inputs[input.name]
    Box(
        Modifier
            .testTag("slot:${parent.id}:${input.name}")
            .dropTarget(drag, place)
            .dropHighlight(state, drag, place),
    ) {
        if (child != null) {
            key(child.id) { BlockView(state, drag, child) }
        } else {
            EmptySpot(state, drag, place, "${input.label}…", RoundedCornerShape(50))
        }
    }
}

@Composable
private fun SequenceView(state: IdeState, drag: DragController, parent: Block, region: String) {
    val blocks = parent.regions[region].orEmpty()
    if (blocks.isEmpty()) {
        val place = Place.Sequence(parent.id, region, 0)
        Box(
            Modifier
                .testTag("insert:${parent.id}:$region:0")
                .dropTarget(drag, place)
                .dropHighlight(state, drag, place),
        ) {
            val content = state.registry.find(parent.kind)?.regions?.firstOrNull { it.name == region }?.accepts
            val hint = when {
                content == RegionContent.FUNCTIONS -> "Click Function in the Blocks panel to add a function"
                content == RegionContent.PARAMETERS -> "Add parameters from the Blocks panel"
                parent.kind == ProgramBlock.kind -> "Start here: click or drag an action, such as Print"
                else -> "Put an action here"
            }
            EmptySpot(state, drag, place, hint, RoundedCornerShape(10.dp))
        }
        return
    }
    blocks.forEachIndexed { index, child ->
        key(child.id) {
            InsertionPoint(state, drag, Place.Sequence(parent.id, region, index))
            BlockView(state, drag, child)
        }
    }
    InsertionPoint(state, drag, Place.Sequence(parent.id, region, blocks.size))
}

/** An empty slot or sequence, drawn with a dashed outline. */
@Composable
private fun EmptySpot(
    state: IdeState,
    drag: DragController,
    place: Place,
    hint: String,
    shape: RoundedCornerShape,
) {
    val selected = state.selectedPlace == place
    val focus = remember { FocusRequester() }
    val dragged = drag.payload
    val fits = dragged != null && state.placement(dragged, place) is PlacementResult.Allowed
    val edge = if (selected) KubiColors.focus else KubiColors.muted
    Box(
        Modifier
            .focusRequester(focus)
            .focusRing(shape)
            .clickable {
                focus.requestFocus()
                state.selectPlace(place)
            }
            .background(if (selected) KubiColors.highlight else KubiColors.surface, shape)
            .drawBehind {
                val radius = if (place is Place.Input) size.height / 2 else 10.dp.toPx()
                drawRoundRect(
                    color = edge,
                    cornerRadius = CornerRadius(radius, radius),
                    style = Stroke(
                        width = if (selected) 3.dp.toPx() else 1.5.dp.toPx(),
                        pathEffect = if (selected) null else PathEffect.dashPathEffect(floatArrayOf(10f, 7f)),
                    ),
                )
            }
            .semantics { contentDescription = "Empty spot: $hint" }
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        val text = when {
            fits -> "✓ $hint"
            selected -> "➜ $hint"
            else -> hint
        }
        Text(text, color = KubiColors.ink, fontSize = 13.sp)
    }
}

/** A narrow gap between two actions where another can be put. */
@Composable
private fun InsertionPoint(state: IdeState, drag: DragController, place: Place.Sequence) {
    val selected = state.selectedPlace == place
    val active = selected || drag.hovered == place
    val focus = remember { FocusRequester() }
    Box(
        Modifier
            .testTag("insert:${place.parent}:${place.region}:${place.index}")
            .dropTarget(drag, place)
            .focusRequester(focus)
            .focusRing(RoundedCornerShape(6.dp))
            .clickable {
                focus.requestFocus()
                state.selectPlace(place)
            }
            .semantics { contentDescription = "Add an action at position ${place.index + 1}" }
            .dropHighlight(state, drag, place)
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .widthIn(min = 160.dp),
    ) {
        Text(
            if (active) "➜ here" else "+",
            color = if (active) KubiColors.ink else KubiColors.muted,
            fontSize = 12.sp,
            modifier = if (active) Modifier.background(KubiColors.highlight).padding(horizontal = 6.dp) else Modifier,
        )
    }
}

/** While something is dragged over a target, outlines it according to whether it fits. */
@Composable
private fun Modifier.dropHighlight(state: IdeState, drag: DragController, place: Place): Modifier {
    val dragged = drag.payload
    if (dragged == null || drag.hovered != place) return this
    val color: Color = if (state.placement(dragged, place) is PlacementResult.Allowed) {
        KubiColors.good
    } else {
        KubiColors.problem
    }
    return border(3.dp, color, RoundedCornerShape(12.dp))
}
