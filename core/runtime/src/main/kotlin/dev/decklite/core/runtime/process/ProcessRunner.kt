package dev.decklite.core.runtime.process

import dev.decklite.core.runtime.proot.ProotInvocation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

/**
 * A running PRoot process. Output is streamed into a log file and into [output] so the UI
 * can show the last lines without reading the file.
 */
class ManagedProcess internal constructor(
    val invocation: ProotInvocation,
    private val process: Process,
    val logFile: File,
    private val scope: CoroutineScope,
) {

    private val _output = MutableStateFlow<List<String>>(emptyList())
    val output: StateFlow<List<String>> = _output.asStateFlow()

    private val _exitCode = MutableStateFlow<Int?>(null)
    val exitCode: StateFlow<Int?> = _exitCode.asStateFlow()

    @Volatile
    var isRunning: Boolean = true
        private set

    private var pump: Job? = null

    internal fun start() {
        pump = scope.launch {
            logFile.parentFile?.mkdirs()
            try {
                logFile.bufferedWriter().use { writer ->
                    writer.write("# ${invocation.displayCommand}")
                    writer.newLine()
                    process.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach { line ->
                            writer.write(line)
                            writer.newLine()
                            writer.flush()
                            append(line)
                        }
                    }
                }
            } catch (error: IOException) {
                append("[decklite] log error: ${error.javaClass.simpleName}")
            } finally {
                val code = try {
                    process.waitFor()
                } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    -1
                }
                _exitCode.value = code
                isRunning = false
                append("[decklite] process exited with code $code")
            }
        }
    }

    private fun append(line: String) {
        _output.value = (_output.value + line).takeLast(MAX_LINES)
    }

    suspend fun awaitExit(): Int {
        pump?.join()
        return _exitCode.value ?: -1
    }

    fun stop() {
        if (!isRunning) return
        process.destroy()
    }

    companion object {
        private const val MAX_LINES = 400
    }
}

/** Starts PRoot processes with a clean environment. */
class ProcessRunner(private val logsDir: File) {

    fun start(invocation: ProotInvocation, scope: CoroutineScope, logName: String): ManagedProcess {
        val builder = ProcessBuilder(invocation.argv)
            .directory(invocation.workingDirectory)
            .redirectErrorStream(true)
        val environment = builder.environment()
        environment.clear()
        environment.putAll(invocation.environment)
        val process = builder.start()
        val log = File(logsDir, "$logName.log")
        return ManagedProcess(invocation, process, log, scope).also { it.start() }
    }
}
