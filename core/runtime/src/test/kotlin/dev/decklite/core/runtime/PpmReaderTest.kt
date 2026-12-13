package dev.decklite.core.runtime

import dev.decklite.core.runtime.display.PpmReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PpmReaderTest {

    private fun ppm(width: Int, height: Int, pixels: IntArray, maxValue: Int = 255): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("P6\n# a comment\n$width $height\n$maxValue\n".toByteArray())
        pixels.forEach { pixel ->
            out.write((pixel shr 16) and 0xFF)
            out.write((pixel shr 8) and 0xFF)
            out.write(pixel and 0xFF)
        }
        return out.toByteArray()
    }

    @Test
    fun `reads pixels as opaque argb`() {
        val file = File(Files.createTempDirectory("decklite-ppm").toFile(), "frame.ppm")
        file.writeBytes(ppm(2, 2, intArrayOf(0xFF0000, 0x00FF00, 0x0000FF, 0x123456)))

        val image = PpmReader.read(file)

        assertEquals(2, image.width)
        assertEquals(2, image.height)
        assertEquals(0xFFFF0000.toInt(), image.argb[0])
        assertEquals(0xFF00FF00.toInt(), image.argb[1])
        assertEquals(0xFF0000FF.toInt(), image.argb[2])
        assertEquals(0xFF123456.toInt(), image.argb[3])
    }

    @Test
    fun `rejects a truncated frame`() {
        val file = File(Files.createTempDirectory("decklite-ppm").toFile(), "short.ppm")
        val full = ppm(4, 4, IntArray(16) { 0x808080 })
        file.writeBytes(full.copyOf(full.size - 5))
        assertThrows(java.io.IOException::class.java) { PpmReader.read(file) }
    }

    @Test
    fun `rejects a text ppm`() {
        val file = File(Files.createTempDirectory("decklite-ppm").toFile(), "text.ppm")
        file.writeText("P3\n1 1\n255\n0 0 0\n")
        assertThrows(java.io.IOException::class.java) { PpmReader.read(file) }
    }
}
