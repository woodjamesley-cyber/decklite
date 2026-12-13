package dev.decklite.core.runtime.net

import dev.decklite.core.runtime.asset.AssetSpec
import dev.decklite.core.runtime.asset.RegistryCredentials
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class DownloadProgress(val bytesDownloaded: Long, val totalBytes: Long) {
    val fraction: Double
        get() = if (totalBytes <= 0L) 0.0 else (bytesDownloaded.toDouble() / totalBytes).coerceIn(0.0, 1.0)
}

@Serializable
internal data class RegistryTokenResponse(val token: String? = null)

class ChecksumMismatchException(
    val expected: String,
    val actual: String,
    val file: File,
) : IOException("SHA-256 mismatch for ${file.name}: expected $expected, got $actual")

/**
 * Downloads one [AssetSpec] into [directory].
 *
 * Properties:
 *  - resumable: a `.part` file is kept and continued with an HTTP Range request;
 *  - verified: the SHA-256 of the finished file must equal the manifest value;
 *  - retried: transient IO and 5xx errors are retried, a checksum mismatch is not;
 *  - cancellable: coroutine cancellation stops the transfer and keeps the `.part` file.
 */
class ResumableDownloader(
    private val client: OkHttpClient = defaultClient(),
    private val maxAttempts: Int = 3,
    private val retryDelayMillis: Long = 750L,
    private val digest: FileDigest = FileDigest(),
    /** Only unit tests against a local server set this. Production assets are https only. */
    private val allowInsecureUrls: Boolean = false,
) {

    suspend fun download(
        spec: AssetSpec,
        directory: File,
        onProgress: (DownloadProgress) -> Unit = {},
    ): File = withContext(Dispatchers.IO) {
        require(allowInsecureUrls || spec.url.startsWith("https://")) {
            "Refusing to download ${spec.id} over plain HTTP"
        }
        val credentials = spec.credentials
        require(allowInsecureUrls || credentials == null || credentials.tokenUrl.startsWith("https://")) {
            "Refusing to fetch a registry token over plain HTTP"
        }
        directory.mkdirs()
        val target = File(directory, spec.fileName)
        val part = File(directory, "${spec.fileName}.part")

        if (target.isFile && digest.sha256Hex(target).equals(spec.sha256, ignoreCase = true)) {
            onProgress(DownloadProgress(target.length(), target.length()))
            return@withContext target
        }
        if (target.isFile) {
            target.delete()
        }

        var attempt = 0
        while (attempt < maxAttempts) {
            attempt++
            coroutineContext.ensureActive()
            try {
                val token = credentials?.let { fetchToken(it) }
                transfer(part, spec, token, onProgress)
                coroutineContext.ensureActive()

                val actual = digest.sha256Hex(part)
                if (!actual.equals(spec.sha256, ignoreCase = true)) {
                    part.delete()
                    throw ChecksumMismatchException(spec.sha256, actual, part)
                }
                if (target.exists() && !target.delete()) {
                    throw IOException("Cannot replace ${target.absolutePath}")
                }
                if (!part.renameTo(target)) {
                    throw IOException("Cannot move ${part.name} to ${target.name}")
                }
                return@withContext target
            } catch (mismatch: ChecksumMismatchException) {
                throw mismatch
            } catch (cancelled: InterruptedIOException) {
                throw cancelled
            } catch (error: IOException) {
                if (attempt >= maxAttempts) throw error
                delay(retryDelayMillis * attempt)
            }
        }
        throw IOException("Download of ${spec.id} failed after $maxAttempts attempts")
    }

    /** Public registries hand out an anonymous pull token for the repository scope. */
    private fun fetchToken(credentials: RegistryCredentials): String {
        val request = Request.Builder().url(credentials.tokenUrl).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Registry token request failed with HTTP ${response.code}")
            }
            val body = response.body?.string() ?: throw IOException("Empty registry token response")
            val token = runCatching {
                Json { ignoreUnknownKeys = true }
                    .decodeFromString(RegistryTokenResponse.serializer(), body)
                    .token
            }.getOrNull()
            return token?.takeIf { it.isNotBlank() }
                ?: throw IOException("Registry token response for ${credentials.scope} has no token")
        }
    }

    private fun transfer(
        part: File,
        spec: AssetSpec,
        token: String?,
        onProgress: (DownloadProgress) -> Unit,
    ) {
        val alreadyThere = if (part.isFile) part.length() else 0L
        val resume = alreadyThere in 1 until spec.sizeBytes

        val request = Request.Builder()
            .url(spec.url)
            .header("Accept-Encoding", "identity")
            .apply { if (resume) header("Range", "bytes=$alreadyThere-") }
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code} while downloading ${spec.url}")
            }
            val body = response.body ?: throw IOException("Empty body for ${spec.url}")
            val appending = response.code == 206 && resume
            val startBytes = if (appending) part.length() else 0L
            if (!appending && part.exists() && !part.delete()) {
                throw IOException("Cannot reset ${part.absolutePath}")
            }
            val contentLength = body.contentLength()
            val total = when {
                appending && contentLength > 0 -> startBytes + contentLength
                contentLength > 0 -> contentLength
                else -> spec.sizeBytes
            }

            var written = startBytes
            onProgress(DownloadProgress(written, total))

            FileOutputStream(part, appending).use { output ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        if (Thread.currentThread().isInterrupted) {
                            throw InterruptedIOException("Download interrupted")
                        }
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        written += read
                        onProgress(DownloadProgress(written, total))
                    }
                }
            }
        }
    }

    companion object {
        private const val BUFFER_SIZE = 64 * 1024

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .retryOnConnectionFailure(false)
            .build()
    }
}
