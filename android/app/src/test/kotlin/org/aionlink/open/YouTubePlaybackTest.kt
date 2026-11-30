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
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PaidContentException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.schabi.newpipe.extractor.exceptions.YoutubeMusicPremiumContentException
import org.schabi.newpipe.extractor.stream.StreamInfo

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

    // DASH picking (build 60): OTF streams arrive as generated DASH manifests,
    // not URLs. The picker must prefer plain URLs, then fall back to manifests.

    private fun dash(url: String, resolution: Int = 0, videoOnly: Boolean = false, bitrate: Int = 0) =
        YtStream(url, "video/mp4", resolution, videoOnly, bitrate, isDashManifest = true)

    @Test
    fun dashVideoOnlyPlusUrlAudioMerges() {
        val video = listOf(
            dash("d1080", 1080, videoOnly = true),
            dash("d720", 720, videoOnly = true),
        )
        val audio = listOf(stream("a-high", bitrate = 128000))
        val sources = pickPlaybackSources(video, audio)
        assertEquals("", sources?.videoUrl)
        assertEquals("d720", sources?.videoDashManifest)
        assertEquals("a-high", sources?.audioUrl)
        assertNull(sources?.audioDashManifest)
        assertEquals(720, sources?.videoResolution)
    }

    @Test
    fun dashVideoOnlyPlusDashAudioMerges() {
        val video = listOf(dash("d720", 720, videoOnly = true))
        val audio = listOf(dash("da", bitrate = 128000))
        val sources = pickPlaybackSources(video, audio)
        assertEquals("d720", sources?.videoDashManifest)
        assertEquals("da", sources?.audioDashManifest)
        assertNull(sources?.audioUrl)
    }

    @Test
    fun urlVideoOnlyPlusDashAudioMerges() {
        val video = listOf(stream("v720", 720, videoOnly = true))
        val audio = listOf(dash("da", bitrate = 128000))
        val sources = pickPlaybackSources(video, audio)
        assertEquals("v720", sources?.videoUrl)
        assertEquals("da", sources?.audioDashManifest)
        assertNull(sources?.audioUrl)
    }

    @Test
    fun urlPairBeatsDash() {
        // No: build 64 prefers DASH video (bounded segments, not throttled)
        // over a progressive video-only URL, even with URL audio on both.
        val video = listOf(
            stream("v720", 720, videoOnly = true),
            dash("d720", 720, videoOnly = true),
        )
        val audio = listOf(stream("a-high", bitrate = 128000))
        val sources = pickPlaybackSources(video, audio)
        assertEquals("d720", sources?.videoDashManifest)
        assertEquals("", sources?.videoUrl)
        assertEquals("a-high", sources?.audioUrl)
    }

    @Test
    fun dashVideoOnlyBeatsProgressive() {
        // The build-64 stall fix: a DASH video-only stream beats a
        // progressive muxed URL — the progressive fetch is the one
        // googlevideo throttles to ~9 s of playback.
        val video = listOf(
            dash("d720", 720, videoOnly = true),
            stream("p360", 360),
        )
        val audio = listOf(stream("a-high", bitrate = 128000))
        val sources = pickPlaybackSources(video, audio)
        assertEquals("d720", sources?.videoDashManifest)
        assertEquals("a-high", sources?.audioUrl)
        assertNull(sources?.audioDashManifest)
    }

    @Test
    fun dashProgressiveBeatsProgressiveMuxed() {
        val video = listOf(
            dash("dp720", 720),
            stream("p720", 720),
        )
        val sources = pickPlaybackSources(video, emptyList())
        assertEquals("dp720", sources?.videoDashManifest)
        assertEquals("", sources?.videoUrl)
    }

    @Test
    fun urlVideoOnlyPairBeatsProgressiveMuxed() {
        // Both are progressive video, but the merge is still ahead of the
        // muxed fallback in the build-64 order (DASH options first, then
        // URL pairs, then muxed last).
        val video = listOf(
            stream("v720", 720, videoOnly = true),
            stream("p360", 360),
        )
        val audio = listOf(stream("a-high", bitrate = 128000))
        val sources = pickPlaybackSources(video, audio)
        assertEquals("v720", sources?.videoUrl)
        assertEquals("a-high", sources?.audioUrl)
    }

    @Test
    fun progressiveMuxedStillPlaysWhenAlone() {
        // Last resort is still better than "No playable stream": a video
        // with only a progressive URL plays (and the stall recovery is the
        // net if it throttles).
        val video = listOf(stream("p360", 360))
        val sources = pickPlaybackSources(video, emptyList())
        assertEquals("p360", sources?.videoUrl)
        assertNull(sources?.videoDashManifest)
    }

    @Test
    fun dashVideoOnlyWithoutAudioReturnsNull() {
        assertNull(pickPlaybackSources(listOf(dash("d720", 720, videoOnly = true)), emptyList()))
    }

    @Test
    fun dashProgressiveAlonePlays() {
        val video = listOf(dash("dp720", 720))
        val sources = pickPlaybackSources(video, emptyList())
        assertEquals("dp720", sources?.videoDashManifest)
        assertEquals("", sources?.videoUrl)
        assertNull(sources?.audioUrl)
    }

    // Friendly extractor errors (build 60): YouTube's playability verdicts
    // surface as short reasons instead of the generic "No playable stream".

    @Test
    fun friendlyErrorMapsPlayabilityVerdicts() {
        assertEquals(
            "YouTube asked to confirm you're not a bot — this video can't play without signing in",
            friendlyStreamError(SignInConfirmNotBotException("bot")),
        )
        assertEquals(
            "This video is age-restricted and can't play without signing in",
            friendlyStreamError(AgeRestrictedContentException("age")),
        )
        assertEquals("This video is private", friendlyStreamError(PrivateContentException("private")))
        assertEquals(
            "This video isn't available in this country",
            friendlyStreamError(GeographicRestrictionException("country")),
        )
        assertEquals(
            "This video needs a YouTube Music Premium subscription",
            friendlyStreamError(YoutubeMusicPremiumContentException()),
        )
        assertEquals("This video is paid content", friendlyStreamError(PaidContentException("paid")))
    }

    @Test
    fun friendlyErrorKeepsYouTubeReasonForUnavailable() {
        assertEquals(
            "YouTube says this video is unavailable (Got error ERROR: \"reason\")",
            friendlyStreamError(ContentNotAvailableException("Got error ERROR: \"reason\"")),
        )
    }

    @Test
    fun friendlyErrorFindsWrappedVerdict() {
        // StreamInfo.getInfo rethrows a stream failure as
        // ContentNotAvailableException with the verdict as its cause, and other
        // extractor paths wrap verdicts in ExtractionException — the mapping
        // walks the cause chain for the specific type.
        val wrapped = ExtractionException(
            "Couldn't get video streams",
            SignInConfirmNotBotException("bot"),
        )
        assertEquals(
            "YouTube asked to confirm you're not a bot — this video can't play without signing in",
            friendlyStreamError(wrapped),
        )
    }

    @Test
    fun friendlyErrorMapsNoStreams() {
        // StreamExtractException's constructor is package-private, so build one
        // via reflection — it is what the extractor throws when YouTube returns
        // no streams at all (e.g. a SABR-only video with no streamingData).
        val ctor = StreamInfo.StreamExtractException::class.java
            .getDeclaredConstructor(String::class.java)
        ctor.isAccessible = true
        val e = ctor.newInstance("Could not get any stream. See error variable to get further details.")
        assertEquals(
            "YouTube returned no playable streams for this video",
            friendlyStreamError(e),
        )
    }

    @Test
    fun friendlyErrorFallsBackToMessage() {
        assertEquals(
            "HTTP 403 for https://example.com",
            friendlyStreamError(IOException("HTTP 403 for https://example.com")),
        )
        assertEquals("No playable stream for this video", friendlyStreamError(IOException("")))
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

    // Build 62: official-functions data — counts, the local library, history.

    @Test
    fun shortCountsFormat() {
        assertEquals("", formatShortCount(-1))
        assertEquals("0", formatShortCount(0))
        assertEquals("999", formatShortCount(999))
        assertEquals("1.5K", formatShortCount(1500))
        assertEquals("2.5M", formatShortCount(2_500_000))
    }

    @Test
    fun videoCarriesUploaderUrl() {
        val bare = YtVideo("id1", "Title", "Channel", 100, "thumb", "1K views")
        assertEquals("", bare.uploaderUrl)
        val withChannel = bare.copy(uploaderUrl = "https://www.youtube.com/channel/UCx")
        assertEquals("https://www.youtube.com/channel/UCx", withChannel.uploaderUrl)
    }

    private fun sampleVideo(id: String = "abc") =
        YtVideo(id, "Die With A Smile", "Lady Gaga", 243, "https://i.ytimg.com/vi/abc/hq.jpg", "1.2M views", "https://www.youtube.com/channel/UCx")

    @Test
    fun libraryEntryRoundTrips() {
        val video = sampleVideo()
        val decoded = YouTubeLibrary.decodeVideo(YouTubeLibrary.encodeVideo(video))
        assertEquals(video, decoded)
    }

    @Test
    fun libraryDecodeDropsBlankId() {
        assertNull(YouTubeLibrary.decodeVideo(""))
        assertNull(YouTubeLibrary.decodeVideo("title"))
    }

    @Test
    fun libraryListRoundTrips() {
        val videos = listOf(sampleVideo("a"), sampleVideo("b"))
        assertEquals(videos, YouTubeLibrary.decodeList(YouTubeLibrary.encodeList(videos)))
        assertEquals(emptyList<YtVideo>(), YouTubeLibrary.decodeList(""))
    }

    @Test
    fun libraryToggleAddsThenRemoves() {
        val video = sampleVideo()
        val (added, nowIn) = YouTubeLibrary.toggleInList(emptyList(), video)
        assertTrue(nowIn)
        assertEquals(listOf(video), added)
        val (removed, nowOut) = YouTubeLibrary.toggleInList(added, video)
        assertTrue(!nowOut)
        assertEquals(emptyList<YtVideo>(), removed)
    }

    @Test
    fun libraryToggleKeepsMostRecentFirstAndCaps() {
        val videos = (1..3).map { sampleVideo("v$it") }
        val (list, _) = YouTubeLibrary.toggleInList(videos, sampleVideo("new"), max = 3)
        assertEquals(listOf("new", "v1", "v2"), list.map { it.id })
    }

    @Test
    fun searchHistoryDedupesAndCaps() {
        val history = YouTubeLibrary.pushHistory(listOf("khmer", "music"), "KHMER")
        assertEquals(listOf("KHMER", "music"), history)
        val capped = YouTubeLibrary.pushHistory(listOf("a", "b"), "c", max = 2)
        assertEquals(listOf("c", "a"), capped)
        assertEquals(listOf("a"), YouTubeLibrary.pushHistory(listOf("a"), "   "))
    }

    @Test
    fun watchHistoryPrependsDedupesAndCaps() {
        val a = sampleVideo("a")
        val b = sampleVideo("b")
        var history = YouTubeLibrary.pushWatched(emptyList(), a)
        assertEquals(listOf("a"), history.map { it.id })
        history = YouTubeLibrary.pushWatched(history, b)
        assertEquals(listOf("b", "a"), history.map { it.id })
        // Re-watching moves it back to the front, no duplicate.
        history = YouTubeLibrary.pushWatched(history, a)
        assertEquals(listOf("a", "b"), history.map { it.id })
        val capped = YouTubeLibrary.pushWatched(listOf(a, b), sampleVideo("c"), max = 2)
        assertEquals(listOf("c", "a"), capped.map { it.id })
        assertEquals(listOf(a), YouTubeLibrary.pushWatched(listOf(a), sampleVideo("")))
    }
}
