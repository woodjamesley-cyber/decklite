package dev.decklite.core.runtime.install

import dev.decklite.core.runtime.archive.TarGzExtractor
import dev.decklite.core.runtime.asset.AssetManifest
import dev.decklite.core.runtime.asset.AssetSpec
import dev.decklite.core.runtime.net.DownloadProgress
import dev.decklite.core.runtime.net.ResumableDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

class InsufficientStorageException(message: String) : IOException(message)

/**
 * Installs the Linux root filesystem.
 *
 * The install is staged: the archive is unpacked into `rootfs/alpine.staging`, the result is
 * validated, a marker file is written, and only then is the staging directory renamed to
 * `rootfs/alpine`. A crash or a cancelled download therefore never leaves a half written
 * rootfs in place; the next run deletes the staging directory and starts again.
 */
class RuntimeInstaller(
    private val layout: RuntimeLayout,
    private val downloader: ResumableDownloader,
    private val extractor: TarGzExtractor = TarGzExtractor(),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val rootfsAsset: AssetSpec = AssetManifest.ROOTFS,
) {

    suspend fun install(onProgress: (InstallProgress) -> Unit = {}): RuntimeState = withContext(Dispatchers.IO) {
        layout.ensureDirectories()
        onProgress(InstallProgress(InstallPhase.PREPARING, 0.0, "Cleaning up earlier attempts"))
        discardStaging()

        val asset = rootfsAsset
        requireFreeSpace(asset.sizeBytes)

        val archive = downloader.download(asset, layout.downloadsDir) { progress ->
            onProgress(downloadProgress(progress))
        }

        onProgress(InstallProgress(InstallPhase.EXTRACTING, 0.0, "Unpacking ${archive.name}"))
        val extraction = try {
            extractor.extract(archive, layout.stagingDir)
        } catch (error: IOException) {
            discardStaging()
            throw error
        }
        validateRootfs(layout.stagingDir)

        val marker = InstallMarker(
            manifestVersion = AssetManifest.VERSION,
            assetId = asset.id,
            sha256 = asset.sha256,
            installedAtEpochMs = clock(),
            fileCount = extraction.files,
            directoryCount = extraction.directories,
        )
        InstallMarker.write(layout.stagingDir, marker)

        onProgress(InstallProgress(InstallPhase.FINALISING, 0.9, "Activating root filesystem"))
        if (layout.rootfsDir.exists() && !layout.rootfsDir.deleteRecursively()) {
            discardStaging()
            throw IOException("Cannot replace ${layout.rootfsDir.absolutePath}")
        }
        layout.rootfsDir.parentFile?.mkdirs()
        if (!layout.stagingDir.renameTo(layout.rootfsDir)) {
            discardStaging()
            throw IOException("Cannot move the root filesystem into place")
        }
        archive.delete()

        onProgress(InstallProgress(InstallPhase.DONE, 1.0, "Runtime installed"))
        status()
    }

    /** Deletes an interrupted staging directory. Safe to call on every start. */
    fun discardStaging(): Boolean {
        if (!layout.stagingDir.exists()) return false
        return layout.stagingDir.deleteRecursively()
    }

    fun status(): RuntimeState {
        if (!layout.rootfsDir.isDirectory) return RuntimeState.NotInstalled
        val marker = InstallMarker.read(layout.rootfsDir)
            ?: return RuntimeState.Broken("The install marker is missing. Reinstall the runtime.")
        if (marker.manifestVersion != AssetManifest.VERSION) {
            return RuntimeState.Broken(
                "The runtime was installed by manifest ${marker.manifestVersion}, " +
                    "this build needs ${AssetManifest.VERSION}. Reinstall the runtime.",
            )
        }
        if (!File(layout.rootfsDir, "etc/os-release").isFile) {
            return RuntimeState.Broken("The root filesystem is incomplete: etc/os-release is missing.")
        }
        if (!File(layout.rootfsDir, "bin").isDirectory) {
            return RuntimeState.Broken("The root filesystem is incomplete: bin/ is missing.")
        }
        return RuntimeState.Ready(marker)
    }

    fun uninstall(): Boolean {
        discardStaging()
        val removed = if (layout.rootfsDir.exists()) layout.rootfsDir.deleteRecursively() else true
        if (removed) layout.markerFile.delete()
        layout.downloadsDir.listFiles()?.forEach { it.delete() }
        return removed
    }

    private fun validateRootfs(root: File) {
        val required = listOf("etc/os-release", "etc/passwd", "bin/busybox")
        required.forEach { relative ->
            if (!File(root, relative).isFile) {
                throw IOException("Extracted root filesystem is missing $relative")
            }
        }
    }

    private fun requireFreeSpace(archiveSize: Long) {
        val needed = archiveSize * 3 + MIN_FREE_BYTES
        val available = layout.baseDir.usableSpace
        if (available in 1 until needed) {
            throw InsufficientStorageException(
                "The runtime needs about ${needed / (1024 * 1024)} MB free, " +
                    "only ${available / (1024 * 1024)} MB are available.",
            )
        }
    }

    private fun downloadProgress(progress: DownloadProgress) = InstallProgress(
        phase = InstallPhase.DOWNLOADING,
        fraction = progress.fraction,
        detail = "${progress.bytesDownloaded / (1024 * 1024)} of " +
            "${progress.totalBytes / (1024 * 1024)} MB",
    )

    companion object {
        private const val MIN_FREE_BYTES = 128L * 1024 * 1024
    }
}
