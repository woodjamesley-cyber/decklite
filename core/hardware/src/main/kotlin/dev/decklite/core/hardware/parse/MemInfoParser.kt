package dev.decklite.core.hardware.parse

/** Parsed subset of `/proc/meminfo`, in kibibytes. */
data class MemInfo(
    val totalKb: Long?,
    val availableKb: Long?,
    val memFreeKb: Long?,
)

/**
 * Parses `/proc/meminfo`. `MemAvailable` exists on every Android kernel this project
 * targets (Linux 3.14 and newer); `MemFree` is kept as a fallback for old kernels.
 */
object MemInfoParser {

    fun parse(text: String?): MemInfo {
        if (text.isNullOrBlank()) return MemInfo(null, null, null)

        var total: Long? = null
        var available: Long? = null
        var free: Long? = null
        var cached: Long? = null
        var buffers: Long? = null

        text.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach
            val separator = line.indexOf(':')
            if (separator <= 0) return@forEach
            val key = line.substring(0, separator).trim()
            val kb = line.substring(separator + 1).trim()
                .substringBefore(' ')
                .toLongOrNull()
                ?: return@forEach

            when (key) {
                "MemTotal" -> total = kb
                "MemAvailable" -> available = kb
                "MemFree" -> free = kb
                "Cached" -> cached = kb
                "Buffers" -> buffers = kb
            }
        }

        // Older kernels do not export MemAvailable. MemFree plus Cached plus Buffers is the
        // approximation that Android's own ActivityManager used before MemAvailable existed.
        val derivedAvailable = available
            ?: if (free != null) free + (cached ?: 0) + (buffers ?: 0) else null

        return MemInfo(totalKb = total, availableKb = derivedAvailable, memFreeKb = free)
    }
}
