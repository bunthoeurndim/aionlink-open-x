package org.aionlink.open

import android.media.session.PlaybackState
import android.provider.CallLog
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * Pure (no Android runtime calls) data and shaping for the dashboard bridge.
 * Everything here runs on the plain JVM, so it is covered by unit tests; the
 * Android-only queries (CallLog, CalendarContract, MediaController) live in
 * DashboardBridge / CarInfoListener and shape their rows through these helpers.
 *
 * Nothing here invents data: notifications come from the listener service,
 * calls and events from the phone's providers, stations from the curated list.
 */

/** One phone notification, as the car dashboard shows it. `key` is the system's
 * stable notification key, so dismiss and the page's local-hide map stay stable
 * across polls. `sender` is the notification title, `text` its body. */
data class NotificationItem(
    val key: String,
    val pkg: String,
    val app: String,
    val sender: String,
    val text: String,
    val postTimeMs: Long,
)

/** The dashboard keeps at most this many recent notifications, newest first. */
const val MAX_NOTIFICATIONS = 20

/**
 * Whether a posted notification belongs on the dashboard: real user-facing
 * notifications only — never navigation (Maps/Waze drive getNav instead),
 * never ongoing (persistent status / foreground-service rows), never the
 * app's own, and never a row with no title or no body to show.
 */
fun shouldKeepNotification(
    packageName: String,
    isOngoing: Boolean,
    title: String?,
    text: String?,
    ownPackage: String,
    isNavigation: Boolean,
): Boolean {
    if (isNavigation || isOngoing) return false
    if (packageName == ownPackage) return false
    if (title.isNullOrBlank() || text.isNullOrBlank()) return false
    return true
}

/** Insert/update one notification: same key replaces the old row, newest first, capped. */
fun mergeNotifications(
    existing: List<NotificationItem>,
    item: NotificationItem,
    max: Int = MAX_NOTIFICATIONS,
): List<NotificationItem> =
    (listOf(item) + existing.filter { it.key != item.key })
        .sortedByDescending { it.postTimeMs }
        .take(max)

/** Drop one notification by its stable key. */
fun removeNotification(existing: List<NotificationItem>, key: String): List<NotificationItem> =
    existing.filter { it.key != key }

/** Display string for a post time, e.g. "now", "2 min", "1 h", "3 d". Future times read as "now". */
fun formatRelativeTime(postTimeMs: Long, nowMs: Long): String {
    val minutes = ((nowMs - postTimeMs).coerceAtLeast(0L)) / 60_000L
    return when {
        minutes < 1 -> "now"
        minutes < 60 -> "$minutes min"
        minutes < 60 * 24 -> "${minutes / 60} h"
        else -> "${minutes / (60 * 24)} d"
    }
}

/** CallLog type → the dashboard's `type`: "in" / "out" / "missed" (renderCalls).
 * Anything that is not outgoing or missed renders as incoming. */
fun callTypeLabel(type: Int): String = when (type) {
    CallLog.Calls.OUTGOING_TYPE -> "out"
    CallLog.Calls.MISSED_TYPE -> "missed"
    else -> "in"
}

/** One curated Featured station / podcast episode. The dashboard plays the
 * stream itself with its own audio element; the bridge only supplies the list. */
data class Station(
    val title: String,
    val sub: String,
    val live: Boolean,
    val durationSec: Int,
    val url: String,
)

/** The curated Featured list, in the order the Radio screen shows it.
 * Live stations have durationSec 0; episodes carry their real duration.
 * (Cambodian stations come from the page's own Radio Browser fetch, not here.) */
fun featuredStations(): List<Station> = listOf(
    Station(
        "Groove Salad",
        "SomaFM · ambient beats for night driving",
        live = true, durationSec = 0,
        url = "https://ice1.somafm.com/groovesalad-128-mp3",
    ),
    Station(
        "Night Drive — Lo-fi Beats",
        "SomaFM Fluid · streaming station, calm for night driving",
        live = true, durationSec = 0,
        url = "https://ice1.somafm.com/fluid-128-mp3",
    ),
    Station(
        "BBC World Service",
        "World news stream",
        live = true, durationSec = 0,
        url = "https://stream.live.vc.bbcmedia.co.uk/bbc_world_service",
    ),
    Station(
        "Tech in Khmer",
        "Podcast · tech headlines episode (Up First, NPR)",
        live = false, durationSec = 862,
        url = "https://npr.simplecastaudio.com/d52bee4a-b10a-40f8-9417-45064e6b8632/episodes/05ff6b5d-36fd-41f4-aefe-0e92b0dd24d5/audio/128/default.mp3",
    ),
    Station(
        "The Daily Commute",
        "Podcast · today's episode (Up First, NPR)",
        live = false, durationSec = 743,
        url = "https://npr.simplecastaudio.com/d52bee4a-b10a-40f8-9417-45064e6b8632/episodes/a275f0a7-48cf-4f04-96fe-c3202580075b/audio/128/default.mp3",
    ),
)

/** One queue row: title, artist, duration in seconds. [mediaId] is the
 * session's stable id for the row (MediaDescriptionCompat.getMediaId) — the
 * jump-by-id fallback needs it, and an empty id means "no id to jump by". */
data class QueueTrack(
    val title: String,
    val artist: String,
    val durationSec: Long,
    val mediaId: String = "",
)

/**
 * How the dashboard should play queue row [index], given what the session
 * actually supports — [PlaybackState.getActions] and whether the row carries
 * a media id. Pure, unit-tested; [CarInfoListener.playQueueIndex] is the
 * thin Android shell around it.
 *
 * The old code called skipToQueueItem and returned true unconditionally:
 * skipToQueueItem is fire-and-forget and many media apps do not implement
 * it (the base callback is a no-op), so the tap silently did nothing while
 * the dashboard reported success. Now the session's own capability flags
 * decide: direct jump when supported, play-by-id when that is supported,
 * and an honest NO_JUMP otherwise — the page then says the app won't let
 * the dashboard pick a track, instead of pretending it played.
 */
enum class QueueJump { SKIP_TO_QUEUE_ITEM, PLAY_FROM_MEDIA_ID, NO_JUMP }

fun queueJumpStrategy(
    actions: Long,
    hasMediaId: Boolean,
): QueueJump = when {
    actions and PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM != 0L -> QueueJump.SKIP_TO_QUEUE_ITEM
    hasMediaId && actions and PlaybackState.ACTION_PLAY_FROM_MEDIA_ID != 0L ->
        QueueJump.PLAY_FROM_MEDIA_ID
    else -> QueueJump.NO_JUMP
}

/**
 * Shape the media-session queue the way the page expects: the session's queue
 * when it shares one, else just the current track (the page's own fallback is
 * exactly `{ queue: [current track], index: 0 }`); no track at all → empty.
 */
fun buildQueue(
    current: QueueTrack?,
    queue: List<QueueTrack>?,
    activeIndex: Int,
): Pair<List<QueueTrack>, Int> {
    if (queue.isNullOrEmpty()) {
        return if (current == null) emptyList<QueueTrack>() to 0 else listOf(current) to 0
    }
    return queue to activeIndex.coerceIn(0, queue.lastIndex)
}

/** One calendar event, shaped for renderCalendar: `date` is "yyyy-MM-dd",
 * `sub` the time range ("10:00 – 11:00") or "All day", `tag` "Today",
 * "Tomorrow", or the weekday ("Mon"). */
data class CalendarEvent(val date: String, val title: String, val sub: String, val tag: String)

/**
 * Shape one calendar row. All-day events store midnight UTC, so their date is
 * read in UTC; timed events use the phone's local zone. `nowMs` is injectable
 * so "Today"/"Tomorrow" is testable.
 */
fun calendarEventShape(
    startMs: Long,
    endMs: Long,
    allDay: Boolean,
    title: String,
    nowMs: Long = System.currentTimeMillis(),
): CalendarEvent {
    val zone = if (allDay) ZoneId.of("UTC") else ZoneId.systemDefault()
    val start = ZonedDateTime.ofInstant(Instant.ofEpochMilli(startMs), zone)
    val date = start.toLocalDate()
    val today = LocalDate.now(ZoneId.systemDefault())
    val tag = when (date) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        else -> date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
    }
    val sub = if (allDay) {
        "All day"
    } else {
        val time = DateTimeFormatter.ofPattern("HH:mm")
        val end = ZonedDateTime.ofInstant(Instant.ofEpochMilli(endMs), zone)
        "${start.format(time)} – ${end.format(time)}"
    }
    return CalendarEvent(date.format(DateTimeFormatter.ISO_LOCAL_DATE), title, sub, tag)
}
