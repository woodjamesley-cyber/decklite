package dev.decklite.core.config.json

import dev.decklite.core.config.model.GeneratedConfig
import dev.decklite.core.config.model.LaunchEnvironment
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Deterministic JSON export. Lists are already sorted by the generator, defaults are
 * written explicitly and nulls are skipped, so the same request always produces the same
 * bytes. Used for bug reports and for the on-device diagnostics screen.
 */
object ConfigJson {

    private val format = Json {
        prettyPrint = true
        encodeDefaults = true
        explicitNulls = false
        ignoreUnknownKeys = true
    }

    fun encode(config: GeneratedConfig): String = format.encodeToString(config)

    fun encodeEnvironment(environment: LaunchEnvironment): String = format.encodeToString(environment)

    /** `KEY=value` lines in sorted order, ready for a shell script or a log file. */
    fun toShellExports(environment: LaunchEnvironment): String =
        environment.entries.joinToString(separator = "\n") { entry ->
            "export ${entry.name}='${entry.value.replace("'", "'\\''")}'"
        }
}
