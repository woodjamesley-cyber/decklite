package dev.decklite.core.hardware

import android.content.Context
import dev.decklite.core.config.model.HardwareProfile
import dev.decklite.core.hardware.normalize.HardwareProfileNormalizer
import dev.decklite.core.hardware.probe.AndroidHardwareProbe
import dev.decklite.core.hardware.probe.HardwareProbeSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Entry point for hardware detection.
 *
 * The probe reads the device on [Dispatchers.IO]; the result is cached because the data does
 * not change while the app runs. Call [invalidate] after a system update that can change the
 * profile.
 */
class HardwareProfiler(
    private val probe: HardwareProbeSource,
    private val normalizer: HardwareProfileNormalizer = HardwareProfileNormalizer(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    private val mutex = Mutex()

    @Volatile
    private var cached: HardwareProfile? = null

    suspend fun profile(forceRefresh: Boolean = false): HardwareProfile {
        cached?.takeIf { !forceRefresh }?.let { return it }
        return mutex.withLock {
            val existing = cached
            if (existing != null && !forceRefresh) {
                existing
            } else {
                val profile = withContext(dispatcher) { normalizer.normalize(probe.collect()) }
                cached = profile
                profile
            }
        }
    }

    fun invalidate() {
        cached = null
    }

    companion object {
        fun create(context: Context): HardwareProfiler =
            HardwareProfiler(AndroidHardwareProbe(context.applicationContext))
    }
}
