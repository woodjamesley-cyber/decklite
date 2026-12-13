package dev.decklite.core.runtime

import dev.decklite.core.runtime.asset.AssetKind
import dev.decklite.core.runtime.asset.AssetSpec
import dev.decklite.core.runtime.asset.RegistryCredentials
import dev.decklite.core.runtime.net.ChecksumMismatchException
import dev.decklite.core.runtime.net.DownloadProgress
import dev.decklite.core.runtime.net.ResumableDownloader
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class ResumableDownloaderTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private val payload = ByteArray(200_000) { index -> (index % 251).toByte() }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun spec(
        bytes: ByteArray = payload,
        url: String,
        credentials: RegistryCredentials? = null,
    ) = AssetSpec(
        id = "test-rootfs",
        url = url,
        sha256 = sha256(bytes),
        sizeBytes = bytes.size.toLong(),
        fileName = "rootfs.tar.gz",
        kind = AssetKind.ROOTFS_TAR_GZ,
        credentials = credentials,
    )

    private fun downloader(maxAttempts: Int = 3) = ResumableDownloader(
        maxAttempts = maxAttempts,
        retryDelayMillis = 1L,
        allowInsecureUrls = true,
    )

    @Test
    fun `downloads and verifies the file`() = runBlocking {
        TestAssetServer(payload).use { server ->
            val directory = temporary.newFolder("downloads")
            val progress = ArrayList<DownloadProgress>()
            val file = downloader().download(spec(url = server.url), directory) { progress += it }

            assertEquals(payload.size.toLong(), file.length())
            assertTrue(file.readBytes().contentEquals(payload))
            assertEquals(1.0, progress.last().fraction, 0.0001)
            assertFalse(File(directory, "rootfs.tar.gz.part").exists())
        }
    }

    @Test
    fun `resumes a partial file with a range request`() = runBlocking {
        TestAssetServer(payload).use { server ->
            val directory = temporary.newFolder("resume")
            val part = File(directory, "rootfs.tar.gz.part")
            part.writeBytes(payload.copyOfRange(0, 100_000))

            val file = downloader().download(spec(url = server.url), directory)

            assertTrue(file.readBytes().contentEquals(payload))
            assertEquals("bytes=100000-", server.rangeRequests.last())
        }
    }

    @Test
    fun `restarts when the server ignores the range`() = runBlocking {
        TestAssetServer(payload).use { server ->
            val directory = temporary.newFolder("restart")
            // The server ignores Range and answers 200, so the part file is rewritten from zero.
            server.ignoreRange = true
            File(directory, "rootfs.tar.gz.part").writeBytes(ByteArray(512) { 7 })
            val file = downloader().download(spec(url = server.url), directory)
            assertTrue(file.readBytes().contentEquals(payload))
        }
    }

    @Test
    fun `checksum mismatch deletes the download and throws`() = runBlocking {
        TestAssetServer(payload).use { server ->
            server.overridePayload = ByteArray(payload.size) { 1 }
            val directory = temporary.newFolder("mismatch")
            val error = runCatching {
                downloader().download(spec(url = server.url), directory)
            }.exceptionOrNull()

            assertTrue(error is ChecksumMismatchException)
            assertFalse(File(directory, "rootfs.tar.gz").exists())
            assertFalse(File(directory, "rootfs.tar.gz.part").exists())
        }
    }

    @Test
    fun `retries a server error`() = runBlocking {
        TestAssetServer(payload).use { server ->
            server.failFirstRequest = true
            val directory = temporary.newFolder("retry")
            val file = downloader(maxAttempts = 2).download(spec(url = server.url), directory)
            assertTrue(file.readBytes().contentEquals(payload))
            assertEquals(2, server.rangeRequests.size)
        }
    }

    @Test
    fun `second call reuses a verified file without a request`() = runBlocking {
        TestAssetServer(payload).use { server ->
            val directory = temporary.newFolder("cache")
            val first = downloader().download(spec(url = server.url), directory)
            val requestsAfterFirst = server.rangeRequests.size
            val second = downloader().download(spec(url = server.url), directory)

            assertEquals(first.absolutePath, second.absolutePath)
            assertEquals(requestsAfterFirst, server.rangeRequests.size)
        }
    }

    @Test
    fun `fetches a registry token and sends it with the blob`() = runBlocking {
        TestAssetServer(payload).use { server ->
            val directory = temporary.newFolder("registry")
            val file = downloader().download(
                spec(
                    url = server.url,
                    credentials = RegistryCredentials(server.tokenUrl, "library/debian"),
                ),
                directory,
            )

            assertTrue(file.readBytes().contentEquals(payload))
            assertEquals("Bearer test-token", server.authorizationHeaders.last())
        }
    }

    @Test
    fun `a failed token request is reported`() = runBlocking {
        TestAssetServer(payload).use { server ->
            server.tokenFailureCode = 403
            val directory = temporary.newFolder("registry-denied")
            val error = runCatching {
                downloader().download(
                    spec(
                        url = server.url,
                        credentials = RegistryCredentials(server.tokenUrl, "library/debian"),
                    ),
                    directory,
                )
            }.exceptionOrNull()

            assertTrue(error is java.io.IOException)
            assertTrue(error!!.message!!.contains("403"))
            assertFalse(File(directory, "rootfs.tar.gz").exists())
        }
    }

    @Test
    fun `plain http is refused unless explicitly allowed`() = runBlocking {
        TestAssetServer(payload).use { server ->
            val directory = temporary.newFolder("insecure")
            val strict = ResumableDownloader()
            val error = runCatching { strict.download(spec(url = server.url), directory) }.exceptionOrNull()
            assertTrue(error is IllegalArgumentException)
        }
    }
}
