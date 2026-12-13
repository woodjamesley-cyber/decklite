package dev.decklite.core.hardware.parse

/** Parsed subset of `/proc/cpuinfo` that Android devices actually expose. */
data class CpuInfo(
    val hardware: String?,
    val processor: String?,
    val modelName: String?,
    val implementer: String?,
    val architectureLine: String?,
    val reportedProcessorEntries: Int?,
) {
    /** Best available model string, or null when the kernel hides it. */
    val bestModel: String?
        get() = hardware ?: modelName ?: processor
}

/**
 * Parses `/proc/cpuinfo`. The kernel on many Android devices leaves `Hardware` empty,
 * so every field is nullable and nothing is invented.
 */
object CpuInfoParser {

    fun parse(text: String?): CpuInfo {
        if (text.isNullOrBlank()) {
            return CpuInfo(null, null, null, null, null, null)
        }

        var hardware: String? = null
        var processorText: String? = null
        var modelName: String? = null
        var implementer: String? = null
        var architecture: String? = null
        var numericProcessorEntries = 0

        text.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach
            val separator = line.indexOf(':')
            if (separator <= 0) return@forEach
            val key = line.substring(0, separator).trim().lowercase()
            val value = line.substring(separator + 1).trim()
            if (value.isEmpty()) return@forEach

            when (key) {
                "hardware" -> if (hardware == null) hardware = value
                "processor" -> {
                    if (value.toIntOrNull() != null) {
                        numericProcessorEntries++
                    } else if (processorText == null) {
                        processorText = value
                    }
                }
                "model name" -> if (modelName == null) modelName = value
                "cpu implementer" -> if (implementer == null) implementer = value
                "cpu architecture" -> if (architecture == null) architecture = value
            }
        }

        return CpuInfo(
            hardware = hardware,
            processor = processorText,
            modelName = modelName,
            implementer = implementer,
            architectureLine = architecture,
            reportedProcessorEntries = numericProcessorEntries.takeIf { it > 0 },
        )
    }
}
