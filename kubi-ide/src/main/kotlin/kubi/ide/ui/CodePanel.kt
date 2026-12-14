package kubi.ide.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kubi.codegen.KotlinSource
import kubi.framework.BlockId
import kubi.ide.IdeState

/** The Kotlin for the program, read-only. The selected block's code is highlighted. */
@Composable
internal fun CodePanel(state: IdeState, modifier: Modifier = Modifier) {
    val source = state.generated
    Column(
        modifier.fillMaxHeight().background(KubiColors.surface).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PanelHeader("Kotlin (read-only)", "hide-kotlin") { state.updateView { it.copy(showKotlin = false) } }
        if (!source.isComplete) {
            Text(
                "ℹ Not finished. Gaps show as /* missing */",
                color = KubiColors.ink,
                fontSize = 12.sp,
            )
        }
        Row(Modifier.verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val lineCount = source.code.trimEnd('\n').lines().size
            Text(
                (1..lineCount).joinToString("\n"),
                color = KubiColors.muted,
                fontFamily = FontFamily.Monospace,
                fontSize = 14.sp,
            )
            SelectionContainer(Modifier.horizontalScroll(rememberScrollState())) {
                Text(
                    highlighted(source, state.selectedBlocks),
                    color = KubiColors.ink,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 14.sp,
                    softWrap = false,
                    modifier = Modifier.testTag("kotlin"),
                )
            }
        }
    }
}

private fun highlighted(source: KotlinSource, selected: Set<BlockId>): AnnotatedString = buildAnnotatedString {
    val code = source.code.trimEnd('\n')
    append(code)
    if (selected.isEmpty()) return@buildAnnotatedString
    val lineStarts = listOf(0) + code.indices.filter { code[it] == '\n' }.map { it + 1 }
    fun offset(line: Int, column: Int) = (lineStarts.getOrElse(line - 1) { code.length } + column - 1)
        .coerceIn(0, code.length)
    source.sourceMap.spans.filter { it.source in selected }.forEach { span ->
        addStyle(
            SpanStyle(background = KubiColors.highlight),
            offset(span.startLine, span.startColumn),
            offset(span.endLine, span.endColumn),
        )
    }
}
