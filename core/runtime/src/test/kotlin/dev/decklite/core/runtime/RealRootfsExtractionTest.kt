package dev.decklite.core.runtime

import dev.decklite.core.runtime.archive.TarExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

/**
 * Extracts the real pinned Debian layer. This is skipped in normal runs because the archive is
 * not committed. Run it with:
 *
 * ```
 * DECKLITE_ROOTFS_ARCHIVE=/tmp/debian-layer.tar.gz \
 *   gradle :core:runtime:testDebugUnitTest --tests '*RealRootfsExtractionTest*'
 * ```
 *
 * It is the only test that proves the unpacker handles the whole 28 MB layer, including the two
 * hard links that Android cannot create.
 */
class RealRootfsExtractionTest {

    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun `extracts the pinned Debian layer`() {
        val path = System.getenv("DECKLITE_ROOTFS_ARCHIVE")
        Assume.assumeTrue("set DECKLITE_ROOTFS_ARCHIVE to the Debian arm64 layer", path != null)
        val archive = File(path!!)
        Assume.assumeTrue("archive not found: $archive", archive.isFile)

        val root = temporary.newFolder("debian-rootfs")
        val result = TarExtractor().extract(archive, root)

        // Counts from the pinned layer: 3262 regular files, 452 directories, 505 symlinks,
        // 2 hard links (perl and perl5.36.0).
        assertEquals(3_262, result.files)
        assertEquals(452, result.directories)
        assertEquals(505, result.symlinks)
        assertEquals(2, result.hardLinks)
        assertEquals(result.skippedEntries.toString(), 0, result.skipped)
        assertTrue("bytes: ${result.bytesWritten}", result.bytesWritten > 97_000_000L)

        assertTrue(File(root, "etc/os-release").readText().contains("bookworm"))

        // /bin and /usr/bin are linked in Debian; the shell resolves through both.
        assertTrue(Files.isSymbolicLink(File(root, "bin").toPath()))
        assertTrue(File(root, "bin/sh").isFile)
        assertTrue(File(root, "bin/sh").canExecute())

        // The exact entry that failed on the phone: /usr/bin/perl5.36.0 is a hard link.
        val perl = File(root, "usr/bin/perl")
        val perlVersioned = File(root, "usr/bin/perl5.36.0")
        assertTrue(perl.isFile)
        assertTrue(perl.canExecute())
        assertTrue(perlVersioned.isFile)
        assertTrue(perlVersioned.canExecute())
        assertFalse(Files.isSymbolicLink(perlVersioned.toPath()))
        assertEquals(perl.length(), perlVersioned.length())
        assertEquals(perl.length(), 3_681_928L)

        // Nothing may be written outside the extraction root.
        assertTrue(root.listFiles()!!.isNotEmpty())
        assertFalse(File(temporary.root, "usr").exists())
    }
}
