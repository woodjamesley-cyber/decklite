package dev.decklite.core.runtime.net

import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Streaming SHA-256 helper; the file is never loaded into memory. */
class FileDigest {

    fun sha256Hex(file: File): String {
        if (!file.isFile) throw IOException("${file.absolutePath} is not a file")
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }
}
