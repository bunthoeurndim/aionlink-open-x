package org.aionlink.open

import android.media.session.PlaybackState
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM unit tests for the pure dashboard-bridge shaping (DashboardBridgeData.kt).
 * Call/calendar shaping against ContentResolver and the media-session queue need
 * Android, so those are covered by code review + CI compile, not here.
 */
class DashboardBridgeDataTest {

    private fun notif(key: String, postTimeMs: Long) =
        NotificationItem(key, "com.example.chat", "Chat", "Ada", "Hello", postTimeMs)

    // --- notification keep predicate ---

    @Test
    fun ordinaryNotificationIsKept() {
        assertTrue(shouldKeepNotification("com.example.chat", false, "Ada", "Hello", "org.aionlink.open", false))
    }

    @Test
    fun navigationPackageIsNotKept() {
        assertFalse(shouldKeepNotification("com.google.android.apps.maps", false, "Turn left", "200 m", "org.aionlink.open", true))
    }

    @Test
    fun ongoingNotificationIsNotKept() {
        assertFalse(shouldKeepNotification("com.example.music", true, "Playing", "Song", "org.aionlink.open", false))
    }

    @Test
    fun ownPackageIsNotKept() {
        assertFalse(shouldKeepNotification("org.aionlink.open", false, "AionLink", "Connected", "org.aionlink.open", false))
    }

    @Test
    fun titleOrTextMissingIsNotKept() {
        assertFalse(shouldKeepNotification("com.example.chat", false, null, "Hello", "org.aionlink.open", false))
        assertFalse(shouldKeepNotification("com.example.chat", false, "Ada", null, "org.aionlink.open", false))
        assertFalse(shouldKeepNotification("com.example.chat", false, "  ", "Hello", "org.aionlink.open", false))
        assertFalse(shouldKeepNotification("com.example.chat", false, "Ada", "", "org.aionlink.open", false))
    }

    // --- merge / dedupe / cap ---

    @Test
    fun mergeOrdersNewestFirst() {
        val merged = mergeNotifications(listOf(notif("a", 1000L)), notif("b", 2000L))
        assertEquals(listOf("b", "a"), merged.map { it.key })
    }

    @Test
    fun mergeReplacesSameKeyInsteadOfDuplicating() {
        val old = NotificationItem("a", "com.example.chat", "Chat", "Ada", "First", 1000L)
        val updated = NotificationItem("a", "com.example.chat", "Chat", "Ada", "Second", 3000L)
        val merged = mergeNotifications(listOf(old, notif("b", 2000L)), updated)
        assertEquals(listOf("a", "b"), merged.map { it.key })
        assertEquals("Second", merged.first().text)
    }

    @Test
    fun mergeCapsAtTwenty() {
        var list = emptyList<NotificationItem>()
        for (i in 0 until 25) list = mergeNotifications(list, notif("k$i", i.toLong()))
        assertEquals(20, list.size)
        assertEquals("k24", list.first().key)
        assertEquals("k5", list.last().key)
    }

    @Test
    fun removeDropsOnlyThatKey() {
        val list = listOf(notif("a", 1000L), notif("b", 2000L))
        assertEquals(listOf("b"), removeNotification(list, "a").map { it.key })
        assertEquals(list, removeNotification(list, "missing"))
    }

    // --- relative time ---

    @Test
    fun relativeTimeFormats() {
        val now = 1_000_000_000_000L
        assertEquals("now", formatRelativeTime(now, now))
        assertEquals("now", formatRelativeTime(now - 30_000L, now))
        assertEquals("1 min", formatRelativeTime(now - 60_000L, now))
        assertEquals("2 min", formatRelativeTime(now - 2 * 60_000L, now))
        assertEquals("59 min", formatRelativeTime(now - 59 * 60_000L, now))
        assertEquals("1 h", formatRelativeTime(now - 60 * 60_000L, now))
        assertEquals("5 h", formatRelativeTime(now - 5 * 60 * 60_000L, now))
        assertEquals("1 d", formatRelativeTime(now - 24 * 60 * 60_000L, now))
        assertEquals("3 d", formatRelativeTime(now - 3 * 24 * 60 * 60_000L, now))
        assertEquals("now", formatRelativeTime(now + 60_000L, now))
    }

    // --- call types (CallLog.Calls constants) ---

    @Test
    fun callTypeMapping() {
        assertEquals("in", callTypeLabel(android.provider.CallLog.Calls.INCOMING_TYPE))
        assertEquals("out", callTypeLabel(android.provider.CallLog.Calls.OUTGOING_TYPE))
        assertEquals("missed", callTypeLabel(android.provider.CallLog.Calls.MISSED_TYPE))
        assertEquals("in", callTypeLabel(999))
    }

    // --- stations ---

    @Test
    fun featuredStationsAreExact() {
        val stations = featuredStations()
        assertEquals(5, stations.size)
        assertEquals("Groove Salad", stations[0].title)
        assertEquals("https://ice1.somafm.com/groovesalad-128-mp3", stations[0].url)
        assertTrue(stations[0].live)
        assertEquals(0, stations[0].durationSec)
        assertEquals("Night Drive — Lo-fi Beats", stations[1].title)
        assertEquals("https://ice1.somafm.com/fluid-128-mp3", stations[1].url)
        assertEquals("BBC World Service", stations[2].title)
        assertEquals("https://stream.live.vc.bbcmedia.co.uk/bbc_world_service", stations[2].url)
        assertFalse(stations[3].live)
        assertEquals(862, stations[3].durationSec)
        assertTrue(stations[3].url.endsWith("/audio/128/default.mp3"))
        assertFalse(stations[4].live)
        assertEquals(743, stations[4].durationSec)
    }

    // --- queue shaping ---

    @Test
    fun queueUsesSharedQueueWhenPresent() {
        val shared = listOf(
            QueueTrack("One", "A", 100),
            QueueTrack("Two", "B", 200),
            QueueTrack("Three", "C", 300),
        )
        val (queue, index) = buildQueue(QueueTrack("Two", "B", 200), shared, 1)
        assertEquals(shared, queue)
        assertEquals(1, index)
    }

    @Test
    fun queueFallsBackToCurrentTrackOnly() {
        val (queue, index) = buildQueue(QueueTrack("Solo", "A", 180), null, 0)
        assertEquals(listOf(QueueTrack("Solo", "A", 180)), queue)
        assertEquals(0, index)
    }

    @Test
    fun queueIsEmptyWithNoTrackAtAll() {
        val (queue, index) = buildQueue(null, null, 0)
        assertTrue(queue.isEmpty())
        assertEquals(0, index)
    }

    @Test
    fun queueIndexIsClamped() {
        val shared = listOf(QueueTrack("One", "A", 100), QueueTrack("Two", "B", 200))
        assertEquals(1, buildQueue(null, shared, 9).second)
        assertEquals(0, buildQueue(null, shared, -3).second)
    }

    // --- queue jump strategy (build 62, fix #5) ---

    @Test
    fun queueTrackCarriesMediaId() {
        assertEquals("", QueueTrack("One", "A", 100).mediaId)
        assertEquals("spotify:track:1", QueueTrack("One", "A", 100, "spotify:track:1").mediaId)
    }

    @Test
    fun queueJumpPrefersSkipToQueueItem() {
        val actions = PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM or
            PlaybackState.ACTION_PLAY_FROM_MEDIA_ID
        assertEquals(QueueJump.SKIP_TO_QUEUE_ITEM, queueJumpStrategy(actions, true))
        assertEquals(QueueJump.SKIP_TO_QUEUE_ITEM, queueJumpStrategy(actions, false))
    }

    @Test
    fun queueJumpFallsBackToPlayFromMediaId() {
        val actions = PlaybackState.ACTION_PLAY_FROM_MEDIA_ID
        assertEquals(QueueJump.PLAY_FROM_MEDIA_ID, queueJumpStrategy(actions, true))
        // No id to jump by: an honest no-jump, not a silent no-op.
        assertEquals(QueueJump.NO_JUMP, queueJumpStrategy(actions, false))
    }

    @Test
    fun queueJumpIsHonestWhenUnsupported() {
        assertEquals(QueueJump.NO_JUMP, queueJumpStrategy(0L, true))
        assertEquals(QueueJump.NO_JUMP, queueJumpStrategy(PlaybackState.ACTION_PLAY, true))
    }

    // --- calendar shaping ---

    private fun millisOf(date: LocalDate, hour: Int, minute: Int): Long =
        ZonedDateTime.of(date, java.time.LocalTime.of(hour, minute), ZoneId.systemDefault())
            .toInstant().toEpochMilli()

    @Test
    fun calendarTimedEventShape() {
        val today = LocalDate.now()
        val now = millisOf(today, 8, 0)
        val shape = calendarEventShape(millisOf(today, 10, 0), millisOf(today, 11, 30), false, "Dentist", now)
        assertEquals(today.toString(), shape.date)
        assertEquals("Dentist", shape.title)
        assertEquals("10:00 – 11:30", shape.sub)
        assertEquals("Today", shape.tag)
    }

    @Test
    fun calendarTomorrowAndWeekdayTags() {
        val today = LocalDate.now()
        val now = millisOf(today, 8, 0)
        val tomorrow = calendarEventShape(
            millisOf(today.plusDays(1), 9, 0), millisOf(today.plusDays(1), 10, 0), false, "Call", now)
        assertEquals("Tomorrow", tomorrow.tag)
        val later = today.plusDays(4)
        val laterShape = calendarEventShape(
            millisOf(later, 9, 0), millisOf(later, 10, 0), false, "Later", now)
        assertEquals(later.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH), laterShape.tag)
    }

    @Test
    fun calendarAllDayEventUsesUtcDate() {
        // All-day rows store midnight UTC; in Phnom Penh (UTC+7) that is 07:00
        // local, so the date must be read in UTC, not shifted to the day before.
        val utcMidnight = ZonedDateTime.of(
            LocalDate.now().plusDays(2), java.time.LocalTime.MIDNIGHT, ZoneId.of("UTC"))
            .toInstant().toEpochMilli()
        val shape = calendarEventShape(utcMidnight, utcMidnight + 24 * 60 * 60 * 1000L, true, "Holiday", System.currentTimeMillis())
        assertEquals(LocalDate.now().plusDays(2).toString(), shape.date)
        assertEquals("All day", shape.sub)
    }

    // --- queue step plan (build 63: YT Music fallback) ---

    @Test
    fun queueStepPlanStepsForwardWithNext() {
        val actions = PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        assertEquals(QueueStep.NEXT to 3, queueStepPlan(actions, 0, 3))
        assertEquals(QueueStep.NEXT to 1, queueStepPlan(actions, 1, 2))
    }

    @Test
    fun queueStepPlanStepsBackwardWithPrevious() {
        val actions = PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        assertEquals(QueueStep.PREV to 2, queueStepPlan(actions, 5, 3))
        assertEquals(QueueStep.PREV to 1, queueStepPlan(actions, 1, 0))
    }

    @Test
    fun queueStepPlanIsNullWithoutTheNeededAction() {
        assertEquals(null, queueStepPlan(PlaybackState.ACTION_SKIP_TO_PREVIOUS, 0, 2))
        assertEquals(null, queueStepPlan(PlaybackState.ACTION_SKIP_TO_NEXT, 2, 0))
        assertEquals(null, queueStepPlan(0L, 0, 2))
    }

    @Test
    fun queueStepPlanIsNullWhenAlreadyThereOrOutOfRange() {
        val actions = PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        assertEquals(null, queueStepPlan(actions, 2, 2))
        assertEquals(null, queueStepPlan(actions, -1, 2))
        assertEquals(null, queueStepPlan(actions, 0, -1))
    }

    @Test
    fun ytMusicStyleSessionWalksWithNext() {
        // YT Music (the owner's app): a queue with media ids, Next/Prev
        // advertised, but NEITHER skip-to-queue-item NOR play-from-media-id
        // — the build-62 honest NO_JUMP. The tap must still play the track,
        // by stepping: row 0 -> row 2 is NEXT x2.
        val actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        assertEquals(QueueJump.NO_JUMP, queueJumpStrategy(actions, true))
        assertEquals(QueueStep.NEXT to 2, queueStepPlan(actions, 0, 2))
        assertEquals(QueueStep.PREV to 1, queueStepPlan(actions, 2, 1))
        // The walk is bounded: a tap 20 rows away still plans, the shell
        // caps it at MAX_QUEUE_STEPS.
        assertTrue(MAX_QUEUE_STEPS in 1..20)
        assertEquals(QUEUE_STEP_DELAY_MS, 150L)
    }

    // --- maps-app URL rewrite (build 63: GNav app-open prompt) ---

    @Test
    fun geoLinkBecomesMapsCentreUrl() {
        assertEquals(
            "https://www.google.com/maps/@11.55,104.92,15z",
            rewriteMapAppUrl("geo:11.55,104.92"))
        assertEquals(
            "https://www.google.com/maps/@11.55,104.92,15z",
            rewriteMapAppUrl("geo:11.55,104.92?z=16"))
    }

    @Test
    fun geoLinkWithQueryBecomesMapsSearch() {
        assertEquals(
            "https://www.google.com/maps/search/TK%20Avenue",
            rewriteMapAppUrl("geo:0,0?q=TK%20Avenue"))
    }

    @Test
    fun comGoogleMapsLinksRewrite() {
        assertEquals(
            "https://www.google.com/maps/@11.55,104.92,16z",
            rewriteMapAppUrl("comgooglemaps://?center=11.55,104.92&zoom=16"))
        assertEquals(
            "https://www.google.com/maps/search/Aeon%20Mall",
            rewriteMapAppUrl("comgooglemaps://?q=Aeon%20Mall"))
        assertEquals(
            "https://www.google.com/maps/dir/?api=1&destination=11.55,104.92&origin=11.6,104.9",
            rewriteMapAppUrl("comgooglemaps://?daddr=11.55,104.92&saddr=11.6,104.9"))
    }

    @Test
    fun googleNavigationLinkBecomesDirections() {
        assertEquals(
            "https://www.google.com/maps/dir/?api=1&destination=TK%20Avenue",
            rewriteMapAppUrl("google.navigation:q=TK%20Avenue"))
    }

    @Test
    fun storeAndPhoneLinksAreSwallowed() {
        assertEquals("", rewriteMapAppUrl("market://details?id=com.google.android.apps.maps"))
        assertEquals("", rewriteMapAppUrl("tel:+85512345678"))
        assertEquals("", rewriteMapAppUrl("sms:+85512345678"))
        assertEquals("", rewriteMapAppUrl("mailto:hello@example.com"))
    }

    @Test
    fun plainWebUrlsAreNotAppLinks() {
        assertEquals(null, rewriteMapAppUrl("https://www.google.com/maps/@11.55,104.92,14z"))
        assertEquals(null, rewriteMapAppUrl("https://example.com/page"))
    }
}
