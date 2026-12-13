package dev.decklite.core.runtime

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer

/**
 * Local HTTP server for downloader tests. It supports Range requests, fails the first
 * request on demand, serves different bytes than the ones the spec pins, and answers the
 * registry token endpoint so the Authorization path can be tested.
 */
class TestAssetServer(private val payload: ByteArray) : AutoCloseable {

    private val server = MockWebServer()

    val rangeRequests = ArrayList<String?>()

    /** Authorization header of every blob request, in order. */
    val authorizationHeaders = ArrayList<String?>()

    @Volatile
    var failFirstRequest: Boolean = false

    @Volatile
    var overridePayload: ByteArray? = null

    /** When true the server ignores Range headers and always sends the whole file. */
    @Volatile
    var ignoreRange: Boolean = false

    /** When set, the token endpoint answers this HTTP code instead of a token. */
    @Volatile
    var tokenFailureCode: Int? = null

    private var servedRequests = 0

    val url: String
        get() = server.url("/rootfs.tar.gz").toString()

    val tokenUrl: String
        get() = server.url("/token").toString()

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path?.startsWith("/token") == true) {
                    tokenFailureCode?.let { return MockResponse().setResponseCode(it) }
                    return MockResponse().setBody("{\"token\":\"test-token\"}")
                }

                val range = request.getHeader("Range")
                synchronized(rangeRequests) { rangeRequests += range }
                synchronized(authorizationHeaders) {
                    authorizationHeaders += request.getHeader("Authorization")
                }

                val fail = synchronized(this@TestAssetServer) {
                    val result = failFirstRequest && servedRequests == 0
                    servedRequests++
                    result
                }
                if (fail) return MockResponse().setResponseCode(500)

                val body = overridePayload ?: payload
                val effectiveRange = if (ignoreRange) null else range
                val start = effectiveRange
                    ?.removePrefix("bytes=")
                    ?.substringBefore('-')
                    ?.toIntOrNull()

                if (start != null && start in 0 until body.size) {
                    val slice = body.copyOfRange(start, body.size)
                    return MockResponse()
                        .setResponseCode(206)
                        .setHeader(
                            "Content-Range",
                            "bytes $start-${body.size - 1}/${body.size}",
                        )
                        .setBody(Buffer().write(slice))
                }
                return MockResponse()
                    .setResponseCode(200)
                    .setBody(Buffer().write(body))
            }
        }
        server.start()
    }

    override fun close() {
        server.shutdown()
    }
}
