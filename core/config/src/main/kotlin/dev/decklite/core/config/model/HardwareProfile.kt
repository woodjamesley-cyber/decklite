package dev.decklite.core.config.model

import kotlinx.serialization.Serializable

/**
 * Normalised hardware description. Every field is either read from an Android API,
 * read from a readable proc/sys file, or explicitly marked as unknown. No field is
 * filled with a guessed constant.
 */
@Serializable
data class HardwareProfile(
    val apiLevel: Int,
    val kernelVersion: String?,
    val cpuArchitecture: CpuArchitecture,
    val supportedAbis: List<String>,
    val pageSizeKb: Int?,
    /** `Runtime.availableProcessors()`, which respects the current cpuset. */
    val availableProcessors: Int,
    /** Core count from `/sys/devices/system/cpu/possible`, or `availableProcessors` when unreadable. */
    val totalCpuCores: Int,
    val cpuModel: String?,
    val socManufacturer: String?,
    val socModel: String?,
    val totalRamMb: Long,
    val availableRamMb: Long,
    /** `ActivityManager.MemoryInfo.threshold`: the level at which Android starts killing processes. */
    val lowMemoryThresholdMb: Long?,
    val isLowRamDevice: Boolean,
    val availableStorageMb: Long,
    val gpuVendor: GpuVendor,
    val gpuVendorSource: ValueSource,
    /** Renderer-like hint from `ro.hardware.egl`. This is not `GL_RENDERER`. */
    val gpuRendererHint: String?,
    val eglDriver: String?,
    val openGlEsVersion: String?,
    val vulkanVersion: VulkanVersion,
    /** `android.hardware.vulkan.level`, null when the device does not report it. */
    val vulkanHardwareLevel: Int?,
    val vulkanComputeSupported: Boolean,
    /** Instance extension list, or null when it cannot be read without native code (Phase 3). */
    val vulkanInstanceExtensions: List<String>?,
    val batteryTemperatureC: Float?,
    val collectedAtEpochMs: Long,
    val warnings: List<String> = emptyList(),
) {
    val totalRamGb: Double get() = totalRamMb / 1024.0
}
