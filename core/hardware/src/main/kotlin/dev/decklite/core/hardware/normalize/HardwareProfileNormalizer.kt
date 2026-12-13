package dev.decklite.core.hardware.normalize

import dev.decklite.core.config.model.CpuArchitecture
import dev.decklite.core.config.model.GpuVendor
import dev.decklite.core.config.model.HardwareProfile
import dev.decklite.core.config.model.VulkanVersion
import dev.decklite.core.hardware.gpu.GpuVendorDetector
import dev.decklite.core.hardware.parse.CpuInfoParser
import dev.decklite.core.hardware.parse.CpuTopologyParser
import dev.decklite.core.hardware.parse.MemInfoParser
import dev.decklite.core.hardware.probe.RawProbeData

/**
 * Converts raw probe data into a [HardwareProfile].
 *
 * Pure Kotlin: no Android calls, no clock other than the value it receives, so every rule
 * is unit tested with fixed inputs. Unreadable values stay null or become 0 and add a
 * warning; they are never guessed.
 */
class HardwareProfileNormalizer {

    fun normalize(raw: RawProbeData, collectedAtEpochMs: Long = System.currentTimeMillis()): HardwareProfile {
        val warnings = ArrayList<String>(raw.probeFailures)

        val cpuInfo = CpuInfoParser.parse(raw.cpuInfoText)
        val memInfo = MemInfoParser.parse(raw.memInfoText)
        val architecture = architectureOf(raw.supportedAbis.firstOrNull())

        val topologyCores = CpuTopologyParser.parsePossibleCpus(raw.cpuPossibleText)
        val cores = topologyCores
            ?: cpuInfo.reportedProcessorEntries
            ?: raw.availableProcessors.coerceAtLeast(1)

        val totalRamMb = (raw.activityTotalRamBytes / BYTES_PER_MB).takeIf { it > 0 }
            ?: ((memInfo.totalKb ?: 0L) / 1024)
        if (totalRamMb <= 0) {
            warnings += "Total RAM was not readable from ActivityManager or /proc/meminfo."
        }

        val availableRamMb = (raw.activityAvailableRamBytes / BYTES_PER_MB).takeIf { it > 0 }
            ?: ((memInfo.availableKb ?: 0L) / 1024)
        if (raw.memInfoText.isNullOrBlank()) {
            warnings += "/proc/meminfo is not readable; available RAM comes from ActivityManager only."
        }

        if (cpuInfo.bestModel == null) {
            warnings += "The kernel does not expose a CPU model string. The SoC class stays unknown."
        }

        val eglDriver = raw.systemProperties["ro.hardware.egl"]
        val gpu = GpuVendorDetector.detect(
            socManufacturer = raw.socManufacturer,
            socModel = raw.socModel,
            boardPlatform = raw.systemProperties["ro.board.platform"],
            hardwareEgl = eglDriver,
            vulkanDriverProperty = raw.systemProperties["ro.hardware.vulkan"],
        )
        if (gpu.rendererHint != null) {
            warnings += "The GPU name is a driver hint from system properties. The real " +
                "renderer string needs an EGL context and is read in Phase 3."
        }
        if (gpu.vendor == GpuVendor.UNKNOWN) {
            warnings += "GPU vendor could not be identified from the available properties."
        }

        val vulkan = raw.vulkanHardwareVersionEncoded?.let { VulkanVersion.fromEncoded(it) }
        if (vulkan == null) {
            warnings += "Vulkan was not reported by PackageManager. The device is treated as " +
                "unsupported until the Phase 3 native probe runs."
        }

        val glEs = raw.glEsVersionEncoded?.let { encoded ->
            val major = encoded ushr 16
            val minor = encoded and 0xFFFF
            if (encoded > 0) "$major.$minor" else null
        }

        if (raw.pageSizeBytes == null) {
            warnings += "Page size was not readable."
        }

        return HardwareProfile(
            apiLevel = raw.apiLevel,
            kernelVersion = raw.kernelVersion?.takeIf { it.isNotBlank() },
            cpuArchitecture = architecture,
            supportedAbis = raw.supportedAbis,
            pageSizeKb = raw.pageSizeBytes?.let { it / 1024 },
            availableProcessors = raw.availableProcessors,
            totalCpuCores = cores,
            cpuModel = cpuInfo.bestModel,
            socManufacturer = raw.socManufacturer,
            socModel = raw.socModel,
            totalRamMb = totalRamMb,
            availableRamMb = availableRamMb,
            lowMemoryThresholdMb = raw.activityThresholdBytes?.div(BYTES_PER_MB),
            isLowRamDevice = raw.isLowRamDevice,
            availableStorageMb = raw.availableStorageBytes / BYTES_PER_MB,
            gpuVendor = gpu.vendor,
            gpuVendorSource = gpu.source,
            gpuRendererHint = gpu.rendererHint,
            eglDriver = eglDriver,
            openGlEsVersion = glEs,
            vulkanVersion = vulkan ?: VulkanVersion.UNKNOWN,
            vulkanHardwareLevel = raw.vulkanHardwareLevel,
            vulkanComputeSupported = raw.vulkanComputeSupported,
            vulkanInstanceExtensions = null,
            batteryTemperatureC = raw.batteryTemperatureC,
            collectedAtEpochMs = collectedAtEpochMs,
            warnings = warnings.toList(),
        )
    }

    private fun architectureOf(abi: String?): CpuArchitecture = when (abi) {
        "arm64-v8a" -> CpuArchitecture.ARM64
        "armeabi-v7a", "armeabi" -> CpuArchitecture.ARM32
        "x86_64" -> CpuArchitecture.X86_64
        "x86" -> CpuArchitecture.X86
        else -> CpuArchitecture.OTHER
    }

    companion object {
        const val BYTES_PER_MB = 1024L * 1024L
    }
}
