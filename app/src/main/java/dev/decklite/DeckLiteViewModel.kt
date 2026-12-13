package dev.decklite

import android.app.Application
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
import dev.decklite.core.runtime.install.InstallProgress
import dev.decklite.core.runtime.install.RuntimeState
import dev.decklite.core.runtime.stack.StackProgress
import dev.decklite.core.runtime.stack.StackState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface UiState {
    data object Loading : UiState

    data class Ready(
        val profile: HardwareProfile,
        val config: GeneratedConfig,
        val json: String,
    ) : UiState

    data class Failed(val message: String) : UiState
}

class DeckLiteViewModel(application: Application) : AndroidViewModel(application) {

    private val profiler = HardwareProfiler.create(application)
    private val generator = LowSpecConfigGenerator()
    private val runtimeManager = RuntimeManager.create(application)

    private val _state = MutableStateFlow<UiState>(UiState.Loading)
    val state: StateFlow<UiState> = _state.asStateFlow()

    val runtimeState: StateFlow<RuntimeState> = runtimeManager.state

    val stackState: StateFlow<StackState> = runtimeManager.stackState

    private val _installProgress = MutableStateFlow<InstallProgress?>(null)
    val installProgress: StateFlow<InstallProgress?> = _installProgress.asStateFlow()

    private val _stackProgress = MutableStateFlow<StackProgress?>(null)
    val stackProgress: StateFlow<StackProgress?> = _stackProgress.asStateFlow()

    private val _probeOutput = MutableStateFlow<List<String>>(emptyList())
    val probeOutput: StateFlow<List<String>> = _probeOutput.asStateFlow()

    private var job: Job? = null
    private var runtimeJob: Job? = null

    init {
        refresh()
        refreshRuntime()
        refreshStack()
    }

    fun refresh() {
        job?.cancel()
        job = viewModelScope.launch {
            _state.value = UiState.Loading
            _state.value = try {
                val profile = profiler.profile(forceRefresh = true)
                val paths = RuntimePaths.forBase(getApplication<Application>().filesDir.absolutePath)
                val config = generator.generate(
                    GenerationRequest(profile = profile, paths = paths),
                )
                UiState.Ready(profile, config, ConfigJson.encode(config))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                UiState.Failed(error.message ?: error.javaClass.simpleName)
            }
        }
    }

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
                runtimeManager.install { progress -> _installProgress.value = progress }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _probeOutput.value = listOf("Install failed: ${error.message}")
            } finally {
                _installProgress.value = null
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
                _probeOutput.value = listOf("Probe failed: ${error.message}")
            }
        }
    }

    fun refreshStack() {
        viewModelScope.launch {
            try {
                runtimeManager.refreshStack()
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
            val dxvkTag = (_state.value as? UiState.Ready)?.config?.engine?.dxvkRelease?.tag
            try {
                runtimeManager.installStack(dxvkTag) { progress -> _stackProgress.value = progress }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _probeOutput.value = listOf("Stack install failed: ${error.message}")
            } finally {
                _stackProgress.value = null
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
                _probeOutput.value = listOf("Wine probe failed: ${error.message}")
            }
        }
    }

    fun stopRuntime() {
        runtimeManager.stopAll()
        _installProgress.value = null
        _stackProgress.value = null
        refreshRuntime()
    }

    override fun onCleared() {
        runtimeManager.stopAll()
        super.onCleared()
    }
}
