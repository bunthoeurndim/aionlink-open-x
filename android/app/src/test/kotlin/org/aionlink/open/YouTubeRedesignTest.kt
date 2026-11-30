package org.aionlink.open

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM unit tests for build 70 (branch feature/native-youtube): the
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
    // view's ancestors mid-dispatch — the crash. Build 69 deferred it via
    // playerView.post, which still ran mid-gesture (between MOVE events)
    // — the crash survived. Build 70 only QUEUES the transition on the
    // swipe and runs it after the gesture ends, via uiHandler.post (a post
    // on a detached view never runs, so the host's handler is used). This
    // guard drops a second request while one is queued or in flight, so
    // rapid repeated swipes cannot stack transitions.

    @Test
    fun firstTransitionQueueWins() {
        val pending = PendingFullscreen()
        assertTrue(pending.queue(true))
        assertEquals(true, pending.pending)
        // A second swipe (or a button tap) in the same window is dropped.
        assertFalse(pending.queue(false))
        assertEquals(true, pending.pending)
    }

    @Test
    fun queuedTransitionTakesAndCompletes() {
        val pending = PendingFullscreen()
        assertTrue(pending.queue(true))
        assertEquals(true, pending.take())
        assertTrue(pending.inFlight)
        // While one is in flight, nothing else can be taken or queued.
        assertNull(pending.take())
        assertFalse(pending.queue(false))
        pending.complete()
        assertFalse(pending.inFlight)
        assertTrue(pending.queue(false))
        assertEquals(false, pending.take())
    }

    @Test
    fun rapidRepeatedSwipesQueueOneTransition() {
        // Two full swipe gestures back to back, the second starting before
        // the first transition ran: the guard admits exactly one.
        val pending = PendingFullscreen()
        var admitted = 0
        repeat(3) { if (pending.queue(true)) admitted++ }
        assertEquals(1, admitted)
        assertEquals(true, pending.take())
        pending.complete()
        assertTrue(pending.queue(true))
    }

    @Test
    fun cancelPendingDropsTheQueuedTransition() {
        // A gesture that ends without running (or a hide) must not leave
        // a stale transition to fire later.
        val pending = PendingFullscreen()
        assertTrue(pending.queue(true))
        pending.cancelPending()
        assertNull(pending.pending)
        assertNull(pending.take())
        assertTrue(pending.queue(false))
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

    // -- Build 70: the mockup's grid feed ---------------------------------
    // Build 69's stacked list made each card taller than the viewport, so
    // a scrolled feed read as title / image / title / image with the
    // pairings crossed — the screenshot Naomi rejected. The grid keeps
    // every card compact and self-contained; these tests prove the grid
    // math: every video lands in exactly one row exactly once (so one
    // card per video, and a card's title/channel/thumbnail all come from
    // that same video — feedCard builds one card from one YtVideo), the
    // column count follows the width, and the badge is a duration pill
    // or a red LIVE badge.

    @Test
    fun feedGridColumnsFollowTheWidth() {
        assertEquals(4, feedGridColumns(0))
        assertEquals(4, feedGridColumns(1920))
        assertEquals(4, feedGridColumns(1400))
        assertEquals(3, feedGridColumns(1200))
        assertEquals(3, feedGridColumns(900))
        assertEquals(2, feedGridColumns(899))
        assertEquals(2, feedGridColumns(500))
    }

    @Test
    fun chunkFeedCoversEveryVideoExactlyOnce() {
        val videos = (1..10).toList()
        val rows = chunkFeed(videos, 4)
        assertEquals(listOf(listOf(1, 2, 3, 4), listOf(5, 6, 7, 8), listOf(9, 10)), rows)
        // No video dropped, none duplicated, order kept.
        assertEquals(videos, rows.flatten())
        assertEquals(10, rows.flatten().distinct().size)
    }

    @Test
    fun chunkFeedHandlesShortAndEmptyLists() {
        assertEquals(listOf(listOf("a", "b")), chunkFeed(listOf("a", "b"), 4))
        assertEquals(listOf(listOf("a")), chunkFeed(listOf("a"), 4))
        assertEquals(emptyList<List<String>>(), chunkFeed<String>(emptyList(), 4))
        assertEquals(listOf(listOf("a"), listOf("b")), chunkFeed(listOf("a", "b"), 0))
    }

    @Test
    fun feedBadgeIsDurationOrLive() {
        assertEquals("2:05", feedBadgeText(125))
        assertEquals("1:02:03", feedBadgeText(3723))
        assertEquals("● LIVE", feedBadgeText(-1))
        assertEquals("0:00", feedBadgeText(0))
    }

    // -- Build 70: saved videos keep their avatar + date ------------------
    // The grid cards in Library/history need the same avatar and date a
    // fresh result has; the two fields ride in the stored entry (fields
    // 7–8), and an older entry without them still decodes.

    @Test
    fun videoEncodeDecodeRoundTripsAvatarAndDate() {
        val video = YtVideo(
            "abc", "Title", "Channel", 125, "https://img/t.jpg", "1K views",
            uploaderUrl = "https://www.youtube.com/@ch",
            uploaderAvatarUrl = "https://img/a.jpg",
            uploadDateText = "3 days ago",
        )
        assertEquals(video, YouTubeLibrary.decodeVideo(YouTubeLibrary.encodeVideo(video)))
    }

    @Test
    fun videoDecodeAcceptsOldEntriesWithoutAvatarAndDate() {
        val old = listOf(
            "abc", "Title", "Channel", "125", "https://img/t.jpg",
            "1K views", "https://www.youtube.com/@ch",
        ).joinToString("\u0001")
        val decoded = YouTubeLibrary.decodeVideo(old)
        assertEquals("abc", decoded?.id)
        assertEquals("", decoded?.uploaderAvatarUrl)
        assertEquals("", decoded?.uploadDateText)
    }
}
