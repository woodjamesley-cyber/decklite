package dev.decklite.core.runtime.display

import dev.decklite.core.runtime.session.GuestSession
import kotlinx.coroutines.delay
import java.io.File

/**
 * A virtual X screen inside the guest.
 *
 * Xvfb is a real X server from Debian that renders into memory instead of a GPU. Steam draws
 * its sign-in window there, `xwd` copies the root window, and `xwdtopnm` converts it to PPM.
 * The app then shows that frame. Input goes back through `xdotool`.
 *
 * This is a remote screen for setup and sign-in, not a game renderer: it has no GPU and no
 * audio. It is the smallest real display path that does not need a second app.
 */
class GuestDisplay(private val session: GuestSession) {

    /** Host file that the guest writes: stack/display/frame.ppm is /opt/decklite/display/frame.ppm. */
    val frameFile: File = File(session.layout.stackDir, "display/frame.ppm")

    @Volatile
    var running: Boolean = false
        private set

    /** Installs Xvfb, xwd and xdotool with apt on first use. Needs network access once. */
    suspend fun ensureInstalled(): Boolean {
        if (toolsPresent()) return true
        session.runGuest(
            listOf(
                "/bin/sh",
                "-c",
                "mkdir -p /tmp/.X11-unix /opt/decklite/display && chmod 1777 /tmp && " +
                    "if ! grep -q nameserver /etc/resolv.conf 2>/dev/null; then " +
                    "printf 'nameserver 1.1.1.1\\nnameserver 8.8.8.8\\n' > /etc/resolv.conf; fi",
            ),
            timeoutMillis = 60_000,
        )
        val update = session.runGuest(
            listOf(
                "/bin/sh",
                "-c",
                "DEBIAN_FRONTEND=noninteractive apt-get update -o APT::Sandbox::User=root",
            ),
            timeoutMillis = 600_000,
        )
        if (update.exitCode != 0) return false
        val install = session.runGuest(
            listOf(
                "/bin/sh",
                "-c",
                "DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends " +
                    "-o APT::Sandbox::User=root xvfb x11-apps netpbm xdotool",
            ),
            timeoutMillis = 900_000,
        )
        if (install.exitCode != 0) return false
        return toolsPresent()
    }

    /** Starts Xvfb and waits for its socket. */
    suspend fun start(): Boolean {
        if (running) return true
        if (!toolsPresent()) return false
        if (!session.startBackground(
                listOf(
                    "/usr/bin/Xvfb",
                    DISPLAY,
                    "-screen",
                    "0",
                    "${SCREEN_WIDTH}x${SCREEN_HEIGHT}x24",
                    "-nolisten",
                    "tcp",
                    "-ac",
                    "-dpi",
                    "96",
                ),
                "xvfb",
            )
        ) {
            return false
        }
        repeat(20) {
            if (socketReady()) {
                running = true
                return true
            }
            delay(400)
        }
        return false
    }

    /** Copies the current screen into [frameFile]. */
    suspend fun capture(): Boolean {
        frameFile.parentFile?.mkdirs()
        val result = session.runGuest(
            listOf(
                "/bin/sh",
                "-c",
                "DISPLAY=$DISPLAY xwd -root -silent 2>/dev/null | xwdtopnm > " +
                    "$GUEST_FRAME 2>/dev/null",
            ),
            timeoutMillis = 45_000,
        )
        return result.exitCode == 0 && frameFile.length() > PPM_HEADER_BYTES
    }

    suspend fun tap(x: Int, y: Int): Boolean {
        val safeX = x.coerceIn(0, SCREEN_WIDTH - 1)
        val safeY = y.coerceIn(0, SCREEN_HEIGHT - 1)
        return session.runGuest(
            listOf(
                "/bin/sh",
                "-c",
                "DISPLAY=$DISPLAY xdotool mousemove --sync $safeX $safeY click 1",
            ),
            timeoutMillis = 20_000,
        ).exitCode == 0
    }

    suspend fun key(name: String): Boolean {
        require(KEY_NAME.matches(name)) { "Invalid key name '$name'" }
        return session.runGuest(
            listOf("/bin/sh", "-c", "DISPLAY=$DISPLAY xdotool key --clearmodifiers $name"),
            timeoutMillis = 20_000,
        ).exitCode == 0
    }

    /**
     * Sends text to the focused window. The text is one argv entry, never part of a shell
     * command, so quotes and spaces cannot break out.
     */
    suspend fun type(text: String): Boolean {
        require(text.length in 1..MAX_TEXT) { "Text must be 1 to $MAX_TEXT characters" }
        return session.runGuest(
            listOf("/usr/bin/xdotool", "type", "--clearmodifiers", "--delay", "30", "--", text),
            mapOf("DISPLAY" to DISPLAY),
            timeoutMillis = 60_000,
        ).exitCode == 0
    }

    /** The process is stopped by the runtime; this only clears the local flag. */
    fun stop() {
        running = false
    }

    private suspend fun toolsPresent(): Boolean =
        session.runGuest(
            listOf(
                "/bin/sh",
                "-c",
                "command -v Xvfb >/dev/null && command -v xwd >/dev/null && " +
                    "command -v xwdtopnm >/dev/null && command -v xdotool >/dev/null",
            ),
            timeoutMillis = 30_000,
        ).exitCode == 0

    private suspend fun socketReady(): Boolean =
        session.runGuest(
            listOf("/bin/sh", "-c", "test -S /tmp/.X11-unix/X1"),
            timeoutMillis = 15_000,
        ).exitCode == 0

    companion object {
        const val DISPLAY = ":1"
        const val SCREEN_WIDTH = 1280
        const val SCREEN_HEIGHT = 720
        const val GUEST_FRAME = "/opt/decklite/display/frame.ppm"
        private const val PPM_HEADER_BYTES = 20L
        private const val MAX_TEXT = 512
        private val KEY_NAME = Regex("[A-Za-z0-9_+.-]{1,32}")
    }
}
