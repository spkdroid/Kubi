package kubi.tooling

/**
 * Output kept for display. Only the most recent [limit] characters are retained,
 * so a program that prints for ever cannot exhaust memory.
 *
 * Safe to use from several threads.
 */
class ConsoleBuffer(private val limit: Int = 100_000) {
    private val text = StringBuilder()
    private var dropped = false
    private var changes = 0L

    /** Grows every time the contents change, so that viewers can skip unchanged output. */
    val version: Long
        @Synchronized get() = changes

    @Synchronized
    fun append(more: String) {
        if (more.length >= limit) {
            dropped = dropped || text.isNotEmpty() || more.length > limit
            text.setLength(0)
            text.append(more, more.length - limit, more.length)
        } else {
            text.append(more)
            // Trim now and then rather than on every append.
            if (text.length > limit * 2) {
                text.delete(0, text.length - limit)
                dropped = true
            }
        }
        changes++
    }

    @Synchronized
    fun clear() {
        text.setLength(0)
        dropped = false
        changes++
    }

    @Synchronized
    fun snapshot(): ConsoleSnapshot {
        val excess = text.length - limit
        return if (excess > 0) ConsoleSnapshot(text.substring(excess), true)
        else ConsoleSnapshot(text.toString(), dropped)
    }
}

/** @property truncated true when earlier output has been discarded. */
data class ConsoleSnapshot(val text: String, val truncated: Boolean)
