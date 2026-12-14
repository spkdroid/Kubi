package kubi.codegen

import kubi.language.SourceId

/** A stretch of generated code. Lines and columns start at 1; the end is exclusive. */
data class SourceSpan(
    val startLine: Int,
    val startColumn: Int,
    val endLine: Int,
    val endColumn: Int,
    val source: SourceId,
) {
    fun contains(line: Int, column: Int): Boolean {
        val afterStart = line > startLine || (line == startLine && column >= startColumn)
        val beforeEnd = line < endLine || (line == endLine && column < endColumn)
        return afterStart && beforeEnd
    }
}

/** Connects generated code back to what produced it. [spans] are listed innermost first. */
class SourceMap(val spans: List<SourceSpan>) {

    /** What produced the code at this position, preferring the most specific. */
    fun sourceAt(line: Int, column: Int): SourceId? = spans.firstOrNull { it.contains(line, column) }?.source

    fun spansOf(source: SourceId): List<SourceSpan> = spans.filter { it.source == source }
}
