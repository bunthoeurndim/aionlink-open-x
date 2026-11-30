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
 * 4. Build 69 — gesture safety: [PlayerGestureGate] (the detector only
 *    ever sees touches that started on the bare player surface, never on
 *    a controller button — the build-68 double-toggle that kept pausing
 *    the video on every controller tap) and [FullscreenTransition] (one
 *    fullscreen transition at a time, requested outside touch dispatch —
 *    the build-68 swipe-to-fullscreen crash).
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

// ---------------------------------------------------------------------------
// 4. Audio-focus gate (build 67 — Home pill / phone-music takeover)
// ---------------------------------------------------------------------------

/**
 * Who owns the sound — the YouTube player or the phone's own media session —
 * decided on the NATIVE side, from events, not from the dashboard page's
 * once-a-second poll of two getters.
 *
 * Why the page alone cannot own this (build 64's edge-triggered takeover,
 * and why it still failed on the real build): the page's takeover edge was
 * a one-shot (`phone starts && !phoneWasPlayingLastPoll`) behind a 1 s
 * grace that re-armed on EVERY buffering flap — ExoPlayer's `isPlaying`
 * goes false while a video re-buffers, so `ytStartAt` reset, and a phone
 * start whose first poll landed inside a grace window was swallowed
 * forever (`bmWasPlaying` was already true on the next poll, so the edge
 * could never fire again). A phone start between polls, a swallowed edge,
 * or a phone app that ignores the pause all left both sources playing.
 * The gate below is fed by the phone session's own state-change callback
 * ([CarInfoListener.onPhonePlaybackStarted]) — an exact edge, not a poll —
 * and re-evaluated on the session's 1 s watchdog tick, so a start inside
 * the grace is DEFERRED, not dropped.
 *
 * Rules, all in terms of two timestamps:
 * - A phone start AFTER the video started takes the sound: pause YouTube.
 *   The 1 s grace covers the pause request still in flight when a video
 *   starts (the phone's state catching up) — a start inside the grace
 *   pauses YouTube once the grace has passed, on the next tick.
 * - A phone that was ALREADY playing when the video started never takes
 *   it back: the video just took focus, the phone was asked to pause, and
 *   its still-playing state is the stale one build 64 found. Its start
 *   timestamp is at-or-before the video's, so the rule above never fires.
 * - A phone that IGNORED the pause at video start gets the pause
 *   re-issued, bounded (twice, 2 s apart) — a request the app ignored is
 *   not the same as the driver starting music.
 * The video's start timestamp is set when a video starts or the user
 * resumes it ([noteYouTubeStarted]) and is NOT reset by buffering flaps:
 * `isPlaying` flapping false while a video re-buffers must not re-arm
 * the grace, or the deferred takeover is swallowed the same way again.
 */
class YouTubeFocusGate {
    /** Uptime (ms) the current video (re)asserted playback; -1 = none. */
    var ytPlayingSinceMs: Long = -1L
        private set

    /** Uptime (ms) the phone's session last STARTED playing; -1 = not playing. */
    var phonePlayingSinceMs: Long = -1L
        private set

    private var lastPhonePlaying: Boolean = false
    private var pauseRetriesUsed: Int = 0
    private var lastRetryAtMs: Long = -1L

    companion object {
        /** Grace after a video (re)starts, for the pause request to land. */
        const val GRACE_MS: Long = 1_000L

        /** How long after a video start an ignored pause is re-issued. */
        const val RETRY_AFTER_MS: Long = 2_000L

        /** Max re-issues of the pause per video. */
        const val MAX_RETRIES: Int = 2
    }

    /**
     * A video started (or the user resumed one). [phoneAlreadyPlaying] is
     * the phone session's state at that moment: when true the phone's start
     * is stamped AT the video's start, so the stale-state rule below never
     * mistakes the pre-existing playback for a takeover.
     */
    fun noteYouTubeStarted(nowMs: Long, phoneAlreadyPlaying: Boolean) {
        ytPlayingSinceMs = nowMs
        if (phoneAlreadyPlaying) {
            phonePlayingSinceMs = nowMs
            lastPhonePlaying = true
        }
        // A new video (or a resume) is a fresh pause request — the retry
        // budget is per video, not per session: a phone that ignored the
        // pause during the previous video must still get its two
        // re-issues for this one.
        pauseRetriesUsed = 0
        lastRetryAtMs = -1L
    }

    /**
     * Level observation (watchdog tick): only ever SETS the video's start
     * (first observation), never moves it — buffering flaps must not
     * re-arm the grace.
     */
    fun noteYouTubePlaying(playing: Boolean, nowMs: Long) {
        if (playing && ytPlayingSinceMs < 0) ytPlayingSinceMs = nowMs
    }

    /**
     * Level observation of the phone session (callback edge or watchdog
     * tick): the start timestamp is stamped only on a genuine false→true
     * transition, and cleared when it stops — a level that merely stays
     * "playing" never re-stamps.
     */
    fun notePhonePlaying(playing: Boolean, nowMs: Long) {
        if (playing && !lastPhonePlaying) phonePlayingSinceMs = nowMs
        if (!playing) phonePlayingSinceMs = -1L
        lastPhonePlaying = playing
    }

    /** True when the phone started after the video (and the grace passed):
     * pause YouTube now. */
    fun shouldPauseYouTube(nowMs: Long): Boolean =
        ytPlayingSinceMs >= 0 && phonePlayingSinceMs >= 0 &&
            phonePlayingSinceMs > ytPlayingSinceMs &&
            nowMs - ytPlayingSinceMs > GRACE_MS

    /**
     * True when the phone was already playing at video start (or started
     * before it) and STILL plays after the grace: the pause at video start
     * was ignored, so re-issue it. Bounded: at most [MAX_RETRIES] times,
     * at least [RETRY_AFTER_MS] apart.
     */
    fun shouldRetryPhonePause(nowMs: Long): Boolean =
        ytPlayingSinceMs >= 0 && phonePlayingSinceMs >= 0 &&
            phonePlayingSinceMs <= ytPlayingSinceMs &&
            nowMs - ytPlayingSinceMs > RETRY_AFTER_MS &&
            pauseRetriesUsed < MAX_RETRIES &&
            nowMs - lastRetryAtMs >= RETRY_AFTER_MS

    /** A re-issued pause went out; counts against the bound. */
    fun notePhonePauseRetried(nowMs: Long) {
        pauseRetriesUsed++
        lastRetryAtMs = nowMs
    }

    /** No video loaded (or the player released): forget everything. */
    fun noteYouTubeEnded() {
        ytPlayingSinceMs = -1L
        phonePlayingSinceMs = -1L
        lastPhonePlaying = false
        pauseRetriesUsed = 0
        lastRetryAtMs = -1L
    }

    fun onReleased() = noteYouTubeEnded()
}

// ---------------------------------------------------------------------------
// 5. Next/Prev through the list (build 67 — "Up next" is the list)
// ---------------------------------------------------------------------------

/**
 * The index Next should play in [ids] (the list the screen last rendered:
 * search results, Trending, or the playing video's related videos), or
 * null when there is nothing in that direction.
 *
 * Root cause of build 66's dead Next: the screen points the list at the
 * playing video's RELATED videos, and the extractor's related list does
 * not contain the current video itself — so the old `indexOfFirst` came
 * back -1 and the step gave up. A video that is not in the list steps to
 * the list's FIRST item: that is what "Up next" means, and it is the
 * official app's behaviour for a related list.
 */
fun nextListIndex(ids: List<String>, currentId: String?): Int? {
    if (ids.isEmpty()) return null
    val idx = if (currentId == null) -1 else ids.indexOf(currentId)
    if (idx < 0) return 0
    return if (idx + 1 < ids.size) idx + 1 else null
}

/**
 * The index Prev should play, or null. Prev never invents a step into a
 * list that does not contain the current video — going back is the
 * navigation stack's job ([YouTubeNavStack]); the list only steps back
 * within itself.
 */
fun prevListIndex(ids: List<String>, currentId: String?): Int? {
    if (ids.isEmpty()) return null
    val idx = if (currentId == null) -1 else ids.indexOf(currentId)
    if (idx <= 0) return null
    return idx - 1
}

/**
 * Back/forward history for the YouTube player (build 67): the ids of the
 * videos played before the current one ([back], most recent last) and the
 * ones stepped back from ([forward]). Pure — the session maps the ids back
 * to videos. Capped at 50 so a long drive cannot grow it without bound.
 * A brand-new video (tap, search, Next-through-the-list) pushes the
 * current one back and forgets the forward trail; stepping back pushes
 * the current one forward, so Next-after-Prev returns to it.
 */
class YouTubeNavStack {
    private val back = ArrayDeque<String>()
    private val forward = ArrayDeque<String>()

    /** The video playing now, by id; null until the first video. */
    var currentId: String? = null
        private set

    val canGoBack: Boolean get() = back.isNotEmpty()
    val canGoForward: Boolean get() = forward.isNotEmpty()

    /** A brand-new video starts: the old current goes back, forward is forgotten. */
    fun playNew(id: String) {
        val current = currentId
        if (current != null && current != id) {
            back.addLast(current)
            while (back.size > 50) back.removeFirst()
        }
        forward.clear()
        currentId = id
    }

    /** Step back: the most recent earlier video, or null. The current one goes forward. */
    fun takeBack(): String? {
        val id = back.removeLastOrNull() ?: return null
        currentId?.let { forward.addLast(it) }
        currentId = id
        return id
    }

    /** Step forward again after a back-step, or null. The current one goes back. */
    fun takeForward(): String? {
        val id = forward.removeLastOrNull() ?: return null
        currentId?.let {
            back.addLast(it)
            while (back.size > 50) back.removeFirst()
        }
        currentId = id
        return id
    }

    fun clear() {
        back.clear()
        forward.clear()
        currentId = null
    }
}

// ---------------------------------------------------------------------------
// 6. Player gestures (build 67 — swipe + double-tap, official-app style)
// ---------------------------------------------------------------------------

/** A vertical swipe on the player: up enters fullscreen, down exits it. */
enum class PlayerSwipe { UP, DOWN }

/**
 * Classify a touch drag on the player surface as a fullscreen swipe, or
 * null when it is not one. A swipe must start in the MIDDLE of the
 * player (not on the seek bar at the bottom or the top edge), travel at
 * least [minDistancePx], and be clearly vertical (its vertical travel
 * beats its horizontal travel by 1.5×) — so a horizontal scrub, a tap,
 * and the related-list scroll never read as a swipe.
 */
fun classifyPlayerSwipe(
    startX: Float, startY: Float,
    endX: Float, endY: Float,
    widthPx: Float, heightPx: Float,
    minDistancePx: Float,
): PlayerSwipe? {
    if (widthPx <= 0f || heightPx <= 0f) return null
    if (startX < widthPx * 0.2f || startX > widthPx * 0.8f) return null
    if (startY < heightPx * 0.2f || startY > heightPx * 0.8f) return null
    val dx = endX - startX
    val dy = endY - startY
    if (kotlin.math.abs(dy) < minDistancePx) return null
    if (kotlin.math.abs(dy) < kotlin.math.abs(dx) * 1.5f) return null
    return if (dy < 0) PlayerSwipe.UP else PlayerSwipe.DOWN
}

/**
 * Build 68 — the swipe state machine, pure so the JVM tests can drive it
 * with real finger sequences. Build 67 classified only on ACTION_UP, so a
 * swipe whose UP was stolen (or never delivered) never fired — and the
 * classifier was only ever tested as a pure function, never through the
 * real touch path. The tracker fires the moment the drag crosses the
 * threshold on MOVE (the official app starts the fullscreen transition
 * while the finger is still moving), falls back to classifying on UP, and
 * resets on UP/CANCEL. Exactly one swipe per gesture.
 *
 * Actions are the [android.view.MotionEvent] values, spelled out as ints
 * so this file stays Android-free (see the header): DOWN=0, UP=1,
 * MOVE=2, CANCEL=3.
 */
class PlayerSwipeTracker {
    companion object {
        const val ACTION_DOWN = 0
        const val ACTION_UP = 1
        const val ACTION_MOVE = 2
        const val ACTION_CANCEL = 3
    }

    private var startX = 0f
    private var startY = 0f
    private var armed = false
    private var fired = false

    /** Feed one touch event; returns the swipe the moment it is recognised, else null. */
    fun feed(action: Int, x: Float, y: Float, widthPx: Float, heightPx: Float, minDistancePx: Float): PlayerSwipe? {
        when (action) {
            ACTION_DOWN -> {
                startX = x; startY = y; armed = true; fired = false
            }
            ACTION_MOVE -> {
                if (armed && !fired) {
                    val swipe = classifyPlayerSwipe(startX, startY, x, y, widthPx, heightPx, minDistancePx)
                    if (swipe != null) { fired = true; return swipe }
                }
            }
            ACTION_UP -> {
                if (armed && !fired) {
                    val swipe = classifyPlayerSwipe(startX, startY, x, y, widthPx, heightPx, minDistancePx)
                    armed = false
                    if (swipe != null) { fired = true; return swipe }
                } else armed = false
            }
            ACTION_CANCEL -> {
                armed = false; fired = false
            }
        }
        return null
    }

    /**
     * Build 69 — drop any in-flight gesture. Called when a swipe has
     * fired a fullscreen transition: the rest of that touch stream must
     * not be re-classified against the resized player (the transition
     * changes the player's size mid-gesture, so the stored start point
     * no longer means what it did).
     */
    fun reset() {
        armed = false
        fired = false
    }
}

/**
 * Build 69 — the gesture gate (Bug 2 root cause).
 *
 * Build 68 fed EVERY touch on the PlayerView to the gesture detector,
 * including taps on the controller's own buttons: the styled controller
 * (media3-ui 1.7.1 `exo_player_control_view.xml`) is a full-size overlay
 * whose play/pause, fullscreen, settings and seek-bar controls sit ON
 * the player, so a tap on any of them is also a tap on the PlayerView.
 * The detector's `onSingleTapConfirmed` then toggled play/pause ~300 ms
 * after the tap — so tapping the fullscreen button entered fullscreen
 * AND paused the video, and tapping play to resume paused it again:
 * "the video keeps pausing". The detector also saw double-taps on
 * buttons (a double-tap on play seeked ±10 s while toggling pause).
 *
 * The gate decides once, on ACTION_DOWN, whether the gesture started on
 * the bare player surface or on a controller control; the detector and
 * the swipe tracker only ever see a surface gesture, for its whole
 * stream. A gesture that starts on a control never reaches them, even
 * if the finger slides off the control onto the surface.
 *
 * Actions are the [android.view.MotionEvent] values, spelled out as ints
 * (DOWN=0, UP=1, MOVE=2, CANCEL=3) so this file stays Android-free.
 */
class PlayerGestureGate {
    /** True while the current gesture started on the bare surface. */
    var feeding: Boolean = false
        private set

    /**
     * ACTION_DOWN: [onControl] is true when the touch point hits a
     * controller control (the screen's hit-test). Returns true when the
     * gesture should be fed to the detector/tracker.
     */
    fun onDown(onControl: Boolean): Boolean {
        feeding = !onControl
        return feeding
    }

    /** ACTION_UP / ACTION_CANCEL: the gesture is over, forget it. */
    fun onEnd() {
        feeding = false
    }
}

/**
 * Build 69 — the fullscreen-transition guard (Bug 1 root cause).
 *
 * Build 68 fired the fullscreen transition synchronously from inside
 * `GesturePlayerView.dispatchTouchEvent` (the swipe tracker recognises
 * the swipe on MOVE, mid-gesture), so `relayout()` mutated the
 * dispatching view's ancestors — layout params on the player wrapper,
 * visibility on the sibling columns, padding on the root — while the
 * framework was still dispatching that very touch stream, and the host
 * resize was posted on top of it. The controller-button path never
 * crashed because an onClick runs AFTER dispatch completes.
 *
 * Build 69 deferred the transition with `playerView.post` — but a post
 * runs on the next main-loop pass, i.e. BETWEEN the gesture's MOVE
 * events, still mid-gesture, with the finger still down and the player
 * still resizing under it. The crash came back on build 69, so build 70
 * defers further: the swipe only QUEUES the transition, and it runs
 * after the gesture ENDS (ACTION_UP/CANCEL), when no touch stream is
 * in flight at all. This class is the queue: at most one transition
 * queued, at most one in flight.
 */
class PendingFullscreen {
    /** A queued target (true = enter, false = exit), or null. */
    var pending: Boolean? = null
        private set

    /** True while a queued transition has been taken and not yet run. */
    var inFlight: Boolean = false
        private set

    /**
     * Queue a transition: true when it is the one to run (nothing
     * queued or in flight), false when one is already queued or in
     * flight and this request must be dropped. A second swipe in the
     * same gesture, or a button tap racing a swipe, is dropped — the
     * first request wins.
     */
    fun queue(on: Boolean): Boolean {
        if (pending != null || inFlight) return false
        pending = on
        return true
    }

    /**
     * Take the queued transition to run it: marks it in flight and
     * returns its target, or null when nothing is queued (or one is
     * already in flight — the caller must not run two).
     */
    fun take(): Boolean? {
        if (inFlight) return null
        val target = pending ?: return null
        pending = null
        inFlight = true
        return target
    }

    /** Drop a queued transition without running it. */
    fun cancelPending() {
        pending = null
    }

    /** The taken transition ran (or was dropped): a new one may start. */
    fun complete() {
        inFlight = false
    }
}

/**
 * Build 70 — the Home feed grid (the approved mockup: 4 cards across on
 * the wide car stage, fewer on a narrow column). Columns from the feed's
 * measured width in dp; 0 or an unmeasured width means the car stage,
 * i.e. 4. Pure, unit-tested.
 */
fun feedGridColumns(widthDp: Int): Int = when {
    widthDp <= 0 -> 4
    widthDp >= 1400 -> 4
    widthDp >= 900 -> 3
    else -> 2
}

/**
 * Build 70 — the feed's videos chunked into grid rows of [columns]
 * cards, in order, none dropped or duplicated. The last row may be
 * short. Pure, unit-tested.
 */
fun <T> chunkFeed(videos: List<T>, columns: Int): List<List<T>> {
    val cols = columns.coerceAtLeast(1)
    if (videos.isEmpty()) return emptyList()
    return videos.chunked(cols)
}

/**
 * Build 70 — a feed card's thumbnail badge (the mockup: a duration pill
 * bottom-right, a red LIVE badge on live videos). Live is a negative
 * duration (the extractor's convention); anything else is the formatted
 * duration. Pure, unit-tested.
 */
fun feedBadgeText(durationSec: Long): String =
    if (durationSec < 0) "● LIVE" else formatDuration(durationSec)

/**
 * Build 69 — move one item inside the Up Next queue (the redesign's
 * reorderable queue): the item at [from] moves to [to], everything else
 * keeps its relative order. Out-of-range indices and a no-op move return
 * the list unchanged. Pure, unit-tested.
 */
fun <T> moveInList(list: List<T>, from: Int, to: Int): List<T> {
    if (from !in list.indices || to !in list.indices || from == to) return list
    val mutable = list.toMutableList()
    val item = mutable.removeAt(from)
    mutable.add(to, item)
    return mutable
}

/**
 * Build 69 — one segment of the chapter bar (the redesign draws the
 * video's chapters as segments on a progress bar under the player):
 * the chapter's start/end in seconds and its share of the bar
 * ([weight], 0–1). Chapters are expected sorted by start; a chapter
 * that starts at or after the video's end, or a video with no duration,
 * yields no segments. Pure, unit-tested.
 */
data class ChapterSegment(val startSec: Long, val endSec: Long, val weight: Float)

/** The chapter bar's segments for [chapters] over a video [durationSec] long. */
fun chapterSegments(chapters: List<YtChapter>, durationSec: Long): List<ChapterSegment> {
    if (durationSec <= 0 || chapters.size < 2) return emptyList()
    val starts = chapters.map { it.startSec }.filter { it in 0 until durationSec }
    if (starts.size < 2) return emptyList()
    return starts.mapIndexed { i, start ->
        val end = if (i + 1 < starts.size) starts[i + 1] else durationSec
        ChapterSegment(start, end, (end - start).toFloat() / durationSec.toFloat())
    }
}

/** The index of the chapter playing at [positionSec], or -1 with no chapters. */
fun chapterAt(chapters: List<YtChapter>, positionSec: Long): Int {
    if (chapters.isEmpty()) return -1
    var idx = -1
    chapters.forEachIndexed { i, c -> if (positionSec >= c.startSec) idx = i }
    return idx
}

/** Where a double-tap landed on the player: left seeks back, right seeks forward. */
enum class DoubleTapZone { SEEK_BACK, SEEK_FORWARD, CENTER }

/**
 * Double-tap zone for a tap at [x] on a player [widthPx] wide: the outer
 * 40% on each side seek, the middle 20% does not (it toggles play/pause,
 * like a single tap).
 */
fun doubleTapZone(x: Float, widthPx: Float): DoubleTapZone = when {
    widthPx <= 0f -> DoubleTapZone.CENTER
    x < widthPx * 0.4f -> DoubleTapZone.SEEK_BACK
    x > widthPx * 0.6f -> DoubleTapZone.SEEK_FORWARD
    else -> DoubleTapZone.CENTER
}

/**
 * The position a double-tap seeks to: 10 seconds back / forward, clamped
 * to the video (never before 0, never past the end). A centre tap seeks
 * nowhere — the caller toggles play/pause instead.
 */
fun doubleTapSeekTarget(zone: DoubleTapZone, positionSec: Int, durationSec: Int): Int = when (zone) {
    DoubleTapZone.SEEK_BACK -> (positionSec - 10).coerceAtLeast(0)
    DoubleTapZone.SEEK_FORWARD ->
        if (durationSec > 0) (positionSec + 10).coerceAtMost(durationSec) else positionSec + 10
    DoubleTapZone.CENTER -> positionSec
}
