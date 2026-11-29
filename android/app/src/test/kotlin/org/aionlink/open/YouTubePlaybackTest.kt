package org.aionlink.open

import java.io.IOException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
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
    // run the real OkHttpDownloader.execute() against an OkHttp interceptor
    // that answers with a canned response, so no network and no HTTP server
    // are involved. (A previous version used com.sun.net.httpserver, whose
    // jdk.httpserver module is not on the Android unit-test classpath in CI,
    // so the test sources would not compile there — run #85.)

    /** Captures the request the downloader built, for header/body assertions. */
    private class CapturedRequest {
        var request: okhttp3.Request? = null
        fun bodyText(): String {
            val body = request?.body ?: return ""
            val buffer = Buffer()
            body.writeTo(buffer)
            return buffer.readUtf8()
        }
    }

    /** OkHttpClient that never touches the network: its interceptor captures
     * the request and answers with the given canned status/body. */
    private fun cannedClient(code: Int, body: String, captured: CapturedRequest): OkHttpClient =
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            captured.request = request
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(if (code >= 400) "Bad Request" else "OK")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()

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
        val captured = CapturedRequest()
        val body = """{"query":"Khmer"}""".toByteArray(Charsets.UTF_8)
        val request = Request.newBuilder()
            .post("http://127.0.0.1/search", body)
            .headers(mapOf("Content-Type" to listOf("application/json")))
            .build()
        OkHttpDownloader(cannedClient(200, "{}", captured)).execute(request)
        // The header the extractor asked for, and — the actual regression —
        // the body's media type must be that same value, not the old
        // application/x-www-form-urlencoded default.
        assertEquals("application/json", captured.request?.header("Content-Type"))
        assertEquals("application/json", captured.request?.body?.contentType().toString())
        assertEquals("""{"query":"Khmer"}""", captured.bodyText())
    }

    @Test
    fun httpErrorSurfacesAsExceptionNotEmptyResponse() {
        val captured = CapturedRequest()
        val downloader = OkHttpDownloader(
            cannedClient(400, """{"error":{"code":400}}""", captured),
        )
        val request = Request.newBuilder().get("http://127.0.0.1/search").build()
        try {
            downloader.execute(request)
            fail("expected IOException for HTTP 400")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("400"))
        }
    }
}
