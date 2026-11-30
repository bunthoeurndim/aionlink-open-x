package org.aionlink.open

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the YouTube playback policy (pure functions in
 * YouTubePlaybackPolicy.kt): stall recovery, the app-background gate, the
 * quality / subtitle choices the screen offers, and (build 66) the
 * plain-text description strip. The Android halves (ExoPlayer listener,
 * track selector, Activity onStop) are wired to these and
 * compile-verified; the device test proves them end to end.
 */
class YouTubePlaybackPolicyTest {

    // -- Stall policy: the ~9 s stall -------------------------------------

    @Test
    fun stallFiresAfterFiveSecondsStuckBuffering() {
        val p = PlaybackStallPolicy(stallAfterMs = 5_000L)
        // Playing to 9 s, then stuck: the first buffering ticks only
        // baseline the clock, the tick at/after +5 s fires.
        assertFalse(p.notePosition(9_000L, 0L, isBuffering = true))
        assertFalse(p.notePosition(9_000L, 4_999L, isBuffering = true))
        assertTrue(p.notePosition(9_000L, 5_000L, isBuffering = true))
    }

    @Test
    fun stallRecoveryResumesAtTheStallPositionNotZero() {
        val p = PlaybackStallPolicy()
        // The exact build-63 symptom, modelled: playing, stuck at 9 s.
        p.notePosition(9_000L, 0L, isBuffering = true)
        assertTrue(p.notePosition(9_000L, 5_000L, isBuffering = true))
        // The recovery resumes where the video stopped — never 0.
        assertEquals(9_000L, p.beginRecovery(9_000L))
        assertEquals(1, p.recoveriesUsed)
    }

    @Test
    fun advancingPositionNeverTriggersAStall() {
        val p = PlaybackStallPolicy(stallAfterMs = 5_000L)
        var t = 0L
        // A slow-but-advancing player (1 s of video per 3 s wall clock)
        // never trips the recovery, however long it plays.
        repeat(20) {
            assertFalse(p.notePosition(t.toLong(), t * 3L, isBuffering = true))
            t += 1_000L
        }
    }

    @Test
    fun pausedVideoDoesNotTripTheStallClock() {
        val p = PlaybackStallPolicy(stallAfterMs = 5_000L)
        // Paused for a minute at 30 s, then played into a stall: the stall
        // gets its full 5 s, not an immediate fire on the stale clock.
        assertFalse(p.notePosition(30_000L, 0L, isBuffering = false))
        assertFalse(p.notePosition(30_000L, 60_000L, isBuffering = false))
        assertFalse(p.notePosition(30_000L, 61_000L, isBuffering = true))
        assertTrue(p.notePosition(30_000L, 65_000L, isBuffering = true))
    }

    @Test
    fun stallBudgetIsThreeThenGivesUp() {
        val p = PlaybackStallPolicy(maxRecoveries = 3)
        assertTrue(p.onError(isIoOrSourceError = true))
        p.beginRecovery(9_000L)
        assertTrue(p.onError(isIoOrSourceError = true))
        p.beginRecovery(9_000L)
        assertTrue(p.onError(isIoOrSourceError = true))
        p.beginRecovery(9_000L)
        assertTrue(p.givenUp)
        assertFalse(p.onError(isIoOrSourceError = true))
        // A non-IO error (malformed source, decoder) never recovers.
        val q = PlaybackStallPolicy()
        assertFalse(q.onError(isIoOrSourceError = false))
    }

    @Test
    fun healthyPlaybackReplenishesTheBudget() {
        val p = PlaybackStallPolicy(maxRecoveries = 3)
        p.beginRecovery(9_000L)
        assertEquals(1, p.recoveriesUsed)
        p.noteHealthyPlayback()
        assertEquals(0, p.recoveriesUsed)
        assertFalse(p.givenUp)
    }

    @Test
    fun newVideoResetsStallHistory() {
        val p = PlaybackStallPolicy()
        p.beginRecovery(9_000L)
        p.onNewVideo()
        assertEquals(0, p.recoveriesUsed)
        assertFalse(p.givenUp)
    }

    // -- Background gate ----------------------------------------------------

    @Test
    fun backgroundPausesAPlayingVideo() {
        val g = YouTubeBackgroundGate()
        assertTrue(g.onBackgrounded(isPlaying = true))
        assertTrue(g.appBackgrounded)
        assertTrue(g.pausedByBackground)
        assertFalse(g.mayAutoPlay())
    }

    @Test
    fun backgroundWithNothingPlayingSetsTheFlagButPausesNothing() {
        val g = YouTubeBackgroundGate()
        assertFalse(g.onBackgrounded(isPlaying = false))
        assertTrue(g.appBackgrounded)
        assertFalse(g.mayAutoPlay())
    }

    @Test
    fun foregroundClearsTheFlagButNeverResumes() {
        val g = YouTubeBackgroundGate()
        g.onBackgrounded(isPlaying = true)
        g.onForegrounded()
        assertFalse(g.appBackgrounded)
        assertFalse(g.pausedByBackground)
        assertTrue(g.mayAutoPlay())
        // Nothing in the gate resumes playback: there is no "resume" to
        // call — the video stays paused until she presses play. (The
        // session's playVideo/ytPlayPause are the only resume paths.)
    }

    @Test
    fun carDashboardKeepsPlayingThroughABackgrounding() {
        val g = YouTubeBackgroundGate()
        g.setCarDashboardActive(true)
        assertFalse(g.onBackgrounded(isPlaying = true))
        assertFalse(g.appBackgrounded)
        assertTrue(g.mayAutoPlay())
        // And when the car dashboard ends, the rule applies again.
        g.setCarDashboardActive(false)
        assertTrue(g.onBackgrounded(isPlaying = true))
    }

    @Test
    fun backgroundIsIdempotentWhileAlreadyBackgrounded() {
        val g = YouTubeBackgroundGate()
        assertTrue(g.onBackgrounded(isPlaying = true))
        assertFalse(g.onBackgrounded(isPlaying = true))
    }

    @Test
    fun releaseForgetsTheGateState() {
        val g = YouTubeBackgroundGate()
        g.setCarDashboardActive(true)
        g.onBackgrounded(isPlaying = true)
        g.onReleased()
        assertFalse(g.appBackgrounded)
        assertFalse(g.carDashboardActive)
        assertTrue(g.mayAutoPlay())
    }

    // -- Quality choices ----------------------------------------------------

    private fun stream(resolution: Int, videoOnly: Boolean = true, dash: Boolean = false) =
        YtStream("u" + resolution, "video/mp4", resolution, videoOnly, 0, isDashManifest = dash)

    @Test
    fun qualityChoicesListRealHeightsOnly() {
        val choices = qualityChoices(
            listOf(stream(1080), stream(720), stream(480), stream(360), stream(240)),
        )
        // 1080 is above the thermal cap, so it is never offered; Auto first.
        assertEquals(listOf(0, 720, 480, 360, 240), choices)
    }

    @Test
    fun qualityChoicesEmptyWhenNothingAtOrBelowCap() {
        assertEquals(emptyList<Int>(), qualityChoices(listOf(stream(1080), stream(1440))))
        assertEquals(emptyList<Int>(), qualityChoices(emptyList()))
    }

    @Test
    fun qualityChoicesDedupeAndSort() {
        val choices = qualityChoices(
            listOf(stream(480), stream(720, dash = true), stream(480, dash = true), stream(720)),
        )
        assertEquals(listOf(0, 720, 480), choices)
    }

    // -- Subtitle choices ---------------------------------------------------

    private fun raw(
        url: String,
        suffix: String,
        tag: String,
        name: String = "",
        auto: Boolean = false,
    ) = RawSubtitle(url, suffix, tag, name, auto)

    @Test
    fun subtitleUrlAndMimePassesVttAndTtmlThrough() {
        assertEquals(
            "https://example.com/cap.vtt" to "text/vtt",
            subtitleUrlAndMime("https://example.com/cap.vtt", "vtt"),
        )
        assertEquals(
            "https://example.com/cap.ttml" to "application/ttml+xml",
            subtitleUrlAndMime("https://example.com/cap.ttml", "ttml"),
        )
    }

    @Test
    fun subtitleUrlAndMimeRewritesTimedtextSrvToVtt() {
        assertEquals(
            "https://www.youtube.com/api/timedtext?v=x&lang=en&fmt=vtt" to "text/vtt",
            subtitleUrlAndMime(
                "https://www.youtube.com/api/timedtext?v=x&lang=en&fmt=srv3",
                "srv3",
            ),
        )
        assertEquals(
            "https://www.youtube.com/api/timedtext?v=x&lang=km&fmt=vtt" to "text/vtt",
            subtitleUrlAndMime(
                "https://www.youtube.com/api/timedtext?v=x&lang=km",
                "srv1",
            ),
        )
    }

    @Test
    fun subtitleUrlAndMimeDropsUnsupportedNonTimedtext() {
        assertNull(subtitleUrlAndMime("https://example.com/cap.srv3", "srv3"))
        assertNull(subtitleUrlAndMime("", "vtt"))
    }

    @Test
    fun subtitleChoicesOnePerLanguagePreferringVttAndHuman() {
        val chosen = subtitleChoices(
            listOf(
                raw("https://www.youtube.com/api/timedtext?v=x&lang=en&fmt=srv3", "srv3", "en", "English", auto = true),
                raw("https://example.com/en.vtt", "vtt", "en", "English"),
                raw("https://example.com/km.ttml", "ttml", "km", "Khmer"),
                raw("https://example.com/xx.srv3", "srv3", "xx", "Nope"),
            ),
        )
        assertEquals(listOf("en", "km"), chosen.map { it.languageTag })
        assertEquals("text/vtt", chosen.first { it.languageTag == "en" }.mimeType)
        assertFalse(chosen.first { it.languageTag == "en" }.autoGenerated)
        assertEquals("application/ttml+xml", chosen.first { it.languageTag == "km" }.mimeType)
    }

    @Test
    fun subtitleLabelsMarkAutoCaptions() {
        assertEquals("English (auto)", subtitleLabel("English", "en", autoGenerated = true))
        assertEquals("English", subtitleLabel("English", "en", autoGenerated = false))
        assertEquals("km", subtitleLabel("", "km", autoGenerated = false))
    }

    // -- Background gate: a tapped video auto-plays in the car -------------

    @Test
    fun carDashboardActiveLetsATappedVideoAutoPlayEvenIfThePhoneBackgroundedFirst() {
        val g = YouTubeBackgroundGate()
        // The phone app backgrounded (screen off) before the car
        // dashboard started: a tapped video must still auto-play once
        // the dashboard is live — the car carve-out is what allows it.
        g.onBackgrounded(isPlaying = true)
        assertFalse(g.mayAutoPlay())
        g.setCarDashboardActive(true)
        assertTrue(g.mayAutoPlay())
    }

    // -- Plain-text descriptions (build 66) -------------------------------

    @Test
    fun stripHtmlDropsAnchorTagsButKeepsTheirText() {
        // The GMENGZ description from Naomi's build-65 car photo, which
        // showed the raw markup on screen.
        val html = """<a href="https://www.youtube.com/hashtag/gmengz">#GMENGZ</a> <a href="https://www.youtube.com/hashtag/moonlight">#MOONLIGHT</a> <a href="https://www.youtube.com/hashtag/jady">#JADY</a><br>Listen : <a href="https://bfan.link/moonlight">bfan.link/moonlight</a>"""
        assertEquals(
            "#GMENGZ #MOONLIGHT #JADY\nListen : bfan.link/moonlight",
            stripHtmlToPlainText(html),
        )
    }

    @Test
    fun stripHtmlDecodesEntitiesAndKeepsLineBreaks() {
        assertEquals(
            "Tom & Jerry '96\nSecond <line>",
            stripHtmlToPlainText("Tom &amp; Jerry &#39;96<br>Second &lt;line&gt;"),
        )
        assertEquals("5 > 3 & 2 < 4", stripHtmlToPlainText("5 &gt; 3 &amp; 2 &lt; 4"))
        // A double-encoded entity decodes once and stops there.
        assertEquals("&lt;tag&gt;", stripHtmlToPlainText("&amp;lt;tag&amp;gt;"))
    }

    @Test
    fun stripHtmlHandlesBlankAndPlainText() {
        assertEquals("", stripHtmlToPlainText(""))
        assertEquals("", stripHtmlToPlainText("   "))
        assertEquals("No markup here.", stripHtmlToPlainText("No markup here."))
        // A heart "<3" has no closing ">", so it survives the tag strip.
        assertEquals("I <3 this", stripHtmlToPlainText("I <3 this"))
        assertEquals("One\nTwo", stripHtmlToPlainText("<p>One</p><p>Two</p>"))
    }
}
