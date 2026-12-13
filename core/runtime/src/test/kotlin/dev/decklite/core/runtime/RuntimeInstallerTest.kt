package dev.decklite.core.runtime

import dev.decklite.core.runtime.asset.AssetKind
import dev.decklite.core.runtime.asset.AssetManifest
import dev.decklite.core.runtime.asset.AssetSpec
import dev.decklite.core.runtime.install.InstallMarker
import dev.decklite.core.runtime.install.InstallPhase
import dev.decklite.core.runtime.install.RuntimeInstaller
import dev.decklite.core.runtime.install.RuntimeLayout
import dev.decklite.core.runtime.install.RuntimeState
import dev.decklite.core.runtime.net.ChecksumMismatchException
import dev.decklite.core.runtime.net.ResumableDownloader
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class RuntimeInstallerTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private lateinit var server: TestAssetServer

    private val rootfsBytes: ByteArray = TarTestBuilder.tarGz(
        listOf(
            TarTestBuilder.Entry("./etc/", type = '5'),
            TarTestBuilder.Entry("./etc/os-release", "NAME=\"Debian GNU/Linux\"\n".toByteArray()),
            TarTestBuilder.Entry("./etc/passwd", "root:x:0:0:root:/root:/bin/sh\n".toByteArray()),
            TarTestBuilder.Entry("./usr/", type = '5'),
            TarTestBuilder.Entry("./usr/bin/", type = '5'),
            TarTestBuilder.Entry("./usr/bin/dash", "\u007fELF-placeholder".toByteArray(), mode = 0b111101101),
            TarTestBuilder.Entry("./usr/bin/sh", type = '2', linkName = "dash"),
            // Debian ships a merged /usr: /bin is a symlink to usr/bin.
            TarTestBuilder.Entry("./bin", type = '2', linkName = "usr/bin"),
        ),
    )

    @After
    fun stopServer() {
        if (::server.isInitialized) server.close()
    }

    private fun layout(): RuntimeLayout {
        val base = temporary.newFolder("files")
        val native = temporary.newFolder("native")
        return RuntimeLayout(baseDir = base, nativeLibraryDir = native)
    }

    private fun installer(layout: RuntimeLayout, spec: AssetSpec): RuntimeInstaller = RuntimeInstaller(
        layout = layout,
        downloader = ResumableDownloader(retryDelayMillis = 1L, allowInsecureUrls = true),
        clock = { 1_700_000_000_000L },
        rootfsAsset = spec,
    )

    private fun specFor(bytes: ByteArray, url: String): AssetSpec = AssetSpec(
        id = "test-rootfs",
        url = url,
        sha256 = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) },
        sizeBytes = bytes.size.toLong(),
        fileName = "rootfs.tar.gz",
        kind = AssetKind.ROOTFS_TAR_GZ,
    )

    @Test
    fun `installs the rootfs into the final directory and writes a marker`() = runBlocking {
        server = TestAssetServer(rootfsBytes)
        val layout = layout()
        val phases = ArrayList<InstallPhase>()
        val result = installer(layout, specFor(rootfsBytes, server.url))
            .install { phases += it.phase }

        assertTrue(result is RuntimeState.Ready)
        val marker = (result as RuntimeState.Ready).marker
        assertEquals(AssetManifest.VERSION, marker.manifestVersion)
        assertEquals(3, marker.fileCount)
        assertTrue(File(layout.rootfsDir, "etc/os-release").isFile)
        assertTrue(File(layout.rootfsDir, InstallMarker.FILE_NAME).isFile)
        assertFalse(layout.stagingDir.exists())
        assertFalse(File(layout.downloadsDir, "rootfs.tar.gz").exists())
        assertEquals(
            listOf(InstallPhase.PREPARING, InstallPhase.DOWNLOADING, InstallPhase.EXTRACTING, InstallPhase.FINALISING, InstallPhase.DONE),
            phases.distinct(),
        )
    }

    @Test
    fun `discards an interrupted staging directory before installing`() = runBlocking {
        server = TestAssetServer(rootfsBytes)
        val layout = layout()
        layout.ensureDirectories()
        layout.stagingDir.mkdirs()
        File(layout.stagingDir, "half-written").writeText("junk")

        val result = installer(layout, specFor(rootfsBytes, server.url)).install()

        assertTrue(result is RuntimeState.Ready)
        assertFalse(File(layout.stagingDir, "half-written").exists())
        assertFalse(File(layout.rootfsDir, "half-written").exists())
    }

    @Test
    fun `a corrupted download leaves no installed runtime`() = runBlocking {
        server = TestAssetServer(rootfsBytes)
        server.overridePayload = ByteArray(rootfsBytes.size) { 9 }
        val layout = layout()

        val error = runCatching {
            installer(layout, specFor(rootfsBytes, server.url)).install()
        }.exceptionOrNull()

        assertTrue(error is ChecksumMismatchException)
        assertFalse(layout.rootfsDir.exists())
        assertFalse(layout.stagingDir.exists())
    }

    @Test
    fun `status reports not installed then broken for a stale manifest`() = runBlocking {
        server = TestAssetServer(rootfsBytes)
        val layout = layout()
        val installer = installer(layout, specFor(rootfsBytes, server.url))

        assertEquals(RuntimeState.NotInstalled, installer.status())
        installer.install()

        val marker = InstallMarker.read(layout.rootfsDir)!!
        InstallMarker.write(layout.rootfsDir, marker.copy(manifestVersion = "phase1-old"))
        val broken = installer.status()
        assertTrue(broken is RuntimeState.Broken)
        assertTrue((broken as RuntimeState.Broken).reason.contains("Reinstall"))
    }

    @Test
    fun `uninstall removes the rootfs and downloads`() = runBlocking {
        server = TestAssetServer(rootfsBytes)
        val layout = layout()
        val installer = installer(layout, specFor(rootfsBytes, server.url))
        installer.install()
        File(layout.downloadsDir, "extra.bin").writeText("x")

        assertTrue(installer.uninstall())
        assertFalse(layout.rootfsDir.exists())
        assertFalse(File(layout.downloadsDir, "extra.bin").exists())
        assertEquals(RuntimeState.NotInstalled, installer.status())
    }

    @Test
    fun `progress is monotonic within the download phase`() = runBlocking {
        server = TestAssetServer(rootfsBytes)
        val layout = layout()
        val fractions = ArrayList<Double>()
        installer(layout, specFor(rootfsBytes, server.url)).install { progress ->
            if (progress.phase == InstallPhase.DOWNLOADING) fractions += progress.fraction
        }
        assertTrue(fractions.isNotEmpty())
        assertEquals(1.0, fractions.last(), 0.0001)
        assertEquals(fractions.sorted(), fractions)
    }
}
