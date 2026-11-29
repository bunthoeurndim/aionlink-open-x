package org.aionlink.open

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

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
}
