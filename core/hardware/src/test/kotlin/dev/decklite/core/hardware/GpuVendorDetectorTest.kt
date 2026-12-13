package dev.decklite.core.hardware

import dev.decklite.core.config.model.GpuVendor
import dev.decklite.core.config.model.ValueSource
import dev.decklite.core.hardware.gpu.GpuVendorDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GpuVendorDetectorTest {

    @Test
    fun `adreno named by the egl driver is detected`() {
        val result = GpuVendorDetector.detect(
            socManufacturer = "Qualcomm",
            socModel = "SM6375",
            boardPlatform = "blair",
            hardwareEgl = "adreno",
            vulkanDriverProperty = null,
        )
        assertEquals(GpuVendor.ADRENO, result.vendor)
        assertEquals(ValueSource.DETECTED, result.source)
        assertEquals("adreno", result.rendererHint)
    }

    @Test
    fun `mediatek platform without driver string is inferred as mali`() {
        val result = GpuVendorDetector.detect(
            socManufacturer = "MediaTek",
            socModel = "MT6765",
            boardPlatform = "mt6765",
            hardwareEgl = null,
            vulkanDriverProperty = null,
        )
        assertEquals(GpuVendor.MALI, result.vendor)
        assertEquals(ValueSource.INFERRED, result.source)
    }

    @Test
    fun `xclipse egl driver wins over exynos brand`() {
        val result = GpuVendorDetector.detect(
            socManufacturer = "Samsung",
            socModel = "Exynos 2200",
            boardPlatform = "exynos2200",
            hardwareEgl = "gen_rd",
            vulkanDriverProperty = "gen_rd",
        )
        assertEquals(GpuVendor.XCLIPSE, result.vendor)
        assertEquals(ValueSource.DETECTED, result.source)
        assertEquals("gen_rd", result.rendererHint)
    }

    @Test
    fun `exynos 2200 without driver string is inferred as xclipse`() {
        val result = GpuVendorDetector.detect(
            socManufacturer = "Samsung",
            socModel = "Exynos 2200",
            boardPlatform = "exynos2200",
            hardwareEgl = null,
            vulkanDriverProperty = null,
        )
        assertEquals(GpuVendor.XCLIPSE, result.vendor)
        assertEquals(ValueSource.INFERRED, result.source)
    }

    @Test
    fun `exynos 850 is inferred as mali`() {
        val result = GpuVendorDetector.detect(
            socManufacturer = "Samsung",
            socModel = "Exynos 850",
            boardPlatform = "exynos850",
            hardwareEgl = null,
            vulkanDriverProperty = null,
        )
        assertEquals(GpuVendor.MALI, result.vendor)
    }

    @Test
    fun `powervr is detected from the egl driver`() {
        val result = GpuVendorDetector.detect(
            socManufacturer = "Unisoc",
            socModel = "T310",
            boardPlatform = "ums312",
            hardwareEgl = "powervr",
            vulkanDriverProperty = null,
        )
        assertEquals(GpuVendor.POWERVR, result.vendor)
        assertEquals(ValueSource.DETECTED, result.source)
    }

    @Test
    fun `unknown stays unknown without evidence`() {
        val result = GpuVendorDetector.detect(null, null, null, null, null)
        assertEquals(GpuVendor.UNKNOWN, result.vendor)
        assertEquals(ValueSource.UNKNOWN, result.source)
        assertTrue(result.evidence.isEmpty())
    }

    @Test
    fun `evidence lists what was used`() {
        val result = GpuVendorDetector.detect(
            socManufacturer = "Qualcomm",
            socModel = "SM8250",
            boardPlatform = "kona",
            hardwareEgl = "adreno",
            vulkanDriverProperty = "adreno",
        )
        assertTrue(result.evidence.any { it.startsWith("ro.hardware.egl=") })
        assertTrue(result.evidence.any { it.startsWith("ro.board.platform=") })
    }
}
