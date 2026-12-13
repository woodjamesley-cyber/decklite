package dev.decklite.core.runtime

import dev.decklite.core.runtime.archive.ArchiveSecurityException
import dev.decklite.core.runtime.archive.TarExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPInputStream

class TarExtractorTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private val extractor = TarExtractor()

    private fun gzip(entries: List<TarTestBuilder.Entry>): GZIPInputStream =
        GZIPInputStream(ByteArrayInputStream(TarTestBuilder.tarGz(entries)))

    private fun extract(entries: List<TarTestBuilder.Entry>): TarExtractor.Result {
        val destination = temporary.newFolder("rootfs")
        val archive = temporary.newFile("rootfs.tar.gz")
        archive.writeBytes(TarTestBuilder.tarGz(entries))
        return extractor.extract(archive, destination)
    }

    @Test
    fun `extracts directories files and symlinks`() {
        val result = extract(
            listOf(
                TarTestBuilder.Entry("./etc/", type = '5', mode = 0b111101101),
                TarTestBuilder.Entry("./etc/os-release", "NAME=Debian\n".toByteArray()),
                TarTestBuilder.Entry("./bin/", type = '5'),
                TarTestBuilder.Entry("./bin/sh", "#!/bin/sh\n".toByteArray(), mode = 0b111101101),
                TarTestBuilder.Entry("./bin/busybox", type = '2', linkName = "/bin/sh"),
            ),
        )

        val root = File(temporary.root, "rootfs")
        assertEquals("NAME=Debian\n", File(root, "etc/os-release").readText())
        assertEquals(2, result.files)
        assertEquals(2, result.directories)
        assertEquals(1, result.symlinks)
        assertEquals(0, result.skipped)
        assertTrue(Files.isSymbolicLink(File(root, "bin/busybox").toPath()))
        assertEquals("/bin/sh", Files.readSymbolicLink(File(root, "bin/busybox").toPath()).toString())
        assertTrue(File(root, "bin/sh").canExecute())
    }

    @Test
    fun `reads an xz compressed archive`() {
        val destination = temporary.newFolder("xz-root")
        val archive = temporary.newFile("wine.tar.xz")
        archive.writeBytes(
            TarTestBuilder.tarXz(
                listOf(
                    TarTestBuilder.Entry("./wine/", type = '5'),
                    TarTestBuilder.Entry("./wine/bin/", type = '5'),
                    TarTestBuilder.Entry("./wine/bin/wine", "ELF".toByteArray(), mode = 0b111101101),
                ),
            ),
        )

        val result = extractor.extract(archive, destination)

        assertEquals(1, result.files)
        assertEquals("ELF", File(destination, "wine/bin/wine").readText())
        assertTrue(File(destination, "wine/bin/wine").canExecute())
    }

    @Test
    fun `rejects parent directory traversal`() {
        val destination = temporary.newFolder("safe")
        val error = runCatching {
            extractor.extract(
                gzip(listOf(TarTestBuilder.Entry("../outside.txt", "x".toByteArray()))),
                destination,
            )
        }.exceptionOrNull()
        assertTrue(error is ArchiveSecurityException)
        assertTrue(File(temporary.root, "outside.txt").exists().not())
    }

    @Test
    fun `rejects absolute paths`() {
        val destination = temporary.newFolder("safe-absolute")
        val error = runCatching {
            extractor.extract(
                gzip(listOf(TarTestBuilder.Entry("/etc/passwd", "x".toByteArray()))),
                destination,
            )
        }.exceptionOrNull()
        assertTrue(error is ArchiveSecurityException)
    }

    @Test
    fun `refuses to write through a symbolic link`() {
        val destination = temporary.newFolder("symlink-root")
        val outside = temporary.newFolder("outside")
        val entries = listOf(
            TarTestBuilder.Entry("escape", type = '2', linkName = outside.absolutePath),
            TarTestBuilder.Entry("escape/payload.txt", "pwned".toByteArray()),
        )
        val error = runCatching {
            extractor.extract(gzip(entries), destination)
        }.exceptionOrNull()
        assertTrue(error is ArchiveSecurityException)
        assertTrue(File(outside, "payload.txt").exists().not())
    }

    @Test
    fun `skips device nodes and reports them`() {
        val result = extract(
            listOf(
                TarTestBuilder.Entry("./dev/", type = '5'),
                TarTestBuilder.Entry("./dev/null", type = '3'),
                TarTestBuilder.Entry("./etc/", type = '5'),
                TarTestBuilder.Entry("./etc/os-release", "NAME=Debian\n".toByteArray()),
            ),
        )
        assertEquals(1, result.skipped)
        assertTrue(result.skippedEntries.contains("./dev/null"))
    }

    @Test
    fun `stores a hard link as a copy because Android forbids hard links`() {
        val result = extract(
            listOf(
                TarTestBuilder.Entry("./bin/", type = '5'),
                TarTestBuilder.Entry("./bin/busybox", "content".toByteArray(), mode = 0b111101101),
                TarTestBuilder.Entry("./bin/sh", type = '1', linkName = "./bin/busybox"),
            ),
        )
        val root = File(temporary.root, "rootfs")
        assertEquals(1, result.hardLinks)
        assertEquals("content", File(root, "bin/sh").readText())
        assertNotNull(File(root, "bin/busybox").readText())
        assertTrue(File(root, "bin/sh").canExecute())
        // A copy, not the same inode: Files.isSameFile would throw or return false on Android.
        assertTrue(Files.isSameFile(File(root, "bin/sh").toPath(), File(root, "bin/busybox").toPath()).not())
    }

    @Test
    fun `extracts entries without a dot slash prefix`() {
        val result = extract(
            listOf(
                TarTestBuilder.Entry("etc/", type = '5'),
                TarTestBuilder.Entry("etc/os-release", "PRETTY_NAME=Debian\n".toByteArray()),
                TarTestBuilder.Entry("usr/", type = '5'),
                TarTestBuilder.Entry("usr/bin/", type = '5'),
                TarTestBuilder.Entry("usr/bin/dash", "x".toByteArray(), mode = 0b111101101),
                TarTestBuilder.Entry("bin", type = '2', linkName = "usr/bin"),
            ),
        )

        val root = File(temporary.root, "rootfs")
        assertEquals(2, result.files)
        assertEquals("PRETTY_NAME=Debian\n", File(root, "etc/os-release").readText())
        // /bin is a symlink, so /bin/dash must resolve to the extracted usr/bin/dash.
        assertEquals("x", File(root, "bin/dash").readText())
    }

    @Test
    fun `both compressed and plain entry points work`() {
        val destination = temporary.newFolder("both")
        val plain = TarTestBuilder.tar(
            listOf(TarTestBuilder.Entry("./etc/os-release", "NAME=Debian\n".toByteArray())),
        )
        val result = extractor.extract(ByteArrayInputStream(plain), destination)
        assertEquals(1, result.files)
        assertTrue(File(destination, "etc/os-release").isFile)
    }
}
