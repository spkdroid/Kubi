package kubi.tooling

import java.io.IOException
import java.io.InputStream
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

enum class OutputStream { STDOUT, STDERR }

/**
 * A child process whose output is read continuously and which can be stopped
 * together with the processes it started.
 *
 * Arguments are passed to the operating system as a list; no shell is involved.
 * Separating processes controls their lifetime. It is not a security sandbox.
 */
class ManagedProcess private constructor(
    private val process: Process,
    onOutput: (OutputStream, String) -> Unit,
) {
    private val readers = listOf(
        reader(process.inputStream, OutputStream.STDOUT, onOutput),
        reader(process.errorStream, OutputStream.STDERR, onOutput),
    )

    val isAlive: Boolean get() = process.isAlive

    val pid: Long get() = process.pid()

    /** Waits for the process to end and for its output to be delivered. */
    fun await(): Int {
        val exitCode = process.waitFor()
        // A grandchild can hold the pipes open, so don't wait for it for ever.
        readers.forEach { it.join(DRAIN_MILLIS) }
        return exitCode
    }

    /** Ends the process and its descendants. Safe to call more than once. */
    fun stop() {
        val descendants = process.descendants().toList()
        process.destroy()
        descendants.forEach { it.destroy() }
        if (!process.waitFor(GRACE_MILLIS, TimeUnit.MILLISECONDS)) process.destroyForcibly()
        descendants.filter { it.isAlive }.forEach { it.destroyForcibly() }
    }

    // Reads blocks of characters, not lines: a program printing without line
    // breaks must not grow an ever larger buffer.
    private fun reader(stream: InputStream, kind: OutputStream, onOutput: (OutputStream, String) -> Unit) =
        thread(isDaemon = true, name = "kubi-output-${kind.name.lowercase()}") {
            val buffer = CharArray(8192)
            try {
                stream.reader(Charsets.UTF_8).use { reader ->
                    while (true) {
                        val count = reader.read(buffer)
                        if (count < 0) break
                        onOutput(kind, String(buffer, 0, count))
                    }
                }
            } catch (_: IOException) {
                // The stream closes when the process is stopped.
            }
        }

    companion object {
        private const val GRACE_MILLIS = 2000L
        private const val DRAIN_MILLIS = 2000L

        fun start(
            command: List<String>,
            directory: Path,
            environment: Map<String, String> = emptyMap(),
            onOutput: (OutputStream, String) -> Unit,
        ): ManagedProcess {
            val builder = ProcessBuilder(command).directory(directory.toFile())
            builder.environment().putAll(environment)
            val process = builder.start()
            // Programs cannot ask for input yet, so give them end-of-input at once.
            process.outputStream.close()
            return ManagedProcess(process, onOutput)
        }
    }
}
