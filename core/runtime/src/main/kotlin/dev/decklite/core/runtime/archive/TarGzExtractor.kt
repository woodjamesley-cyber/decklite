package dev.decklite.core.runtime.archive

import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Paths
import java.util.zip.GZIPInputStream

class ArchiveSecurityException(message: String) : IOException(message)

/**
 * Extracts a `.tar.gz` into a directory.
 *
 * Safety rules:
 *  - an entry path that is absolute or that resolves outside [destination] is rejected;
 *  - a file is never written through a symbolic link: every parent is checked first;
 *  - hard links must point inside [destination];
 *  - device nodes, FIFOs and sockets are skipped and counted, because an app cannot create them.
 *
 * The gzip stream itself is integrity checked by [GZIPInputStream] (CRC32 and length).
 */
class TarGzExtractor {

    data class Result(
        val files: Int,
        val directories: Int,
        val symlinks: Int,
        val hardLinks: Int,
        val skipped: Int,
        val bytesWritten: Long,
        val skippedEntries: List<String>,
    )

    fun extract(archive: File, destination: File): Result {
        if (!archive.isFile) throw IOException("Archive ${archive.absolutePath} does not exist")
        GZIPInputStream(BufferedInputStream(archive.inputStream(), BUFFER)).use { stream ->
            return extract(stream, destination)
        }
    }

    fun extract(compressed: InputStream, destination: File): Result {
        destination.mkdirs()
        if (!destination.isDirectory) {
            throw IOException("Cannot create extraction directory ${destination.absolutePath}")
        }
        val root = destination.canonicalFile
        var files = 0
        var directories = 0
        var symlinks = 0
        var hardLinks = 0
        var skipped = 0
        var written = 0L
        val skippedEntries = ArrayList<String>()

        TarArchive.forEachEntry(compressed) { entry, content ->
            when (entry.type) {
                TarEntry.Type.DIRECTORY -> {
                    val target = resolveInside(root, entry.name)
                    ensureParents(target, root)
                    guardNoSymlinkParents(target, root)
                    if (!target.isDirectory && !target.mkdirs() && !target.isDirectory) {
                        throw IOException("Cannot create directory ${target.absolutePath}")
                    }
                    directories++
                }

                TarEntry.Type.FILE -> {
                    val target = resolveInside(root, entry.name)
                    ensureParents(target, root)
                    guardNoSymlinkParents(target, root)
                    if (target.isDirectory) throw IOException("${target.absolutePath} is a directory")
                    if (Files.isSymbolicLink(target.toPath())) Files.delete(target.toPath())
                    target.outputStream().use { output ->
                        if (content != null) {
                            val buffer = ByteArray(BUFFER)
                            while (true) {
                                val read = content.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                written += read
                            }
                        }
                    }
                    applyMode(target, entry.mode)
                    files++
                }

                TarEntry.Type.SYMLINK -> {
                    val target = resolveInside(root, entry.name)
                    ensureParents(target, root)
                    guardNoSymlinkParents(target, root)
                    if (entry.linkName.isBlank()) {
                        skipped++
                        skippedEntries += entry.name
                    } else {
                        if (Files.exists(target.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                            Files.delete(target.toPath())
                        }
                        Files.createSymbolicLink(target.toPath(), Paths.get(entry.linkName))
                        symlinks++
                    }
                }

                TarEntry.Type.HARD_LINK -> {
                    val target = resolveInside(root, entry.name)
                    val linkSource = try {
                        resolveInside(root, entry.linkName)
                    } catch (escape: ArchiveSecurityException) {
                        null
                    }
                    ensureParents(target, root)
                    guardNoSymlinkParents(target, root)
                    if (linkSource == null || !linkSource.isFile) {
                        skipped++
                        skippedEntries += entry.name
                    } else {
                        if (Files.exists(target.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                            Files.delete(target.toPath())
                        }
                        Files.createLink(target.toPath(), linkSource.toPath())
                        hardLinks++
                    }
                }

                TarEntry.Type.OTHER -> {
                    skipped++
                    skippedEntries += entry.name
                }
            }
        }

        return Result(
            files = files,
            directories = directories,
            symlinks = symlinks,
            hardLinks = hardLinks,
            skipped = skipped,
            bytesWritten = written,
            skippedEntries = skippedEntries.take(20),
        )
    }

    private fun resolveInside(root: File, entryName: String): File {
        val cleaned = entryName.removePrefix("./").trimEnd('/')
        if (cleaned.isEmpty() || cleaned == ".") return root
        if (cleaned.startsWith("/")) {
            throw ArchiveSecurityException("Absolute path in archive: $entryName")
        }
        val candidate = File(root, cleaned)
        val rootPath = root.canonicalPath
        val candidatePath = candidate.canonicalPath
        if (candidatePath != rootPath && !candidatePath.startsWith(rootPath + File.separator)) {
            throw ArchiveSecurityException("Path escapes destination: $entryName")
        }
        return candidate
    }

    private fun ensureParents(target: File, root: File) {
        var parent = target.parentFile
        val missing = ArrayList<File>()
        while (parent != null && parent.canonicalPath != root.canonicalPath && !parent.exists()) {
            missing += parent
            parent = parent.parentFile
        }
        missing.asReversed().forEach { it.mkdirs() }
    }

    private fun guardNoSymlinkParents(target: File, root: File) {
        var parent = target.parentFile
        while (parent != null && parent.canonicalPath != root.canonicalPath) {
            if (Files.isSymbolicLink(parent.toPath())) {
                throw ArchiveSecurityException(
                    "Refusing to write ${target.name} through symbolic link ${parent.absolutePath}",
                )
            }
            parent = parent.parentFile
        }
    }

    private fun applyMode(target: File, mode: Int) {
        val ownerExecutable = mode and 0b001000000 != 0
        target.setReadable(true, false)
        target.setWritable(true, true)
        if (ownerExecutable) target.setExecutable(true, false)
    }

    companion object {
        private const val BUFFER = 64 * 1024
    }
}
