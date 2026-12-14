package kubi.tooling

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kubi.codegen.KotlinSource
import java.nio.file.Files
import java.nio.file.Path
import kotlin.concurrent.thread

sealed interface RunState {
    /** True while a build or a program is in progress. */
    val isActive: Boolean get() = false

    data object Idle : RunState

    data object Building : RunState {
        override val isActive = true
    }

    data object Running : RunState {
        override val isActive = true
    }

    data class Finished(val exitCode: Int) : RunState

    data class BuildFailed(val messages: List<CompilerMessage>, val exitCode: Int) : RunState

    data object Stopped : RunState

    /** Kubi itself could not build or start the program. */
    data class Failed(val detail: String) : RunState
}

/**
 * Builds and runs one program at a time.
 *
 * A run works on the source it was given, so later edits to the document do not
 * affect a program that is already building or running.
 */
class RunController(
    val buildService: BuildService,
    consoleLimit: Int = 100_000,
) : AutoCloseable {
    private val mutableState = MutableStateFlow<RunState>(RunState.Idle)
    val state: StateFlow<RunState> = mutableState.asStateFlow()

    val programOutput = ConsoleBuffer(consoleLimit)
    val buildOutput = ConsoleBuffer(consoleLimit)

    private val lock = Any()
    private var process: ManagedProcess? = null
    private var stopRequested = false
    private var worker: Thread? = null

    /** The source of the current or most recent run. */
    @Volatile
    var source: KotlinSource? = null
        private set

    /** Starts building and running [source]. Returns false if a run is already in progress. */
    fun start(source: KotlinSource): Boolean {
        require(source.isComplete) { "An unfinished program cannot be built." }
        synchronized(lock) {
            if (mutableState.value.isActive) return false
            stopRequested = false
            this.source = source
            programOutput.clear()
            buildOutput.clear()
            mutableState.value = RunState.Building
            worker = thread(isDaemon = true, name = "kubi-run") { execute(source) }
        }
        return true
    }

    /** Stops the current build or program. Does nothing when idle. */
    fun stop() {
        val current = synchronized(lock) {
            if (!mutableState.value.isActive) return
            stopRequested = true
            process
        }
        current?.stop()
    }

    /** Waits for the current run to finish. Returns false if it is still going after [timeoutMillis]. */
    fun await(timeoutMillis: Long): Boolean {
        val thread = synchronized(lock) { worker } ?: return true
        thread.join(timeoutMillis)
        return !thread.isAlive
    }

    override fun close() {
        stop()
        await(10_000)
    }

    private fun execute(source: KotlinSource) {
        var directory: Path? = null
        val result: RunState = try {
            directory = Files.createTempDirectory("kubi-run-")
            buildAndRun(source, directory)
        } catch (e: Exception) {
            RunState.Failed(e.toString())
        } finally {
            synchronized(lock) { process = null }
            directory?.toFile()?.deleteRecursively()
        }
        mutableState.value = result
    }

    private fun buildAndRun(source: KotlinSource, directory: Path): RunState {
        val compilerLog = StringBuilder()
        val compiler = launch {
            buildService.startCompile(source.code, directory) { text ->
                synchronized(compilerLog) { if (compilerLog.length < MAX_LOG) compilerLog.append(text) }
                buildOutput.append(text)
            }
        } ?: return RunState.Stopped
        val buildExit = compiler.await()
        if (isStopRequested()) return RunState.Stopped
        if (buildExit != 0) {
            val log = synchronized(compilerLog) { compilerLog.toString() }
            return RunState.BuildFailed(BuildService.parseMessages(log, source.sourceMap), buildExit)
        }
        buildOutput.append("Build finished.\n")

        val program = launch {
            ManagedProcess.start(buildService.runCommand(directory), directory) { _, text ->
                programOutput.append(text)
            }
        } ?: return RunState.Stopped
        mutableState.value = RunState.Running
        val exitCode = program.await()
        return if (isStopRequested()) RunState.Stopped else RunState.Finished(exitCode)
    }

    /** Starts a process unless a stop has been requested, in which case returns null. */
    private fun launch(start: () -> ManagedProcess): ManagedProcess? = synchronized(lock) {
        if (stopRequested) null else start().also { process = it }
    }

    private fun isStopRequested() = synchronized(lock) { stopRequested }

    private companion object {
        const val MAX_LOG = 1_000_000
    }
}
