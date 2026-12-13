package dev.decklite.core.config

import dev.decklite.core.config.model.CpuArchitecture
import dev.decklite.core.config.model.GpuVendor
import dev.decklite.core.config.model.HardwareProfile
import dev.decklite.core.config.model.ValueSource
import dev.decklite.core.config.model.VulkanVersion

/** Shared builder for test profiles. Values look like real budget-device readouts. */
object TestProfiles {

    fun profile(
        vendor: GpuVendor = GpuVendor.ADRENO,
        ramMb: Long = 3700,
        cores: Int = 4,
        vulkan: VulkanVersion = VulkanVersion(1, 1),
        arch: CpuArchitecture = CpuArchitecture.ARM64,
        pageSizeKb: Int? = 4,
        isLowRamDevice: Boolean = false,
        storageMb: Long = 20_000,
        availableProcessors: Int = cores,
    ): HardwareProfile = HardwareProfile(
        apiLevel = 30,
        kernelVersion = "5.10.198-android13",
        cpuArchitecture = arch,
        supportedAbis = listOf("arm64-v8a", "armeabi-v7a"),
        pageSizeKb = pageSizeKb,
        availableProcessors = availableProcessors,
        totalCpuCores = cores,
        cpuModel = "Qualcomm Technologies, Inc SM6375",
        socManufacturer = "Qualcomm",
        socModel = "SM6375",
        totalRamMb = ramMb,
        availableRamMb = ramMb / 2,
        lowMemoryThresholdMb = 400,
        isLowRamDevice = isLowRamDevice,
        availableStorageMb = storageMb,
        gpuVendor = vendor,
        gpuVendorSource = ValueSource.INFERRED,
        gpuRendererHint = "adreno",
        eglDriver = "adreno",
        openGlEsVersion = "3.2",
        vulkanVersion = vulkan,
        vulkanHardwareLevel = 1,
        vulkanComputeSupported = true,
        vulkanInstanceExtensions = null,
        batteryTemperatureC = 31.5f,
        collectedAtEpochMs = 1_700_000_000_000,
    )
}
