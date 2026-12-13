package dev.decklite.core.runtime.archive

import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream
import org.tukaani.xz.XZInputStream

/**
 * Minimal reader for the Debian binary package format (`ar`).
 *
 * A `.deb` is an `ar` archive with three members: `debian-binary`, `control.tar.*` and
 * `data.tar.*`. Only the data member is needed to install a package into a rootfs or a
 * stack directory, so this reader returns exactly that member.
 */
object ArArchive {

    private val MAGIC = "!<arch>\n".toByteArray()

    fun dataTar(deb: File): InputStream {
        if (!deb.isFile) throw IOException("Package ${deb.absolutePath} does not exist")
        val input = BufferedInputStream(deb.inputStream(), BUFFER)
        val magic = ByteArray(MAGIC.size)
        if (!readFully(input, magic) || !magic.contentEquals(MAGIC)) {
            throw ArchiveFormatException("${deb.name} is not an ar archive")
        }
        while (true) {
            val header = ByteArray(60)
            if (!readFully(input, header)) throw ArchiveFormatException("${deb.name} has no data member")
            val name = String(header, 0, 16).trim().trimEnd('/')
            val size = String(header, 48, 10).trim().toLongOrNull()
                ?: throw ArchiveFormatException("${deb.name} has a bad member size")
            if (name.startsWith("data.tar")) {
                val body = readMember(input, size)
                return when {
                    name.endsWith(".xz") -> XZInputStream(ByteArrayInputStream(body))
                    name.endsWith(".gz") -> GZIPInputStream(ByteArrayInputStream(body))
                    name.endsWith(".tar") -> ByteArrayInputStream(body)
                    else -> throw ArchiveFormatException("Unsupported data member $name")
                }
            }
            skipFully(input, size + (size % 2))
        }
    }

    private fun readMember(input: InputStream, size: Long): ByteArray {
        if (size > MAX_MEMBER) throw ArchiveFormatException("Package member too large: $size")
        val bytes = ByteArray(size.toInt())
        if (!readFully(input, bytes)) throw EOFException("Truncated package member")
        return bytes
    }

    private fun readFully(input: InputStream, buffer: ByteArray): Boolean {
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read < 0) return false
            offset += read
        }
        return true
    }

    private fun skipFully(input: InputStream, count: Long) {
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

    private const val BUFFER = 64 * 1024

    /** Debian data members are far smaller than this; the limit only stops a broken file. */
    private const val MAX_MEMBER = 512L * 1024 * 1024
}
