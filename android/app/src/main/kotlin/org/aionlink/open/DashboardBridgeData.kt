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
/**
 * Build 152: a notification the driver cleared must not re-enter the list
 * when the app re-posts/updates it at the same (or an older) post time;
 * a genuinely newer post of the same key is a new notification.
 */
fun isClearedRepost(clearedPostTimeMs: Long?, postTimeMs: Long): Boolean =
    clearedPostTimeMs != null && clearedPostTimeMs >= postTimeMs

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
 * Which way to step through the queue when the session cannot jump directly.
 * Build 63: YT Music advertises neither skipToQueueItem nor playFromMediaId,
 * so a queue tap fell through to the honest NO_JUMP and did nothing — the
 * owner still expects the tap to PLAY the track. The walk steps Next/Prev
 * from the current row toward the tapped row instead; [queueStepPlan] is the
 * pure part (which direction, how many steps), [CarInfoListener.playQueueIndex]
 * is the Android shell that performs and verifies each step.
 */
enum class QueueStep { NEXT, PREV }

/** The queue walk is bounded: at most this many Next/Prev steps per tap. */
const val MAX_QUEUE_STEPS = 10

/** Settle time between two steps, so the session's active row has updated. */
const val QUEUE_STEP_DELAY_MS = 150L

fun queueStepPlan(
    actions: Long,
    fromIndex: Int,
    toIndex: Int,
): Pair<QueueStep, Int>? {
    if (fromIndex < 0 || toIndex < 0 || fromIndex == toIndex) return null
    return if (toIndex > fromIndex) {
        if (actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L) QueueStep.NEXT to (toIndex - fromIndex)
        else null
    } else {
        if (actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L) QueueStep.PREV to (fromIndex - toIndex)
        else null
    }
}

/**
 * Rewrite a maps-app link into the https Google Maps URL the GNav WebView should
 * load instead — or "" to swallow it (store links, phone links: nothing to load),
 * or null when it is not a maps-app link at all. Pure, unit-tested; the GNav
 * WebView's shouldOverrideUrlLoading is the thin shell around it.
 *
 * Build 63: the full Google Maps page in its own WebView kept offering to open
 * the Maps app ("បើកកម្មវិធី Google ផែនទីឬ?") because the page was served with
 * the phone's mobile user agent — Google treats a mobile WebView as a phone
 * that has the app. The desktop agent (see AppsWebView) stops Google offering
 * it in the first place; this rewrite is the second line of defence for any
 * app link Google still produces (geo:, comgooglemaps://, google.navigation:,
 * market://, tel:), keeping everything inside the WebView.
 */
fun rewriteMapAppUrl(url: String): String? {
    val lower = url.lowercase(Locale.ROOT)
    return when {
        lower.startsWith("geo:") -> {
            val rest = url.substring(4)
            val q = queryParam(rest.substringAfter('?', ""), "q")
            if (q != null) "https://www.google.com/maps/search/${encodeQueryValue(q)}"
            else {
                val parts = rest.substringBefore('?').split(',')
                val lat = parts.getOrNull(0)?.toDoubleOrNull()
                val lng = parts.getOrNull(1)?.toDoubleOrNull()
                if (lat != null && lng != null) "https://www.google.com/maps/@$lat,$lng,15z" else ""
            }
        }
        lower.startsWith("comgooglemaps://") -> {
            val query = url.substringAfter('?', "")
            val q = queryParam(query, "q")
            val daddr = queryParam(query, "daddr")
            val saddr = queryParam(query, "saddr")
            val center = queryParam(query, "center")
            when {
                daddr != null -> {
                    var u = "https://www.google.com/maps/dir/?api=1&destination=${encodeQueryValue(daddr)}"
                    if (saddr != null) u += "&origin=${encodeQueryValue(saddr)}"
                    u
                }
                q != null -> "https://www.google.com/maps/search/${encodeQueryValue(q)}"
                center != null -> {
                    val parts = center.split(',')
                    val lat = parts.getOrNull(0)?.toDoubleOrNull()
                    val lng = parts.getOrNull(1)?.toDoubleOrNull()
                    val zoom = queryParam(query, "zoom")?.toIntOrNull() ?: 15
                    if (lat != null && lng != null) "https://www.google.com/maps/@$lat,$lng,${zoom}z" else ""
                }
                else -> ""
            }
        }
        lower.startsWith("google.navigation:") -> {
            val query = url.substringAfter('?', "")
            val q = queryParam(query, "q")
                ?: url.substringAfter("google.navigation:", "").substringAfter("q=", "")
            if (q.isNotBlank()) "https://www.google.com/maps/dir/?api=1&destination=${encodeQueryValue(q)}" else ""
        }
        lower.startsWith("market://") || lower.startsWith("tel:") ||
            lower.startsWith("sms:") || lower.startsWith("mailto:") -> ""
        else -> null
    }
}

/** One query parameter, percent-decoded (UTF-8, so Khmer place names survive). */
private fun queryParam(query: String, name: String): String? =
    query.split('&')
        .firstOrNull { it.substringBefore('=').lowercase(Locale.ROOT) == name }
        ?.substringAfter('=', "")
        ?.takeIf { it.isNotEmpty() }
        ?.let { java.net.URLDecoder.decode(it, "UTF-8") }

/** Encode a value for a Maps URL; values without spaces pass through untouched.
 * Spaces become %20 (not '+': these values sit in path segments like
 * /search/<place> as well as query parameters, and '+' is a literal plus
 * in a path). */
private fun encodeQueryValue(v: String): String =
    if (v.any { it == ' ' }) java.net.URLEncoder.encode(v, "UTF-8").replace("+", "%20") else v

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

/**
 * Build 65 — GNav login wall: Google detects the embedded WebView (its
 * X-Requested-With header names the app) and pushes its sign-in page
 * (accounts.google.com) instead of the map. The GNav view refuses that
 * navigation and bounces back to the last good Maps URL, so the driver
 * is never trapped on a login page she cannot use — there is no Google
 * account in this build, by design. Pure, unit-tested; the GNav
 * WebViewClient is the thin shell around it.
 */
fun isGoogleLoginUrl(url: String): Boolean {
    val lower = url.lowercase(Locale.ROOT)
    if (lower.startsWith("https://accounts.google.com") ||
        lower.startsWith("http://accounts.google.com")) return true
    if (!lower.startsWith("https://www.google.com/") &&
        !lower.startsWith("https://google.com/") &&
        !lower.startsWith("https://maps.google.com/")) return false
    val path = lower.substringAfter(".com/", "")
    // lower is already lowercased — compare against lowercase spellings.
    return path.startsWith("signin") || path.startsWith("servicelogin") ||
        path.startsWith("accounts/servicelogin")
}

/**
 * Build 65 — GPS speed fallback: the provider's own speed
 * (Location.hasSpeed) is missing on some fixes — a stale last-known fix
 * never carries one, and some ROMs report it only intermittently — so a
 * moving phone read 0 km/h while the dot moved. When the provider gives
 * no speed, derive it from the distance between the previous and the
 * current fix over the elapsed time. Returns km/h, or null when there is
 * no usable pair (no previous fix, no time elapsed, or a jump so large
 * it must be a fix error, not driving). Pure, unit-tested.
 */
fun speedKmhFromFixes(
    prevLat: Double, prevLng: Double, prevTimeMs: Long,
    lat: Double, lng: Double, timeMs: Long,
): Double? {
    val dtSec = (timeMs - prevTimeMs) / 1000.0
    if (dtSec <= 0.0) return null
    // Equirectangular distance — fine for the seconds between two fixes.
    val latRad = Math.toRadians((prevLat + lat) / 2.0)
    val dLat = Math.toRadians(lat - prevLat)
    val dLng = Math.toRadians(lng - prevLng) * Math.cos(latRad)
    val metres = Math.sqrt(dLat * dLat + dLng * dLng) * 6_371_000.0
    val kmh = metres / dtSec * 3.6
    // Faster than any road car, or slower than walking pace over a real
    // interval, is a fix error / a stationary phone, not a speed.
    if (kmh.isNaN() || kmh < 0.0 || kmh > 350.0) return null
    return kmh
}

/**
 * Build 65 — queue walk start: the walk needs to know which row is
 * current, and YT Music often reports neither an active queue id nor a
 * media id the queue recognises, so the walk used to give up before its
 * first step. The page knows the row it rendered as playing — pass it
 * as the hint, and use it when the session itself says nothing.
 * Returns the row to start from, or null when neither side knows.
 */
fun resolveQueueStart(currentIndex: Int?, hintIndex: Int): Int? {
    if (currentIndex != null && currentIndex >= 0) return currentIndex
    if (hintIndex >= 0) return hintIndex
    return null
}

/** A YouTube video id is 11 URL-safe characters. */
fun isYouTubeVideoId(id: String): Boolean =
    id.length == 11 && id.all { it.isLetterOrDigit() || it == '-' || it == '_' }

/** One ranked "Up next" list, with the history video it leans on (if any). */
data class RankedRelated(
    val videos: List<YtVideo>,
    /** The watched video behind the top section, or null when the ranking is the extractor's own order. */
    val becauseVideo: YtVideo?,
)

/**
 * Build 65 — history-based "Up next": the extractor's related list for the
 * playing video, re-ranked with the LOCAL watch history (on this phone
 * only, no account, no sync) the way the official app leans on what you
 * watched. Scoring, per related video:
 * - same channel as a watched video: +3 per watched video from that channel
 *   (most recent watched video's channel counts double — recency matters);
 * - shares a topic word with a watched title: +1 per shared word (words of
 *   3+ letters, stopwords dropped, Khmer/English alike — splitting on
 *   non-letters keeps Khmer words whole);
 * - already watched: pushed to the end, never dropped (official YouTube
 *   still lists watched videos, marked as watched).
 * [becauseVideo] is the most recent watched video whose channel or topic
 * matches the top-ranked video, so the screen can head the section
 * "Because you watched …" — null when nothing in the history matches, and
 * the screen then just shows "Up next" with no because-line. Pure,
 * unit-tested: watching A must change B's ranking versus no history.
 */
fun rankRelated(
    current: YtVideo,
    related: List<YtVideo>,
    history: List<YtVideo>,
): RankedRelated {
    if (related.isEmpty()) return RankedRelated(emptyList(), null)
    val watchedIds = history.map { it.id }.toSet()
    val scored = related.mapIndexed { index, video ->
        var score = 0
        history.forEachIndexed { hIndex, watched ->
            val recency = if (hIndex == 0) 2 else 1
            if (watched.uploader.isNotBlank() && watched.uploader == video.uploader) {
                score += 3 * recency
            }
            val shared = topicWords(watched.title) intersect topicWords(video.title)
            score += shared.size * recency
        }
        // Already watched: sunk far below any unwatched video, however
        // well it scores — the penalty is part of the score, not a
        // tiebreak, or a watched video with a high history score would
        // still float to the top. The extractor's own order is the
        // tiebreak: earlier related videos keep their place when history
        // scores them equally.
        if (video.id in watchedIds) score -= 1000
        Triple(video, score, index)
    }
    val ranked = scored
        .sortedWith(compareByDescending<Triple<YtVideo, Int, Int>> { it.second }.thenBy { it.third })
        .map { it.first }
    // "Because you watched X": the most recent history video sharing a
    // channel or a topic word with the top-ranked video.
    val top = ranked.firstOrNull()
    val because = if (top == null || top.id == current.id) null else history.firstOrNull { watched ->
        (watched.uploader.isNotBlank() && watched.uploader == top.uploader) ||
            (topicWords(watched.title) intersect topicWords(top.title)).isNotEmpty()
    }
    return RankedRelated(ranked, because)
}

/**
 * Build 74 — endless Up Next: the unseen tail of a ranked list — a
 * batch that adds nothing new marks the chain exhausted. Pure,
 * unit-tested.
 */
fun appendFresh(current: List<YtVideo>, ranked: List<YtVideo>): List<YtVideo> {
    val seen = current.map { it.id }.toSet()
    return ranked.filter { it.id !in seen }
}

/** Topic words of a title: lowercase words of 3+ letters, stopwords dropped. */
internal fun topicWords(title: String): Set<String> {
    val stop = setOf(
        "the", "and", "for", "with", "official", "video", "music", "song",
        "lyrics", "audio", "full", "best", "new", "2024", "2025", "2026",
    )
    return title.lowercase(Locale.ROOT)
        .split(Regex("[^\\p{L}\\p{N}]+"))
        .filter { it.length >= 3 && it !in stop }
        .toSet()
}

/**
 * Which media session the dashboard drives (build 67): [packages] and
 * [playing] describe the phone's active sessions in the order
 * MediaSessionManager returned them, [ownPackage] is AionLink itself.
 * Returns the index to drive, or null when there is nothing to drive.
 *
 * Two rules. (1) The dashboard's OWN session never counts as "the
 * phone's music": the dashboard WebView's `<audio>` element (Radio &
 * Podcasts) surfaces its own media session while a stream plays, and
 * picking it would make `getMedia()` report the stream as phone music,
 * make the pill's play button toggle the stream, and — worst — make a
 * radio start look like "the phone started playing", which the
 * audio-focus gate would answer by pausing YouTube. The stream is
 * already owned by the page (`streamSt`); the session layer must only
 * ever see other apps. (2) Among the rest, a playing session wins over
 * a paused one; otherwise the first session stands (the phone's
 * most-recent one, which is what the driver expects the pill to show).
 */
fun chooseSessionIndex(
    packages: List<String>,
    playing: List<Boolean>,
    ownPackage: String,
): Int? {
    if (packages.isEmpty()) return null
    val size = minOf(packages.size, playing.size)
    for (i in 0 until size) {
        if (packages[i] != ownPackage && playing[i]) return i
    }
    for (i in packages.indices) {
        if (packages[i] != ownPackage) return i
    }
    return null
}

// ---------------------------------------------------------------------------
// Build 68 — album art, repeat/shuffle, language
// ---------------------------------------------------------------------------

/**
 * Which album-art candidate to show: the LARGEST by pixel count. A media
 * session usually offers its full cover as ALBUM_ART and a small icon as
 * DISPLAY_ICON; build 60 took whichever came first and downscaled it to
 * 240 px, which is why the big now-playing card looked blurry. [sizes]
 * is the candidates' (width, height) in the order the caller tried them,
 * null where a candidate is missing. Returns the index of the largest, or
 * -1 when there is nothing to show. Pure; the bitmaps stay with the
 * caller (CarInfoListener).
 */
fun largestArtIndex(sizes: List<Pair<Int, Int>?>): Int {
    var best = -1
    var bestPixels = 0L
    sizes.forEachIndexed { i, size ->
        if (size != null) {
            val pixels = size.first.toLong() * size.second.toLong()
            if (pixels > bestPixels) { bestPixels = pixels; best = i }
        }
    }
    return best
}

/** Scale factor to fit a bitmap within [maxPx] on its longest side; 1f when it already fits. */
fun artScaleToFit(width: Int, height: Int, maxPx: Int): Float =
    if (width <= 0 || height <= 0) 1f else minOf(1f, maxPx.toFloat() / maxOf(width, height))

/**
 * Build 68 — repeat / shuffle modes. The framework
 * `android.media.session.PlaybackState` has NO repeat/shuffle API at all
 * (verified against the platform android.jar, API 35 and 36, and the
 * Android docs): no REPEAT_MODE_* / SHUFFLE_MODE_* constants, no
 * ACTION_SET_REPEAT_MODE bit, no getRepeatMode(), and no
 * TransportControls.setRepeatMode(). Those live only in the deprecated
 * support library (PlaybackStateCompat / MediaControllerCompat), which
 * this app does not depend on — and even that library cannot READ the
 * mode for a session obtained through MediaSessionManager (its
 * getRepeatMode needs the compat token's extra binder, which a framework
 * token does not carry, so it returns REPEAT_MODE_INVALID).
 *
 * What DOES work with framework APIs only: WRITING the mode. Compat
 * implements setRepeatMode/setShuffleMode as a plain custom action on
 * the framework transport controls (verified in the androidx.media 1.7.0
 * AAR bytecode) — action
 * "android.support.v4.media.session.action.SET_REPEAT_MODE" with a
 * Bundle arg "…ARGUMENT_REPEAT_MODE" → mode — and any session built on
 * MediaSessionCompat (YT Music, Spotify, most music apps) honors it. A
 * pure-framework session ignores it: a silent no-op, never a crash.
 *
 * So the dashboard's model is honest about the limit: the mode it shows
 * is the last mode THE DASHBOARD set (unknown until it sets one), and
 * "supported" means "a session is active, so the command can be sent" —
 * never a claim about the app's current state. The values below match
 * PlaybackStateCompat's, so the wire values are the standard ones.
 */
const val REPEAT_MODE_NONE = 0
const val REPEAT_MODE_ONE = 1
const val REPEAT_MODE_ALL = 2
const val REPEAT_MODE_GROUP = 3
const val SHUFFLE_MODE_NONE = 0
const val SHUFFLE_MODE_ALL = 1
const val SHUFFLE_MODE_GROUP = 2

/** The custom action compat sessions honor for a repeat-mode set. */
const val SET_REPEAT_MODE_ACTION = "android.support.v4.media.session.action.SET_REPEAT_MODE"
const val SET_REPEAT_MODE_ARG = "android.support.v4.media.session.action.ARGUMENT_REPEAT_MODE"
/** The custom action compat sessions honor for a shuffle-mode set. */
const val SET_SHUFFLE_MODE_ACTION = "android.support.v4.media.session.action.SET_SHUFFLE_MODE"
const val SET_SHUFFLE_MODE_ARG = "android.support.v4.media.session.action.ARGUMENT_SHUFFLE_MODE"

/** Next repeat mode for the button cycle: off → all → one → off. */
fun nextRepeatMode(current: Int): Int = when (current) {
    REPEAT_MODE_NONE -> REPEAT_MODE_ALL
    REPEAT_MODE_ALL -> REPEAT_MODE_ONE
    else -> REPEAT_MODE_NONE
}

/** Next shuffle mode for the button toggle: off ↔ on. */
fun nextShuffleMode(current: Int): Int =
    if (current == SHUFFLE_MODE_NONE) SHUFFLE_MODE_ALL else SHUFFLE_MODE_NONE

/**
 * Build 68 — the dashboard language from the saved choice. English is
 * the DEFAULT: a fresh install, or any saved value that is not "km",
 * reads English; Khmer only when she explicitly picked it (the saved
 * choice then persists). The page and the native YouTube screen both
 * read through this, so the default cannot drift between them.
 */
fun resolveLanguage(saved: String?): String = if (saved == "km") "km" else "en"

/**
 * Build 68 — native YouTube chrome strings with an exact dashboard-
 * dictionary (I18N_KM) entry. Only these five exist there — every other
 * native string stays English; a translation is never invented. Values
 * copied from the dashboard dictionary, not translated here.
 */
val YOUTUBE_CHROME_KM = mapOf(
    "Search" to "ស្វែងរក",
    "Show less" to "បង្ហាញតិច",
    "Music" to "តន្ត្រី",
    "News" to "ព័ត៌មាន",
    "Up next" to "បន្ទាប់",
)

/** Translate one native YouTube chrome string, or pass it through. */
fun youtubeChrome(text: String, language: String): String =
    if (language == "km") YOUTUBE_CHROME_KM[text] ?: text else text

/**
 * Build 71, issue 4 — one GPS fix, from either provider, in plain
 * values (no android.location.Location, so the JVM tests cover it).
 * [speedKmh] is -1 when the provider gave no speed and no computed
 * speed was possible; [timeMs] is the fix's own timestamp.
 */
data class FixPoint(
    val lat: Double,
    val lng: Double,
    val speedKmh: Int,
    val timeMs: Long,
    val fromGps: Boolean,
)

/**
 * Build 71, issue 4 — the freshest fix wins, whichever provider gave
 * it. The bridge used to keep only the GPS provider's last fix: when
 * the phone activity was backgrounded (the car display is active, the
 * phone screen is off) Android throttles GPS updates, and with the
 * foreground service declared as connectedDevice-only the location
 * feed could freeze entirely — the map dot froze and the speed meter
 * read 0 while driving. The bridge now feeds from GPS *and* network
 * and always serves the newest fix. Ties go to GPS (more accurate);
 * a null side loses to any real fix; both null means no fix at all.
 */
fun freshestFix(gps: FixPoint?, net: FixPoint?): FixPoint? = when {
    gps == null -> net
    net == null -> gps
    net.timeMs > gps.timeMs -> net
    else -> gps
}

/** Age of a fix in ms, or -1 when there is no fix. Pure. */
fun fixAgeMs(fixTimeMs: Long?, nowMs: Long): Long =
    if (fixTimeMs == null) -1L else (nowMs - fixTimeMs).coerceAtLeast(0L)

/**
 * Build 71, issue 4 — the getLocation() JSON shape, built pure so the
 * JVM tests cover it. [hasFix] is false when there is no fix at all:
 * the page must show "--" on the speed meter and must NOT move the
 * map or the dot to the HOME fallback (the old JSON carried no
 * freshness, so the page could not tell a lost fix from Phnom Penh
 * centre — the "HOME spoof"). [speedKmh] is -1 with no fix.
 */
fun locationJson(
    lat: Double,
    lng: Double,
    speedKmh: Int,
    place: String,
    hasFix: Boolean,
    fixAgeMs: Long,
): String =
    "{\"speedKmh\":$speedKmh,\"lat\":$lat,\"lng\":$lng," +
        "\"place\":\"${place.replace("\"", "")}\",\"hasFix\":$hasFix,\"fixAgeMs\":$fixAgeMs}"

/**
 * Build 71, issue 1 — the ytNowPlaying() JSON shape, built pure so the
 * JVM tests cover it. [playWhenReady] is the field the page was
 * missing: a video whose playback is SUPPRESSED (transient audio-focus
 * loss — the car's Bluetooth route changing, a notification — leaves
 * ExoPlayer reporting isPlaying=false while playWhenReady stays true)
 * used to lose the Home pill to the phone session, so the pill showed
 * phone music and its buttons drove the phone while the video sat
 * suppressed. The page now treats hasVideo + playWhenReady as
 * YouTube-owned. [ended] keeps an ENDED video (autoplay off) from
 * claiming the pill on playWhenReady alone — an ended video yields to
 * the phone, like a paused one.
 */
fun ytNowPlayingJson(
    title: String,
    isPlaying: Boolean,
    isBuffering: Boolean,
    playWhenReady: Boolean,
    positionSec: Long,
    durationSec: Long,
    hasVideo: Boolean,
    art: String,
    ended: Boolean,
    // Build 74: whether Next/Prev can step — the pill greys its buttons
    // when there is nothing in that direction. Default true (can step)
    // so older callers keep the previous always-enabled behaviour.
    hasNext: Boolean = true,
    hasPrev: Boolean = true,
): String =
    "{\"title\":\"${title.replace("\"", "")}\",\"app\":\"YouTube\"," +
        "\"isPlaying\":$isPlaying,\"isBuffering\":$isBuffering," +
        "\"playWhenReady\":$playWhenReady,\"ended\":$ended," +
        "\"positionSec\":$positionSec,\"durationSec\":$durationSec," +
        "\"hasVideo\":$hasVideo,\"art\":\"${art.replace("\"", "")}\"," +
        "\"hasNext\":$hasNext,\"hasPrev\":$hasPrev}"

// ---------------------------------------------------------------------------
// Build 72 — local music (dashboard-owned player for audio files on the
// phone) + mode name for the share-gate notice
// ---------------------------------------------------------------------------

/** One audio file on the phone, from MediaStore. [id] is the MediaStore
 * row id (stable while the file exists); [uri] is the content:// URI the
 * player opens — never a file:// path the WebView could not reach. Only
 * real files the phone owns: other apps' offline downloads (Spotify /
 * YouTube Music) are locked inside those apps and never appear here. */
data class LocalTrack(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationSec: Long,
    val uri: String,
)

/**
 * Map one MediaStore row to a [LocalTrack]. [row] is the cursor's values
 * by column name, so the JVM tests cover the mapping without a cursor:
 * a row with no usable title or no duration is not a playable track and
 * maps to null — the list never shows a row it cannot play. Duration
 * under 1 s is a ringtone / notification sound, not music.
 */
fun localTrackFromRow(row: Map<String, Any?>): LocalTrack? {
    val id = (row["id"] as? Number)?.toLong() ?: return null
    val title = (row["title"] as? String)?.trim().orEmpty()
    if (title.isBlank()) return null
    val durationMs = (row["duration"] as? Number)?.toLong() ?: 0L
    if (durationMs < 1000L) return null
    // Build 73: recordings and voice chats are not music. Samsung's
    // MediaStore flags WhatsApp voice notes and recorder files
    // IS_MUSIC=1, so the IS_MUSIC filter alone lets them into the
    // library — a track under one of these folders is dropped here.
    val path = (row["path"] as? String).orEmpty()
    if (path.isNotBlank() && isExcludedLocalAudioPath(path)) return null
    val artist = (row["artist"] as? String)?.trim().orEmpty()
    val album = (row["album"] as? String)?.trim().orEmpty()
    val albumId = (row["albumId"] as? Number)?.toLong() ?: -1L
    return LocalTrack(
        id = id,
        title = title,
        artist = if (artist.isBlank() || artist == "<unknown>") "" else artist,
        album = if (album.isBlank() || album == "<unknown>") "" else album,
        albumId = albumId,
        durationSec = durationMs / 1000L,
        uri = "content://media/external/audio/media/$id",
    )
}

/** Build 73: folders that hold recordings and voice chats, not music.
 * Matched case-insensitively against the file's MediaStore path. */
fun isExcludedLocalAudioPath(path: String): Boolean {
    val lower = path.lowercase()
    return EXCLUDED_LOCAL_AUDIO_PATHS.any { lower.contains(it) }
}

private val EXCLUDED_LOCAL_AUDIO_PATHS = listOf(
    "whatsapp",
    "voice notes",
    "voice recorder",
    "recordings",
    "call recording",
    "ringtones",
    "notifications",
    "alarms",
)

/** The local library as the page's getLocalTracks() JSON: [{id, title,
 * artist, album, durationSec}]. The player opens tracks by [LocalTrack.uri];
 * the page never sees the URI (it cannot play content:// itself). */
fun localTracksJson(tracks: List<LocalTrack>): String {
    val sb = StringBuilder("[")
    tracks.forEachIndexed { i, t ->
        if (i > 0) sb.append(',')
        sb.append("{\"id\":${t.id},\"title\":\"${jsonEscape(t.title)}\",")
        sb.append("\"artist\":\"${jsonEscape(t.artist)}\",\"album\":\"${jsonEscape(t.album)}\",")
        sb.append("\"durationSec\":${t.durationSec}}")
    }
    return sb.append(']').toString()
}

/**
 * The local player's state as the page's localNowPlaying() JSON.
 * [permission] is "granted" / "denied" / "unknown" (unknown = the
 * runtime permission has never been asked for — the page then shows
 * the Allow-access card, not the empty list). [error] is the last
 * playback failure to show ("This file could not be played"), or "".
 * [upNext] is the next two track indices in the current play order
 * (shuffle order when shuffle is on) — the page's "Next composition"
 * cards read them, since only the player knows the shuffled order.
 * Repeat / shuffle are the dashboard's own (ExoPlayer) modes, so
 * unlike the phone session they are always readable: the Media
 * screen's buttons never grey out while Local owns the sound.
 */
fun localNowPlayingJson(
    title: String,
    artist: String,
    album: String,
    isPlaying: Boolean,
    positionSec: Long,
    durationSec: Long,
    hasTrack: Boolean,
    index: Int,
    art: String,
    repeatMode: Int,
    shuffleMode: Int,
    upNext: List<Int> = emptyList(),
    permission: String,
    error: String,
): String =
    "{\"title\":\"${jsonEscape(title)}\",\"artist\":\"${jsonEscape(artist)}\"," +
        "\"album\":\"${jsonEscape(album)}\",\"app\":\"Local music\"," +
        "\"isPlaying\":$isPlaying,\"positionSec\":$positionSec," +
        "\"durationSec\":$durationSec,\"hasTrack\":$hasTrack,\"index\":$index," +
        "\"art\":\"${jsonEscape(art)}\",\"repeatMode\":$repeatMode," +
        "\"shuffleMode\":$shuffleMode,\"upNext\":[${upNext.joinToString(",")}]," +
        "\"permission\":\"${jsonEscape(permission)}\"," +
        "\"error\":\"${jsonEscape(error)}\"}"

private fun jsonEscape(s: String): String =
    s.replace("\\", "\\\\").replace("\"", "\\\"")

/**
 * Next local track, given the current index, the list size, the repeat
 * mode and the shuffle order. Shuffle steps through [shuffleOrder] (a
 * permutation of 0..size-1) instead of the library order; without
 * shuffle it steps the library. Repeat ALL or ONE wraps at the end
 * (both are repeat modes — the list repeats); repeat OFF stops at the
 * last track (null = nothing next). Repeat ONE only changes the
 * natural end (the player replays the track); an explicit Next tap
 * always steps. Pure, unit-tested; [LocalMusicPlayer] is the thin
 * ExoPlayer shell.
 */
fun localNextIndex(
    current: Int,
    size: Int,
    repeatMode: Int,
    shuffleOrder: List<Int>,
): Int? {
    if (size <= 0 || current < 0 || current >= size) return null
    val order = if (shuffleOrder.size == size && shuffleOrder.toSet().size == size) shuffleOrder
        else (0 until size).toList()
    val pos = order.indexOf(current)
    if (pos < 0) return null
    if (pos + 1 < order.size) return order[pos + 1]
    return if (repeatMode != REPEAT_MODE_NONE) order[0] else null
}

/** Previous local track: the mirror of [localNextIndex] — repeat ALL
 * or ONE wraps to the end, otherwise the first track has no previous. */
fun localPrevIndex(
    current: Int,
    size: Int,
    repeatMode: Int,
    shuffleOrder: List<Int>,
): Int? {
    if (size <= 0 || current < 0 || current >= size) return null
    val order = if (shuffleOrder.size == size && shuffleOrder.toSet().size == size) shuffleOrder
        else (0 until size).toList()
    val pos = order.indexOf(current)
    if (pos < 0) return null
    if (pos - 1 >= 0) return order[pos - 1]
    return if (repeatMode != REPEAT_MODE_NONE) order.last() else null
}

/**
 * The runtime permission the local library needs, by SDK: Android 13+
 * (API 33) split media permissions, so audio files need
 * READ_MEDIA_AUDIO; below that the old READ_EXTERNAL_STORAGE covers
 * them. The manifest declares both (the old one capped at API 32).
 */
fun localMusicPermissionName(sdkInt: Int): String =
    if (sdkInt >= 33) "android.permission.READ_MEDIA_AUDIO"
    else "android.permission.READ_EXTERNAL_STORAGE"

/**
 * Build 72 — the mode name for the share-gate notice ("Share the
 * screen once to connect (Dashboard mode) — …"): the notice used to
 * say nothing about WHY the app was asking, so in Lite — where no
 * share is ever needed — it read as a demand out of nowhere. The
 * gate itself never fires for LITE (see CapturePolicy), so the notice
 * only ever names Mirror or Dashboard in practice; Lite is spelled
 * out here anyway so a future caller cannot silently mislabel it.
 */
fun modeDisplayName(mode: ProjectionMode): String = when (mode) {
    ProjectionMode.MIRROR -> "Mirror mode"
    ProjectionMode.DASHBOARD -> "Dashboard mode"
    ProjectionMode.LITE -> "Lite mode"
}