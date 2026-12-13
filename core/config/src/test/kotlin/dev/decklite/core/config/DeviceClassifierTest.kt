package dev.decklite.core.config

import dev.decklite.core.config.classify.DeviceClassifier
import dev.decklite.core.config.model.CapabilityClass
import dev.decklite.core.config.model.CpuArchitecture
import dev.decklite.core.config.model.GpuVendor
import dev.decklite.core.config.model.VulkanVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceClassifierTest {

    @Test
    fun `4 GB adreno device is LOW`() {
        val result = DeviceClassifier.classify(TestProfiles.profile(ramMb = 3700, cores = 4))
        assertEquals(CapabilityClass.LOW, result.capability)
        assertTrue(result.blockingReasons.isEmpty())
    }

    @Test
    fun `6 GB device is BALANCED`() {
        val result = DeviceClassifier.classify(TestProfiles.profile(ramMb = 5700, cores = 6))
        assertEquals(CapabilityClass.BALANCED, result.capability)
    }

    @Test
    fun `8 GB eight core device is HIGH`() {
        val result = DeviceClassifier.classify(TestProfiles.profile(ramMb = 7600, cores = 8))
        assertEquals(CapabilityClass.HIGH, result.capability)
    }

    @Test
    fun `3 GB device is MINIMAL and explained`() {
        val result = DeviceClassifier.classify(TestProfiles.profile(ramMb = 3000, cores = 4))
        assertEquals(CapabilityClass.MINIMAL, result.capability)
        assertTrue(result.notes.any { it.contains("3000 MB") })
    }

    @Test
    fun `32 bit abi is unsupported`() {
        val result = DeviceClassifier.classify(
            TestProfiles.profile(arch = CpuArchitecture.ARM32),
        )
        assertEquals(CapabilityClass.UNSUPPORTED, result.capability)
        assertTrue(result.blockingReasons.any { it.contains("not ARM64") })
    }

    @Test
    fun `vulkan 1_0 is unsupported`() {
        val result = DeviceClassifier.classify(
            TestProfiles.profile(vulkan = VulkanVersion(1, 0)),
        )
        assertEquals(CapabilityClass.UNSUPPORTED, result.capability)
        assertTrue(result.blockingReasons.any { it.contains("below 1.1") })
    }

    @Test
    fun `mali and xclipse devices are supported but noted`() {
        val mali = DeviceClassifier.classify(TestProfiles.profile(vendor = GpuVendor.MALI))
        assertEquals(CapabilityClass.LOW, mali.capability)
        assertTrue(mali.notes.any { it.contains("no Turnip support") })

        val xclipse = DeviceClassifier.classify(TestProfiles.profile(vendor = GpuVendor.XCLIPSE))
        assertEquals(CapabilityClass.LOW, xclipse.capability)
        assertTrue(xclipse.notes.any { it.contains("no Turnip support") })
    }

    @Test
    fun `unknown gpu is supported with a note`() {
        val result = DeviceClassifier.classify(TestProfiles.profile(vendor = GpuVendor.UNKNOWN))
        assertEquals(CapabilityClass.LOW, result.capability)
        assertTrue(result.notes.any { it.contains("could not be identified") })
    }

    @Test
    fun `low ram device adds a note`() {
        val result = DeviceClassifier.classify(TestProfiles.profile(isLowRamDevice = true))
        assertTrue(result.notes.any { it.contains("low RAM") })
    }
}
