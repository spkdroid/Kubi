package kubi.ide.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kubi.framework.BlockCategory
import kubi.ide.IdeState

internal object KubiColors {
    val canvas = Color(0xFFF6F5FB)
    val surface = Color(0xFFFFFFFF)
    val ink = Color(0xFF1D2433)
    val muted = Color(0xFF4A5468)
    val line = Color(0xFFD5D3E3)
    val primary = Color(0xFF3443B0)
    val focus = Color(0xFF0B57D0)
    val problem = Color(0xFFB3261E)
    val good = Color(0xFF1B6B33)
    val highlight = Color(0xFFFFE08A)
}

/** A light fill for readable dark text and a darker edge of the same hue. */
internal data class CategoryColors(val fill: Color, val edge: Color)

internal fun colorsOf(category: BlockCategory?): CategoryColors = when (category?.id) {
    BlockCategory.PROGRAM.id -> CategoryColors(Color(0xFFEAE3FF), Color(0xFF5B34B0))
    BlockCategory.VALUES.id -> CategoryColors(Color(0xFFFFE7B0), Color(0xFF8A5A00))
    BlockCategory.MATH.id -> CategoryColors(Color(0xFFD3F0DA), Color(0xFF1B6B33))
    BlockCategory.TEXT.id -> CategoryColors(Color(0xFFD6E7FF), Color(0xFF1C57A8))
    BlockCategory.LOGIC.id -> CategoryColors(Color(0xFFFFD9E2), Color(0xFF9C2B4A))
    BlockCategory.VARIABLES.id -> CategoryColors(Color(0xFFFFE0CC), Color(0xFF9A4A12))
    BlockCategory.LOOPS.id -> CategoryColors(Color(0xFFD2F0EE), Color(0xFF146B66))
    BlockCategory.FUNCTIONS.id -> CategoryColors(Color(0xFFE4E0FA), Color(0xFF4B3D9E))
    BlockCategory.CANVAS.id -> CategoryColors(Color(0xFFCFF0E4), Color(0xFF0F6B52))
    else -> CategoryColors(Color(0xFFE8E8EC), Color(0xFF545766))
}

@Composable
fun KubiTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = KubiColors.primary,
            surface = KubiColors.surface,
            background = KubiColors.canvas,
            onSurface = KubiColors.ink,
            onBackground = KubiColors.ink,
            error = KubiColors.problem,
        ),
        content = content,
    )
}

/** Draws a clear outline while the element has keyboard focus. */
@Composable
internal fun Modifier.focusRing(shape: Shape): Modifier {
    var focused by remember { mutableStateOf(false) }
    return onFocusChanged { focused = it.isFocused }
        .border(3.dp, if (focused) KubiColors.focus else Color.Transparent, shape)
}

@Composable
internal fun ToolButton(
    label: String,
    onClick: () -> Unit,
    tag: String,
    enabled: Boolean = true,
    filled: Boolean = false,
) {
    val shape = RoundedCornerShape(10.dp)
    val modifier = Modifier.testTag(tag).focusRing(shape)
    val padding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
    if (filled) {
        Button(onClick, modifier, enabled, shape, contentPadding = padding) { Text(label) }
    } else {
        OutlinedButton(
            onClick,
            modifier,
            enabled,
            shape,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = KubiColors.ink),
            contentPadding = padding,
        ) { Text(label) }
    }
}

/** A text field that reports typing to [state], so shortcuts don't act on blocks meanwhile. */
// The value-based BasicTextField is deprecated, but it keeps the document as the only
// copy of the text. The replacement holds its own copy, which undo would have to sync.
@Suppress("DEPRECATION")
@Composable
internal fun PlainField(
    state: IdeState,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    placeholder: String = "",
    onFocus: () -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    val token = remember { Any() }
    DisposableEffect(token) {
        onDispose { if (focused) state.typingStopped(token) }
    }
    val shape = RoundedCornerShape(6.dp)
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = singleLine,
        textStyle = TextStyle(color = KubiColors.ink, fontSize = 14.sp),
        cursorBrush = SolidColor(KubiColors.ink),
        modifier = modifier
            .onFocusChanged {
                if (focused != it.isFocused) {
                    focused = it.isFocused
                    if (it.isFocused) {
                        onFocus()
                        state.typingStarted(token)
                    } else {
                        state.typingStopped(token)
                    }
                }
            },
        decorationBox = { field ->
            Box(
                Modifier
                    .background(KubiColors.surface, shape)
                    .border(if (focused) 2.dp else 1.dp, if (focused) KubiColors.focus else KubiColors.muted, shape)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                if (value.isEmpty()) Text(placeholder, color = KubiColors.muted, fontSize = 14.sp)
                field()
            }
        },
    )
}
