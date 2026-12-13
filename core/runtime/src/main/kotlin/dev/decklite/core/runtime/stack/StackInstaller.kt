package dev.decklite.core.runtime.stack

import dev.decklite.core.runtime.archive.TarExtractor
import dev.decklite.core.runtime.install.InstallMarker
import dev.decklite.core.runtime.install.InstallPhase
import dev.decklite.core.runtime.install.InstallProgress
import dev.decklite.core.runtime.install.InsufficientStorageException
import dev.decklite.core.runtime.install.RuntimeLayout
import dev.decklite.core.runtime.net.ResumableDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** Installed stack components and what is still missing. */
sealed interface StackState {
    /** id to version for every installed component. */
    val installed: Map<String, String>

    data class Complete(override val installed: Map<String, String>) : StackState {
        val wineVersion: String? get() = installed[StackManifest.WINE]
    }

    data class Incomplete(
        override val installed: Map<String, String>,
        val missing: List<String>,
    ) : StackState
}

data class StackProgress(
    val componentId: String,
    val displayName: String,
    val phase: InstallPhase,
    val fraction: Double,
    val detail: String,
)

/**
 * Installs the Wine stack into `stack/<id>` directories next to the root filesystem.
 *
 * Each component is downloaded to `downloads/`, checked against its pinned SHA-256, unpacked
 * into `stack/<id>.staging`, marked, and only then renamed into place. A component that fails
 * leaves no half directory behind, and a component that is already installed with the same
 * hash is skipped.
 */
class StackInstaller(
    private val layout: RuntimeLayout,
    private val downloader: ResumableDownloader,
    private val extractor: TarExtractor = TarExtractor(),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val assets: List<StackAsset> = StackManifest.ALL,
    private val requiredIds: List<String> = StackManifest.REQUIRED_IDS,
) {

    suspend fun install(
        ids: List<String> = requiredIds,
        onProgress: (StackProgress) -> Unit = {},
    ): StackState = withContext(Dispatchers.IO) {
        layout.ensureDirectories()
        val selected = ids.distinct().map { id -> assets.firstOrNull { it.id == id } ?: StackManifest.byId(id) }
        val pending = selected.filterNot(::isInstalled)
        requireFreeSpace(pending.sumOf { it.sizeBytes })

        for (asset in pending) {
            onProgress(StackProgress(asset.id, asset.displayName, InstallPhase.PREPARING, 0.0, "Preparing"))
            discardStaging(asset.id)

            val archive = downloader.download(asset.toDownloadSpec(), layout.downloadsDir) { progress ->
                onProgress(
                    StackProgress(
                        asset.id,
                        asset.displayName,
                        InstallPhase.DOWNLOADING,
                        progress.fraction,
                        "${progress.bytesDownloaded / (1024 * 1024)} of " +
                            "${progress.totalBytes / (1024 * 1024)} MB",
                    ),
                )
            }

            onProgress(StackProgress(asset.id, asset.displayName, InstallPhase.EXTRACTING, 0.0, "Unpacking"))
            val extraction = try {
                asset.unpack(archive, layout.stackStagingDir(asset.id), extractor)
            } catch (error: IOException) {
                discardStaging(asset.id)
                throw error
            }

            InstallMarker.write(
                layout.stackStagingDir(asset.id),
                InstallMarker(
                    manifestVersion = StackManifest.VERSION,
                    assetId = asset.id,
                    sha256 = asset.sha256,
                    installedAtEpochMs = clock(),
                    fileCount = extraction.files,
                    directoryCount = extraction.directories,
                ),
            )

            onProgress(StackProgress(asset.id, asset.displayName, InstallPhase.FINALISING, 0.9, "Activating"))
            val target = layout.stackComponentDir(asset.id)
            if (target.exists() && !target.deleteRecursively()) {
                discardStaging(asset.id)
                throw IOException("Cannot replace ${target.absolutePath}")
            }
            if (!layout.stackStagingDir(asset.id).renameTo(target)) {
                discardStaging(asset.id)
                throw IOException("Cannot move ${asset.id} into place")
            }
            archive.delete()
            onProgress(StackProgress(asset.id, asset.displayName, InstallPhase.DONE, 1.0, "Installed"))
        }

        status()
    }

    fun status(): StackState {
        val installed = LinkedHashMap<String, String>()
        val missing = ArrayList<String>()
        assets.forEach { asset ->
            if (isInstalled(asset)) installed[asset.id] = asset.version else missing += asset.id
        }
        return if (missing.none { it in requiredIds }) {
            StackState.Complete(installed)
        } else {
            StackState.Incomplete(installed, missing)
        }
    }

    fun isInstalled(asset: StackAsset): Boolean {
        val dir = layout.stackComponentDir(asset.id)
        if (!dir.isDirectory) return false
        val marker = InstallMarker.read(dir) ?: return false
        return marker.sha256 == asset.sha256 && marker.manifestVersion == StackManifest.VERSION
    }

    fun uninstallAll(): Boolean {
        var ok = true
        assets.forEach { asset ->
            discardStaging(asset.id)
            val dir = layout.stackComponentDir(asset.id)
            if (dir.exists() && !dir.deleteRecursively()) ok = false
        }
        layout.stackDir.listFiles()?.forEach { it.delete() }
        return ok
    }

    private fun discardStaging(id: String): Boolean {
        val staging = layout.stackStagingDir(id)
        if (!staging.exists()) return false
        return staging.deleteRecursively()
    }

    private fun requireFreeSpace(archiveBytes: Long) {
        if (archiveBytes <= 0) return
        val needed = archiveBytes * 3 + MIN_FREE_BYTES
        val available = layout.baseDir.usableSpace
        if (available in 1 until needed) {
            throw InsufficientStorageException(
                "The Wine stack needs about ${needed / (1024 * 1024)} MB free, " +
                    "only ${available / (1024 * 1024)} MB are available.",
            )
        }
    }

    /** Convenience for the UI: the whole install expressed as one progress value. */
    fun progressOf(progress: StackProgress): InstallProgress =
        InstallProgress(progress.phase, progress.fraction, "${progress.displayName}: ${progress.detail}")

    companion object {
        private const val MIN_FREE_BYTES = 256L * 1024 * 1024
    }
}

/** Paths inside the guest, where the host `stack/` directory is bound to `/opt/decklite`. */
object StackGuestPaths {
    const val STACK_ROOT = "/opt/decklite"
    const val BOX64 = "$STACK_ROOT/${StackManifest.BOX64}/usr/bin/box64"
    const val BOX64_LIBS = "$STACK_ROOT/${StackManifest.BOX64_LIBS}/usr/lib/box64-x86_64-linux-gnu"
    const val WINE = "$STACK_ROOT/${StackManifest.WINE}/bin/wine"
    const val WINEBOOT = "$STACK_ROOT/${StackManifest.WINE}/bin/wineboot"
    const val WINESERVER = "$STACK_ROOT/${StackManifest.WINE}/bin/wineserver"

    fun dxvk(tag: String): String = "$STACK_ROOT/dxvk-$tag"
}
