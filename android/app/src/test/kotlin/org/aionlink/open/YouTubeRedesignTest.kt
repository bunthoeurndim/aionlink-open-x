package org.aionlink.open

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM unit tests for build 69 (branch feature/native-youtube): the
 * gesture/fullscreen crash fixes and the YouTube redesign's pure pieces.
 * Only extractor-agnostic, Android-free functions are tested here — the
 * screen's view hit-test and the player itself need Android, so both are
 * proven by the phone/car test, not here.
 */
class YouTubeRedesignTest {

    // -- Bug 2: the gesture gate ------------------------------------------
    // Build 68 fed every touch to the detector, including taps on the
    // controller's own buttons, so onSingleTapConfirmed toggled play/pause
    // ~300 ms after ANY clean tap — the fullscreen button tap paused the
    // video, and the play tap to resume paused it again. The gate decides
    // once, on DOWN, whether the gesture started on the bare surface.

    @Test
    fun surfaceDownFeedsTheGesture() {
        val gate = PlayerGestureGate()
        assertTrue(gate.onDown(false))
        assertTrue(gate.feeding)
    }

    @Test
    fun controlDownNeverFeeds() {
        val gate = PlayerGestureGate()
        assertFalse(gate.onDown(true))
        assertFalse(gate.feeding)
    }

    @Test
    fun gestureStartingOnAControlStaysUnfed() {
        // The finger slides off the control onto the surface mid-gesture:
        // the gate decided on DOWN, so the gesture stays unfed.
        val gate = PlayerGestureGate()
        gate.onDown(true)
        assertFalse(gate.feeding)
        gate.onEnd()
        assertFalse(gate.feeding)
    }

    @Test
    fun gateResetsAtGestureEnd() {
        val gate = PlayerGestureGate()
        gate.onDown(false)
        assertTrue(gate.feeding)
        gate.onEnd()
        assertFalse(gate.feeding)
        // The next gesture decides fresh.
        assertFalse(gate.onDown(true))
    }

    // -- Bug 1: the fullscreen-transition guard ----------------------------
    // Build 68 ran setFullscreen() synchronously inside dispatchTouchEvent
    // (the swipe fires on MOVE, mid-gesture), mutating the dispatching
    // view's ancestors mid-dispatch — the crash. The transition is now
    // requested and posted, and this guard drops a second request while
    // one is in flight, so rapid repeated swipes cannot stack transitions.

    @Test
    fun firstTransitionRequestWins() {
        val transition = FullscreenTransition()
        assertTrue(transition.request())
        assertTrue(transition.inFlight)
        // A second swipe (or a button tap) in the same window is dropped.
        assertFalse(transition.request())
    }

    @Test
    fun transitionRequestAfterCompleteWins() {
        val transition = FullscreenTransition()
        assertTrue(transition.request())
        transition.complete()
        assertFalse(transition.inFlight)
        assertTrue(transition.request())
    }

    @Test
    fun rapidRepeatedSwipesRequestOneTransition() {
        // Two full swipe gestures back to back, the second starting before
        // the first transition ran: the guard admits exactly one.
        val transition = FullscreenTransition()
        var admitted = 0
        repeat(3) { if (transition.request()) admitted++ }
        assertEquals(1, admitted)
        transition.complete()
        assertTrue(transition.request())
    }

    @Test
    fun swipeTrackerResetDropsTheInFlightGesture() {
        // The swipe fired on MOVE (mid-gesture, mid-buffering or
        // mid-seek — the crash conditions); the rest of that gesture must
        // not be re-classified against the resized player.
        val tracker = PlayerSwipeTracker()
        assertNull(tracker.feed(PlayerSwipeTracker.ACTION_DOWN, 500f, 500f, 1000f, 800f, 80f))
        assertEquals(
            PlayerSwipe.UP,
            tracker.feed(PlayerSwipeTracker.ACTION_MOVE, 500f, 380f, 1000f, 800f, 80f),
        )
        tracker.reset()
        // The same gesture's later events no longer fire anything…
        assertNull(tracker.feed(PlayerSwipeTracker.ACTION_MOVE, 500f, 200f, 1000f, 800f, 80f))
        assertNull(tracker.feed(PlayerSwipeTracker.ACTION_UP, 500f, 200f, 1000f, 800f, 80f))
        // …and the next gesture works from a clean slate.
        assertNull(tracker.feed(PlayerSwipeTracker.ACTION_DOWN, 500f, 500f, 1000f, 800f, 80f))
        assertEquals(
            PlayerSwipe.UP,
            tracker.feed(PlayerSwipeTracker.ACTION_MOVE, 500f, 380f, 1000f, 800f, 80f),
        )
    }

    @Test
    fun trackerStillFiresOnUpWhenMoveNeverCrossed() {
        // The UP fallback still works after a reset (a slow swipe that
        // never crossed the threshold on MOVE).
        val tracker = PlayerSwipeTracker()
        tracker.feed(PlayerSwipeTracker.ACTION_DOWN, 500f, 500f, 1000f, 800f, 80f)
        tracker.reset()
        tracker.feed(PlayerSwipeTracker.ACTION_DOWN, 500f, 500f, 1000f, 800f, 80f)
        tracker.feed(PlayerSwipeTracker.ACTION_MOVE, 500f, 460f, 1000f, 800f, 80f)
        assertEquals(
            PlayerSwipe.UP,
            tracker.feed(PlayerSwipeTracker.ACTION_UP, 500f, 350f, 1000f, 800f, 80f),
        )
    }

    // -- Redesign: reorderable Up Next queue -------------------------------

    @Test
    fun moveInListMovesDownAndUp() {
        val list = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "a", "c", "d"), moveInList(list, 0, 1))
        assertEquals(listOf("a", "c", "b", "d"), moveInList(list, 1, 2))
        assertEquals(listOf("b", "c", "d", "a"), moveInList(list, 0, 3))
        assertEquals(listOf("d", "a", "b", "c"), moveInList(list, 3, 0))
    }

    @Test
    fun moveInListKeepsRelativeOrder() {
        // Moving one item leaves everything else in relative order.
        val list = listOf("a", "b", "c", "d", "e")
        assertEquals(listOf("a", "d", "b", "c", "e"), moveInList(list, 3, 1))
    }

    @Test
    fun moveInListIgnoresBadMoves() {
        val list = listOf("a", "b", "c")
        assertEquals(list, moveInList(list, 1, 1))
        assertEquals(list, moveInList(list, -1, 1))
        assertEquals(list, moveInList(list, 0, 3))
        assertEquals(list, moveInList(list, 5, 0))
        assertEquals(emptyList<String>(), moveInList<String>(emptyList(), 0, 0))
    }

    // -- Redesign: chapters on the progress bar ----------------------------

    private fun chapters() = listOf(
        YtChapter("Intro", 0),
        YtChapter("Verse", 120),
        YtChapter("Chorus", 300),
        YtChapter("Outro", 540),
    )

    @Test
    fun chapterSegmentsSplitTheBar() {
        val segments = chapterSegments(chapters(), 600)
        assertEquals(4, segments.size)
        assertEquals(ChapterSegment(0, 120, 120f / 600f), segments[0])
        assertEquals(ChapterSegment(120, 300, 180f / 600f), segments[1])
        assertEquals(ChapterSegment(300, 540, 240f / 600f), segments[2])
        assertEquals(ChapterSegment(540, 600, 60f / 600f), segments[3])
        // The weights cover the whole bar.
        val total = segments.sumOf { it.weight.toDouble() }
        assertTrue(total > 0.999 && total < 1.001)
    }

    @Test
    fun chapterSegmentsNeedTwoChaptersAndADuration() {
        assertEquals(emptyList<ChapterSegment>(), chapterSegments(emptyList(), 600))
        assertEquals(
            emptyList<ChapterSegment>(),
            chapterSegments(listOf(YtChapter("Only", 0)), 600),
        )
        assertEquals(emptyList<ChapterSegment>(), chapterSegments(chapters(), 0))
        assertEquals(emptyList<ChapterSegment>(), chapterSegments(chapters(), -1))
    }

    @Test
    fun chapterSegmentsDropChaptersAtOrAfterTheEnd() {
        val list = listOf(
            YtChapter("A", 0),
            YtChapter("B", 100),
            YtChapter("Past the end", 600),
            YtChapter("Also past", 700),
        )
        val segments = chapterSegments(list, 600)
        assertEquals(2, segments.size)
        assertEquals(ChapterSegment(0, 100, 100f / 600f), segments[0])
        assertEquals(ChapterSegment(100, 600, 500f / 600f), segments[1])
    }

    @Test
    fun chapterAtFindsThePlayingChapter() {
        assertEquals(0, chapterAt(chapters(), 0))
        assertEquals(0, chapterAt(chapters(), 119))
        assertEquals(1, chapterAt(chapters(), 120))
        assertEquals(2, chapterAt(chapters(), 450))
        assertEquals(3, chapterAt(chapters(), 599))
        assertEquals(-1, chapterAt(emptyList(), 10))
    }

    // -- Redesign: local subscriptions --------------------------------------

    @Test
    fun channelEncodeDecodeRoundTrips() {
        val channel = YtChannelRef("https://www.youtube.com/@cats", "Cats Daily", "https://img/x.jpg")
        assertEquals(channel, YouTubeLibrary.decodeChannel(YouTubeLibrary.encodeChannel(channel)))
        val other = YtChannelRef("https://www.youtube.com/@dogs", "Dogs Daily")
        val encoded = YouTubeLibrary.encodeChannels(listOf(channel, other))
        val decoded = encoded.split("\u0002").mapNotNull { YouTubeLibrary.decodeChannel(it) }
        assertEquals(listOf(channel, other), decoded)
    }

    @Test
    fun channelDecodeRejectsBlankEntries() {
        assertNull(YouTubeLibrary.decodeChannel(""))
        assertNull(YouTubeLibrary.decodeChannel("\u0001Name\u0001avatar"))
    }

    @Test
    fun toggleChannelSubscribesAndUnsubscribes() {
        val a = YtChannelRef("https://www.youtube.com/@a", "A")
        val b = YtChannelRef("https://www.youtube.com/@b", "B")
        val (added, nowIn) = YouTubeLibrary.toggleChannelInList(emptyList(), a)
        assertTrue(nowIn)
        assertEquals(listOf(a), added)
        val (added2, nowIn2) = YouTubeLibrary.toggleChannelInList(added, b)
        assertTrue(nowIn2)
        assertEquals(listOf(b, a), added2)
        val (removed, nowOut) = YouTubeLibrary.toggleChannelInList(added2, a)
        assertFalse(nowOut)
        assertEquals(listOf(b), removed)
    }

    @Test
    fun toggleChannelRejectsBlankUrl() {
        val (list, nowIn) = YouTubeLibrary.toggleChannelInList(
            emptyList(),
            YtChannelRef("", "No URL"),
        )
        assertFalse(nowIn)
        assertEquals(emptyList<YtChannelRef>(), list)
    }

    @Test
    fun channelListCapsAtMax() {
        val many = (1..3).map { YtChannelRef("https://example.com/$it", "C$it") }
        val (list, _) = YouTubeLibrary.toggleChannelInList(
            many,
            YtChannelRef("https://example.com/new", "New"),
            max = 3,
        )
        assertEquals(3, list.size)
        assertEquals("https://example.com/new", list[0].url)
    }

    // -- Redesign: autoplay default -----------------------------------------

    @Test
    fun autoplayDefaultsOnWithNoSavedChoice() {
        // A fresh install (the library never initialised) reads on, like
        // the official app — off only when she explicitly switched it off.
        assertTrue(YouTubeLibrary.autoplayEnabled())
    }

    // -- Redesign: Shorts flag ----------------------------------------------

    @Test
    fun videoDefaultsToNotShort() {
        val video = YtVideo("id", "Title", "Channel", 120, "", "1K views")
        assertFalse(video.isShort)
        assertTrue(video.copy(isShort = true).isShort)
    }
}
