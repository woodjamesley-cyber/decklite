package dev.decklite.core.runtime.install

import java.io.File

/**
 * Directory layout of the runtime inside the app's private storage.
 * Kept as plain [File]s so it can be built in tests without an Android context.
 */
data class RuntimeLayout(
    val baseDir: File,
    val nativeLibraryDir: File,
) {
    val rootfsDir: File = File(baseDir, "rootfs/guest")
    val stagingDir: File = File(baseDir, "rootfs/guest.staging")
    val downloadsDir: File = File(baseDir, "downloads")
    val tmpDir: File = File(baseDir, "runtime/tmp")
    val logsDir: File = File(baseDir, "logs")
    val markerFile: File = File(baseDir, "rootfs/guest.installed.json")
    val guestHomeDir: File = File(baseDir, "guest-home")
    val stackDir: File = File(baseDir, "stack")

    fun stackComponentDir(id: String): File = File(stackDir, id)

    fun stackStagingDir(id: String): File = File(stackDir, "$id.staging")

    /** PRoot is executed from the native library directory; Android blocks execution from data. */
    val prootBinary: File = File(nativeLibraryDir, "libproot.so")
    val prootLoader: File = File(nativeLibraryDir, "libproot_loader.so")
    val tallocLibrary: File = File(nativeLibraryDir, "libtalloc.so")
    val shmLibrary: File = File(nativeLibraryDir, "libandroid-shmem.so")

    fun prootBinariesPresent(): Boolean =
        prootBinary.isFile && prootLoader.isFile && tallocLibrary.isFile && shmLibrary.isFile

    fun ensureDirectories() {
        listOf(baseDir, rootfsDir.parentFile, downloadsDir, tmpDir, logsDir, guestHomeDir, stackDir)
            .filterNotNull()
            .forEach { it.mkdirs() }
    }
}
