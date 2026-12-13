package dev.decklite.core.runtime.steam

import dev.decklite.core.runtime.display.GuestDisplay
import dev.decklite.core.runtime.install.RuntimeLayout
import dev.decklite.core.runtime.prefix.DxvkDeployment
import dev.decklite.core.runtime.prefix.WinePrefixLayout
import dev.decklite.core.runtime.session.GuestSession
import dev.decklite.core.runtime.stack.StackGuestPaths
import dev.decklite.core.runtime.stack.StackManifest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * The Windows Steam client, installed and started inside the Wine prefix.
 *
 * Steam has no versioned installer: `SteamSetup.exe` is the current bootstrap from Valve's
 * CDN and changes over time. The URL is fixed and the download must be a PE file of a sane
 * size, but its SHA-256 cannot be pinned the way the Wine stack assets are. The app records
 * the hash it installed in `stack/steam/SteamSetup.sha256` so a download is traceable.
 */
object SteamManifest {
    const val URL = "https://cdn.akamai.steamstatic.com/client/installer/SteamSetup.exe"
    const val FILE_NAME = "SteamSetup.exe"
    const val GUEST_SETUP = "/opt/decklite/steam/$FILE_NAME"
    const val GUEST_STEAM_EXE = "C:\\Program Files (x86)\\Steam\\steam.exe"

    /** NSIS installers carry the `NullsoftInst` marker; `/S` is their silent switch. */
    const val SILENT_SWITCH = "/S"

    const val MIN_SIZE = 1_500_000L
    const val MAX_SIZE = 32L * 1024 * 1024

    /**
     * Real Steam command line options, from Valve's documented list:
     * `-cef-disable-gpu` and `-cef-disable-gpu-compositing` force software CEF rendering
     * (needed because Box64 has no GPU path for Chromium), `-no-cef-sandbox` stops the CEF
     * sandbox from failing under Wine.
     *
     * `-noreactlogin` is deliberately absent: Valve documents that it disables QR sign-in.
     */
    val LAUNCH_FLAGS: List<String> = listOf(
        "-cef-disable-gpu",
        "-cef-disable-gpu-compositing",
        "-no-cef-sandbox",
    )

    fun headerLooksValid(header: ByteArray, size: Long): Boolean =
        size in MIN_SIZE..MAX_SIZE && header.size >= 2 &&
            header[0] == 'M'.code.toByte() && header[1] == 'Z'.code.toByte()

    fun looksLikeInstaller(file: File): Boolean {
        if (!file.isFile) return false
        val header = runCatching {
            file.inputStream().use { input ->
                val bytes = ByteArray(2)
                val read = input.read(bytes)
                if (read == 2) bytes else ByteArray(0)
            }
        }.getOrDefault(ByteArray(0))
        return headerLooksValid(header, file.length())
    }
}

/** Downloads Valve's current Windows Steam bootstrap to `downloads/`. */
class SteamDownloader(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build(),
) {

    suspend fun download(directory: File): File = withContext(Dispatchers.IO) {
        directory.mkdirs()
        val target = File(directory, SteamManifest.FILE_NAME)
        if (SteamManifest.looksLikeInstaller(target)) return@withContext target
        val part = File(directory, "${SteamManifest.FILE_NAME}.part")
        part.delete()
        val request = Request.Builder().url(SteamManifest.URL).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Steam download failed with HTTP ${response.code}")
            }
            val body = response.body ?: throw IOException("Steam download returned no body")
            part.outputStream().use { output -> body.byteStream().copyTo(output) }
        }
        val size = part.length()
        val header = ByteArray(2)
        val read = part.inputStream().use { input -> input.read(header) }
        if (read != 2 || !SteamManifest.headerLooksValid(header, size)) {
            part.delete()
            throw IOException("The Steam download is not a Windows installer ($size bytes)")
        }
        if (target.exists()) target.delete()
        if (!part.renameTo(target)) throw IOException("Cannot move ${part.name} into place")
        File(directory, "${SteamManifest.FILE_NAME}.sha256")
            .writeText(dev.decklite.core.runtime.net.FileDigest().sha256Hex(target) + "\n")
        target
    }
}

/**
 * Runs the Steam setup steps in order: display server, prefix, DXVK, Steam installer, launch.
 * Every step checks the real files it produces, so a second run skips finished work.
 */
class SteamController(
    private val session: GuestSession,
    private val display: GuestDisplay,
    private val layout: RuntimeLayout = session.layout,
    private val downloader: SteamDownloader = SteamDownloader(),
) {

    val prefix = WinePrefixLayout(layout.stackDir)
    val setupFile: File = File(layout.stackDir, "steam/${SteamManifest.FILE_NAME}")

    /** Creates the prefix if Wine has not done it yet. */
    suspend fun ensurePrefix(): Boolean {
        if (prefix.isCreated()) return true
        val first = session.runGuest(
            listOf(StackGuestPaths.BOX64, StackGuestPaths.WINEBOOT, "-u"),
            wineEnvironment(),
            timeoutMillis = 300_000,
        )
        if (prefix.isCreated()) return true
        // Some Wine builds start the prefix through the main loader instead of the
        // wineboot symlink. Try that form once before reporting a failure.
        session.runGuest(
            listOf(StackGuestPaths.BOX64, StackGuestPaths.WINE, "wineboot", "-u"),
            wineEnvironment(),
            timeoutMillis = 300_000,
        )
        if (prefix.isCreated()) return true
        throw IOException("Wine did not create the prefix. ${first.output.takeLast(3).joinToString(" | ")}")
    }

    fun deployDxvk(dxvkTag: String?): Int? {
        val id = StackManifest.dxvkIdForTag(dxvkTag) ?: return null
        val dxvkDir = layout.stackComponentDir(id)
        if (!dxvkDir.isDirectory) return null
        val version = StackManifest.byId(id).version
        val installed = DxvkDeployment.installedVersion(prefix.dir)
        if (installed == version) return 0
        return DxvkDeployment.deploy(prefix.dir, dxvkDir, version).copied
    }

    /** Installs Steam with its silent NSIS switch. Returns true when steam.exe exists. */
    suspend fun installSteam(): Boolean {
        if (prefix.steamInstalled()) return true
        setupFile.parentFile?.mkdirs()
        downloader.download(layout.downloadsDir).copyTo(setupFile, overwrite = true)
        val result = session.runGuest(
            listOf(StackGuestPaths.BOX64, StackGuestPaths.WINE, SteamManifest.GUEST_SETUP, SteamManifest.SILENT_SWITCH),
            wineEnvironment(),
            timeoutMillis = 600_000,
        )
        if (prefix.steamInstalled()) return true
        throw IOException(
            "Steam setup exited with ${result.exitCode} and steam.exe is missing: " +
                result.output.takeLast(4).joinToString(" | "),
        )
    }

    suspend fun launchSteam(extraArgs: List<String> = emptyList()): Boolean =
        session.startBackground(
            listOf(StackGuestPaths.BOX64, StackGuestPaths.WINE, SteamManifest.GUEST_STEAM_EXE) +
                SteamManifest.LAUNCH_FLAGS + extraArgs,
            "steam",
            wineEnvironment(),
        )

    suspend fun launchGame(appId: Long): Boolean {
        require(appId > 0) { "appId must be positive" }
        return session.startBackground(
            listOf(StackGuestPaths.BOX64, StackGuestPaths.WINE, SteamManifest.GUEST_STEAM_EXE) +
                SteamManifest.LAUNCH_FLAGS + listOf("-applaunch", appId.toString()),
            "steam-game-$appId",
            wineEnvironment(),
        )
    }

    fun accounts(): List<SteamAccount> = SteamAccounts.read(prefix.loginUsers)

    fun games(): List<SteamGame> = SteamLibrary.scan(prefix.steamApps)

    fun wineEnvironment(extra: Map<String, String> = emptyMap()): Map<String, String> = buildMap {
        put("DISPLAY", GuestDisplay.DISPLAY)
        put("WINEPREFIX", WinePrefixLayout.GUEST_PREFIX)
        put("WINEARCH", "win64")
        put("WINEDEBUG", "-all")
        put("WINEDLLOVERRIDES", "d3d8,d3d9,d3d10core,d3d11,dxgi=n,b")
        put("BOX64_LD_LIBRARY_PATH", StackGuestPaths.BOX64_LIBS)
        put("BOX64_NOBANNER", "1")
        putAll(extra)
    }
}
