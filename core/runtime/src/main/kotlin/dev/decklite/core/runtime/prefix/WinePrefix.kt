package dev.decklite.core.runtime.prefix

import java.io.File
import java.io.IOException

/**
 * A Wine prefix installed below the stack directory.
 *
 * The stack directory is bound into the guest at `/opt/decklite`, so a prefix on the host at
 * `stack/prefix/wine` is `Z:\…` to Wine and `/opt/decklite/prefix/wine` to the guest.
 */
data class WinePrefixLayout(val stackDir: File) {

    val dir: File = File(stackDir, "prefix/wine")

    val system32: File = File(dir, "drive_c/windows/system32")
    val syswow64: File = File(dir, "drive_c/windows/syswow64")

    /**
     * Steam is a 32-bit NSIS program, so it normally installs into `Program Files (x86)`.
     * The other two names are checked as well so a different Wine build cannot hide it.
     */
    private val steamCandidates: List<File>
        get() = listOf(
            File(dir, "drive_c/Program Files (x86)/Steam"),
            File(dir, "drive_c/Program Files/Steam"),
            File(dir, "drive_c/Steam"),
        )

    val steamDir: File
        get() = steamCandidates.firstOrNull { File(it, "steam.exe").isFile }
            ?: steamCandidates.first()

    val steamExe: File get() = File(steamDir, "steam.exe")
    val loginUsers: File get() = File(steamDir, "config/loginusers.vdf")
    val steamApps: File get() = File(steamDir, "steamapps")

    /** Wine writes `system.reg` when it finishes the first prefix creation. */
    fun isCreated(): Boolean = File(dir, "system.reg").isFile && system32.isDirectory

    fun steamInstalled(): Boolean = steamExe.isFile

    internal fun dxvkMarker(): File = File(dir, ".decklite-dxvk")

    companion object {
        const val GUEST_PREFIX = "/opt/decklite/prefix/wine"
    }
}

data class DxvkDeployResult(
    val copied: Int,
    val x64: Int,
    val x32: Int,
)

/**
 * Copies the DXVK DLLs into a Wine prefix.
 *
 * DXVK ships one DLL set per architecture. A 64-bit prefix keeps the x86_64 set in
 * `system32` and, when Wine has the WoW64 layout, the 32-bit set in `syswow64`. Wine loads
 * them instead of its built-in d3d/ dxgi modules because [dev.decklite.core.runtime.stack.StackGuestPaths]
 * launches with `WINEDLLOVERRIDES=…=n,b`.
 */
object DxvkDeployment {

    /** Files that both DXVK 1.10.3 and 2.7.1 ship. 2.7.1 drops the old d3d10 helper. */
    val DLL_NAMES: List<String> = listOf("d3d9.dll", "d3d8.dll", "d3d11.dll", "d3d10core.dll", "dxgi.dll")

    const val MARKER = ".decklite-dxvk"

    fun deploy(prefix: File, dxvkRoot: File, version: String): DxvkDeployResult {
        val system32 = File(prefix, "drive_c/windows/system32")
        if (!system32.isDirectory) {
            throw IOException("${system32.absolutePath} does not exist: the Wine prefix is not ready")
        }
        val x64 = File(dxvkRoot, "x64")
        val x32 = File(dxvkRoot, "x32")
        val copied64 = copyDlls(x64, system32)
        if (copied64 == 0) {
            throw IOException("No DXVK DLLs found in ${x64.absolutePath}")
        }
        val syswow64 = File(prefix, "drive_c/windows/syswow64")
        val copied32 = if (syswow64.isDirectory) copyDlls(x32, syswow64) else 0
        File(prefix, MARKER).writeText("$version\n")
        return DxvkDeployResult(copied = copied64 + copied32, x64 = copied64, x32 = copied32)
    }

    fun installedVersion(prefix: File): String? =
        File(prefix, MARKER).takeIf { it.isFile }?.readText()?.trim()?.ifBlank { null }

    private fun copyDlls(source: File, destination: File): Int {
        if (!source.isDirectory || !destination.isDirectory) return 0
        var copied = 0
        DLL_NAMES.forEach { name ->
            val from = File(source, name)
            if (from.isFile) {
                from.copyTo(File(destination, name), overwrite = true)
                copied++
            }
        }
        return copied
    }
}
