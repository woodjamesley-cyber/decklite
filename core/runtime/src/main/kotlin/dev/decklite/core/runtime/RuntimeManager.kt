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
import dev.decklite.core.runtime.session.GuestSession
import dev.decklite.core.runtime.stack.StackInstaller
import dev.decklite.core.runtime.stack.StackManifest
import dev.decklite.core.runtime.stack.StackGuestPaths
import dev.decklite.core.runtime.stack.StackProgress
import dev.decklite.core.runtime.stack.StackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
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
    override val layout: RuntimeLayout,
    private val installer: RuntimeInstaller,
    private val runner: ProcessRunner,
    private val scope: CoroutineScope,
) : GuestSession {

    private val installMutex = Mutex()
    private val running = LinkedHashMap<String, ManagedProcess>()

    private val _state = MutableStateFlow<RuntimeState>(RuntimeState.NotInstalled)
    val state: StateFlow<RuntimeState> = _state.asStateFlow()

    private val stackInstaller = StackInstaller(layout, ResumableDownloader())

    private val _stackState = MutableStateFlow(stackInstaller.status())
    val stackState: StateFlow<StackState> = _stackState.asStateFlow()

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
                // A failed download is not a broken install. Recompute the real state, so a
                // device that is already installed keeps reporting Ready and the user can
                // retry the network step without a misleading "broken" label.
                val current = installer.status()
                _state.value = current
                throw error
            }
            _state.value = result
            return result
        }
    }

    suspend fun uninstall(): RuntimeState {
        installer.uninstall()
        return refresh()
    }

    suspend fun refreshStack(): StackState {
        val state = stackInstaller.status()
        _stackState.value = state
        return state
    }

    /**
     * Installs Box64, the x86_64 libraries, Wine and the DXVK build for this device.
     * [dxvkTag] is the release chosen for the device Vulkan level; it may be null.
     */
    suspend fun installStack(
        dxvkTag: String?,
        onProgress: (StackProgress) -> Unit = {},
    ): StackState {
        val ids = StackManifest.REQUIRED_IDS + listOfNotNull(StackManifest.dxvkIdForTag(dxvkTag))
        val state = try {
            stackInstaller.install(ids, onProgress)
        } catch (error: Exception) {
            val current = stackInstaller.status()
            _stackState.value = current
            throw error
        }
        _stackState.value = state
        return state
    }

    suspend fun uninstallStack(): StackState {
        stackInstaller.uninstallAll()
        return refreshStack()
    }

    /** Runs `box64 wine --version` inside the guest. Needs the installed stack and runtime. */
    suspend fun probeWine(): ProbeResult {
        if (refresh() !is RuntimeState.Ready) {
            return ProbeResult(-1, listOf("Linux runtime is not ready"))
        }
        if (stackInstaller.status() !is StackState.Complete) {
            return ProbeResult(-1, listOf("Wine stack is not installed"))
        }
        val command = listOf(
            StackGuestPaths.BOX64,
            StackGuestPaths.WINE,
            "--version",
        )
        val process = start(
            command = command,
            logName = "wine-probe",
            extraEnvironment = mapOf("BOX64_LD_LIBRARY_PATH" to StackGuestPaths.BOX64_LIBS),
        ) ?: return ProbeResult(-1, listOf("Cannot start PRoot"))
        val exit = process.awaitExit()
        running.remove("wine-probe")
        return ProbeResult(exit, process.output.value)
    }

    /**
     * Runs one command inside the guest and waits for it, with an optional timeout.
     * Used by the Wine prefix and the display setup, which are short one-shot steps.
     */
    override suspend fun runGuest(
        command: List<String>,
        extraEnvironment: Map<String, String>,
        timeoutMillis: Long,
    ): ProbeResult {
        if (_state.value !is RuntimeState.Ready) {
            return ProbeResult(-1, listOf("The Linux runtime is not installed"))
        }
        val process = start(command, "command", extraEnvironment)
            ?: return ProbeResult(-1, listOf("Cannot start PRoot"))
        val exit = if (timeoutMillis > 0) {
            withTimeoutOrNull(timeoutMillis) { process.awaitExit() }
                ?: run {
                    process.stop()
                    process.awaitExit()
                    -2
                }
        } else {
            process.awaitExit()
        }
        running.remove("command")
        val output = process.output.value
        return ProbeResult(
            exitCode = exit,
            output = if (exit == -2) output + "Command timed out after ${timeoutMillis / 1000} s" else output,
        )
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

    override fun startBackground(
        command: List<String>,
        logName: String,
        extraEnvironment: Map<String, String>,
    ): Boolean = start(command, logName, extraEnvironment) != null

    fun start(
        command: List<String>,
        logName: String = "session",
        extraEnvironment: Map<String, String> = emptyMap(),
    ): ManagedProcess? {
        if (_state.value !is RuntimeState.Ready) return null
        if (!layout.prootBinariesPresent()) return null

        val binds = if (layout.stackDir.isDirectory) {
            ProotCommandBuilder.DEFAULT_BINDS +
                "${layout.stackDir.absolutePath}:${StackGuestPaths.STACK_ROOT}"
        } else {
            ProotCommandBuilder.DEFAULT_BINDS
        }
        val builder = ProotCommandBuilder(
            prootBinary = layout.prootBinary,
            loaderBinary = layout.prootLoader,
            rootfsDir = layout.rootfsDir,
            tmpDir = layout.tmpDir,
            binds = binds,
        )
        val invocation = builder.build(command, extraEnvironment = extraEnvironment)
        val process = runner.start(invocation, scope, logName)
        running[logName] = process
        return process
    }

    fun stopAll() {
        running.values.forEach { it.stop() }
        running.clear()
    }

    companion object {
        const val DEFAULT_COMMAND_TIMEOUT_MS = 600_000L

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
