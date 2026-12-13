package dev.decklite

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.decklite.core.config.generator.GenerationRequest
import dev.decklite.core.config.generator.LowSpecConfigGenerator
import dev.decklite.core.config.json.ConfigJson
import dev.decklite.core.config.model.GeneratedConfig
import dev.decklite.core.config.model.HardwareProfile
import dev.decklite.core.config.model.RuntimePaths
import dev.decklite.core.hardware.HardwareProfiler
import dev.decklite.core.runtime.RuntimeManager
import dev.decklite.core.runtime.display.GuestDisplay
import dev.decklite.core.runtime.display.PpmReader
import dev.decklite.core.runtime.install.InstallProgress
import dev.decklite.core.runtime.install.RuntimeState
import dev.decklite.core.runtime.prefix.DxvkDeployment
import dev.decklite.core.runtime.stack.StackProgress
import dev.decklite.core.runtime.stack.StackState
import dev.decklite.core.runtime.steam.SteamAccount
import dev.decklite.core.runtime.steam.SteamController
import dev.decklite.core.runtime.steam.SteamGame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface UiState {
    data object Loading : UiState

    data class Ready(
        val profile: HardwareProfile,
        val config: GeneratedConfig,
        val json: String,
    ) : UiState

    data class Failed(val message: String) : UiState
}

enum class BootStage { STARTING, DEVICE, RUNTIME, READY }

enum class SteamPhase { CHECKING, IDLE, WORKING, LIVE, ERROR }

data class SteamState(
    val phase: SteamPhase = SteamPhase.CHECKING,
    val detail: String = "",
    val setupReady: Boolean = false,
    val steamInstalled: Boolean = false,
    val dxvkVersion: String? = null,
    val account: SteamAccount? = null,
    val games: List<SteamGame> = emptyList(),
    val frame: Bitmap? = null,
    val live: Boolean = false,
) {
    val signedIn: Boolean get() = account != null
}

class DeckLiteViewModel(application: Application) : AndroidViewModel(application) {

    private val profiler = HardwareProfiler.create(application)
    private val generator = LowSpecConfigGenerator()
    private val runtimeManager = RuntimeManager.create(application)
    private val display = GuestDisplay(runtimeManager)
    private val steam = SteamController(runtimeManager, display)

    private val _state = MutableStateFlow<UiState>(UiState.Loading)
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val _bootStage = MutableStateFlow(BootStage.STARTING)
    val bootStage: StateFlow<BootStage> = _bootStage.asStateFlow()

    val runtimeState: StateFlow<RuntimeState> = runtimeManager.state

    val stackState: StateFlow<StackState> = runtimeManager.stackState

    private val _installProgress = MutableStateFlow<InstallProgress?>(null)
    val installProgress: StateFlow<InstallProgress?> = _installProgress.asStateFlow()

    private val _stackProgress = MutableStateFlow<StackProgress?>(null)
    val stackProgress: StateFlow<StackProgress?> = _stackProgress.asStateFlow()

    private val _probeOutput = MutableStateFlow<List<String>>(emptyList())
    val probeOutput: StateFlow<List<String>> = _probeOutput.asStateFlow()

    private val _steamState = MutableStateFlow(SteamState())
    val steamState: StateFlow<SteamState> = _steamState.asStateFlow()

    private var job: Job? = null
    private var runtimeJob: Job? = null
    private var steamJob: Job? = null
    private var frameJob: Job? = null

    /** One capture at a time: the frame loop and a tap must not write the same file together. */
    private val captureMutex = Mutex()

    init {
        boot()
    }

    /**
     * One boot pass: read the device, check the installed pieces, then show the console.
     * The logo stays for at least [MIN_BOOT_MILLIS] so the screen does not flash.
     */
    fun boot() {
        job?.cancel()
        job = viewModelScope.launch {
            val startedAt = System.currentTimeMillis()
            _bootStage.value = BootStage.DEVICE
            try {
                val profile = profiler.profile(forceRefresh = true)
                val paths = RuntimePaths.forBase(getApplication<Application>().filesDir.absolutePath)
                val config = generator.generate(GenerationRequest(profile = profile, paths = paths))
                _state.value = UiState.Ready(profile, config, ConfigJson.encode(config))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _state.value = UiState.Failed(error.message ?: error.javaClass.simpleName)
            }

            _bootStage.value = BootStage.RUNTIME
            runCatching { runtimeManager.refresh() }
            runCatching { runtimeManager.refreshStack() }
            refreshSteamState()

            val elapsed = System.currentTimeMillis() - startedAt
            if (elapsed < MIN_BOOT_MILLIS) delay(MIN_BOOT_MILLIS - elapsed)
            _bootStage.value = BootStage.READY
        }
    }

    fun refresh() = boot()

    fun refreshRuntime() {
        viewModelScope.launch {
            try {
                runtimeManager.refresh()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _probeOutput.value = listOf("Runtime check failed: ${error.message}")
            }
        }
    }

    fun installRuntime() {
        if (_installProgress.value != null) return
        runtimeJob?.cancel()
        runtimeJob = viewModelScope.launch {
            _probeOutput.value = emptyList()
            try {
                withContext(Dispatchers.IO) { runtimeManager.install { progress -> _installProgress.value = progress } }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _probeOutput.value = listOf("Install failed: ${readableError(error)}")
            } finally {
                _installProgress.value = null
                runCatching { runtimeManager.refresh() }
            }
        }
    }

    fun probeRuntime() {
        if (runtimeJob?.isActive == true) return
        runtimeJob = viewModelScope.launch {
            _probeOutput.value = listOf("Starting PRoot probe…")
            try {
                val result = runtimeManager.probe()
                _probeOutput.value = buildList {
                    add("Exit code: ${result.exitCode}")
                    addAll(result.output)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _probeOutput.value = listOf("Probe failed: ${readableError(error)}")
            }
        }
    }

    fun refreshStack() {
        viewModelScope.launch {
            try {
                runtimeManager.refreshStack()
                refreshSteamState()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _probeOutput.value = listOf("Stack check failed: ${error.message}")
            }
        }
    }

    fun installStack() {
        if (_stackProgress.value != null) return
        runtimeJob?.cancel()
        runtimeJob = viewModelScope.launch {
            _probeOutput.value = emptyList()
            try {
                withContext(Dispatchers.IO) {
                    runtimeManager.installStack(dxvkTag()) { progress -> _stackProgress.value = progress }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _probeOutput.value = listOf("Stack install failed: ${readableError(error)}")
            } finally {
                _stackProgress.value = null
                runCatching { runtimeManager.refreshStack() }
                refreshSteamState()
            }
        }
    }

    fun probeWine() {
        if (runtimeJob?.isActive == true) return
        runtimeJob = viewModelScope.launch {
            _probeOutput.value = listOf("Starting Box64 + Wine probe…")
            try {
                val result = runtimeManager.probeWine()
                _probeOutput.value = buildList {
                    add("Exit code: ${result.exitCode}")
                    addAll(result.output)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _probeOutput.value = listOf("Wine probe failed: ${readableError(error)}")
            }
        }
    }

    fun stopRuntime() {
        runtimeManager.stopAll()
        _installProgress.value = null
        _stackProgress.value = null
        frameJob?.cancel()
        _steamState.update { it.copy(live = false, frame = null) }
        display.stop()
        refreshRuntime()
    }

    fun refreshSteamState() {
        val prefix = steam.prefix
        val account = runCatching { steam.accounts().firstOrNull() }.getOrNull()
        val games = runCatching { steam.games() }.getOrNull().orEmpty()
        _steamState.update { current ->
            current.copy(
                setupReady = prefix.isCreated() && prefix.steamInstalled(),
                steamInstalled = prefix.steamInstalled(),
                dxvkVersion = DxvkDeployment.installedVersion(prefix.dir),
                account = account,
                games = games,
                phase = if (current.phase == SteamPhase.WORKING) current.phase else SteamPhase.IDLE,
            )
        }
    }

    /**
     * Installs everything Steam needs, in order, with one button: Linux runtime, Wine stack
     * and DXVK, the virtual screen, the Wine prefix, and the Steam client itself.
     */
    fun setUpEverything() {
        if (_steamState.value.phase == SteamPhase.WORKING) return
        steamJob?.cancel()
        steamJob = viewModelScope.launch {
            _steamState.update { it.copy(phase = SteamPhase.WORKING, detail = "Checking installed files") }
            try {
                withContext(Dispatchers.IO) {
                    if (runtimeManager.refresh() !is RuntimeState.Ready) {
                        _steamState.update { it.copy(detail = "Installing the Linux runtime (about 103 MB)") }
                        runtimeManager.install { progress -> _installProgress.value = progress }
                        _installProgress.value = null
                    }
                    val runtime = runtimeManager.refresh()
                    if (runtime !is RuntimeState.Ready) {
                        throw IllegalStateException(
                            "The Linux runtime is not ready: " + (runtime as? RuntimeState.Broken)?.reason,
                        )
                    }

                    if (runtimeManager.refreshStack() !is StackState.Complete) {
                        _steamState.update { it.copy(detail = "Installing the Wine stack (about 137 MB)") }
                        runtimeManager.installStack(dxvkTag()) { progress -> _stackProgress.value = progress }
                        _stackProgress.value = null
                    }
                    if (runtimeManager.refreshStack() !is StackState.Complete) {
                        throw IllegalStateException("The Wine stack did not install")
                    }

                    _steamState.update { it.copy(detail = "Installing the virtual screen (Debian packages)") }
                    if (!display.ensureInstalled()) {
                        throw IllegalStateException("The display packages did not install. Check the network.")
                    }
                    _steamState.update { it.copy(detail = "Starting the virtual screen") }
                    if (!display.start()) throw IllegalStateException("Xvfb did not start")

                    _steamState.update { it.copy(detail = "Creating the Wine prefix") }
                    steam.ensurePrefix()

                    _steamState.update { it.copy(detail = "Copying DXVK into the prefix") }
                    val dxvkTag = dxvkTag()
                    val deployed = steam.deployDxvk(dxvkTag)
                    if (deployed == null) {
                        throw IllegalStateException("The DXVK build for $dxvkTag is not installed")
                    }

                    _steamState.update { it.copy(detail = "Downloading the Steam installer") }
                    _steamState.update { it.copy(detail = "Installing Steam (silent setup)") }
                    if (!steam.installSteam()) {
                        throw IllegalStateException(
                            "Steam setup finished but steam.exe was not found. Check the log and retry.",
                        )
                    }
                }
                refreshSteamState()
                _steamState.update {
                    it.copy(
                        phase = SteamPhase.IDLE,
                        detail = "Steam is installed. Start it and sign in with a QR code.",
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _installProgress.value = null
                _stackProgress.value = null
                _steamState.update {
                    it.copy(phase = SteamPhase.ERROR, detail = readableError(error))
                }
            }
        }
    }

    /** Starts Steam on the virtual screen and the frame loop. */
    fun startSteam() {
        if (_steamState.value.phase == SteamPhase.WORKING || _steamState.value.live) return
        steamJob?.cancel()
        steamJob = viewModelScope.launch {
            _steamState.update { it.copy(phase = SteamPhase.WORKING, detail = "Starting the virtual screen") }
            try {
                withContext(Dispatchers.IO) {
                    if (!display.running) {
                        if (!display.ensureInstalled()) throw IllegalStateException("The display packages are missing")
                        if (!display.start()) throw IllegalStateException("Xvfb did not start")
                    }
                    _steamState.update { it.copy(detail = "Starting Steam") }
                    if (!steam.launchSteam()) throw IllegalStateException("Steam did not start")
                }
                _steamState.update {
                    it.copy(
                        phase = SteamPhase.LIVE,
                        live = true,
                        detail = "Steam is starting. The first start can take a minute.",
                    )
                }
                startFrameLoop()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _steamState.update { it.copy(phase = SteamPhase.ERROR, detail = readableError(error)) }
            }
        }
    }

    fun launchGame(appId: Long) {
        steamJob?.cancel()
        steamJob = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (!display.running && !display.start()) {
                        throw IllegalStateException("Xvfb did not start")
                    }
                    if (!steam.launchGame(appId)) throw IllegalStateException("The game did not start")
                }
                _steamState.update {
                    it.copy(phase = SteamPhase.LIVE, live = true, detail = "Starting the game through Steam")
                }
                startFrameLoop()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _steamState.update { it.copy(phase = SteamPhase.ERROR, detail = readableError(error)) }
            }
        }
    }

    fun stopSteam() {
        steamJob?.cancel()
        frameJob?.cancel()
        runtimeManager.stopAll()
        display.stop()
        _steamState.update {
            it.copy(phase = SteamPhase.IDLE, live = false, frame = null, detail = "Stopped")
        }
    }

    fun refreshFrame() {
        viewModelScope.launch {
            try {
                captureMutex.withLock {
                    val bitmap = withContext(Dispatchers.IO) {
                        if (!display.capture()) return@withContext null
                        val image = PpmReader.read(display.frameFile)
                        Bitmap.createBitmap(image.argb, image.width, image.height, Bitmap.Config.ARGB_8888)
                    }
                    if (bitmap != null) {
                        _steamState.update { it.copy(frame = bitmap) }
                        refreshSteamState()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _steamState.update { it.copy(detail = "Screen capture failed: ${readableError(error)}") }
            }
        }
    }

    fun tapFrame(x: Int, y: Int) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching { display.tap(x, y) } }
            delay(350)
            refreshFrame()
        }
    }

    fun pressKey(name: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching { display.key(name) } }
            delay(250)
            refreshFrame()
        }
    }

    fun typeText(text: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching { display.type(text) } }
            delay(250)
            refreshFrame()
        }
    }

    private fun startFrameLoop() {
        frameJob?.cancel()
        frameJob = viewModelScope.launch {
            while (isActive) {
                val live = _steamState.value.live
                if (!live) break
                refreshFrame()
                delay(FRAME_INTERVAL_MILLIS)
            }
        }
    }

    private fun dxvkTag(): String? =
        (_state.value as? UiState.Ready)?.config?.engine?.dxvkRelease?.tag

    private fun readableError(error: Throwable): String =
        error.message ?: error.javaClass.simpleName

    override fun onCleared() {
        runtimeManager.stopAll()
        super.onCleared()
    }

    companion object {
        const val MIN_BOOT_MILLIS = 1500L
        const val FRAME_INTERVAL_MILLIS = 1200L
    }
}
