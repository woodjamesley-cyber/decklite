package dev.decklite.core.runtime

import dev.decklite.core.runtime.proot.ProotCommandBuilder
import dev.decklite.core.runtime.proot.ProotOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ProotCommandBuilderTest {

    private val rootfs = File("/data/user/0/dev.decklite/files/rootfs/guest")
    private val tmp = File("/data/user/0/dev.decklite/files/runtime/tmp")

    private fun builder() = ProotCommandBuilder(
        prootBinary = File("/data/app/lib/arm64/libproot.so"),
        loaderBinary = File("/data/app/lib/arm64/libproot_loader.so"),
        rootfsDir = rootfs,
        tmpDir = tmp,
    )

    @Test
    fun `builds a documented proot command line`() {
        val invocation = builder().build(listOf("/bin/sh", "-c", "cat /etc/os-release"))

        assertEquals("/data/app/lib/arm64/libproot.so", invocation.argv.first())
        assertTrue(invocation.argv.containsAll(listOf("--kill-on-exit", "-r", "-w", "-0", "-b")))
        assertEquals(rootfs.absolutePath, invocation.argv[invocation.argv.indexOf("-r") + 1])
        assertEquals("/root", invocation.argv[invocation.argv.indexOf("-w") + 1])
        assertEquals(listOf("/bin/sh", "-c", "cat /etc/os-release"), invocation.argv.takeLast(3))
        assertEquals(3, invocation.argv.count { it == "-b" })
        assertTrue(invocation.argv.contains("/proc"))
        assertTrue(invocation.argv.contains("/dev"))
        assertTrue(invocation.argv.contains("/sys"))
    }

    @Test
    fun `sets loader and temp directory environment`() {
        val invocation = builder().build(listOf("/bin/true"))
        assertEquals("/data/app/lib/arm64/libproot_loader.so", invocation.environment["PROOT_LOADER"])
        assertEquals(tmp.absolutePath, invocation.environment["PROOT_TMP_DIR"])
        assertEquals("/root", invocation.environment["HOME"])
        assertTrue(invocation.environment["PATH"]!!.contains("/usr/bin"))
    }

    @Test
    fun `extra environment is validated and added after the defaults`() {
        val invocation = builder().build(
            listOf("/bin/true"),
            extraEnvironment = mapOf("BOX64_LD_LIBRARY_PATH" to "/opt/decklite/libs"),
        )
        assertEquals("/opt/decklite/libs", invocation.environment["BOX64_LD_LIBRARY_PATH"])
        assertEquals("/root", invocation.environment["HOME"])

        val error = runCatching {
            builder().build(listOf("/bin/true"), extraEnvironment = mapOf("BAD NAME" to "1"))
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun `optional switches follow the options`() {
        val plain = builder().build(listOf("/bin/true"), options = ProotOptions(fakeRoot = false, killOnExit = false))
        assertFalse(plain.argv.contains("-0"))
        assertFalse(plain.argv.contains("--kill-on-exit"))
        // Android forbids link(), so the emulation is on unless a caller turns it off.
        assertTrue(plain.argv.contains("--link2symlink"))

        val unlinked = builder().build(listOf("/bin/true"), options = ProotOptions(link2Symlink = false))
        assertFalse(unlinked.argv.contains("--link2symlink"))

        val verbose = builder().build(listOf("/bin/true"), options = ProotOptions(verbose = 2))
        assertEquals("2", verbose.argv[verbose.argv.indexOf("-v") + 1])
    }

    @Test
    fun `rejects empty command and relative guest directory`() {
        assertTrue(runCatching { builder().build(emptyList()) }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(
            runCatching { builder().build(listOf("/bin/true"), guestWorkingDirectory = "root") }
                .exceptionOrNull() is IllegalArgumentException,
        )
    }
}
