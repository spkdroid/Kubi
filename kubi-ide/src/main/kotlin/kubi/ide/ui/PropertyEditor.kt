package kubi.ide.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kubi.framework.Block
import kubi.framework.PropertyChoice
import kubi.framework.PropertyKind
import kubi.framework.PropertySpec
import kubi.ide.IdeState

/** Edits one block property as a text field or a dropdown, on the canvas or in the inspector. */
@Composable
internal fun PropertyEditor(
    state: IdeState,
    block: Block,
    property: PropertySpec,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val value = block.properties[property.name].orEmpty()
    val choices = state.choicesFor(block, property)
    val tag = if (compact) "field:${block.id}:${property.name}" else "inspector:${property.name}"
    if (choices != null) {
        ChoiceField(
            choices = choices,
            value = value,
            onSelect = { state.setProperty(block.id, property.name, it) },
            modifier = modifier,
            placeholder = when (property.kind) {
                PropertyKind.VARIABLE -> "pick variable…"
                PropertyKind.FUNCTION -> "pick function…"
                else -> property.label
            },
            tag = tag,
        )
    } else {
        PlainField(
            state = state,
            value = value,
            onChange = { state.setProperty(block.id, property.name, it) },
            modifier = modifier.testTag(tag),
            placeholder = if (compact) "?" else property.label,
            onFocus = { if (compact) state.select(block.id) },
        )
    }
}

@Composable
internal fun ChoiceField(
    choices: List<PropertyChoice>,
    value: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Choose…",
    tag: String,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = choices.firstOrNull { it.value == value }?.label ?: value.ifEmpty { placeholder }
    val shape = RoundedCornerShape(6.dp)
    Box(modifier) {
        OutlinedButton(
            onClick = { expanded = true },
            shape = shape,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            modifier = Modifier.testTag(tag).focusRing(shape),
        ) {
            Text(
                selectedLabel,
                color = if (value.isEmpty()) KubiColors.muted else KubiColors.ink,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(" ▾", color = KubiColors.muted, fontSize = 12.sp)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (choices.isEmpty()) {
                DropdownMenuItem(
                    text = { Text("Nothing to choose yet") },
                    onClick = { expanded = false },
                    enabled = false,
                )
            }
            choices.forEach { choice ->
                DropdownMenuItem(
                    text = { Text((if (choice.value == value) "✓ " else "") + choice.label) },
                    onClick = {
                        expanded = false
                        onSelect(choice.value)
                    },
                    modifier = Modifier.testTag("$tag:${choice.value}"),
                )
            }
        }
    }
}
