package dev.decklite.core.runtime.display

import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream

/** One frame of the virtual screen, as ARGB pixels ready for an Android bitmap. */
class PpmImage(
    val width: Int,
    val height: Int,
    val argb: IntArray,
) {
    init {
        require(width > 0 && height > 0) { "Invalid image size ${width}x$height" }
        require(argb.size >= width * height) { "Pixel buffer is too small" }
    }
}

/**
 * Reads a binary PPM (P6) file, the format `xwdtopnm` writes.
 * It is a plain 8-bit RGB image, so the parser needs no library.
 */
object PpmReader {

    fun read(file: File): PpmImage = BufferedInputStream(FileInputStream(file), 64 * 1024).use { read(it) }

    fun read(input: InputStream): PpmImage {
        val magic = readToken(input)
        if (magic != "P6") throw IOException("Not a binary PPM file: magic was '$magic'")
        val width = readToken(input).toIntOrNull() ?: throw IOException("Invalid PPM width")
        val height = readToken(input).toIntOrNull() ?: throw IOException("Invalid PPM height")
        val maxValue = readToken(input).toIntOrNull() ?: throw IOException("Invalid PPM maximum")
        if (width <= 0 || height <= 0) throw IOException("Invalid PPM size ${width}x$height")
        if (maxValue <= 0 || maxValue > 255) throw IOException("Unsupported PPM maximum $maxValue")

        val count = width * height
        val rgb = ByteArray(count * 3)
        var offset = 0
        while (offset < rgb.size) {
            val read = input.read(rgb, offset, rgb.size - offset)
            if (read < 0) throw IOException("Truncated PPM data: ${offset / 3} of $count pixels")
            offset += read
        }
        val argb = IntArray(count)
        var source = 0
        for (index in 0 until count) {
            val red = rgb[source++].toInt() and 0xFF
            val green = rgb[source++].toInt() and 0xFF
            val blue = rgb[source++].toInt() and 0xFF
            argb[index] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
        }
        return PpmImage(width, height, argb)
    }

    private fun readToken(input: InputStream): String {
        var current = input.read()
        while (true) {
            while (current != -1 && current.toChar().isWhitespace()) current = input.read()
            if (current == '#'.code) {
                while (current != -1 && current != '\n'.code) current = input.read()
            } else {
                break
            }
        }
        if (current == -1) throw IOException("Unexpected end of PPM header")
        val token = StringBuilder()
        while (current != -1 && !current.toChar().isWhitespace()) {
            token.append(current.toChar())
            current = input.read()
        }
        return token.toString()
    }
}
