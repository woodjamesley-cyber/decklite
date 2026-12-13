package dev.decklite.core.hardware

import dev.decklite.core.config.model.CpuArchitecture
import dev.decklite.core.config.model.GpuVendor
import dev.decklite.core.config.model.ValueSource
import dev.decklite.core.config.model.VulkanVersion
import dev.decklite.core.hardware.normalize.HardwareProfileNormalizer
import dev.decklite.core.hardware.probe.RawProbeData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HardwareProfileNormalizerTest {

    private val normalizer = HardwareProfileNormalizer()

    private fun raw(
        cpuInfo: String? = SAMPLE_CPUINFO,
        memInfo: String? = SAMPLE_MEMINFO,
        possible: String? = "0-7\n",
        properties: Map<String, String> = mapOf(
            "ro.hardware.egl" to "adreno",
            "ro.board.platform" to "blair",
        ),
        vulkanEncoded: Int? = VulkanVersion.encode(1, 2),
        abis: List<String> = listOf("arm64-v8a", "armeabi-v7a"),
        totalRam: Long = 4_100_000_000L,
        availRam: Long = 1_400_000_000L,
        storage: Long = 21_000_000_000L,
        failures: List<String> = emptyList(),
        socManufacturer: String? = "Qualcomm",
        socModel: String? = "SM6375",
    ) = RawProbeData(
        apiLevel = 33,
        kernelVersion = "5.10.198-android13",
        supportedAbis = abis,
        availableProcessors = 6,
        pageSizeBytes = 4096,
        cpuInfoText = cpuInfo,
        memInfoText = memInfo,
        cpuPossibleText = possible,
        socManufacturer = socManufacturer,
        socModel = socModel,
        systemProperties = properties,
        vulkanHardwareVersionEncoded = vulkanEncoded,
        vulkanHardwareLevel = 1,
        vulkanComputeSupported = true,
        glEsVersionEncoded = (3 shl 16) or 2,
        activityTotalRamBytes = totalRam,
        activityAvailableRamBytes = availRam,
        activityThresholdBytes = 400L * 1024 * 1024,
        isLowRamDevice = false,
        availableStorageBytes = storage,
        batteryTemperatureC = 30.5f,
        probeFailures = failures,
    )

    @Test
    fun `normalises a 4 GB adreno device`() {
        val profile = normalizer.normalize(raw(), collectedAtEpochMs = 42)

        assertEquals(33, profile.apiLevel)
        assertEquals(CpuArchitecture.ARM64, profile.cpuArchitecture)
        assertEquals(8, profile.totalCpuCores)
        assertEquals(6, profile.availableProcessors)
        assertEquals(4, profile.pageSizeKb)
        assertEquals(3910L, profile.totalRamMb)
        assertEquals(1335L, profile.availableRamMb)
        assertEquals(20_027L, profile.availableStorageMb)
        assertEquals(GpuVendor.ADRENO, profile.gpuVendor)
        assertEquals(ValueSource.DETECTED, profile.gpuVendorSource)
        assertEquals(VulkanVersion(1, 2), profile.vulkanVersion)
        assertEquals("3.2", profile.openGlEsVersion)
        assertEquals(400L, profile.lowMemoryThresholdMb)
        assertEquals(42L, profile.collectedAtEpochMs)
        assertEquals("Qualcomm Technologies, Inc SM6375", profile.cpuModel)
    }

    @Test
    fun `missing cpuinfo still yields a profile and a warning`() {
        val profile = normalizer.normalize(raw(cpuInfo = null))
        assertNull(profile.cpuModel)
        assertTrue(profile.warnings.any { it.contains("CPU model") })
        assertEquals(8, profile.totalCpuCores)
    }

    @Test
    fun `missing vulkan is reported as unsupported rather than guessed`() {
        val profile = normalizer.normalize(raw(vulkanEncoded = null))
        assertEquals(VulkanVersion.UNKNOWN, profile.vulkanVersion)
        assertTrue(profile.warnings.any { it.contains("Vulkan was not reported") })
    }

    @Test
    fun `arm32 abis map to ARM32`() {
        val profile = normalizer.normalize(raw(abis = listOf("armeabi-v7a", "armeabi")))
        assertEquals(CpuArchitecture.ARM32, profile.cpuArchitecture)
    }

    @Test
    fun `probe failures are preserved as warnings`() {
        val profile = normalizer.normalize(raw(failures = listOf("/proc/meminfo is not readable")))
        assertTrue(profile.warnings.contains("/proc/meminfo is not readable"))
    }

    @Test
    fun `unknown properties produce unknown vendor and no invented renderer`() {
        val profile = normalizer.normalize(
            raw(properties = emptyMap(), socManufacturer = null, socModel = null),
        )
        assertEquals(GpuVendor.UNKNOWN, profile.gpuVendor)
        assertEquals(ValueSource.UNKNOWN, profile.gpuVendorSource)
        assertNull(profile.gpuRendererHint)
        assertTrue(profile.warnings.any { it.contains("GPU vendor could not be identified") })
    }

    @Test
    fun `core count falls back to cpuinfo then activity manager`() {
        // The sysfs list is malformed, so the single processor entry in cpuinfo is used.
        val fromCpuInfo = normalizer.normalize(raw(possible = "garbage"))
        assertEquals(1, fromCpuInfo.totalCpuCores)

        val fromRuntime = normalizer.normalize(raw(possible = null, cpuInfo = null))
        assertEquals(6, fromRuntime.totalCpuCores)
    }

    companion object {
        const val SAMPLE_CPUINFO = """
            processor	: 0
            CPU implementer	: 0x41
            CPU architecture: 8
            Hardware	: Qualcomm Technologies, Inc SM6375
        """

        const val SAMPLE_MEMINFO = """
            MemTotal:        4000000 kB
            MemAvailable:    1400000 kB
        """
    }
}
