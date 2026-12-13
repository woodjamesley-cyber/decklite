package dev.decklite.core.config.classify

import dev.decklite.core.config.model.CapabilityClass
import dev.decklite.core.config.model.CpuArchitecture
import dev.decklite.core.config.model.GpuVendor
import dev.decklite.core.config.model.HardwareProfile
import dev.decklite.core.config.model.VulkanVersion

data class Classification(
    val capability: CapabilityClass,
    val notes: List<String>,
    val blockingReasons: List<String>,
)

/**
 * Turns a hardware profile into a capability class with fixed, documented thresholds.
 *
 * Rules:
 *  - ARM64 only: Box64 and FEX translate x86_64 to ARM64, so an ARM32 or x86 host cannot run
 *    Windows binaries through this pipeline.
 *  - Vulkan 1.1 minimum: DXVK 1.10.3, the oldest supported release, needs Vulkan 1.1.
 *  - The RAM and core thresholds are chosen so that a 4 GB device lands in LOW and a 6 GB
 *    device in BALANCED. Android reports usable RAM, which is below the marketing size.
 */
object DeviceClassifier {

    const val MINIMUM_RAM_MB: Long = 3584
    const val BALANCED_RAM_MB: Long = 5120
    const val HIGH_RAM_MB: Long = 7168
    const val HIGH_CORE_COUNT: Int = 8

    val minimumVulkan: VulkanVersion = VulkanVersion(1, 1)

    fun classify(profile: HardwareProfile): Classification {
        val notes = ArrayList<String>()
        val blocking = ArrayList<String>()

        if (profile.cpuArchitecture != CpuArchitecture.ARM64) {
            blocking += "CPU ABI ${profile.cpuArchitecture.abiLabel} is not ARM64. " +
                "x86_64 translation needs an ARM64 device."
        }
        if (profile.vulkanVersion < minimumVulkan) {
            blocking += "Vulkan ${profile.vulkanVersion} is below 1.1. Every supported DXVK " +
                "release needs Vulkan 1.1 or newer."
        }
        if (profile.gpuVendor == GpuVendor.UNKNOWN) {
            notes += "GPU vendor could not be identified. The vendor Vulkan driver is used as is."
        }
        if (profile.gpuVendor == GpuVendor.MALI || profile.gpuVendor == GpuVendor.XCLIPSE) {
            notes += "${profile.gpuVendor.label} has no Turnip support. The vendor Vulkan driver is used."
        }
        if (profile.isLowRamDevice) {
            notes += "Android marks this device as low RAM. Expect the system to kill background apps."
        }
        val pageSize = profile.pageSizeKb
        if (pageSize != null && pageSize !in setOf(4, 16)) {
            notes += "Page size ${pageSize} KiB is unusual. Test Box64 before trusting it."
        }

        if (blocking.isNotEmpty()) {
            return Classification(CapabilityClass.UNSUPPORTED, notes, blocking)
        }

        val cores = profile.totalCpuCores
        val capability = when {
            profile.totalRamMb >= HIGH_RAM_MB && cores >= HIGH_CORE_COUNT -> CapabilityClass.HIGH
            profile.totalRamMb >= BALANCED_RAM_MB -> CapabilityClass.BALANCED
            profile.totalRamMb >= MINIMUM_RAM_MB -> CapabilityClass.LOW
            else -> CapabilityClass.MINIMAL
        }

        if (capability == CapabilityClass.MINIMAL) {
            notes += "Only ${profile.totalRamMb} MB of usable RAM. Wine plus DXVK needs about 2 GB " +
                "for a small game, so start with very old titles."
        }
        if (capability == CapabilityClass.LOW) {
            notes += "Low-memory device class. The balanced and conservative presets are closed to " +
                "the hardware limits."
        }

        return Classification(capability, notes.toList(), emptyList())
    }
}
