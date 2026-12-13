package dev.decklite.core.runtime.session

import dev.decklite.core.runtime.ProbeResult
import dev.decklite.core.runtime.install.RuntimeLayout

/**
 * The small part of the runtime that the higher layers need: run one command in the guest,
 * or keep one command alive in the background.
 *
 * It is an interface so the Wine prefix, the display and the Steam steps can be unit tested
 * without Android or PRoot.
 */
interface GuestSession {
    val layout: RuntimeLayout

    suspend fun runGuest(
        command: List<String>,
        extraEnvironment: Map<String, String> = emptyMap(),
        timeoutMillis: Long = 600_000L,
    ): ProbeResult

    fun startBackground(
        command: List<String>,
        logName: String,
        extraEnvironment: Map<String, String> = emptyMap(),
    ): Boolean
}
