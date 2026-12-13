package dev.decklite.core.config

import dev.decklite.core.config.generator.GenerationRequest
import dev.decklite.core.config.generator.LowSpecConfigGenerator
import dev.decklite.core.config.json.ConfigJson
import dev.decklite.core.config.model.RuntimePaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigJsonTest {

    private val generator = LowSpecConfigGenerator()
    private val request = GenerationRequest(
        profile = TestProfiles.profile(),
        paths = RuntimePaths.forBase("/data/user/0/dev.decklite/files", "game-1"),
    )

    @Test
    fun `json is stable between runs`() {
        val first = ConfigJson.encode(generator.generate(request))
        val second = ConfigJson.encode(generator.generate(request))
        assertEquals(first, second)
        assertTrue(first.contains("\n"))
        assertTrue(first.contains("\"capability\""))
        assertTrue(first.contains("\"BOX64_DYNAREC_BIGBLOCK\""))
    }

    @Test
    fun `shell export escapes single quotes`() {
        val environment = generator.generate(request).environment
            .let {
                it.copy(
                    entries = it.entries + dev.decklite.core.config.model.EnvEntry(
                        name = "DXVK_FILTER_DEVICE_NAME",
                        value = "it's a gpu",
                        purpose = "test",
                        documentation = "https://example.invalid",
                    ),
                )
            }
        val script = ConfigJson.toShellExports(environment)
        assertTrue(script.contains("export DXVK_FILTER_DEVICE_NAME='it'\\''s a gpu'"))
        assertTrue(script.lines().first().startsWith("export "))
    }
}
