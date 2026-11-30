package org.aionlink.open

/**
 * Pure playback policy for the native YouTube player (branch
 * feature/native-youtube, build 64). No Android classes here, so all of it
 * is covered by JVM unit tests — see YouTubePlaybackPolicyTest.
 *
 * Three policies live here:
 * 1. [PlaybackStallPolicy] — what to do when the player stops making
 *    progress (the ~9 s stall of build 63).
 * 2. [YouTubeBackgroundGate] — the app-background rule: YouTube stops when
 *    the AionLink app leaves the foreground, keeps playing while the
 *    dashboard is live (menus, hidden screen, car display), and never
 *    auto-resumes on return.
 * 3. [qualityChoices] / [subtitleChoices] — which quality and subtitle
 *    options a video really offers, so the screen never draws a control
 *    that cannot act.
 */

// ---------------------------------------------------------------------------
// 1. Stall recovery (build 64, fix for the ~9 s stall)
// ---------------------------------------------------------------------------

/**
 * Why the build-63 player stalled at ~9 s: the picker preferred a
 * progressive (muxed) video URL, and googlevideo serves open-ended
 * progressive fetches throttled to roughly the media bitrate — measured
 * elsewhere at ~32 KB/s open-ended versus 5–22 MB/s for bounded ranged
 * requests — and InnerTube player URLs stop at about 1 MB without a PO
 * token. ~1 MB of 360p progressive video is ~8–9 s: the player burns the
 * first burst, the buffer runs dry, and it sits in BUFFERING forever.
 * Seeking "fixes" it because a seek opens a NEW request at the new
 * position and gets a fresh burst. DASH segments are bounded per-segment
 * requests, so they are not throttled the same way — hence the picker now
 * prefers DASH video (see pickPlaybackSources) and this policy is the net
 * for whatever still stalls (a 403 segment, a throttled fallback): it
 * re-resolves the streams and resumes AT THE CURRENT POSITION, never from
 * the beginning, bounded so a hopeless video stops trying instead of
 * looping forever.
 */
class PlaybackStallPolicy(
    /** Ms of no position advance while BUFFERING before a recovery fires. */
    val stallAfterMs: Long = 5_000L,
    /** Re-resolves per video; 0 means "do not try again". */
    val maxRecoveries: Int = 3,
) {
    /** Position (ms) last seen advancing; -1 until the first observation. */
    var lastPositionMs: Long = -1L
        private set

    /** Uptime (ms) of [lastPositionMs]; -1 until the first observation. */
    var lastAdvanceAtMs: Long = -1L
        private set

    /** Recoveries already spent on the current video. */
    var recoveriesUsed: Int = 0
        private set

    /** True once the policy has given up on the current video. */
    val givenUp: Boolean get() = recoveriesUsed >= maxRecoveries

    /** A fresh video starts: forget the old video's stall history. */
    fun onNewVideo() {
        lastPositionMs = -1L
        lastAdvanceAtMs = -1L
        recoveriesUsed = 0
    }

    /**
     * Call whenever the player's position is observed (poll, or a state
     * change). Returns true when the player has been stuck long enough
     * that a recovery should fire now — i.e. position has not advanced for
     * [stallAfterMs] while the player claims to be buffering/playing.
     * A position that DID advance resets the clock, so healthy playback
     * (even slow) never triggers a recovery.
     */
    fun notePosition(positionMs: Long, nowMs: Long, isBuffering: Boolean): Boolean {
        if (positionMs != lastPositionMs) {
            lastPositionMs = positionMs
            lastAdvanceAtMs = nowMs
            return false
        }
        // Not buffering right now (playing, or paused by the user): the
        // stall clock re-baselines here, so a stall that starts later gets
        // its full stallAfterMs instead of firing at once on a stale clock
        // (e.g. a video paused for a minute, then played into a stall).
        if (!isBuffering) {
            lastAdvanceAtMs = nowMs
            return false
        }
        if (lastAdvanceAtMs < 0L) {
            lastAdvanceAtMs = nowMs
            return false
        }
        return nowMs - lastAdvanceAtMs >= stallAfterMs && !givenUp
    }

    /**
     * The player reported an error. True when a recovery is still allowed
     * (an IO/source error on a video that has recoveries left); false for
     * a hopeless error or an exhausted budget.
     */
    fun onError(isIoOrSourceError: Boolean): Boolean =
        isIoOrSourceError && !givenUp

    /**
     * A recovery is about to run. Returns the position (ms) to resume at:
     * the position the player actually reached — never 0 unless the video
     * really had not started. The caller must pass the live position, not
     * a cached one, so a recovery never rewinds the user.
     */
    fun beginRecovery(resumePositionMs: Long): Long {
        recoveriesUsed++
        return resumePositionMs.coerceAtLeast(0L)
    }

    /** Healthy playback again (playing + advancing): the budget is whole
     * for the next stall, so one bad patch of network cannot spend it all. */
    fun noteHealthyPlayback() {
        recoveriesUsed = 0
        lastPositionMs = -1L
        lastAdvanceAtMs = -1L
    }
}

// ---------------------------------------------------------------------------
// 2. App-background gate (build 64)
// ---------------------------------------------------------------------------

/**
 * YouTube stops when the AionLink app leaves the foreground (home button,
 * app switcher, screen off) and keeps playing while the dashboard is live
 * — switching menus, the YouTube screen hidden but the dashboard open, or
 * the dashboard on the car's virtual display. It never auto-resumes: on
 * return the video sits paused where it stopped until she presses play.
 *
 * The car carve-out matters because the car dashboard lives on a virtual
 * display driven from a background service: when the phone's activities
 * stop but the car dashboard is still showing, she is "still in the
 * dashboard", so backgrounding must NOT pause. The hosts tell the gate:
 * the phone preview reports its own Activity onStart/onStop, and
 * [CarDashboardView] reports the car dashboard's lifetime.
 */
class YouTubeBackgroundGate {
    /** A car dashboard (virtual display) is live right now. */
    var carDashboardActive: Boolean = false
        private set

    /** The app is backgrounded for YouTube purposes (set by
     * [onBackgrounded], cleared by [onForegrounded]). */
    var appBackgrounded: Boolean = false
        private set

    /** True when a playing video was paused by [onBackgrounded] (as
     * opposed to paused by the user). Informational: nothing auto-resumes
     * either way. */
    var pausedByBackground: Boolean = false
        private set

    fun setCarDashboardActive(active: Boolean) {
        carDashboardActive = active
    }

    /**
     * The app left the foreground. Returns true when a playing video must
     * be paused now. False when the car dashboard is live (still in the
     * dashboard — keep playing) or when nothing was playing. When the app
     * was already backgrounded this is a no-op (no double pause).
     */
    fun onBackgrounded(isPlaying: Boolean): Boolean {
        if (carDashboardActive || appBackgrounded) return false
        appBackgrounded = true
        if (isPlaying) {
            pausedByBackground = true
            return true
        }
        return false
    }

    /** The app returned to the foreground. Clears the background state;
     * deliberately does NOT resume anything — the video stays paused until
     * she presses play. */
    fun onForegrounded() {
        appBackgrounded = false
        pausedByBackground = false
    }

    /**
     * A video that finished loading while the app was backgrounded must
     * not auto-play: prepare it paused and let her press play on return.
     */
    fun mayAutoPlay(): Boolean = !appBackgrounded || carDashboardActive

    /** The player was released (dashboard destroyed): forget everything,
     * so a later dashboard does not inherit a stale background flag. */
    fun onReleased() {
        appBackgrounded = false
        pausedByBackground = false
        carDashboardActive = false
    }
}

// ---------------------------------------------------------------------------
// 3. Quality + subtitle choices (build 64 — controls that really act)
// ---------------------------------------------------------------------------

/**
 * The quality options a video REALLY offers, from the stream lists the
 * extractor returned: Auto (the 720p thermal cap) plus every distinct
 * video height at or below 720p, highest first. A height with no stream
 * behind it is never listed — the old code listed 720/480/360 from the
 * single picked stream's resolution, so the menu could offer a quality
 * the player could never switch to (a generated DASH manifest carries a
 * single representation; the track cap cannot conjure another one).
 * The switch itself re-picks from these same lists (see
 * YouTubeSession.setQuality) and rebuilds the source at the position.
 */
fun qualityChoices(
    video: List<YtStream>,
    maxHeight: Int = 720,
): List<Int> {
    val heights = video
        .filter { it.resolution in 1..maxHeight }
        .map { it.resolution }
        .toSortedSet(reverseOrder())
    if (heights.isEmpty()) return emptyList()
    return listOf(0) + heights
}

/**
 * One subtitle track the player can actually render, in ExoPlayer terms.
 * [mimeType] is one ExoPlayer understands (WebVTT or TTML); [languageTag]
 * is BCP-47 (e.g. "en", "km"); [autoGenerated] marks YouTube's
 * auto-captions, shown as "English (auto)" so she knows why they are
 * rough.
 */
data class YtSubtitle(
    val languageTag: String,
    val label: String,
    val url: String,
    val mimeType: String,
    val autoGenerated: Boolean,
)

/**
 * Pick the subtitle tracks to side-load for a video, from the extractor's
 * raw subtitle list (one entry per language × format). One track per
 * language: WebVTT preferred, TTML next; a srv1/2/3 or json3 track is only
 * usable when its URL is a YouTube timedtext URL, which answers
 * `fmt=vtt` with real WebVTT (the fmt parameter is rewritten). Anything
 * else is dropped rather than offered and failing at playback. Human
 * captions win over auto-generated ones for the same language.
 */
fun subtitleChoices(raw: List<RawSubtitle>): List<YtSubtitle> {
    data class Scored(val sub: YtSubtitle, val formatRank: Int, val humanRank: Int)
    val scored = raw.mapNotNull { r ->
        val (url, mime) = subtitleUrlAndMime(r.url, r.suffix) ?: return@mapNotNull null
        val rank = when (mime) {
            "text/vtt" -> 0
            "application/ttml+xml" -> 1
            "application/x-subrip" -> 2
            else -> return@mapNotNull null
        }
        Scored(
            YtSubtitle(
                languageTag = r.languageTag.ifBlank { "und" },
                label = subtitleLabel(r.displayName, r.languageTag, r.autoGenerated),
                url = url,
                mimeType = mime,
                autoGenerated = r.autoGenerated,
            ),
            formatRank = rank,
            humanRank = if (r.autoGenerated) 1 else 0,
        )
    }
    return scored
        .groupBy { it.sub.languageTag }
        .values
        .map { group -> group.minWith(compareBy({ it.formatRank }, { it.humanRank })).sub }
        .sortedBy { it.label }
}

/** One raw subtitle track from the extractor, before format filtering. */
data class RawSubtitle(
    val url: String,
    /** Extractor format suffix: "vtt", "ttml", "srv3", "srv1", "srv2", "srt", … */
    val suffix: String,
    val languageTag: String,
    val displayName: String,
    val autoGenerated: Boolean,
)

/**
 * A raw subtitle URL + suffix to a (playable URL, ExoPlayer mime type), or
 * null when the track cannot be played. VTT/TTML/SRT play as-is; a
 * YouTube timedtext URL in any other format (srv1/2/3, json3) is
 * rewritten to `fmt=vtt`, which the timedtext endpoint answers with
 * WebVTT. Non-timedtext URLs in an unsupported format are dropped.
 */
fun subtitleUrlAndMime(url: String, suffix: String): Pair<String, String>? {
    if (url.isBlank()) return null
    when (suffix.lowercase()) {
        "vtt" -> return url to "text/vtt"
        "ttml" -> return url to "application/ttml+xml"
        "srt" -> return url to "application/x-subrip"
    }
    if (!url.contains("timedtext")) return null
    val rewritten = when {
        Regex("[?&]fmt=[^&]*").containsMatchIn(url) ->
            url.replace(Regex("[?&]fmt=[^&]*")) { m ->
                (if (m.value.startsWith("?")) "?" else "&") + "fmt=vtt"
            }
        url.contains("?") -> "$url&fmt=vtt"
        else -> "$url?fmt=vtt"
    }
    return rewritten to "text/vtt"
}

/** "English (auto)" for auto-captions, the display name otherwise; the
 * language tag when YouTube reports no name at all. */
fun subtitleLabel(displayName: String, languageTag: String, autoGenerated: Boolean): String {
    val base = displayName.ifBlank { languageTag.ifBlank { "Unknown" } }
    return if (autoGenerated) "$base (auto)" else base
}

// ---------------------------------------------------------------------------
// 4. Plain-text descriptions (build 66 — the car showed raw HTML)
// ---------------------------------------------------------------------------

/**
 * YouTube video/channel descriptions arrive as HTML (anchor tags around
 * hashtags, `<br>` line breaks, `&amp;` / `&#39;` entities) and the
 * screen used to set them raw, so the car showed the markup itself
 * (Naomi's build-65 photo: `<a href="https://www.youtube.com/hashtag/
 * gmengz">#GMENGZ</a> …`). Plain text: tags dropped, line breaks kept,
 * entities decoded, whitespace collapsed. Links keep only their visible
 * text — no markup, no URLs. Pure, so the JVM tests cover it.
 */
fun stripHtmlToPlainText(html: String): String {
    if (html.isBlank()) return ""
    var text = html
    // Block breaks first: <br> and closing block tags become newlines.
    text = text.replace(Regex("(?i)<br\\s*/?>"), "\n")
    text = text.replace(Regex("(?i)</(p|div|li|ul|ol|tr|h[1-6])>"), "\n")
    // Whatever tags remain are inline: drop them, keep their text.
    text = text.replace(Regex("<[^>]*>"), "")
    // Entities: numeric/hex first, then the named ones, &amp; last so a
    // double-encoded "&amp;lt;" decodes to "&lt;" and stops there instead
    // of becoming "<".
    text = text.replace(Regex("&#x([0-9a-fA-F]+);")) {
        runCatching { it.groupValues[1].toInt(16).toChar().toString() }.getOrNull() ?: ""
    }
    text = text.replace(Regex("&#(\\d+);")) {
        runCatching { it.groupValues[1].toInt().toChar().toString() }.getOrNull() ?: ""
    }
    text = text
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&#x27;", "'")
        .replace("&apos;", "'")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
    // Collapse blank lines and trailing space; keep single newlines.
    return text.split("\n")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
}
