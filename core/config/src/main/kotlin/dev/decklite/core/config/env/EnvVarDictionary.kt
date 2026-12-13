package dev.decklite.core.config.env

import dev.decklite.core.config.model.EnvEntry

/**
 * Registry of the environment variables this project is allowed to emit.
 *
 * The generator can only build entries through this registry, so a variable that is not
 * listed here cannot reach a launch configuration. Each entry records the upstream
 * document that defines the variable and, where the tool only accepts a fixed set of
 * values, that set is enforced.
 */
data class EnvVarSpec(
    val name: String,
    val component: String,
    val documentation: String,
    val allowedValues: Set<String>? = null,
)

object EnvVarDictionary {

    const val BOX64_DOC = "https://github.com/ptitSeb/box64/blob/main/docs/USAGE.md"
    const val WINE_DOC = "https://gitlab.winehq.org/wine/wine/-/wikis/Environment-Variables"
    const val DXVK_DOC = "https://github.com/doitsujin/dxvk/blob/master/README.md"
    const val MESA_DOC = "https://docs.mesa3d.org/envvars.html"
    const val ZINK_DOC = "https://docs.mesa3d.org/drivers/zink.html"
    const val VULKAN_LOADER_DOC =
        "https://github.com/KhronosGroup/Vulkan-Loader/blob/main/docs/LoaderDriverInterface.md"
    const val FEX_DOC = "https://wiki.fex-emu.com/index.php/Development:Configuration"
    const val X11_DOC = "https://www.x.org/releases/current/doc/libX11/Xlib.html"

    private fun range(from: Int, to: Int): Set<String> = (from..to).map { it.toString() }.toSet()

    private val specs: Map<String, EnvVarSpec> = listOf(
        EnvVarSpec("BOX64_PROFILE", "Box64", BOX64_DOC, setOf("safest", "safe", "default", "fast", "fastest")),
        EnvVarSpec("BOX64_DYNAREC", "Box64", BOX64_DOC, setOf("0", "1")),
        EnvVarSpec("BOX64_DYNAREC_BIGBLOCK", "Box64", BOX64_DOC, range(0, 3)),
        EnvVarSpec("BOX64_DYNAREC_STRONGMEM", "Box64", BOX64_DOC, range(0, 4)),
        EnvVarSpec("BOX64_DYNAREC_SAFEFLAGS", "Box64", BOX64_DOC, range(0, 2)),
        EnvVarSpec("BOX64_MAXCPU", "Box64", BOX64_DOC),
        EnvVarSpec("BOX64_DYNACACHE", "Box64", BOX64_DOC, setOf("0", "1", "2")),
        EnvVarSpec("BOX64_DYNACACHE_FOLDER", "Box64", BOX64_DOC),
        EnvVarSpec("BOX64_DYNACACHE_LIMIT", "Box64", BOX64_DOC),
        EnvVarSpec("BOX64_NOBANNER", "Box64", BOX64_DOC, setOf("0", "1")),
        EnvVarSpec("BOX64_LOG", "Box64", BOX64_DOC, range(0, 3)),
        EnvVarSpec("BOX64_MMAP32", "Box64", BOX64_DOC, setOf("0", "1")),
        EnvVarSpec("BOX64_LD_LIBRARY_PATH", "Box64", BOX64_DOC),

        EnvVarSpec("FEX_ROOTFS", "FEX-Emu", FEX_DOC),
        EnvVarSpec("FEX_MULTIBLOCK", "FEX-Emu", FEX_DOC, setOf("0", "1")),
        EnvVarSpec("FEX_TSOENABLED", "FEX-Emu", FEX_DOC, setOf("0", "1")),
        EnvVarSpec("FEX_SILENTLOG", "FEX-Emu", FEX_DOC, setOf("0", "1")),
        EnvVarSpec("FEX_MAXINST", "FEX-Emu", FEX_DOC),

        EnvVarSpec("WINEPREFIX", "Wine", WINE_DOC),
        EnvVarSpec("WINEARCH", "Wine", WINE_DOC, setOf("win32", "win64")),
        EnvVarSpec("WINEDEBUG", "Wine", WINE_DOC),
        EnvVarSpec("WINEDLLOVERRIDES", "Wine", WINE_DOC),

        EnvVarSpec("DXVK_HUD", "DXVK", DXVK_DOC),
        EnvVarSpec("DXVK_SHADER_CACHE", "DXVK", DXVK_DOC, setOf("0", "1")),
        EnvVarSpec("DXVK_SHADER_CACHE_PATH", "DXVK", DXVK_DOC),
        EnvVarSpec("DXVK_LOG_LEVEL", "DXVK", DXVK_DOC, setOf("none", "error", "warn", "info", "debug")),
        EnvVarSpec("DXVK_FILTER_DEVICE_NAME", "DXVK", DXVK_DOC),

        EnvVarSpec("VK_DRIVER_FILES", "Vulkan loader", VULKAN_LOADER_DOC),
        EnvVarSpec("TU_DEBUG", "Mesa Turnip", MESA_DOC),
        EnvVarSpec("GALLIUM_DRIVER", "Mesa", MESA_DOC),
        EnvVarSpec("ZINK_DESCRIPTORS", "Mesa Zink", ZINK_DOC, setOf("auto", "lazy", "db")),
        EnvVarSpec("MESA_GL_VERSION_OVERRIDE", "Mesa", MESA_DOC),
        EnvVarSpec("DISPLAY", "X11", X11_DOC),
    ).associateBy { it.name }

    fun spec(name: String): EnvVarSpec? = specs[name]

    fun isSupported(name: String): Boolean = specs.containsKey(name)

    fun requireSpec(name: String): EnvVarSpec =
        spec(name) ?: throw IllegalArgumentException("Unknown environment variable '$name': not in EnvVarDictionary")

    fun all(): List<EnvVarSpec> = specs.values.sortedBy { it.name }

    /** Throws when the variable is unknown or the value is outside the documented set. */
    fun validate(name: String, value: String) {
        val spec = requireSpec(name)
        require(value.isNotBlank()) { "Environment variable '$name' must not be blank" }
        val allowed = spec.allowedValues ?: return
        require(value in allowed) {
            "Value '$value' is not valid for '$name'. Allowed: ${allowed.sorted()}"
        }
    }

    fun entry(name: String, value: String, purpose: String): EnvEntry {
        validate(name, value)
        return EnvEntry(
            name = name,
            value = value,
            purpose = purpose,
            documentation = requireSpec(name).documentation,
        )
    }
}
