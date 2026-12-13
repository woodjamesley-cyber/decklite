package dev.decklite.core.config.model

import kotlinx.serialization.Serializable

/** One environment variable with the reason it is set and the upstream document that defines it. */
@Serializable
data class EnvEntry(
    val name: String,
    val value: String,
    val purpose: String,
    val documentation: String,
)

@Serializable
data class LaunchEnvironment(val entries: List<EnvEntry>) {
    val names: List<String> get() = entries.map { it.name }

    fun asMap(): Map<String, String> = entries.associate { it.name to it.value }
}

@Serializable
data class CpuPlan(
    val guestThreads: Int,
    val reservedHostCores: Int,
    val reason: String,
)

@Serializable
data class MemoryPlan(
    val preset: PerformancePreset,
    val reservedForAndroidMb: Long,
    val maxGuestRamMb: Long,
    val dynaCacheLimitMb: Int,
)

@Serializable
data class ShaderCachePlan(
    val directory: String,
    val sizeLimitMb: Int,
)

/** Which translator and which graphics stack the launcher will use for this game. */
@Serializable
data class EnginePlan(
    val translator: TranslationBackend,
    val translatorRequiresRuntimeValidation: Boolean,
    val graphics: GraphicsBackend,
    val graphicsRequiresRuntimeValidation: Boolean,
    val dxvkRelease: DxvkRelease?,
    /** Set only when an isolated ICD file is actually available. Never points at a vendor driver. */
    val vulkanIcdFile: String?,
)

/**
 * File layout owned by this app inside its private storage.
 * Phase 2 creates these directories; Phase 1 only describes them.
 */
@Serializable
data class RuntimePaths(
    val rootfsDir: String,
    val fexRootfsDir: String,
    val winePrefixDir: String,
    val wineBinary: String,
    val box64Binary: String,
    val fexBinary: String,
    val dynaCacheDir: String,
    val dxvkShaderCacheDir: String,
    val mesaIcdFile: String?,
    /** Where the host stack directory is bound inside the guest. */
    val stackRoot: String = "/opt/decklite",
) {
    companion object {
        private val GAME_ID_PATTERN = Regex("[A-Za-z0-9._-]{1,64}")

        /**
         * Builds the paths for one game. [gameId] is restricted to a safe character set so a
         * manifest value can never escape the prefix directory.
         */
        fun forBase(baseDir: String, gameId: String = "default"): RuntimePaths {
            require(GAME_ID_PATTERN.matches(gameId)) {
                "gameId must match ${GAME_ID_PATTERN.pattern}, was '$gameId'"
            }
            return RuntimePaths(
                rootfsDir = "$baseDir/rootfs/guest",
                fexRootfsDir = "$baseDir/rootfs/fex-x86_64",
                winePrefixDir = "$baseDir/prefixes/$gameId",
                wineBinary = "/opt/decklite/wine/bin/wine",
                box64Binary = "/opt/decklite/box64/usr/bin/box64",
                fexBinary = "$baseDir/runtime/fex/FEXInterpreter",
                dynaCacheDir = "$baseDir/cache/box64",
                dxvkShaderCacheDir = "$baseDir/cache/dxvk/$gameId",
                mesaIcdFile = "$baseDir/runtime/turnip/arm64-v8a/turnip_icd.aarch64.json",
            )
        }
    }
}

/** Everything Phase 1 produces. Deterministic: same input gives the same output. */
@Serializable
data class GeneratedConfig(
    val generatorVersion: String,
    val capability: CapabilityClass,
    val engine: EnginePlan,
    val cpu: CpuPlan,
    val memory: MemoryPlan,
    val shaderCache: ShaderCachePlan,
    val environment: LaunchEnvironment,
    val warnings: List<String>,
    val notes: List<String>,
    val profile: HardwareProfile,
)
