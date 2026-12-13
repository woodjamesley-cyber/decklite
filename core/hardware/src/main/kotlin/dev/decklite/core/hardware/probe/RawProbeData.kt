package dev.decklite.core.hardware.probe

/**
 * A flat snapshot of everything that can be read from the device without root.
 * It uses no Android types so the normaliser can be unit tested on a plain JVM.
 */
data class RawProbeData(
    val apiLevel: Int,
    val kernelVersion: String?,
    val supportedAbis: List<String>,
    val availableProcessors: Int,
    val pageSizeBytes: Int?,
    val cpuInfoText: String?,
    val memInfoText: String?,
    val cpuPossibleText: String?,
    val socManufacturer: String?,
    val socModel: String?,
    /** Values from `getprop` for the keys listed in [AndroidHardwareProbe.PROPERTY_KEYS]. */
    val systemProperties: Map<String, String>,
    val vulkanHardwareVersionEncoded: Int?,
    val vulkanHardwareLevel: Int?,
    val vulkanComputeSupported: Boolean,
    val glEsVersionEncoded: Int?,
    val activityTotalRamBytes: Long,
    val activityAvailableRamBytes: Long,
    val activityThresholdBytes: Long?,
    val isLowRamDevice: Boolean,
    val availableStorageBytes: Long,
    val batteryTemperatureC: Float?,
    val probeFailures: List<String> = emptyList(),
)

interface HardwareProbeSource {
    fun collect(): RawProbeData
}
