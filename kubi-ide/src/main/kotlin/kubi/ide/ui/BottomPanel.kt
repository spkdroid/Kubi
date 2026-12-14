package kubi.ide.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kubi.ide.BottomTab
import kubi.ide.IdeState
import kubi.language.Severity
import kubi.tooling.ConsoleSnapshot
import kubi.tooling.RunState

/** Program output, build output and problems. */
@Composable
internal fun BottomPanel(state: IdeState) {
    Column(Modifier.fillMaxWidth().height(210.dp).background(KubiColors.surface).padding(horizontal = 12.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Tab(state, BottomTab.OUTPUT, "Output", "tab-output")
            Tab(state, BottomTab.BUILD, "Build", "tab-build")
            Tab(state, BottomTab.PROBLEMS, "Problems (${state.analysis.diagnostics.size})", "tab-problems")
            Text(
                statusText(state.runState),
                color = KubiColors.ink,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f).padding(start = 12.dp).testTag("status"),
            )
            Text(
                "Hide",
                color = KubiColors.primary,
                fontSize = 12.sp,
                modifier = Modifier.testTag("hide-console").clickable { state.updateView { it.copy(showConsole = false) } },
            )
        }
        when (state.bottomTab) {
            BottomTab.OUTPUT -> OutputTab(state)
            BottomTab.BUILD -> BuildTab(state)
            BottomTab.PROBLEMS -> ProblemsTab(state)
        }
    }
}

private fun statusText(state: RunState): String = when (state) {
    RunState.Idle -> ""
    RunState.Building -> "⏳ Building…"
    RunState.Running -> "▶ Running…"
    is RunState.Finished ->
        if (state.exitCode == 0) "✓ Finished" else "⚠ The program stopped with an error (exit code ${state.exitCode})"
    is RunState.BuildFailed -> "⚠ Build failed"
    RunState.Stopped -> "■ Stopped"
    is RunState.Failed -> "⚠ Kubi couldn't run the program"
}

@Composable
private fun Tab(state: IdeState, tab: BottomTab, label: String, tag: String) {
    val selected = state.bottomTab == tab
    val shape = RoundedCornerShape(8.dp)
    Text(
        label,
        color = KubiColors.ink,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        fontSize = 13.sp,
        modifier = Modifier
            .testTag(tag)
            .focusRing(shape)
            .clickable { state.bottomTab = tab }
            .background(if (selected) KubiColors.highlight else KubiColors.surface, shape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/** Monospaced output that keeps up with the newest lines. */
@Composable
private fun Console(output: ConsoleSnapshot, empty: String, tag: String) {
    val scroll = rememberScrollState()
    // Follows the newest output. The length is only known once the text has been laid out.
    LaunchedEffect(scroll) { snapshotFlow { scroll.maxValue }.collect { scroll.scrollTo(it) } }
    // Long output is shown from the end; laying out all of it would be slow.
    val shown = remember(output) {
        val text = output.text.trimEnd('\n')
        val tail = text.takeLast(MAX_CHARACTERS).lines().takeLast(MAX_LINES).joinToString("\n")
        if (output.truncated || tail.length < text.length) "… earlier output is not shown …\n$tail" else tail
    }
    SelectionContainer {
        Text(
            shown.ifEmpty { empty },
            color = if (shown.isEmpty()) KubiColors.muted else KubiColors.ink,
            fontFamily = FontFamily.Monospace,
            fontSize = 13.sp,
            modifier = Modifier.fillMaxWidth().verticalScroll(scroll).testTag(tag),
        )
    }
}

private const val MAX_LINES = 1000
private const val MAX_CHARACTERS = 30_000

@Composable
private fun OutputTab(state: IdeState) {
    if (state.editedSinceRun) {
        Text(
            "ℹ You're still running the version from when you pressed Run. Your changes apply next time.",
            color = KubiColors.ink,
            fontSize = 12.sp,
            modifier = Modifier.background(KubiColors.highlight).padding(4.dp).testTag("stale-run"),
        )
    }
    Console(state.programOutput, "Press Run to see what your program says.", "output")
}

@Composable
private fun BuildTab(state: IdeState) {
    val run = state.runState
    if (run is RunState.BuildFailed) {
        Column(Modifier.verticalScroll(rememberScrollState()).testTag("build-errors")) {
            run.messages.filter { it.severity == Severity.ERROR }.forEach { message ->
                val source = message.source
                Text(
                    // The full message, with the compiler's excerpt, follows below.
                    "⚠ ${message.text.lineSequence().first()}" +
                        if (source != null) "  (click to show the block)" else "",
                    color = KubiColors.problem,
                    fontSize = 13.sp,
                    modifier = if (source != null) Modifier.clickable { state.focusBlock(source) } else Modifier,
                )
            }
            SelectionContainer {
                Text(state.buildOutput.text, color = KubiColors.ink, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            }
        }
    } else {
        Console(state.buildOutput, "Messages from building your program appear here.", "build-output")
    }
}

@Composable
private fun ProblemsTab(state: IdeState) {
    val diagnostics = state.analysis.diagnostics
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("problems"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (diagnostics.isEmpty()) Text("✓ No problems.", color = KubiColors.good, fontSize = 13.sp)
        diagnostics.forEachIndexed { index, diagnostic ->
            val source = diagnostic.source
            ProblemText(
                diagnostic,
                Modifier
                    .fillMaxWidth()
                    .testTag("problem:$index")
                    .focusRing(RoundedCornerShape(6.dp))
                    .clickable(enabled = source != null) { state.focusBlock(source!!) },
            )
        }
    }
}
