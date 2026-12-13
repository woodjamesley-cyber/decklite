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

    private val _state = MutableStateFlow<UiState>(UiState.Loading)
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var job: Job? = null

    init {
        refresh()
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
}
