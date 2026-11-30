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

    // -- Focus gate (build 67): YouTube vs phone music / radio -------------

    @Test
    fun focusGatePausesYouTubeWhenPhoneStartsAfterVideo() {
        val g = YouTubeFocusGate()
        // Video starts at t=1000 with the phone quiet; the phone starts at t=3000.
        g.noteYouTubeStarted(1000L, phoneAlreadyPlaying = false)
        g.notePhonePlaying(true, 3000L)
        assertTrue(g.shouldPauseYouTube(3500L))
    }

    @Test
    fun focusGateDefersPhoneStartInsideGraceInsteadOfDroppingIt() {
        val g = YouTubeFocusGate()
        // The exact case build 64's one-shot edge swallowed: the phone's
        // first poll lands inside the 1 s grace (video 1000, phone 1500).
        // Inside the grace nothing fires yet; on the first tick after the
        // grace it does — deferred, not dropped.
        g.noteYouTubeStarted(1000L, phoneAlreadyPlaying = false)
        g.notePhonePlaying(true, 1500L)
        assertFalse(g.shouldPauseYouTube(1800L))
        assertTrue(g.shouldPauseYouTube(2500L))
    }

    @Test
    fun focusGateBufferingFlapDoesNotReArmTheGrace() {
        val g = YouTubeFocusGate()
        // Video at 1000, then a buffering flap (isPlaying false at 2000,
        // true again at 3000) — the video's start must stay 1000, or the
        // grace re-arms and a phone start at 2500 is swallowed like in
        // build 64. At 3500 the grace from the ORIGINAL start has passed.
        g.noteYouTubeStarted(1000L, phoneAlreadyPlaying = false)
        g.noteYouTubePlaying(false, 2000L)
        g.noteYouTubePlaying(true, 3000L)
        g.notePhonePlaying(true, 2500L)
        assertTrue(g.shouldPauseYouTube(3500L))
    }

    @Test
    fun focusGateNeverPausesForStalePhonePlayingAtVideoStart() {
        val g = YouTubeFocusGate()
        // The phone was already playing when the video started (a pause
        // the phone app ignored, or a state that never updated): that
        // stale state must never take the sound back.
        g.noteYouTubeStarted(1000L, phoneAlreadyPlaying = true)
        // The watchdog keeps seeing the same still-playing level.
        g.notePhonePlaying(true, 2000L)
        g.notePhonePlaying(true, 5000L)
        assertFalse(g.shouldPauseYouTube(5000L))
    }

    @Test
    fun focusGateRetriesIgnoredPauseBoundedToTwo() {
        val g = YouTubeFocusGate()
        // Phone already playing at video start and STILL playing after
        // 2 s: the pause was ignored, so it is re-issued — twice, 2 s
        // apart, then never again.
        g.noteYouTubeStarted(1000L, phoneAlreadyPlaying = true)
        assertFalse(g.shouldRetryPhonePause(2500L))
        assertTrue(g.shouldRetryPhonePause(3500L))
        g.notePhonePauseRetried(3500L)
        assertFalse(g.shouldRetryPhonePause(5000L))
        assertTrue(g.shouldRetryPhonePause(5500L))
        g.notePhonePauseRetried(5500L)
        assertFalse(g.shouldRetryPhonePause(9000L))
    }

    @Test
    fun focusGateRetryBudgetResetsForANewVideo() {
        val g = YouTubeFocusGate()
        g.noteYouTubeStarted(1000L, phoneAlreadyPlaying = true)
        g.notePhonePauseRetried(3500L)
        g.notePhonePauseRetried(5500L)
        assertFalse(g.shouldRetryPhonePause(9000L))
        // A new video is a fresh pause request: its two re-issues are back.
        g.noteYouTubeStarted(10_000L, phoneAlreadyPlaying = true)
        assertTrue(g.shouldRetryPhonePause(12_500L))
    }

    @Test
    fun focusGatePhoneStopsThenStartsAgainIsANewTakeover() {
        val g = YouTubeFocusGate()
        g.noteYouTubeStarted(1000L, phoneAlreadyPlaying = false)
        g.notePhonePlaying(true, 2000L)
        g.notePhonePlaying(false, 2500L)
        assertFalse(g.shouldPauseYouTube(3000L))
        g.notePhonePlaying(true, 4000L)
        assertTrue(g.shouldPauseYouTube(5500L))
    }

    @Test
    fun focusGateForgetsEverythingOnEnd() {
        val g = YouTubeFocusGate()
        g.noteYouTubeStarted(1000L, phoneAlreadyPlaying = false)
        g.notePhonePlaying(true, 3000L)
        assertTrue(g.shouldPauseYouTube(3500L))
        g.noteYouTubeEnded()
        assertFalse(g.shouldPauseYouTube(3500L))
        assertFalse(g.shouldRetryPhonePause(3500L))
    }

    @Test
    fun focusGateNoPauseWithoutAVideo() {
        val g = YouTubeFocusGate()
        g.notePhonePlaying(true, 1000L)
        assertFalse(g.shouldPauseYouTube(5000L))
    }

    // -- Next / Prev through the list (build 67) ---------------------------

    @Test
    fun nextPlaysFirstItemWhenCurrentVideoIsNotInTheList() {
        // The build-66 bug, modelled: the related list never contains the
        // playing video, so the old indexOfFirst came back -1 and Next
        // did nothing even with "Up next" on screen.
        val ids = listOf("r1", "r2", "r3")
        assertEquals(0, nextListIndex(ids, "cur"))
        assertEquals(0, nextListIndex(ids, null))
    }

    @Test
    fun nextAdvancesWithinTheListAndStopsAtTheEnd() {
        val ids = listOf("r1", "r2", "r3")
        assertEquals(1, nextListIndex(ids, "r1"))
        assertEquals(2, nextListIndex(ids, "r2"))
        assertNull(nextListIndex(ids, "r3"))
    }

    @Test
    fun prevStepsBackWithinTheListOnly() {
        val ids = listOf("r1", "r2", "r3")
        assertNull(prevListIndex(ids, "cur"))
        assertNull(prevListIndex(ids, "r1"))
        assertEquals(0, prevListIndex(ids, "r2"))
        assertEquals(1, prevListIndex(ids, "r3"))
    }

    @Test
    fun nextAndPrevOnEmptyAndSingleItemLists() {
        assertNull(nextListIndex(emptyList(), "cur"))
        assertNull(prevListIndex(emptyList(), "cur"))
        assertNull(nextListIndex(listOf("a"), "a"))
        assertNull(prevListIndex(listOf("a"), "a"))
        assertEquals(0, nextListIndex(listOf("a"), "other"))
        assertNull(prevListIndex(listOf("a"), "other"))
    }

    // -- Navigation stack (build 67) ----------------------------------------

    @Test
    fun navStackBackForwardRoundTrip() {
        val s = YouTubeNavStack()
        assertFalse(s.canGoBack)
        assertFalse(s.canGoForward)
        s.playNew("a")
        s.playNew("b")
        s.playNew("c")
        assertTrue(s.canGoBack)
        assertFalse(s.canGoForward)
        assertEquals("b", s.takeBack())
        assertEquals("a", s.takeBack())
        assertNull(s.takeBack())
        assertEquals("b", s.takeForward())
        assertEquals("c", s.takeForward())
        assertNull(s.takeForward())
        assertTrue(s.canGoBack)
        assertFalse(s.canGoForward)
    }

    @Test
    fun navStackPlayNewForgetsTheForwardTrail() {
        val s = YouTubeNavStack()
        s.playNew("a")
        s.playNew("b")
        s.playNew("c")
        assertEquals("b", s.takeBack())
        assertTrue(s.canGoForward)
        s.playNew("d")
        assertFalse(s.canGoForward)
        assertNull(s.takeForward())
        assertEquals("b", s.takeBack())
    }

    @Test
    fun navStackReplayingTheSameVideoPushesNothing() {
        val s = YouTubeNavStack()
        s.playNew("a")
        s.playNew("a")
        assertFalse(s.canGoBack)
        assertNull(s.takeBack())
    }

    @Test
    fun navStackClearForgetsEverything() {
        val s = YouTubeNavStack()
        s.playNew("a")
        s.playNew("b")
        s.clear()
        assertNull(s.currentId)
        assertFalse(s.canGoBack)
        assertFalse(s.canGoForward)
    }

    // -- Gestures (build 67): swipe + double-tap ----------------------------

    @Test
    fun swipeUpInTheCentreEntersFullscreen() {
        // Player 1000x800, start dead centre, up 200px.
        assertEquals(PlayerSwipe.UP, classifyPlayerSwipe(500f, 500f, 500f, 300f, 1000f, 800f, 80f))
    }

    @Test
    fun swipeDownInTheCentreExitsFullscreen() {
        assertEquals(PlayerSwipe.DOWN, classifyPlayerSwipe(500f, 400f, 500f, 600f, 1000f, 800f, 80f))
    }

    @Test
    fun swipeIsIgnoredOutsideTheCentreOrWhenTooShortOrHorizontal() {
        // Starts on the seek bar / top edge: not a swipe.
        assertNull(classifyPlayerSwipe(500f, 750f, 500f, 500f, 1000f, 800f, 80f))
        assertNull(classifyPlayerSwipe(100f, 400f, 100f, 200f, 1000f, 800f, 80f))
        // Too short to be a swipe (a tap with a wobble).
        assertNull(classifyPlayerSwipe(500f, 400f, 500f, 350f, 1000f, 800f, 80f))
        // Mostly horizontal (a scrub): vertical travel must beat it 1.5x.
        assertNull(classifyPlayerSwipe(500f, 400f, 700f, 350f, 1000f, 800f, 80f))
        // No size at all.
        assertNull(classifyPlayerSwipe(500f, 400f, 500f, 200f, 0f, 0f, 80f))
    }

    @Test
    fun doubleTapZonesAreTheOuterFortyPercentEachSide() {
        assertEquals(DoubleTapZone.SEEK_BACK, doubleTapZone(100f, 1000f))
        assertEquals(DoubleTapZone.SEEK_BACK, doubleTapZone(399f, 1000f))
        assertEquals(DoubleTapZone.CENTER, doubleTapZone(500f, 1000f))
        assertEquals(DoubleTapZone.SEEK_FORWARD, doubleTapZone(601f, 1000f))
        assertEquals(DoubleTapZone.SEEK_FORWARD, doubleTapZone(900f, 1000f))
        assertEquals(DoubleTapZone.CENTER, doubleTapZone(500f, 0f))
    }

    @Test
    fun doubleTapSeekIsTenSecondsClampedToTheVideo() {
        assertEquals(50, doubleTapSeekTarget(DoubleTapZone.SEEK_BACK, 60, 300))
        assertEquals(0, doubleTapSeekTarget(DoubleTapZone.SEEK_BACK, 5, 300))
        assertEquals(70, doubleTapSeekTarget(DoubleTapZone.SEEK_FORWARD, 60, 300))
        assertEquals(300, doubleTapSeekTarget(DoubleTapZone.SEEK_FORWARD, 295, 300))
        assertEquals(60, doubleTapSeekTarget(DoubleTapZone.CENTER, 60, 300))
        // Unknown duration: forward still seeks, nothing to clamp to.
        assertEquals(70, doubleTapSeekTarget(DoubleTapZone.SEEK_FORWARD, 60, 0))
    }

    // -- PlayerSwipeTracker (build 68): real finger sequences --------------

    /** A realistic finger swipe up on a 1000x800 player: DOWN, several MOVEs, UP. */
    private fun swipeUpSequence(tracker: PlayerSwipeTracker): List<PlayerSwipe?> {
        val out = mutableListOf<PlayerSwipe?>()
        out += tracker.feed(PlayerSwipeTracker.ACTION_DOWN, 500f, 500f, 1000f, 800f, 80f)
        out += tracker.feed(PlayerSwipeTracker.ACTION_MOVE, 500f, 470f, 1000f, 800f, 80f)
        out += tracker.feed(PlayerSwipeTracker.ACTION_MOVE, 502f, 430f, 1000f, 800f, 80f)
        out += tracker.feed(PlayerSwipeTracker.ACTION_MOVE, 501f, 380f, 1000f, 800f, 80f)
        out += tracker.feed(PlayerSwipeTracker.ACTION_UP, 501f, 370f, 1000f, 800f, 80f)
        return out
    }

    @Test
    fun trackerFiresOnceOnMoveDuringARealSwipeUp() {
        // Build 68: the swipe fires the moment the drag crosses the
        // threshold on MOVE — build 67 waited for UP, which the device
        // never delivered to the (dead) listener.
        val results = swipeUpSequence(PlayerSwipeTracker())
        assertEquals(listOf(null, null, null, PlayerSwipe.UP, null), results)
    }

    @Test
    fun trackerFiresOnUpWhenMoveNeverCrossedTheThreshold() {
        val tracker = PlayerSwipeTracker()
        assertNull(tracker.feed(PlayerSwipeTracker.ACTION_DOWN, 500f, 500f, 1000f, 800f, 80f))
        // One small MOVE (below threshold), then a long jump straight to UP.
        assertNull(tracker.feed(PlayerSwipeTracker.ACTION_MOVE, 500f, 460f, 1000f, 800f, 80f))
        assertEquals(PlayerSwipe.UP, tracker.feed(PlayerSwipeTracker.ACTION_UP, 500f, 350f, 1000f, 800f, 80f))
    }

    @Test
    fun trackerFiresDownForARealSwipeDown() {
        val tracker = PlayerSwipeTracker()
        assertNull(tracker.feed(PlayerSwipeTracker.ACTION_DOWN, 500f, 300f, 1000f, 800f, 80f))
        assertNull(tracker.feed(PlayerSwipeTracker.ACTION_MOVE, 500f, 340f, 1000f, 800f, 80f))
        assertEquals(PlayerSwipe.DOWN, tracker.feed(PlayerSwipeTracker.ACTION_MOVE, 500f, 420f, 1000f, 800f, 80f))
        assertNull(tracker.feed(PlayerSwipeTracker.ACTION_UP, 500f, 430f, 1000f, 800f, 80f))
    }

    @Test
    fun trackerIgnoresTapsShortDragsAndHorizontalScrubs() {
        val tracker = PlayerSwipeTracker()
        // A tap: DOWN then UP in place.
        assertNull(tracker.feed(PlayerSwipeTracker.ACTION_DOWN, 500f, 400f, 1000f, 800f, 80f))
        assertNull(tracker.feed(PlayerSwipeTracker.ACTION_UP, 500f, 402f, 1000f, 800f, 80f))
        // A short vertical wobble.
        assertNull(tracker.feed(PlayerSwipeTracker.ACTION_DOWN, 500f, 400f, 1000f, 800f, 80f))
        assertNull(tracker.feed(PlayerSwipeTracker.ACTION_MOVE, 500f, 350f, 1000f, 800f, 80f))
        assertNull(tracker.feed(PlayerSwipeTracker.ACTION_UP, 500f, 350f, 1000f, 800f, 80f))
        // A horizontal scrub: long, but sideways.
        assertNull(tracker.feed(PlayerSwipeTracker.ACTION_DOWN, 500f, 400f, 1000f, 800f, 80f))
        assertNull(tracker.feed(PlayerSwipeTracker.ACTION_MOVE, 700f, 400f, 1000f, 800f, 80f))
        assertNull(tracker.feed(PlayerSwipeTracker.ACTION_UP, 720f, 400f, 1000f, 800f, 80f))
    }

    @Test
    fun trackerResetsOnCancelAndArmsAgainForTheNextGesture() {
        val tracker = PlayerSwipeTracker()
        assertNull(tracker.feed(PlayerSwipeTracker.ACTION_DOWN, 500f, 500f, 1000f, 800f, 80f))
        assertNull(tracker.feed(PlayerSwipeTracker.ACTION_MOVE, 500f, 470f, 1000f, 800f, 80f))
        assertNull(tracker.feed(PlayerSwipeTracker.ACTION_CANCEL, 500f, 470f, 1000f, 800f, 80f))
        // A cancelled drag never becomes a swipe, and the next gesture works.
        assertEquals(listOf(null, null, null, PlayerSwipe.UP, null), swipeUpSequence(tracker))
    }
}
