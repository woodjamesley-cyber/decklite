package dev.decklite.core.runtime

import dev.decklite.core.runtime.install.InstallMarker
import dev.decklite.core.runtime.install.InstallPhase
import dev.decklite.core.runtime.install.RuntimeLayout
import dev.decklite.core.runtime.net.ChecksumMismatchException
import dev.decklite.core.runtime.net.ResumableDownloader
import dev.decklite.core.runtime.stack.StackAsset
import dev.decklite.core.runtime.stack.StackInstaller
import dev.decklite.core.runtime.stack.StackManifest
import dev.decklite.core.runtime.stack.StackState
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

class StackInstallerTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private lateinit var server: TestAssetServer

    private val componentId = "box64-test"

    private val archiveBytes: ByteArray = TarTestBuilder.tarGz(
        listOf(
            TarTestBuilder.Entry("./usr/", type = '5'),
            TarTestBuilder.Entry("./usr/bin/", type = '5'),
            TarTestBuilder.Entry("./usr/bin/box64", "ELF-placeholder".toByteArray(), mode = 0b111101101),
        ),
    )

    private val wrappedBytes: ByteArray = TarTestBuilder.tarXz(
        listOf(
            TarTestBuilder.Entry("./wine-12.0-rc2-amd64-wow64/", type = '5'),
            TarTestBuilder.Entry("./wine-12.0-rc2-amd64-wow64/bin/", type = '5'),
            TarTestBuilder.Entry("./wine-12.0-rc2-amd64-wow64/bin/wine", "ELF".toByteArray(), mode = 0b111101101),
            TarTestBuilder.Entry("./wine-12.0-rc2-amd64-wow64/lib/", type = '5'),
            TarTestBuilder.Entry("./wine-12.0-rc2-amd64-wow64/lib/wine/", type = '5'),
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

    private fun sha(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun asset(
        bytes: ByteArray,
        stripSingleRoot: Boolean = false,
        kind: StackAsset.Kind = StackAsset.Kind.TAR_GZ,
    ) = StackAsset(
        id = componentId,
        displayName = "Test component",
        version = "1.0",
        url = server.url,
        sha256 = sha(bytes),
        sizeBytes = bytes.size.toLong(),
        fileName = "component.tar.gz",
        kind = kind,
        stripSingleRoot = stripSingleRoot,
    )

    private fun installer(
        layout: RuntimeLayout,
        component: StackAsset,
    ) = StackInstaller(
        layout = layout,
        downloader = ResumableDownloader(retryDelayMillis = 1L, allowInsecureUrls = true),
        clock = { 1_700_000_000_000L },
        assets = listOf(component),
        requiredIds = listOf(componentId),
    )

    @Test
    fun `installs a component, writes a marker and reports it complete`() = runBlocking {
        server = TestAssetServer(archiveBytes)
        val layout = layout()
        val phases = ArrayList<InstallPhase>()
        val installer = installer(layout, asset(archiveBytes))

        val state = installer.install(listOf(componentId)) { phases += it.phase }

        assertTrue(state is StackState.Complete)
        assertTrue(File(layout.stackComponentDir(componentId), "usr/bin/box64").isFile)
        assertTrue(File(layout.stackComponentDir(componentId), "usr/bin/box64").canExecute())
        val marker = InstallMarker.read(layout.stackComponentDir(componentId))!!
        assertEquals(StackManifest.VERSION, marker.manifestVersion)
        assertEquals(componentId, marker.assetId)
        assertFalse(layout.stackStagingDir(componentId).exists())
        assertFalse(File(layout.downloadsDir, "component.tar.gz").exists())
        assertEquals(
            listOf(
                InstallPhase.PREPARING,
                InstallPhase.DOWNLOADING,
                InstallPhase.EXTRACTING,
                InstallPhase.FINALISING,
                InstallPhase.DONE,
            ),
            phases.distinct(),
        )
    }

    @Test
    fun `strips the single wrapping directory of a release tarball`() = runBlocking {
        server = TestAssetServer(wrappedBytes)
        val layout = layout()
        val installer = installer(layout, asset(wrappedBytes, stripSingleRoot = true))

        val state = installer.install(listOf(componentId))

        assertTrue(state is StackState.Complete)
        assertTrue(File(layout.stackComponentDir(componentId), "bin/wine").isFile)
        assertFalse(File(layout.stackComponentDir(componentId), "wine-12.0-rc2-amd64-wow64").exists())
    }

    @Test
    fun `reports missing components before installation`() {
        val layout = layout()
        val installer = StackInstaller(
            layout = layout,
            downloader = ResumableDownloader(allowInsecureUrls = true),
            assets = listOf(StackManifest.BOX64_BINARY, StackManifest.WINE_BUILD),
            requiredIds = StackManifest.REQUIRED_IDS,
        )

        val state = installer.status()

        assertTrue(state is StackState.Incomplete)
        assertEquals(listOf(StackManifest.BOX64, StackManifest.WINE), (state as StackState.Incomplete).missing)
    }

    @Test
    fun `skips a component that is already installed`() = runBlocking {
        server = TestAssetServer(archiveBytes)
        val layout = layout()
        val installer = installer(layout, asset(archiveBytes))

        installer.install(listOf(componentId))
        val requestsAfterFirst = server.rangeRequests.size
        val second = installer.install(listOf(componentId))

        assertTrue(second is StackState.Complete)
        assertEquals(requestsAfterFirst, server.rangeRequests.size)
    }

    @Test
    fun `a corrupted download leaves no component behind`() = runBlocking {
        server = TestAssetServer(archiveBytes)
        server.overridePayload = ByteArray(archiveBytes.size) { 7 }
        val layout = layout()

        val error = runCatching {
            installer(layout, asset(archiveBytes)).install(listOf(componentId))
        }.exceptionOrNull()

        assertTrue(error is ChecksumMismatchException)
        assertFalse(layout.stackComponentDir(componentId).exists())
        assertFalse(layout.stackStagingDir(componentId).exists())
    }

    @Test
    fun `a stale marker makes the component missing again`() = runBlocking {
        server = TestAssetServer(archiveBytes)
        val layout = layout()
        val installer = installer(layout, asset(archiveBytes))
        installer.install(listOf(componentId))

        val marker = InstallMarker.read(layout.stackComponentDir(componentId))!!
        InstallMarker.write(layout.stackComponentDir(componentId), marker.copy(sha256 = "0".repeat(64)))

        assertTrue(installer.status() is StackState.Incomplete)
    }

    @Test
    fun `uninstall removes every component and its marker`() = runBlocking {
        server = TestAssetServer(archiveBytes)
        val layout = layout()
        val installer = installer(layout, asset(archiveBytes))
        installer.install(listOf(componentId))

        assertTrue(installer.uninstallAll())

        assertFalse(layout.stackComponentDir(componentId).exists())
        assertTrue(installer.status() is StackState.Incomplete)
    }
}
