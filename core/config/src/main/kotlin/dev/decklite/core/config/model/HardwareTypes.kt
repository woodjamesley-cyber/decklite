package dev.decklite.core.config.model

import kotlinx.serialization.Serializable

/**
 * GPU vendor families that this project can distinguish without inventing information.
 * Android has no public API that reports the vendor, so the value is always derived
 * from SoC/build properties and therefore carries a [ValueSource].
 */
enum class GpuVendor(val label: String) {
    ADRENO("Qualcomm Adreno"),
    MALI("Arm Mali"),
    XCLIPSE("Samsung Xclipse"),
    POWERVR("Imagination PowerVR"),
    UNKNOWN("Unknown"),
}

/**
 * How a value was obtained. The four cases are kept apart on purpose:
 * detected values come from an API or file, inferred values come from heuristics,
 * user values come from settings and runtime values are verified by executing the
 * component on the device.
 */
enum class ValueSource {
    DETECTED,
    INFERRED,
    USER_CONFIGURED,
    RUNTIME_VERIFIED,
    UNKNOWN,
}

enum class CpuArchitecture(val abiLabel: String) {
    ARM64("arm64-v8a"),
    ARM32("armeabi-v7a"),
    X86_64("x86_64"),
    X86("x86"),
    OTHER("other"),
    ;

    val isArm64: Boolean get() = this == ARM64
}

/** Coarse capability class used to clamp settings. */
enum class CapabilityClass {
    UNSUPPORTED,
    MINIMAL,
    LOW,
    BALANCED,
    HIGH,
}

enum class PerformancePreset {
    CONSERVATIVE,
    BALANCED,
    PERFORMANCE,
}

enum class TranslationBackend(val executableName: String, val label: String) {
    BOX64("box64", "Box64"),
    FEX("FEXInterpreter", "FEX-Emu"),
}

enum class GraphicsBackend(val label: String, val experimental: Boolean) {
    TURNIP("Mesa Turnip (Vulkan, Adreno only)", false),
    SYSTEM_VULKAN("Android vendor Vulkan driver", false),
    ZINK("Mesa Zink (OpenGL over Vulkan)", true),
    VIRGL("VirGL (virtualised OpenGL, VM use only)", true),
}

/** Display target chosen by the user. Phase 3 provides the actual server. */
enum class DisplayTarget {
    NONE,
    X11,
}

/**
 * Vulkan API version. Decoded from the encoding used by
 * `android.hardware.vulkan.version`: major << 22 | minor << 12.
 */
@Serializable
data class VulkanVersion(val major: Int, val minor: Int) : Comparable<VulkanVersion> {

    init {
        require(major >= 0) { "major must be >= 0" }
        require(minor >= 0) { "minor must be >= 0" }
    }

    val isKnown: Boolean get() = major > 0

    override fun compareTo(other: VulkanVersion): Int =
        compareValuesBy(this, other, { it.major }, { it.minor })

    override fun toString(): String = "$major.$minor"

    companion object {
        val UNKNOWN = VulkanVersion(0, 0)
        val VULKAN_1_1 = VulkanVersion(1, 1)
        val VULKAN_1_3 = VulkanVersion(1, 3)

        /** Decodes `major << 22 | minor << 12` as defined for the Vulkan hardware version feature. */
        fun fromEncoded(encoded: Int): VulkanVersion {
            require(encoded >= 0) { "encoded version must be >= 0" }
            return VulkanVersion((encoded ushr 22) and 0x7F, (encoded ushr 12) and 0x3FF)
        }

        fun encode(major: Int, minor: Int): Int = (major shl 22) or (minor shl 12)
    }
}

/**
 * DXVK releases that older hardware can still use.
 * Verified requirements:
 *  - DXVK 1.10.3 is the last release that runs on a Vulkan 1.1 driver.
 *  - DXVK 2.0 and newer require a Vulkan 1.3 driver.
 * Sources: https://github.com/doitsujin/dxvk/releases/tag/v2.0 and
 * https://github.com/doitsujin/dxvk/wiki/Driver-support
 */
enum class DxvkRelease(val tag: String, val minimumVulkan: VulkanVersion) {
    DXVK_1_10_3("v1.10.3", VulkanVersion(1, 1)),
    DXVK_2_7_1("v2.7.1", VulkanVersion(1, 3)),
    ;

    companion object {
        /** Highest release that the given Vulkan version can run, or null if Vulkan is below 1.1. */
        fun bestFor(vulkan: VulkanVersion): DxvkRelease? =
            entries.filter { vulkan >= it.minimumVulkan }.maxByOrNull { it.minimumVulkan }
    }
}
