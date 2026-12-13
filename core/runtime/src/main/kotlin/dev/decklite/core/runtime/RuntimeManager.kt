package dev.decklite.core.runtime

import android.content.Context
import dev.decklite.core.runtime.install.InstallProgress
import dev.decklite.core.runtime.install.RuntimeInstaller
import dev.decklite.core.runtime.install.RuntimeLayout
import dev.decklite.core.runtime.install.RuntimeState
import dev.decklite.core.runtime.net.ResumableDownloader
import dev.decklite.core.runtime.process.ManagedProcess
import dev.decklite.core.runtime.process.ProcessRunner
import dev.decklite.core.runtime.proot.ProotCommandBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

data class ProbeResult(
    val exitCode: Int,
    val output: List<String>,
) {
    val succeeded: Boolean get() = exitCode == 0
}

/**
 * Owns the runtime lifecycle: install, verify, start one PRoot session and stop it.
 *
 * A missing PRoot binary is reported as [RuntimeState.Broken] with the build step that fixes
 * it, instead of a generic error. Only one install can run at a time.
 */
class RuntimeManager(
    private val layout: RuntimeLayout,
    private val installer: RuntimeInstaller,
    private val runner: ProcessRunner,
    private val scope: CoroutineScope,
) {

    private val installMutex = Mutex()
    private val running = LinkedHashMap<String, ManagedProcess>()

    private val _state = MutableStateFlow<RuntimeState>(RuntimeState.NotInstalled)
    val state: StateFlow<RuntimeState> = _state.asStateFlow()

    suspend fun refresh(): RuntimeState {
        installer.discardStaging()
        val state = when {
            !layout.prootBinariesPresent() -> RuntimeState.Broken(
                "PRoot is not packaged in this APK. Run tools/fetch-runtime.sh and rebuild.",
            )

            else -> installer.status()
        }
        _state.value = state
        return state
    }

    suspend fun install(onProgress: (InstallProgress) -> Unit = {}): RuntimeState {
        installMutex.withLock {
            val result = try {
                installer.install(onProgress)
            } catch (error: Exception) {
                val broken = RuntimeState.Broken(error.message ?: error.javaClass.simpleName)
                _state.value = broken
                return broken
            }
            _state.value = result
            return result
        }
    }

    suspend fun uninstall(): RuntimeState {
        installer.uninstall()
        return refresh()
    }

    /** Runs a command inside the installed root filesystem and returns its output. */
    suspend fun probe(): ProbeResult {
        val state = refresh()
        if (state !is RuntimeState.Ready) {
            return ProbeResult(exitCode = -1, output = listOf("Runtime is not ready: $state"))
        }
        val process = start(listOf("/bin/sh", "-c", "cat /etc/os-release; uname -m"), "probe")
            ?: return ProbeResult(exitCode = -1, output = listOf("Cannot start PRoot"))
        val exit = process.awaitExit()
        running.remove("probe")
        return ProbeResult(exit, process.output.value)
    }

    fun start(command: List<String>, logName: String = "session"): ManagedProcess? {
        if (_state.value !is RuntimeState.Ready) return null
        if (!layout.prootBinariesPresent()) return null

        val builder = ProotCommandBuilder(
            prootBinary = layout.prootBinary,
            loaderBinary = layout.prootLoader,
            rootfsDir = layout.rootfsDir,
            tmpDir = layout.tmpDir,
        )
        val invocation = builder.build(command)
        val process = runner.start(invocation, scope, logName)
        running[logName] = process
        return process
    }

    fun stopAll() {
        running.values.forEach { it.stop() }
        running.clear()
    }

    companion object {
        fun create(context: Context): RuntimeManager {
            val layout = RuntimeLayout(
                baseDir = context.filesDir,
                nativeLibraryDir = File(context.applicationInfo.nativeLibraryDir),
            )
            layout.ensureDirectories()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val installer = RuntimeInstaller(layout, ResumableDownloader())
            return RuntimeManager(layout, installer, ProcessRunner(layout.logsDir), scope)
        }
    }
}
