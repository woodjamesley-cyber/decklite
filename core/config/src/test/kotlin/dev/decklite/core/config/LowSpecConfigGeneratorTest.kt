package dev.decklite.core.config

import dev.decklite.core.config.generator.GenerationRequest
import dev.decklite.core.config.generator.LowSpecConfigGenerator
import dev.decklite.core.config.json.ConfigJson
import dev.decklite.core.config.model.CapabilityClass
import dev.decklite.core.config.model.CpuArchitecture
import dev.decklite.core.config.model.DxvkRelease
import dev.decklite.core.config.model.GpuVendor
import dev.decklite.core.config.model.GraphicsBackend
import dev.decklite.core.config.model.PerformancePreset
import dev.decklite.core.config.model.RuntimePaths
import dev.decklite.core.config.model.RuntimeVerification
import dev.decklite.core.config.model.TranslationBackend
import dev.decklite.core.config.model.VulkanVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LowSpecConfigGeneratorTest {

    private val generator = LowSpecConfigGenerator()
    private val paths = RuntimePaths.forBase("/data/user/0/dev.decklite/files", gameId = "halo-ce")

    private fun request(
        profile: dev.decklite.core.config.model.HardwareProfile = TestProfiles.profile(),
        preset: PerformancePreset = PerformancePreset.BALANCED,
        translator: TranslationBackend = TranslationBackend.BOX64,
        runtime: RuntimeVerification = RuntimeVerification.NONE,
        graphicsOverride: GraphicsBackend? = null,
        diagnostics: Boolean = false,
        overrides: Map<String, String> = emptyMap(),
    ) = GenerationRequest(
        profile = profile,
        paths = paths,
        preset = preset,
        preferredTranslator = translator,
        runtime = runtime,
        graphicsOverride = graphicsOverride,
        diagnostics = diagnostics,
        gameOverrides = overrides,
    )

    @Test
    fun `adreno 6 GB device plans turnip and dxvk 1_10_3 for vulkan 1_2`() {
        val config = generator.generate(
            request(
                TestProfiles.profile(ramMb = 5700, cores = 8, vulkan = VulkanVersion(1, 2)),
            ),
        )

        assertEquals(CapabilityClass.BALANCED, config.capability)
        assertEquals(GraphicsBackend.TURNIP, config.engine.graphics)
        assertEquals(DxvkRelease.DXVK_1_10_3, config.engine.dxvkRelease)
        assertEquals(6, config.cpu.guestThreads)
        // The ICD is not installed in Phase 1, so the vendor driver must stay selected.
        assertNull(config.engine.vulkanIcdFile)
        assertFalse(config.environment.names.contains("VK_DRIVER_FILES"))
        assertTrue(config.engine.graphicsRequiresRuntimeValidation)
    }

    @Test
    fun `mali device keeps the vendor vulkan driver`() {
        val config = generator.generate(request(TestProfiles.profile(vendor = GpuVendor.MALI)))

        assertEquals(GraphicsBackend.SYSTEM_VULKAN, config.engine.graphics)
        assertNull(config.engine.vulkanIcdFile)
        assertFalse(config.environment.names.contains("VK_DRIVER_FILES"))
        assertFalse(config.engine.graphicsRequiresRuntimeValidation)
    }

    @Test
    fun `turnip is refused for mali even when requested`() {
        val config = generator.generate(
            request(
                TestProfiles.profile(vendor = GpuVendor.MALI),
                graphicsOverride = GraphicsBackend.TURNIP,
            ),
        )
        assertEquals(GraphicsBackend.SYSTEM_VULKAN, config.engine.graphics)
        assertTrue(config.warnings.any { it.contains("Turnip needs an Adreno GPU") })
    }

    @Test
    fun `xclipse with vulkan 1_3 selects dxvk 2_7_1`() {
        val config = generator.generate(
            request(
                TestProfiles.profile(
                    vendor = GpuVendor.XCLIPSE,
                    ramMb = 5700,
                    cores = 8,
                    vulkan = VulkanVersion(1, 3),
                ),
            ),
        )
        assertEquals(GraphicsBackend.SYSTEM_VULKAN, config.engine.graphics)
        assertEquals(DxvkRelease.DXVK_2_7_1, config.engine.dxvkRelease)
    }

    @Test
    fun `vulkan 1_1 caps dxvk at 1_10_3`() {
        val config = generator.generate(request(TestProfiles.profile(vulkan = VulkanVersion(1, 1))))
        assertEquals(DxvkRelease.DXVK_1_10_3, config.engine.dxvkRelease)
    }

    @Test
    fun `vulkan 1_0 produces no dxvk and a blocking warning`() {
        val config = generator.generate(request(TestProfiles.profile(vulkan = VulkanVersion(1, 0))))
        assertEquals(CapabilityClass.UNSUPPORTED, config.capability)
        assertNull(config.engine.dxvkRelease)
        assertTrue(config.warnings.any { it.contains("below 1.1") })
        assertFalse(config.environment.names.contains("WINEDLLOVERRIDES"))
    }

    @Test
    fun `arm32 host is unsupported and still produces a safe config`() {
        val config = generator.generate(
            request(TestProfiles.profile(arch = CpuArchitecture.ARM32)),
        )
        assertEquals(CapabilityClass.UNSUPPORTED, config.capability)
        assertTrue(config.warnings.any { it.contains("not ARM64") })
        assertTrue(config.cpu.guestThreads in 2..6)
    }

    @Test
    fun `performance preset is downgraded on a minimal device`() {
        val config = generator.generate(
            request(
                TestProfiles.profile(ramMb = 3000, cores = 4),
                preset = PerformancePreset.PERFORMANCE,
            ),
        )
        assertEquals(PerformancePreset.BALANCED, config.memory.preset)
        assertEquals("1", config.environment.asMap()["BOX64_DYNAREC_STRONGMEM"])
        assertTrue(config.warnings.any { it.contains("Preset PERFORMANCE") })
    }

    @Test
    fun `conservative preset lowers threads and raises memory safety`() {
        val config = generator.generate(
            request(
                TestProfiles.profile(ramMb = 3700, cores = 6),
                preset = PerformancePreset.CONSERVATIVE,
            ),
        )
        assertEquals(3, config.cpu.guestThreads)
        val env = config.environment.asMap()
        assertEquals("3", env["BOX64_MAXCPU"])
        assertEquals("2", env["BOX64_DYNAREC_SAFEFLAGS"])
        assertEquals("2", env["BOX64_DYNAREC_STRONGMEM"])
        assertEquals("1", env["BOX64_DYNAREC_BIGBLOCK"])
    }

    @Test
    fun `box64 thread limit never exceeds six and never goes below two`() {
        val eightCore = generator.generate(request(TestProfiles.profile(ramMb = 7600, cores = 8)))
        assertEquals(6, eightCore.cpu.guestThreads)

        val twoCore = generator.generate(request(TestProfiles.profile(ramMb = 2000, cores = 2)))
        assertEquals(2, twoCore.cpu.guestThreads)
        assertEquals("2", twoCore.environment.asMap()["BOX64_MAXCPU"])
    }

    @Test
    fun `environment is sorted and only uses documented variables`() {
        val config = generator.generate(request())
        val names = config.environment.names
        assertEquals(names.sorted(), names)
        assertTrue(names.contains("WINEPREFIX"))
        assertTrue(names.contains("BOX64_DYNACACHE_LIMIT"))
        assertEquals(paths.winePrefixDir, config.environment.asMap()["WINEPREFIX"])
        assertEquals(paths.dynaCacheDir, config.environment.asMap()["BOX64_DYNACACHE_FOLDER"])
    }

    @Test
    fun `unknown override is rejected with a warning and not emitted`() {
        val config = generator.generate(
            request(overrides = mapOf("BOX64_TURBO_MODE" to "1")),
        )
        assertFalse(config.environment.names.contains("BOX64_TURBO_MODE"))
        assertTrue(config.warnings.any { it.contains("BOX64_TURBO_MODE") })
    }

    @Test
    fun `invalid value of a known override is rejected with a warning`() {
        val config = generator.generate(
            request(overrides = mapOf("BOX64_DYNAREC_BIGBLOCK" to "9")),
        )
        assertEquals("2", config.environment.asMap()["BOX64_DYNAREC_BIGBLOCK"])
        assertTrue(config.warnings.any { it.contains("BOX64_DYNAREC_BIGBLOCK=9") })
    }

    @Test
    fun `valid override replaces the generated value`() {
        val config = generator.generate(
            request(overrides = mapOf("BOX64_LOG" to "3", "BOX64_DYNAREC_BIGBLOCK" to "0")),
        )
        assertEquals("3", config.environment.asMap()["BOX64_LOG"])
        assertEquals("0", config.environment.asMap()["BOX64_DYNAREC_BIGBLOCK"])
    }

    @Test
    fun `fex without a verified binary falls back to box64`() {
        val config = generator.generate(request(translator = TranslationBackend.FEX))
        assertEquals(TranslationBackend.BOX64, config.engine.translator)
        assertTrue(config.warnings.any { it.contains("Falling back to Box64") })
    }

    @Test
    fun `fex with a verified binary emits only fex variables`() {
        val config = generator.generate(
            request(
                translator = TranslationBackend.FEX,
                runtime = RuntimeVerification(fexAvailable = true, fexVersion = "FEX-2608"),
            ),
        )
        assertEquals(TranslationBackend.FEX, config.engine.translator)
        val names = config.environment.names
        assertTrue(names.contains("FEX_ROOTFS"))
        assertTrue(names.contains("FEX_TSOENABLED"))
        assertFalse(names.contains("BOX64_DYNAREC"))
        assertEquals(paths.fexRootfsDir, config.environment.asMap()["FEX_ROOTFS"])
    }

    @Test
    fun `diagnostics adds dxvk hud and verbose logging`() {
        val quiet = generator.generate(request()).environment.asMap()
        assertFalse(quiet.containsKey("DXVK_HUD"))
        assertEquals("none", quiet["DXVK_LOG_LEVEL"])

        val verbose = generator.generate(request(diagnostics = true)).environment.asMap()
        assertEquals("fps,frametimes", verbose["DXVK_HUD"])
        assertEquals("info", verbose["DXVK_LOG_LEVEL"])
        assertEquals("2", verbose["BOX64_LOG"])
    }

    @Test
    fun `shader cache is capped by free storage`() {
        val config = generator.generate(request(TestProfiles.profile(storageMb = 500)))
        assertTrue(config.shaderCache.sizeLimitMb <= 50)
        assertTrue(config.warnings.any { it.contains("free storage") })
    }

    @Test
    fun `output is deterministic and independent of override order`() {
        val first = generator.generate(
            request(overrides = linkedMapOf("BOX64_LOG" to "1", "DXVK_LOG_LEVEL" to "warn")),
        )
        val second = generator.generate(
            request(overrides = linkedMapOf("DXVK_LOG_LEVEL" to "warn", "BOX64_LOG" to "1")),
        )
        assertEquals(ConfigJson.encode(first), ConfigJson.encode(second))
    }

    @Test
    fun `repeated generation gives an identical profile`() {
        val profile = TestProfiles.profile(vulkan = VulkanVersion(1, 2))
        val a = generator.generate(GenerationRequest(profile, paths))
        val b = generator.generate(GenerationRequest(profile, paths))
        assertEquals(ConfigJson.encode(a), ConfigJson.encode(b))
    }

    @Test
    fun `game id cannot escape the prefix directory`() {
        val error = runCatching { RuntimePaths.forBase("/data", "../../etc") }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }
}
