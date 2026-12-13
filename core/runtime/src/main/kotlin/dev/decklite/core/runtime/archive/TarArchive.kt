package dev.decklite.core.runtime.archive

import java.io.IOException
import java.io.InputStream

class ArchiveFormatException(message: String) : IOException(message)

/** One header of a tar stream. Content must be read from the supplied stream, if any. */
data class TarEntry(
    val name: String,
    val size: Long,
    val mode: Int,
    val type: Type,
    val linkName: String,
    val modifiedSeconds: Long,
) {
    enum class Type {
        FILE,
        DIRECTORY,
        SYMLINK,
        HARD_LINK,
        OTHER,
    }
}

/**
 * Minimal streaming tar reader: ustar, GNU long names and pax path records.
 *
 * It never reads a whole archive into memory. The consumer must not close the content
 * stream; the reader skips whatever the consumer did not read.
 */
object TarArchive {

    private const val BLOCK = 512
    private const val MAX_METADATA = 1 shl 20

    fun forEachEntry(input: InputStream, consumer: (TarEntry, InputStream?) -> Unit) {
        var pendingName: String? = null
        var pendingLink: String? = null
        val header = ByteArray(BLOCK)

        while (true) {
            if (!readFully(input, header)) return
            if (header.all { it == 0.toByte() }) return

            val rawName = cString(header, 0, 100)
            val prefix = cString(header, 345, 155)
            val size = parseNumber(header, 124, 12)
            val mode = parseNumber(header, 100, 8).toInt()
            val link = cString(header, 157, 100)
            val modified = parseNumber(header, 136, 12)
            val typeFlag = header[156].toInt().toChar()
            if (typeFlag == 'L' || typeFlag == 'K' || typeFlag == 'x' || typeFlag == 'g') {
                if (size > MAX_METADATA) throw ArchiveFormatException("Metadata record too large: $size")
                val payload = readPayload(input, size)
                when (typeFlag) {
                    'L' -> pendingName = cString(payload, 0, payload.size)
                    'K' -> pendingLink = cString(payload, 0, payload.size)
                    'x' -> {
                        val records = parsePax(payload)
                        records["path"]?.let { pendingName = it }
                        records["linkpath"]?.let { pendingLink = it }
                    }
                    // 'g' is a global pax record; this project does not use its fields.
                }
                continue
            }

            val name = pendingName ?: if (prefix.isNotEmpty()) "$prefix/$rawName" else rawName
            val linkName = pendingLink ?: link
            pendingName = null
            pendingLink = null

            val type = when (typeFlag) {
                '0', '7', '\u0000' -> TarEntry.Type.FILE
                '5' -> TarEntry.Type.DIRECTORY
                '2' -> TarEntry.Type.SYMLINK
                '1' -> TarEntry.Type.HARD_LINK
                else -> TarEntry.Type.OTHER
            }
            val entry = TarEntry(name, size, mode, type, linkName, modified)

            if (size > 0 && type == TarEntry.Type.FILE) {
                val limited = LimitedInputStream(input, size)
                consumer(entry, limited)
                limited.skipRemaining()
                // Content is padded to a whole block; without this skip every later header is misread.
                skipFully(input, padding(size))
            } else {
                consumer(entry, null)
                skipFully(input, size + padding(size))
            }
        }
    }

    private fun parsePax(payload: ByteArray): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        var index = 0
        while (index < payload.size) {
            var space = index
            while (space < payload.size && payload[space] != ' '.code.toByte()) space++
            if (space >= payload.size) break
            val length = String(payload, index, space - index).toIntOrNull() ?: break
            if (length <= 0 || index + length > payload.size) break
            val record = String(payload, space + 1, index + length - space - 2)
            val equals = record.indexOf('=')
            if (equals > 0) result[record.substring(0, equals)] = record.substring(equals + 1)
            index += length
        }
        return result
    }

    private fun readPayload(input: InputStream, size: Long): ByteArray {
        val bytes = ByteArray(size.toInt())
        if (!readFully(input, bytes)) throw ArchiveFormatException("Truncated metadata record")
        skipFully(input, padding(size))
        return bytes
    }

    private fun padding(size: Long): Long {
        val remainder = size % BLOCK
        return if (remainder == 0L) 0L else BLOCK - remainder
    }

    fun skipFully(input: InputStream, count: Long) {
        var remaining = count
        while (remaining > 0) {
            val skipped = input.skip(remaining)
            if (skipped > 0) {
                remaining -= skipped
                continue
            }
            if (input.read() < 0) return
            remaining--
        }
    }

    fun readFully(input: InputStream, buffer: ByteArray): Boolean {
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read < 0) return false
            offset += read
        }
        return true
    }

    private fun cString(bytes: ByteArray, offset: Int, length: Int): String {
        if (offset >= bytes.size) return ""
        val end = minOf(offset + length, bytes.size)
        var stop = offset
        while (stop < end && bytes[stop] != 0.toByte()) stop++
        return String(bytes, offset, stop - offset).trim()
    }

    private fun parseNumber(bytes: ByteArray, offset: Int, length: Int): Long {
        if (offset + length > bytes.size) return 0L
        if (bytes[offset].toInt() and 0x80 != 0) {
            // GNU base-256 encoding for large values.
            var value = 0L
            for (index in offset + 1 until offset + length) {
                value = (value shl 8) or (bytes[index].toLong() and 0xFF)
            }
            return value
        }
        val text = cString(bytes, offset, length)
        return text.toLongOrNull(8) ?: 0L
    }

    private class LimitedInputStream(
        private val source: InputStream,
        private var remaining: Long,
    ) : InputStream() {

        override fun read(): Int {
            if (remaining <= 0) return -1
            val value = source.read()
            if (value >= 0) remaining--
            return value
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (remaining <= 0) return -1
            val allowed = minOf(length.toLong(), remaining).toInt()
            val read = source.read(buffer, offset, allowed)
            if (read > 0) remaining -= read
            return read
        }

        fun skipRemaining() {
            skipFully(source, remaining)
            remaining = 0
        }

        override fun close() = Unit
    }
}
