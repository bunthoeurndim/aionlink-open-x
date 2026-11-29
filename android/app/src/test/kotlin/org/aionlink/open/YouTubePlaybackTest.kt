package org.aionlink.open

import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.schabi.newpipe.extractor.downloader.Request

/**
 * JVM unit tests for the native YouTube screen (branch feature/native-youtube).
 * Only the extractor-agnostic pure functions are tested here: stream picking,
 * duration formatting and URL parsing. The live extractor calls need the network
 * and the player needs Android, so both are proven by the phone/car test, not here.
 */
class YouTubePlaybackTest {

    private fun stream(url: String, resolution: Int = 0, videoOnly: Boolean = false, bitrate: Int = 0) =
        YtStream(url, "video/mp4", resolution, videoOnly, bitrate)

    @Test
    fun progressiveAtOrBelow720Wins() {
        val video = listOf(
            stream("p1080", 1080),
            stream("p720", 720),
            stream("p360", 360),
        )
        val sources = pickPlaybackSources(video, emptyList())
        assertEquals("p720", sources?.videoUrl)
        assertNull(sources?.audioUrl)
    }

    @Test
    fun only1080ProgressiveFallsBackToLowestProgressive() {
        val video = listOf(stream("p1080", 1080))
        val sources = pickPlaybackSources(video, emptyList())
        assertEquals("p1080", sources?.videoUrl)
        assertNull(sources?.audioUrl)
    }

    @Test
    fun videoOnlyPlusAudioMergesWhenNoProgressive() {
        val video = listOf(
            stream("v1080", 1080, videoOnly = true),
            stream("v720", 720, videoOnly = true),
        )
        val audio = listOf(
            stream("a-low", bitrate = 64000),
            stream("a-high", bitrate = 128000),
        )
        val sources = pickPlaybackSources(video, audio)
        assertEquals("v720", sources?.videoUrl)
        assertEquals("a-high", sources?.audioUrl)
    }

    @Test
    fun noStreamsReturnsNull() {
        assertNull(pickPlaybackSources(emptyList(), emptyList()))
        assertNull(pickPlaybackSources(listOf(stream("v720", 720, videoOnly = true)), emptyList()))
    }

    @Test
    fun durationsFormat() {
        assertEquals("0:00", formatDuration(0))
        assertEquals("4:32", formatDuration(272))
        assertEquals("1:05:30", formatDuration(3930))
        assertEquals("LIVE", formatDuration(-1))
    }

    @Test
    fun videoIdParsing() {
        assertEquals("abc123", videoIdFromUrl("https://www.youtube.com/watch?v=abc123"))
        assertEquals("abc123", videoIdFromUrl("https://www.youtube.com/watch?v=abc123&t=42s"))
        assertEquals("", videoIdFromUrl("https://www.youtube.com/channel/UCxyz"))
        assertEquals("", videoIdFromUrl(""))
    }

    @Test
    fun resolutionParsing() {
        assertEquals(720, resolutionOf("720p"))
        assertEquals(720, resolutionOf("720p60"))
        assertEquals(0, resolutionOf(null))
        assertEquals(0, resolutionOf(""))
    }

    // Regression tests for the "No results." bug (build 57): the extractor's
    // InnerTube calls carry a JSON body with `Content-Type: application/json`
    // in the request headers, and the downloader used to hardcode
    // `application/x-www-form-urlencoded` as the body media type, so OkHttp
    // overwrote the header and YouTube answered HTTP 400 — which the
    // extractor's lenient parser swallowed into an empty list. These tests
    // run against a localhost server, no YouTube access needed.

    @Test
    fun jsonContentTypeHeaderWinsOverFormDefault() {
        assertEquals(
            "application/json",
            OkHttpDownloader.contentTypeOf(mapOf("Content-Type" to listOf("application/json"))),
        )
        assertEquals(
            "application/json",
            OkHttpDownloader.contentTypeOf(mapOf("content-type" to listOf("application/json"))),
        )
        assertEquals(
            "application/x-www-form-urlencoded",
            OkHttpDownloader.contentTypeOf(emptyMap()),
        )
    }

    @Test
    fun postSendsExtractorContentTypeHeader() {
        val server = HttpServer.create(InetSocketAddress(0), 0)
        var seenContentType: String? = null
        var seenBody = ""
        server.createContext("/search") { exchange ->
            seenContentType = exchange.requestHeaders.getFirst("Content-Type")
            seenBody = exchange.requestBody.readAllBytes().toString(Charsets.UTF_8)
            val response = "{}".toByteArray()
            exchange.sendResponseHeaders(200, response.size.toLong())
            exchange.responseBody.use { it.write(response) }
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/search"
            val body = """{"query":"Khmer"}""".toByteArray(Charsets.UTF_8)
            val request = Request.newBuilder()
                .post(url, body)
                .headers(mapOf("Content-Type" to listOf("application/json")))
                .build()
            OkHttpDownloader().execute(request)
            assertEquals("application/json", seenContentType)
            assertEquals("""{"query":"Khmer"}""", seenBody)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun httpErrorSurfacesAsExceptionNotEmptyResponse() {
        val server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/search") { exchange ->
            val response = """{"error":{"code":400}}""".toByteArray()
            exchange.sendResponseHeaders(400, response.size.toLong())
            exchange.responseBody.use { it.write(response) }
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/search"
            val request = Request.newBuilder().get(url).build()
            try {
                OkHttpDownloader().execute(request)
                fail("expected IOException for HTTP 400")
            } catch (e: IOException) {
                assertTrue(e.message!!.contains("400"))
            }
        } finally {
            server.stop(0)
        }
    }
}
