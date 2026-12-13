package dev.decklite.core.runtime.install

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/** Written after a successful install and read on every start to detect a damaged runtime. */
@Serializable
data class InstallMarker(
    val manifestVersion: String,
    val assetId: String,
    val sha256: String,
    val installedAtEpochMs: Long,
    val fileCount: Int,
    val directoryCount: Int,
) {
    companion object {
        const val FILE_NAME = ".decklite-install.json"

        private val json = Json {
            prettyPrint = true
            ignoreUnknownKeys = true
        }

        fun read(directory: File): InstallMarker? {
            val file = File(directory, FILE_NAME)
            if (!file.isFile) return null
            return try {
                json.decodeFromString(InstallMarker.serializer(), file.readText())
            } catch (error: Exception) {
                null
            }
        }

        fun write(directory: File, marker: InstallMarker) {
            val file = File(directory, FILE_NAME)
            file.parentFile?.mkdirs()
            val temporary = File(directory, "$FILE_NAME.tmp")
            temporary.writeText(json.encodeToString(InstallMarker.serializer(), marker))
            if (file.exists() && !file.delete()) throw IOException("Cannot replace ${file.absolutePath}")
            if (!temporary.renameTo(file)) throw IOException("Cannot write ${file.absolutePath}")
        }
    }
}
