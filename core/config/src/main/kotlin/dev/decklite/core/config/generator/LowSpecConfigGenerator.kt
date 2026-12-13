package dev.decklite.core.config.generator

import dev.decklite.core.config.classify.DeviceClassifier
import dev.decklite.core.config.env.EnvVarDictionary
import dev.decklite.core.config.model.CapabilityClass
import dev.decklite.core.config.model.CpuPlan
import dev.decklite.core.config.model.DisplayTarget
import dev.decklite.core.config.model.DxvkRelease
import dev.decklite.core.config.model.EnginePlan
import dev.decklite.core.config.model.EnvEntry
import dev.decklite.core.config.model.GeneratedConfig
import dev.decklite.core.config.model.GpuVendor
import dev.decklite.core.config.model.GraphicsBackend
import dev.decklite.core.config.model.HardwareProfile
import dev.decklite.core.config.model.LaunchEnvironment
import dev.decklite.core.config.model.MemoryPlan
import dev.decklite.core.config.model.PerformancePreset
import dev.decklite.core.config.model.RuntimePaths
import dev.decklite.core.config.model.RuntimeVerification
import dev.decklite.core.config.model.ShaderCachePlan
import dev.decklite.core.config.model.TranslationBackend

/** All inputs of one generation run. */
data class GenerationRequest(
    val profile: HardwareProfile,
    val paths: RuntimePaths,
    val preset: PerformancePreset = PerformancePreset.BALANCED,
    val preferredTranslator: TranslationBackend = TranslationBackend.BOX64,
    val runtime: RuntimeVerification = RuntimeVerification.NONE,
    val display: DisplayTarget = DisplayTarget.NONE,
    val graphicsOverride: GraphicsBackend? = null,
    val diagnostics: Boolean = false,
    val gameOverrides: Map<String, String> = emptyMap(),
)

/**
 * Builds a launch configuration from a [HardwareProfile].
 *
 * The generator is a pure function of [GenerationRequest]: no I/O, no clock, no randomness,
 * and every list is sorted before it leaves the class. Units are clamped by the capability
 * class so that a weak device never receives settings it cannot survive.
 *
 * Environment entries can only be created through [EnvVarDictionary], so an undocumented
 * variable name or an out-of-range value throws instead of reaching a launch.
 */
class LowSpecConfigGenerator {

    fun generate(request: GenerationRequest): GeneratedConfig {
        val profile = request.profile
        val classification = DeviceClassifier.classify(profile)
        val warnings = ArrayList<String>()
        val notes = ArrayList<String>(classification.notes)

        warnings.addAll(classification.blockingReasons)

        var preset = request.preset
        if (preset == PerformancePreset.PERFORMANCE && !presetAllowed(classification.capability)) {
            preset = PerformancePreset.BALANCED
            warnings += "Preset PERFORMANCE needs a supported device with at least " +
                "${DeviceClassifier.MINIMUM_RAM_MB} MB of usable RAM. Using BALANCED."
        }

        val cpu = planCpu(profile, preset)
        val memory = planMemory(profile, preset)
        val shaderCache = planShaderCache(profile, request.paths, preset)
        if (shaderCache.sizeLimitMb < MIN_SHADER_CACHE_MB) {
            warnings += "Only ${profile.availableStorageMb} MB of free storage. The DXVK shader cache " +
                "is limited to ${shaderCache.sizeLimitMb} MB; stutter will increase."
        }

        val engine = planEngine(profile, request, warnings, notes)
        val environment = buildEnvironment(request, engine, cpu, memory, preset, warnings)
        if (engine.dxvkRelease == null) {
            notes += "No DXVK release supports Vulkan ${profile.vulkanVersion}. Only OpenGL games " +
                "through wined3d can run on this device."
        }

        return GeneratedConfig(
            generatorVersion = GENERATOR_VERSION,
            capability = classification.capability,
            engine = engine,
            cpu = cpu,
            memory = memory,
            shaderCache = shaderCache,
            environment = environment,
            warnings = warnings.toList(),
            notes = notes.toList(),
            profile = profile,
        )
    }

    private fun presetAllowed(capability: CapabilityClass): Boolean =
        capability == CapabilityClass.LOW ||
            capability == CapabilityClass.BALANCED ||
            capability == CapabilityClass.HIGH

    private fun planCpu(profile: HardwareProfile, preset: PerformancePreset): CpuPlan {
        val cores = profile.totalCpuCores.coerceAtLeast(2)
        val reserved = if (cores >= 8) 2 else 1
        var threads = (cores - reserved).coerceIn(2, MAX_GUEST_THREADS)
        if (preset == PerformancePreset.CONSERVATIVE) {
            threads = threads.coerceAtMost(maxOf(2, cores / 2))
        }
        val reason = "$cores cores, $reserved kept for Android and the UI, " +
            "guest limited to $threads threads"
        return CpuPlan(guestThreads = threads, reservedHostCores = reserved, reason = reason)
    }

    private fun planMemory(profile: HardwareProfile, preset: PerformancePreset): MemoryPlan {
        val reserve = (profile.totalRamMb * 25 / 100).coerceIn(768L, 1536L)
        val maxGuest = (profile.totalRamMb - reserve).coerceIn(512L, 4096L)
        val wantedCacheMb = when (preset) {
            PerformancePreset.CONSERVATIVE -> 512
            PerformancePreset.BALANCED -> 1024
            PerformancePreset.PERFORMANCE -> 2048
        }
        val storageCapMb = (profile.availableStorageMb / 20).coerceAtLeast(64L).toInt()
        val dynaCacheMb = minOf(wantedCacheMb, minOf(MAX_DYNA_CACHE_MB, storageCapMb))
        return MemoryPlan(
            preset = preset,
            reservedForAndroidMb = reserve,
            maxGuestRamMb = maxGuest,
            dynaCacheLimitMb = dynaCacheMb,
        )
    }

    private fun planShaderCache(
        profile: HardwareProfile,
        paths: RuntimePaths,
        preset: PerformancePreset,
    ): ShaderCachePlan {
        val wantedMb = when (preset) {
            PerformancePreset.CONSERVATIVE -> 256
            PerformancePreset.BALANCED -> 512
            PerformancePreset.PERFORMANCE -> 1024
        }
        val storageCapMb = (profile.availableStorageMb / 10).toInt()
        val sizeMb = minOf(wantedMb, storageCapMb, MAX_SHADER_CACHE_MB)
        return ShaderCachePlan(directory = paths.dxvkShaderCacheDir, sizeLimitMb = sizeMb.coerceAtLeast(0))
    }

    private fun planEngine(
        profile: HardwareProfile,
        request: GenerationRequest,
        warnings: MutableList<String>,
        notes: MutableList<String>,
    ): EnginePlan {
        var translator = request.preferredTranslator
        if (translator == TranslationBackend.FEX) {
            when {
                !profile.cpuArchitecture.isArm64 -> {
                    warnings += "FEX-Emu needs an ARM64 host. Falling back to Box64."
                    translator = TranslationBackend.BOX64
                }

                !request.runtime.fexAvailable -> {
                    warnings += "FEX-Emu is selected but no verified FEX binary is installed. " +
                        "Falling back to Box64."
                    translator = TranslationBackend.BOX64
                }

                request.runtime.fexVersion == null -> {
                    notes += "FEX-Emu is installed but its version is unknown. Only the documented " +
                        "FEX_ environment variables are generated."
                }
            }
        }

        val translatorVerified = when (translator) {
            TranslationBackend.BOX64 -> request.runtime.box64Available
            TranslationBackend.FEX -> request.runtime.fexAvailable
        }
        if (!translatorVerified) {
            notes += "${translator.label} is not verified on this device. The launcher must validate " +
                "the binary before the first launch (Phase 2)."
        }

        val vulkanOk = profile.vulkanVersion >= DeviceClassifier.minimumVulkan
        var graphics = if (profile.gpuVendor == GpuVendor.ADRENO && vulkanOk) {
            GraphicsBackend.TURNIP
        } else {
            GraphicsBackend.SYSTEM_VULKAN
        }

        val override = request.graphicsOverride
        if (override != null) {
            when {
                override.experimental -> warnings +=
                    "${override.label} is experimental and is not wired in Phase 1. " +
                        "Keeping ${graphics.label}."

                override == GraphicsBackend.TURNIP && !(profile.gpuVendor == GpuVendor.ADRENO && vulkanOk) ->
                    warnings += "Turnip needs an Adreno GPU and Vulkan 1.1 or newer. " +
                        "${profile.gpuVendor.label} keeps the vendor driver."

                override == GraphicsBackend.TURNIP -> graphics = GraphicsBackend.TURNIP

                else -> graphics = GraphicsBackend.SYSTEM_VULKAN
            }
        }

        val turnipActive = graphics == GraphicsBackend.TURNIP && request.runtime.turnipIcdPresent
        if (graphics == GraphicsBackend.TURNIP && !turnipActive) {
            notes += "Turnip is planned for this Adreno GPU. The isolated ICD is installed in Phase 3. " +
                "Until then the Android vendor Vulkan driver stays active; nothing is replaced."
        }
        if (request.runtime.turnipIcdPresent && !request.runtime.turnipFunctional) {
            notes += "The Turnip ICD is present but has not opened a Vulkan device yet. " +
                "VK_DRIVER_FILES is only emitted after a successful device enumeration."
        }

        val dxvk = DxvkRelease.bestFor(profile.vulkanVersion)
        if (dxvk == null) {
            warnings += "Vulkan ${profile.vulkanVersion} is below 1.1, so DXVK cannot run."
        } else if (profile.gpuVendor != GpuVendor.ADRENO) {
            notes += "${profile.gpuVendor.label} uses the Android vendor Vulkan driver. " +
                "DXVK ${dxvk.tag} may fail when that driver lacks required Vulkan features."
        }

        val icdFile = if (graphics == GraphicsBackend.TURNIP && turnipActive) request.paths.mesaIcdFile else null

        return EnginePlan(
            translator = translator,
            translatorRequiresRuntimeValidation = !translatorVerified,
            graphics = graphics,
            graphicsRequiresRuntimeValidation = graphics == GraphicsBackend.TURNIP,
            dxvkRelease = dxvk,
            vulkanIcdFile = icdFile,
        )
    }

    private fun buildEnvironment(
        request: GenerationRequest,
        engine: EnginePlan,
        cpu: CpuPlan,
        memory: MemoryPlan,
        preset: PerformancePreset,
        warnings: MutableList<String>,
    ): LaunchEnvironment {
        val entries = LinkedHashMap<String, EnvEntry>()

        fun put(name: String, value: String, purpose: String) {
            val entry = EnvVarDictionary.entry(name, value, purpose)
            entries[entry.name] = entry
        }

        when (engine.translator) {
            TranslationBackend.BOX64 -> {
                val cores = request.profile.totalCpuCores.coerceAtLeast(2)
                val bigBlock = when (preset) {
                    PerformancePreset.CONSERVATIVE -> 1
                    PerformancePreset.BALANCED -> if (cores >= 6) 3 else 2
                    PerformancePreset.PERFORMANCE -> 3
                }
                val strongMem = when (preset) {
                    PerformancePreset.CONSERVATIVE -> 2
                    PerformancePreset.BALANCED -> 1
                    PerformancePreset.PERFORMANCE -> 0
                }
                val safeFlags = if (preset == PerformancePreset.CONSERVATIVE) 2 else 1

                put("BOX64_DYNAREC", "1", "Use the dynamic recompiler; the interpreter is far too slow.")
                put("BOX64_DYNAREC_BIGBLOCK", bigBlock.toString(), "Larger translation blocks raise speed on older cores.")
                put("BOX64_DYNAREC_STRONGMEM", strongMem.toString(), "x86 memory ordering; higher values fix crashes, lower values run faster.")
                put("BOX64_DYNAREC_SAFEFLAGS", safeFlags.toString(), "Flag handling on CALL/RET. Never lowered below 1 for games.")
                put("BOX64_MAXCPU", cpu.guestThreads.toString(), "Guest thread limit; matches the reported CPU plan.")
                put("BOX64_DYNACACHE", "1", "Cache translated blocks between runs to cut load time.")
                put("BOX64_DYNACACHE_FOLDER", request.paths.dynaCacheDir, "Cache is kept inside app storage.")
                put("BOX64_DYNACACHE_LIMIT", memory.dynaCacheLimitMb.toString(), "Cache size in MiB; bounded by free storage.")
                put("BOX64_NOBANNER", "1", "No banner text in the game log.")
                put("BOX64_LOG", if (request.diagnostics) "2" else "0", "Log level; 0 keeps normal runs quiet.")
                put("BOX64_MMAP32", "1", "32-bit friendly mappings help Wine WOW64.")
                put(
                    "BOX64_LD_LIBRARY_PATH",
                    "${request.paths.stackRoot}/box64-x86-libs/usr/lib/box64-x86_64-linux-gnu",
                    "x86_64 libraries that Wine and its Unix modules load through Box64.",
                )
            }

            TranslationBackend.FEX -> {
                put("FEX_ROOTFS", request.paths.fexRootfsDir, "Path to the x86_64 root filesystem FEX uses.")
                put("FEX_MULTIBLOCK", if (preset == PerformancePreset.CONSERVATIVE) "0" else "1", "Multiblock JIT; off for the most stable preset.")
                put("FEX_TSOENABLED", "1", "Emulate the x86 memory model. Required by most Windows games.")
                put("FEX_SILENTLOG", if (request.diagnostics) "0" else "1", "Keep the console quiet unless diagnostics are on.")
                put("FEX_MAXINST", "5000", "Instruction budget per block; the upstream default.")
            }
        }

        put("WINEPREFIX", request.paths.winePrefixDir, "Per-game Wine prefix in app storage.")
        put("WINEARCH", "win64", "64-bit prefix; the runtime ships an x86_64 Wine build.")
        put("WINEDEBUG", if (request.diagnostics) "err+all" else "-all", "Wine log channels.")

        val dxvk = engine.dxvkRelease
        if (dxvk != null) {
            put(
                "WINEDLLOVERRIDES",
                "d3d8,d3d9,d3d10core,d3d11,dxgi=n,b",
                "Load the DXVK DLLs from the prefix instead of Wine's builtin ones.",
            )
            put("DXVK_SHADER_CACHE", "1", "Persist compiled pipelines.")
            put("DXVK_SHADER_CACHE_PATH", request.paths.dxvkShaderCacheDir, "Shader cache stays inside app storage.")
            put("DXVK_LOG_LEVEL", if (request.diagnostics) "info" else "none", "DXVK log verbosity.")
            if (request.diagnostics) {
                put("DXVK_HUD", "fps,frametimes", "On-screen frame rate and frame time graph.")
            }
        }

        engine.vulkanIcdFile?.let { icd ->
            put("VK_DRIVER_FILES", icd, "Load only the isolated Turnip ICD for this launch.")
        }

        if (request.display == DisplayTarget.X11) {
            put("DISPLAY", ":0", "X11 display served by the Phase 3 display layer.")
        }

        request.gameOverrides.toSortedMap().forEach { (name, value) ->
            if (!EnvVarDictionary.isSupported(name)) {
                warnings += "Ignored override '$name': it is not in the supported variable list."
                return@forEach
            }
            val applied = runCatching { EnvVarDictionary.entry(name, value, "Per-game override.") }
            applied.onSuccess { entries[it.name] = it }
                .onFailure { warnings += "Ignored override '$name=$value': ${it.message}" }
        }

        return LaunchEnvironment(entries.values.sortedBy { it.name })
    }

    companion object {
        const val GENERATOR_VERSION = "phase1-1"
        const val MAX_GUEST_THREADS = 6
        const val MAX_DYNA_CACHE_MB = 2048
        const val MAX_SHADER_CACHE_MB = 1024
        const val MIN_SHADER_CACHE_MB = 64
    }
}
