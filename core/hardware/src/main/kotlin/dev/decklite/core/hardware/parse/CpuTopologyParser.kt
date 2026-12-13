package dev.decklite.core.hardware.parse

/** Parses the CPU list format used by `/sys/devices/system/cpu/possible`, e.g. `0-7`. */
object CpuTopologyParser {

    fun parsePossibleCpus(text: String?): Int? {
        if (text.isNullOrBlank()) return null
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return null

        var count = 0
        cleaned.split(',').forEach { part ->
            val token = part.trim()
            if (token.isEmpty()) return null
            val bounds = token.split('-')
            when (bounds.size) {
                1 -> {
                    bounds[0].toIntOrNull() ?: return null
                    count += 1
                }

                2 -> {
                    val start = bounds[0].toIntOrNull() ?: return null
                    val end = bounds[1].toIntOrNull() ?: return null
                    if (start < 0 || end < start) return null
                    count += end - start + 1
                }

                else -> return null
            }
        }
        return count.takeIf { it > 0 }
    }
}
