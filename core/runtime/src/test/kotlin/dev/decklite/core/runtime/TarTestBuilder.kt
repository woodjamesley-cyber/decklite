package dev.decklite.core.runtime

import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import org.tukaani.xz.XZOutputStream

/**
 * Builds small ustar archives for tests. The format matches what GNU tar and Alpine's
 * minirootfs produce closely enough to exercise the reader.
 */
object TarTestBuilder {

    data class Entry(
        val name: String,
        val content: ByteArray = ByteArray(0),
        val type: Char = '0',
        val mode: Int = 0b110100100,
        val linkName: String = "",
    )

    fun tarGz(entries: List<Entry>): ByteArray {
        val raw = tar(entries)
        val compressed = ByteArrayOutputStream()
        GZIPOutputStream(compressed).use { it.write(raw) }
        return compressed.toByteArray()
    }

    fun tarXz(entries: List<Entry>): ByteArray {
        val raw = tar(entries)
        val compressed = ByteArrayOutputStream()
        XZOutputStream(compressed, org.tukaani.xz.LZMA2Options()).use { it.write(raw) }
        return compressed.toByteArray()
    }

    fun tar(entries: List<Entry>): ByteArray {
        val output = ByteArrayOutputStream()
        entries.forEach { entry ->
            output.write(header(entry))
            if (entry.type == '0' && entry.content.isNotEmpty()) {
                output.write(entry.content)
                val padding = (512 - entry.content.size % 512) % 512
                output.write(ByteArray(padding))
            }
        }
        output.write(ByteArray(1024))
        return output.toByteArray()
    }

    private fun header(entry: Entry): ByteArray {
        val nameBytes = entry.name.toByteArray()
        require(nameBytes.size <= 100) { "Test entry name is too long: ${entry.name}" }
        val header = ByteArray(512)
        System.arraycopy(nameBytes, 0, header, 0, nameBytes.size)
        putOctal(header, 100, 8, entry.mode.toLong())
        putOctal(header, 108, 8, 0)
        putOctal(header, 116, 8, 0)
        putOctal(header, 124, 12, entry.content.size.toLong())
        putOctal(header, 136, 12, 1_700_000_000L)
        header[148] = ' '.code.toByte()
        for (index in 149 until 156) header[index] = ' '.code.toByte()
        header[156] = entry.type.code.toByte()
        val link = entry.linkName.toByteArray()
        System.arraycopy(link, 0, header, 157, minOf(link.size, 100))
        "ustar".toByteArray().copyInto(header, 257)
        header[263] = '0'.code.toByte()
        header[264] = '0'.code.toByte()

        val checksum = header.sumOf { it.toInt() and 0xFF }
        val text = checksum.toString(8).padStart(6, '0')
        text.toByteArray().copyInto(header, 148)
        header[154] = 0
        header[155] = ' '.code.toByte()
        return header
    }

    private fun putOctal(target: ByteArray, offset: Int, length: Int, value: Long) {
        val text = value.toString(8).padStart(length - 1, '0')
        text.toByteArray().copyInto(target, offset)
        target[offset + length - 1] = 0
    }
}
