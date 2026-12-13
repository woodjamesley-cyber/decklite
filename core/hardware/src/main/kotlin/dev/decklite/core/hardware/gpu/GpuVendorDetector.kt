package dev.decklite.core.hardware.gpu

import dev.decklite.core.config.model.GpuVendor
import dev.decklite.core.config.model.ValueSource

data class GpuDetection(
    val vendor: GpuVendor,
    val source: ValueSource,
    val rendererHint: String?,
    val evidence: List<String>,
)

/**
 * Identifies the GPU family from properties that Android exposes without root.
 *
 * Android has no public API for the GPU vendor. `GL_RENDERER` needs a live EGL context,
 * which the phase 3 native layer adds. Until then this detector uses:
 *  - `ro.hardware.egl`, which names the EGL driver that is loaded (`adreno`, `mali`,
 *    `powervr`, ...), and
 *  - SoC brand strings from `Build.SOC_MANUFACTURER` / `Build.SOC_MODEL` or
 *    `ro.board.platform`.
 *
 * A property that names the driver directly gives [ValueSource.DETECTED]; a match on the
 * SoC brand gives [ValueSource.INFERRED]. Nothing else is guessed.
 */
object GpuVendorDetector {

    fun detect(
        socManufacturer: String?,
        socModel: String?,
        boardPlatform: String?,
        hardwareEgl: String?,
        vulkanDriverProperty: String?,
    ): GpuDetection {
        val egl = hardwareEgl?.trim()?.lowercase().orEmpty()
        val soc = listOfNotNull(socManufacturer, socModel, boardPlatform)
            .joinToString(" ")
            .lowercase()
        val evidence = ArrayList<String>()
        if (egl.isNotEmpty()) evidence += "ro.hardware.egl=$egl"
        if (!boardPlatform.isNullOrBlank()) evidence += "ro.board.platform=$boardPlatform"
        if (!socModel.isNullOrBlank()) evidence += "socModel=$socModel"
        if (!vulkanDriverProperty.isNullOrBlank()) evidence += "ro.hardware.vulkan=$vulkanDriverProperty"

        val rendererHint = vulkanDriverProperty?.takeIf { it.isNotBlank() }
            ?: hardwareEgl?.takeIf { it.isNotBlank() }

        fun result(vendor: GpuVendor, source: ValueSource) =
            GpuDetection(vendor, source, rendererHint, evidence.toList())

        // Direct driver hints win: these strings name the loaded EGL driver.
        when {
            egl.contains("adreno") -> return result(GpuVendor.ADRENO, ValueSource.DETECTED)
            egl.contains("xclipse") || egl.contains("gen_rd") ->
                return result(GpuVendor.XCLIPSE, ValueSource.DETECTED)
            egl.contains("powervr") -> return result(GpuVendor.POWERVR, ValueSource.DETECTED)
            egl.contains("mali") -> return result(GpuVendor.MALI, ValueSource.DETECTED)
        }

        // SoC family fallbacks. These are brand matches, not driver names, so they are INFERRED.
        val platform = boardPlatform?.trim()?.lowercase().orEmpty()
        when {
            soc.contains("qualcomm") || soc.contains("snapdragon") || soc.contains("qcom") ||
                platform.startsWith("sm") || platform.startsWith("msm") || platform.startsWith("sdm") ->
                return result(GpuVendor.ADRENO, ValueSource.INFERRED)

            soc.contains("mediatek") || soc.contains("helio") || soc.contains("dimensity") ||
                MTK_PLATFORM.matches(platform) ->
                return result(GpuVendor.MALI, ValueSource.INFERRED)

            soc.contains("exynos") || platform.startsWith("exynos") ->
                return result(exynosVendor(soc + " " + platform), ValueSource.INFERRED)
        }

        return result(GpuVendor.UNKNOWN, ValueSource.UNKNOWN)
    }

    private val MTK_PLATFORM = Regex("^mt\\d{4,5}.*")

    /**
     * Exynos uses ARM Mali in most parts and Samsung Xclipse (AMD RDNA based) in the
     * 2200 and 2400 families. Without an EGL or Vulkan driver string both are inferences,
     * so the caller sees [ValueSource.INFERRED].
     */
    private fun exynosVendor(text: String): GpuVendor {
        val hasXclipseModel = XCLIPSE_SOCS.any { text.contains(it) }
        return if (hasXclipseModel) GpuVendor.XCLIPSE else GpuVendor.MALI
    }

    private val XCLIPSE_SOCS = listOf("xclipse", "exynos 2200", "exynos2200", "exynos 2400", "exynos2400")
}
