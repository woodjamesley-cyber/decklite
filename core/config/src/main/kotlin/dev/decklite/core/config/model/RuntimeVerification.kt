package dev.decklite.core.config.model

import kotlinx.serialization.Serializable

/**
 * Capabilities that can only be confirmed by running the component on the device.
 * Phase 1 leaves every flag at its default, so generated configurations stay
 * conservative. Phase 2 fills these values from the installed runtime.
 */
@Serializable
data class RuntimeVerification(
    val box64Available: Boolean = false,
    val box64Version: String? = null,
    val fexAvailable: Boolean = false,
    val fexVersion: String? = null,
    val wineAvailable: Boolean = false,
    val wineVersion: String? = null,
    val turnipIcdPresent: Boolean = false,
    /** True only after `vkEnumeratePhysicalDevices` returned a Turnip device. */
    val turnipFunctional: Boolean = false,
    val vulkanDriverApiVersion: VulkanVersion? = null,
) {
    companion object {
        /** Nothing installed or verified yet. */
        val NONE = RuntimeVerification()
    }
}
