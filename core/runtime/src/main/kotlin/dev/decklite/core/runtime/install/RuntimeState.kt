package dev.decklite.core.runtime.install

/** State of the installed runtime, as shown in the UI. */
sealed interface RuntimeState {
    data object NotInstalled : RuntimeState

    data class Ready(val marker: InstallMarker) : RuntimeState

    data class Broken(val reason: String) : RuntimeState
}

enum class InstallPhase {
    PREPARING,
    DOWNLOADING,
    EXTRACTING,
    FINALISING,
    DONE,
}

data class InstallProgress(
    val phase: InstallPhase,
    /** 0.0 to 1.0 for the current phase, not for the whole install. */
    val fraction: Double,
    val detail: String,
)
