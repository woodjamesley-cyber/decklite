package dev.decklite.core.config

import dev.decklite.core.config.env.EnvVarDictionary
import dev.decklite.core.config.generator.GenerationRequest
import dev.decklite.core.config.generator.LowSpecConfigGenerator
import dev.decklite.core.config.model.RuntimePaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Box64LibraryPathTest {

    @Test
    fun `box64 launches point at the bundled x86_64 libraries`() {
        val paths = RuntimePaths.forBase("/data/user/0/dev.decklite/files", gameId = "halo-ce")
        val config = LowSpecConfigGenerator().generate(
            GenerationRequest(profile = TestProfiles.profile(), paths = paths),
        )

        assertEquals(
            "${paths.stackRoot}/box64-x86-libs/usr/lib/box64-x86_64-linux-gnu",
            config.environment.asMap()["BOX64_LD_LIBRARY_PATH"],
        )
    }

    @Test
    fun `the library path variable is documented`() {
        assertTrue(EnvVarDictionary.isSupported("BOX64_LD_LIBRARY_PATH"))
        EnvVarDictionary.validate("BOX64_LD_LIBRARY_PATH", "/opt/decklite/libs")
    }

    @Test
    fun `launch paths follow the guest layout`() {
        val paths = RuntimePaths.forBase("/data/user/0/dev.decklite/files")

        assertTrue(paths.rootfsDir.endsWith("/rootfs/guest"))
        assertEquals("/opt/decklite/wine/bin/wine", paths.wineBinary)
        assertEquals("/opt/decklite/box64/usr/bin/box64", paths.box64Binary)
    }
}
