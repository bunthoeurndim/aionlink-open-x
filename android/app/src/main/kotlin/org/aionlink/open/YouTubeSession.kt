package org.aionlink.open

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.DefaultDashChunkSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The one YouTube player for the dashboard. It is owned by neither the car dashboard
 * nor the phone preview: both hosts share this session, so audio keeps playing when the
 * user leaves the YouTube screen for another menu, and the video resumes where it left
 * off when they come back.
 *
 * How that works: hiding the screen only detaches the [PlayerView] — ExoPlayer keeps
 * playing audio with no surface. Showing the screen again re-attaches the same player
 * to the view, and the video resumes at the current position. The player is released
 * only when the dashboard itself is released (CarDashboardView / AppsPreviewActivity).
 */
object YouTubeSession {
    private const val USER_AGENT =
        "Mozilla/5.0 (X11; Linux x86_64; rv:153.0) Gecko/20100101 Firefox/153.0"

    /** Synthetic URI the in-memory DASH manifests are loaded under. */
    private const val DASH_MANIFEST_URI = "yt-dash://manifest"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var appContext: Context? = null
    private var dataSource: YouTubeDataSource = ExtractorYouTubeDataSource()
    /** The stall policy + background gate (build 64): pure state machines,
     * unit-tested in YouTubePlaybackPolicyTest. */
    private val stallPolicy = PlaybackStallPolicy()
    private val backgroundGate = YouTubeBackgroundGate()
    /** The audio-focus gate (build 67): who owns the sound, YouTube or the
     * phone's session — decided from events, not the page's 1 s poll. */
    private val focusGate = YouTubeFocusGate()
    /** Back/forward history for Next/Prev (build 67): the ids of the
     * videos played before the current one, so Prev goes back even though
     * the related list never contains the current video. */
    private val navStack = YouTubeNavStack()
    /** Videos by id, so a back/forward step can play a video that left
     * the rendered list. Capped; every played video lands here. */
    private val recentVideos = LinkedHashMap<String, YtVideo>()
    /** True while a stall recovery / quality rebuild is re-resolving; the
     * watchdog must not fire a second recovery on top of it. */
    private var recovering = false

    /** The raw stream lists the current video was picked from, kept so a
     * quality switch can re-pick without re-extracting (build 64: the old
     * code only kept the picked source, so "quality" could only move a
     * track cap on a single-representation manifest — no real switch). */
    private var lastVideoStreams: List<YtStream> = emptyList()
    private var lastAudioStreams: List<YtStream> = emptyList()

    /** Subtitle tracks the current video offers (one per language); empty
     * until the first video plays, or when the video offers none. */
    var availableSubtitles: List<YtSubtitle> = emptyList()
        private set

    /** Subtitles on/off + the chosen language. Remembered across videos
     * (the official app remembers the caption setting too); off by
     * default, and off again when a video offers no such language. */
    var subtitlesEnabled: Boolean = false
        private set
    var subtitleLanguage: String? = null
        private set

    /** Player volume 0–1 (the screen's volume slider); 1 = full. Applied
     * to the player whenever a video starts or rebuilds. */
    var playerVolume: Float = 1f
        private set

    /** The screen shows this when a stall recovery gives up (or a source
     * error is not recoverable): "Video stopped — tap play to retry". */
    var onErrorMessage: ((String) -> Unit)? = null

    var currentVideo: YtVideo? = null
        private set

    /**
     * The list the current video came from (search results / Trending), so the
     * dashboard's media controls can step Next/Prev through YouTube the same way
     * they step through the phone's queue and the radio stations. Set by the
     * screen whenever it renders a list; empty until the first list loads.
     */
    var currentList: List<YtVideo> = emptyList()

    /** Details of the current video (description, counts, related); null until loaded. */
    var currentDetails: YtDetails? = null
        private set

    /**
     * Build 74 — endless Up Next: whether a load-more is in flight, and
     * whether the chain has dried up (the last seed's related added
     * nothing new — no point asking again until a new video plays).
     * Reset when a new video starts (see playVideoInternal).
     */
    private var loadingMoreUpNext = false
    private var upNextExhausted = false

    /** Build 74 — the last load-more failure, for the screen to show once
     * (the screen clears it after showing). Null when there is none. */
    var upNextLoadError: String? = null

    /** Top-level comments of the current video; empty until loaded. */
    var currentComments: List<YtComment> = emptyList()
        private set

    /** What the player was built from, so the quality control knows whether the
     * video is DASH (several tracks to choose between) or a single progressive
     * track (nothing to choose). Null until the first video plays. */
    private var currentSources: PlaybackSources? = null

    /** Playback speed, 0.25–2x; applied to the player whenever a video starts. */
    var playbackSpeed: Float = 1f
        private set

    /**
     * Build 69 — autoplay: when a video ends, the next one in the queue
     * starts itself. On by default (like the official app); the toggle
     * lives on the watch screen and persists in the library. Read from
     * the library when the player is first built.
     */
    var autoplayEnabled: Boolean = true
        private set

    fun setAutoplayEnabled(enabled: Boolean) {
        autoplayEnabled = enabled
        YouTubeLibrary.setAutoplayEnabled(enabled)
    }

    /** Build 69 — the sleep timer's end, in uptime ms; -1 when it is off. */
    var sleepTimerEndsAtMs: Long = -1L
        private set

    /** Whole minutes left on the sleep timer (0 when off), for the button label. */
    val sleepTimerRemainingMin: Int
        get() {
            val ends = sleepTimerEndsAtMs
            if (ends < 0) return 0
            val left = ends - SystemClock.uptimeMillis()
            if (left <= 0) return 0
            return ((left + 59_999L) / 60_000L).toInt()
        }

    /** Fired on the main thread when the sleep timer pauses the video. */
    var onSleepTimerFired: (() -> Unit)? = null

    /** The sleep timer's own callback: pause at expiry, never resume. */
    private val sleepTimerRunnable = Runnable {
        sleepTimerEndsAtMs = -1L
        pause()
        onSleepTimerFired?.invoke()
    }

    /**
     * Build 69 — set the sleep timer: [minutes] 0 (or less) turns it off,
     * otherwise the video pauses when the time runs out. The countdown
     * keeps running across videos (like the official app); it is cleared
     * when the player is released.
     */
    fun setSleepTimer(minutes: Int) {
        mainHandler.removeCallbacks(sleepTimerRunnable)
        if (minutes <= 0) {
            sleepTimerEndsAtMs = -1L
        } else {
            sleepTimerEndsAtMs = SystemClock.uptimeMillis() + minutes * 60_000L
            mainHandler.postDelayed(sleepTimerRunnable, minutes * 60_000L)
        }
        onStateChanged?.invoke()
    }

    /**
     * Quality cap in vertical pixels, 0 = Auto (the 720p thermal cap). Only
     * meaningful for DASH videos — a progressive stream is a single track, so
     * capping it below its own resolution would leave it with no video at all.
     */
    var qualityCap: Int = 0
        private set

    /** The video's own resolution (vertical pixels) for the quality button; 0 before any video. */
    val videoResolution: Int get() = currentSources?.videoResolution ?: 0
    /**
     * The quality options this video REALLY offers (build 64): Auto plus
     * every height the extractor returned at or below the 720p thermal
     * cap, from the retained stream lists. The old code derived the list
     * from the single picked stream, so it could offer a quality the
     * player could never switch to.
     */
    fun availableQualities(): List<Int> {
        if (lastVideoStreams.isNotEmpty()) return qualityChoices(lastVideoStreams)
        val src = currentSources ?: return emptyList()
        if (src.videoDashManifest == null) return emptyList()
        val res = src.videoResolution
        if (res <= 0) return emptyList()
        return listOf(0) + listOf(720, 480, 360).filter { it <= res }
    }

    fun qualityLabel(): String = if (qualityCap <= 0) "Auto" else "${qualityCap}p"

    /** Set the playback speed (0.25–2x); applies at once and to the next video. */
    fun setPlaybackSpeed(speed: Float) {
        playbackSpeed = speed.coerceIn(0.25f, 2f)
        player?.setPlaybackParameters(PlaybackParameters(playbackSpeed))
        onStateChanged?.invoke()
    }

    /**
     * Set the quality cap (0 = Auto); a REAL switch (build 64): when a
     * video is loaded the sources are re-picked from the retained stream
     * lists at the new cap and the player rebuilds at the current
     * position — the old code only moved a track-selection cap, which on
     * a single-representation DASH manifest (or a progressive stream)
     * changed nothing at all. With nothing loaded the cap just applies
     * to the next video.
     */
    fun setQuality(maxHeight: Int) {
        qualityCap = if (maxHeight <= 0) 0 else maxHeight.coerceIn(240, 720)
        val exo = player
        val ctx = appContext
        if (exo != null && ctx != null && currentVideo != null && lastVideoStreams.isNotEmpty()) {
            rebuildSourceAtPosition(ctx, exo)
        } else if (exo != null) {
            applyDashTrackCap(exo, currentSources)
        }
        onStateChanged?.invoke()
    }

    /** Player volume 0–1; applies at once and to the next video. */
    fun setVolume(volume: Float) {
        playerVolume = volume.coerceIn(0f, 1f)
        player?.volume = playerVolume
    }

    /** Subtitles on/off (build 64); applies at once via the track
     * selector — no rebuild, no re-buffer. */
    fun setSubtitlesEnabled(enabled: Boolean) {
        subtitlesEnabled = enabled
        applySubtitleSelection()
        onStateChanged?.invoke()
    }

    /** Pick a subtitle language (BCP-47, e.g. "en"); enabling follows the
     * pick, as in the official app. Null clears the pick (subtitles stay
     * as toggled). */
    fun selectSubtitleLanguage(languageTag: String?) {
        if (languageTag != null) {
            subtitleLanguage = languageTag
            subtitlesEnabled = true
        } else {
            subtitleLanguage = null
        }
        applySubtitleSelection()
        onStateChanged?.invoke()
    }

    /**
     * Apply the subtitle on/off + language to the track selector: the text
     * renderer is disabled when subtitles are off, enabled with the
     * preferred language when on. No-op before any player exists.
     */
    private fun applySubtitleSelection() {
        val exo = player ?: return
        val selector = exo.trackSelector as? DefaultTrackSelector ?: return
        val textIndex = (0 until exo.rendererCount)
            .firstOrNull { exo.getRendererType(it) == C.TRACK_TYPE_TEXT } ?: return
        val params = selector.buildUponParameters()
        if (!subtitlesEnabled) {
            params.setRendererDisabled(textIndex, true)
        } else {
            params.setRendererDisabled(textIndex, false)
            subtitleLanguage?.let { params.setPreferredTextLanguage(it) }
        }
        selector.setParameters(params)
    }

    /** Side-loaded subtitle configs for the video MediaItem, from the
     * tracks the extractor returned (VTT/TTML only — see subtitleChoices). */
    private fun subtitleConfigs(): List<MediaItem.SubtitleConfiguration> =
        availableSubtitles.map { sub ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                .setMimeType(sub.mimeType)
                .setLanguage(sub.languageTag)
                .setLabel(sub.label)
                .build()
        }

    // -- App-background gate (build 64) ------------------------------------
    // YouTube stops when the app leaves the foreground, keeps playing while
    // the dashboard is live, and never auto-resumes on return. The phone
    // preview calls [pauseOnAppBackground]/[onAppForegrounded] from its
    // Activity onStop/onStart; the car dashboard reports its lifetime via
    // [setCarDashboardActive] so backgrounding the phone mid-drive does
    // not stop the car screen's audio ("still in dashboard").

    /** The car dashboard (virtual display) is live right now. */
    fun setCarDashboardActive(active: Boolean) = backgroundGate.setCarDashboardActive(active)

    /** The app left the foreground: pause a playing video (never resume). */
    fun pauseOnAppBackground() {
        if (backgroundGate.onBackgrounded(isPlaying)) pause()
    }

    /** The app returned to the foreground: clear the background state.
     * Deliberately resumes NOTHING — the video stays paused where it
     * stopped until she presses play. */
    fun onAppForegrounded() = backgroundGate.onForegrounded()

    /**
     * The phone's media session STARTED playing (build 67 — the exact
     * edge from [CarInfoListener.onPhonePlaybackStarted], not a poll).
     * The gate decides: a genuine start after the video pauses YouTube;
     * a start inside the grace is deferred to the watchdog tick, never
     * dropped; a stale still-playing state never reaches here at all.
     */
    private fun onPhonePlaybackStarted() {
        val now = SystemClock.uptimeMillis()
        focusGate.notePhonePlaying(true, now)
        if (isPlaying && focusGate.shouldPauseYouTube(now)) pause()
    }

    /** Title / playing / position for the screen's own status line. */
    var onStateChanged: (() -> Unit)? = null

    /**
     * Build 71, issue 1 — the dashboard host's media push. The screen
     * owns [onStateChanged]; this second callback is for the dashboard
     * page's Home pill: CarModeDisplay sets it to push 'media' into the
     * page whenever the YouTube player starts, pauses, buffers or ends,
     * so the pill reflects YouTube promptly instead of waiting for the
     * next 1 s poll — and, critically, instead of only pushing when the
     * PHONE session changes, which is what left the pill showing phone
     * music while a video played. Fires on the same transitions as
     * [onStateChanged]; the page poll is the backstop, never the source.
     */
    var onMediaStateChanged: (() -> Unit)? = null

    val isPlaying: Boolean get() = player?.isPlaying == true

    /**
     * Build 71, issue 1 — whether the player intends to play. ExoPlayer
     * reports isPlaying=false while playback is SUPPRESSED (transient
     * audio-focus loss — the car's Bluetooth route changing, a
     * notification — suppresses without touching playWhenReady), and the
     * pill used to read that as "YouTube is not playing" and hand the
     * pill to the phone session. playWhenReady=true + a loaded video
     * means the video owns the sound even while suppressed.
     */
    val playWhenReady: Boolean get() = player?.playWhenReady == true

    /** Build 71, issue 1 — true once the current video has played to the
     * end (autoplay off). An ended video still reports playWhenReady=true,
     * so without this the pill would claim an ended video over live phone
     * music; the page excludes ended videos from the playWhenReady rule. */
    val isEnded: Boolean get() = player?.playbackState == Player.STATE_ENDED

    /** Build 66: true while the player is waiting for data (loading or
     * stalled). The screen shows "Loading…" for this state — [isPlaying]
     * is false while buffering, and the old status line read that as
     * "Paused", which is what Naomi's build-65 photo shows over a
     * still-loading video (and what made a tap on play pause the
     * loading player instead of starting it). */
    val isBuffering: Boolean get() = player?.playbackState == Player.STATE_BUFFERING
    val positionMs: Long get() = player?.currentPosition ?: 0L
    val durationMs: Long get() = player?.duration?.takeIf { it > 0 } ?: 0L

    /** The video playing now, shaped for the dashboard's media pill / Media screen. */
    val nowPlaying: YtVideo? get() = currentVideo

    /** Seek the current video (seconds); a no-op with no video loaded. */
    fun seekTo(seconds: Int) {
        player?.seekTo(seconds.coerceAtLeast(0) * 1000L)
        onStateChanged?.invoke()
    }

    /**
     * Step to the next / previous video. Two sources, in order: the
     * navigation history first (Prev goes back to the video before this
     * one, Next-after-Prev returns to it), then the list the screen last
     * rendered. The list step is [nextListIndex]/[prevListIndex]: the
     * playing video's related list does NOT contain the video itself, so
     * Next from it plays the list's first item — the old code looked the
     * current video up in the list, got -1, and gave up, which is why
     * Next did nothing even with "Up next" on screen (build 66). False
     * when there is no list, no current video, or nothing in that
     * direction — the bridge reports it honestly instead of pretending.
     */
    fun playNext(context: Context): Boolean {
        val forwardId = navStack.takeForward()
        if (forwardId != null) {
            val video = recentVideos[forwardId] ?: return false
            playVideoFromHistory(context, video)
            return true
        }
        val ids = currentList.map { it.id }
        val idx = nextListIndex(ids, currentVideo?.id)
        if (idx != null) {
            playVideo(context, currentList[idx]) {}
            return true
        }
        // Build 74: end of the list is not a dead end any more — load
        // the next batch and play its first item when it arrives. True
        // means "handled": the pill and the transport button stay
        // enabled while the batch loads.
        if (canLoadMoreUpNext()) {
            loadMoreUpNext(context, autoPlayFirst = true, onResult = {}, onError = {})
            return true
        }
        return false
    }

    fun playPrev(context: Context): Boolean {
        val backId = navStack.takeBack()
        if (backId != null) {
            val video = recentVideos[backId] ?: return false
            playVideoFromHistory(context, video)
            return true
        }
        val ids = currentList.map { it.id }
        val idx = prevListIndex(ids, currentVideo?.id) ?: return false
        playVideo(context, currentList[idx]) {}
        return true
    }

    /**
     * Play a video reached by a history step: the stack already moved in
     * [YouTubeNavStack.takeBack]/[takeForward], so this must NOT push
     * again (the public [playVideo] below does — a second push would put
     * the current video back twice and clear the forward trail).
     */
    private fun playVideoFromHistory(context: Context, video: YtVideo) {
        playVideoInternal(context, video, {}, updateHistory = false)
    }

    /** Next/Prev are possible (history or list): the screen enables its
     * transport buttons from these, not from its own index math — the old
     * math disabled Next whenever the current video was not in the list,
     * which is the normal case for a related list. Build 74: Next is
     * also possible at the end of a list that can still load more. */
    fun hasNext(): Boolean =
        navStack.canGoForward || nextListIndex(currentList.map { it.id }, currentVideo?.id) != null ||
            canLoadMoreUpNext()

    fun hasPrev(): Boolean =
        navStack.canGoBack || prevListIndex(currentList.map { it.id }, currentVideo?.id) != null

    /** Tests / previews may substitute a fake source; the app always uses the extractor. */
    fun setDataSource(source: YouTubeDataSource) {
        dataSource = source
    }

    fun attachView(view: PlayerView) {
        view.player = ensurePlayer(view.context.applicationContext)
    }

    fun detachView(view: PlayerView) {
        if (view.player === player) view.player = null
    }

    fun search(query: String, onResult: (List<YtVideo>) -> Unit, onError: (String) -> Unit) {
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { dataSource.search(query) } }
                .onSuccess { onResult(it) }
                .onFailure { onError(it.message ?: it.javaClass.simpleName) }
        }
    }

    fun loadTrending(onResult: (List<YtVideo>) -> Unit, onError: (String) -> Unit) {
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    runCatching { dataSource.trending() }
                        .getOrElse { dataSource.search("music") }
                }
            }
                .onSuccess { onResult(it) }
                .onFailure { onError(it.message ?: it.javaClass.simpleName) }
        }
    }

    /** Description, counts and related videos for [video]; cached on the session. */
    fun loadDetails(video: YtVideo, onResult: (YtDetails) -> Unit, onError: (String) -> Unit) {
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { dataSource.details(video.id) } }
                .onSuccess { currentDetails = it; onResult(it) }
                .onFailure { onError(it.message ?: it.javaClass.simpleName) }
        }
    }

    /** Top-level comments for [video]; cached on the session. A video with
     * comments turned off fails here — the screen says so instead of showing
     * an empty list as if there were none. */
    fun loadComments(video: YtVideo, onResult: (List<YtComment>) -> Unit, onError: (String) -> Unit) {
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { dataSource.comments(video.id) } }
                .onSuccess { currentComments = it; onResult(it) }
                .onFailure { onError(it.message ?: it.javaClass.simpleName) }
        }
    }

    /** A channel's header and videos, from its channel URL. */
    fun loadChannel(channelUrl: String, onResult: (YtChannel) -> Unit, onError: (String) -> Unit) {
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { dataSource.channel(channelUrl) } }
                .onSuccess { onResult(it) }
                .onFailure { onError(it.message ?: it.javaClass.simpleName) }
        }
    }

    /** Search suggestions for the typed query; a failure just yields no
     * suggestions (the search box still works without them). */
    fun suggest(query: String, onResult: (List<String>) -> Unit) {
        if (query.trim().length < 2) { onResult(emptyList()); return }
        scope.launch {
            val list = runCatching {
                withContext(Dispatchers.IO) { dataSource.suggestions(query.trim()) }
            }.getOrElse { emptyList() }
            onResult(list)
        }
    }

    // Local lists (Watch Later / liked / search history) — on this phone only,
    // no account, no sync. The screen records a search when it runs one.
    fun toggleLiked(video: YtVideo): Boolean = YouTubeLibrary.toggleLiked(video)
    fun isLiked(id: String): Boolean = YouTubeLibrary.isLiked(id)
    fun toggleWatchLater(video: YtVideo): Boolean = YouTubeLibrary.toggleWatchLater(video)
    fun isWatchLater(id: String): Boolean = YouTubeLibrary.isWatchLater(id)
    fun likedVideos(): List<YtVideo> = YouTubeLibrary.likedVideos()
    fun watchLaterVideos(): List<YtVideo> = YouTubeLibrary.watchLaterVideos()
    fun searchHistory(): List<String> = YouTubeLibrary.searchHistory()
    fun clearSearchHistory() = YouTubeLibrary.clearHistory()
    fun recordSearch(query: String) = YouTubeLibrary.addSearch(query)

    // Local subscriptions (build 69): channels subscribed to HERE, on this
    // phone only — a local bookmark, never a YouTube subscription.
    fun toggleSubscribed(channel: YtChannelRef): Boolean = YouTubeLibrary.toggleSubscribed(channel)
    fun isSubscribed(url: String): Boolean = YouTubeLibrary.isSubscribed(url)
    fun subscribedChannels(): List<YtChannelRef> = YouTubeLibrary.subscribedChannels()

    /**
     * Build 69 — move one video inside the Up Next queue (the redesign's
     * reorderable queue): the item at [from] moves to [to]; Next follows
     * the new order because it steps [currentList]. Returns the new list
     * (unchanged when the move is out of range or a no-op).
     */
    fun moveInCurrentList(from: Int, to: Int): List<YtVideo> {
        currentList = moveInList(currentList, from, to)
        return currentList
    }

    /**
     * Build 69 — the Shorts feed: Trending filtered to YouTube's own
     * short-form flag ([YtVideo.isShort]). When Trending carries too few
     * shorts, a "shorts" search tops the list up — still only real
     * shorts, never a duration guess. A failure yields no list (the tab
     * says so) rather than a faked one.
     */
    fun loadShorts(onResult: (List<YtVideo>) -> Unit, onError: (String) -> Unit) {
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val trending = runCatching { dataSource.trending() }.getOrElse { emptyList() }
                    val shorts = trending.filter { it.isShort }.toMutableList()
                    if (shorts.size < 3) {
                        val found = runCatching { dataSource.search("shorts") }
                            .getOrElse { emptyList() }
                            .filter { it.isShort && shorts.none { s -> s.id == it.id } }
                        shorts += found
                    }
                    shorts.take(12)
                }
            }
            result.onSuccess { onResult(it) }
                .onFailure { onError(it.message ?: it.javaClass.simpleName) }
        }
    }

    // Watch history (build 65): a video counts as watched once it starts
    // playing here — the local-only basis for history-based suggestions.
    fun watchHistory(): List<YtVideo> = YouTubeLibrary.watchHistory()
    fun clearWatchHistory() = YouTubeLibrary.clearWatchHistory()

    /**
     * The playing video's related list, re-ranked with the local watch
     * history ([rankRelated]): same-channel / same-topic videos the driver
     * has watched before float up, already-watched videos sink to the
     * end, and [RankedRelated.becauseVideo] names the watched video the
     * top section leans on (null when the history matches nothing).
     */
    fun rankedRelated(video: YtVideo, details: YtDetails): RankedRelated =
        rankRelated(video, details.related, YouTubeLibrary.watchHistory())

    /**
     * Build 74 — endless Up Next. The seed is the last video of the
     * current list: its related list, re-ranked with the local watch
     * history, minus anything already in the list, is appended to
     * [currentList]. A batch that adds nothing new marks the chain
     * exhausted (no more asking until a new video plays). [autoPlayFirst]
     * plays the batch's first item when it arrives — the pill / screen
     * Next-at-end-of-list path. Callbacks run on the Main dispatcher
     * (this session's scope), so the screen can re-render from them.
     */
    fun canLoadMoreUpNext(): Boolean =
        !upNextExhausted && !loadingMoreUpNext && currentList.isNotEmpty()

    /** Seeds whose details() already failed in this chain (build 76):
     * never re-ask a dead seed on every scroll. Cleared with the chain. */
    private val deadUpNextSeeds = mutableSetOf<String>()

    fun loadMoreUpNext(
        context: Context,
        autoPlayFirst: Boolean,
        onResult: (List<YtVideo>) -> Unit,
        onError: (String) -> Unit,
    ) {
        if (currentList.isEmpty() || loadingMoreUpNext || upNextExhausted) {
            onError(if (currentList.isEmpty()) "No list to extend" else "No more videos")
            return
        }
        loadingMoreUpNext = true
        scope.launch {
            // Build 76: walk back from the end of the list for a seed
            // whose details() succeeds. Before, the seed was always the
            // last item — when that was a made-for-kids video, details()
            // threw UNPLAYABLE, the error was swallowed at the scroll
            // handler, and suggestions never loaded more. Up to five
            // seeds per attempt; failures are remembered for the chain.
            val seeds = currentList.asReversed()
                .filter { it.id !in deadUpNextSeeds }
                .distinctBy { it.id }
                .take(5)
            var lastError: Throwable? = null
            var loaded: Pair<YtVideo, YtDetails>? = null
            for (seed in seeds) {
                val result = runCatching { withContext(Dispatchers.IO) { dataSource.details(seed.id) } }
                val details = result.getOrNull()
                if (details != null) { loaded = seed to details; break }
                deadUpNextSeeds += seed.id
                lastError = result.exceptionOrNull()
            }
            loadingMoreUpNext = false
            val (seed, details) = loaded ?: run {
                upNextLoadError = lastError?.message ?: "No more videos"
                onStateChanged?.invoke()
                onError(upNextLoadError!!)
                return@launch
            }
            val fresh = appendFresh(currentList, rankedRelated(seed, details).videos)
            if (fresh.isEmpty()) {
                upNextExhausted = true
                onResult(emptyList())
            } else {
                currentList = currentList + fresh
                if (autoPlayFirst) playVideo(context, fresh.first()) {}
                onResult(fresh)
            }
            onStateChanged?.invoke()
        }
    }

    fun playVideo(context: Context, video: YtVideo, onError: (String) -> Unit) {
        playVideoInternal(context, video, onError, updateHistory = true)
    }

    private fun playVideoInternal(
        context: Context,
        video: YtVideo,
        onError: (String) -> Unit,
        updateHistory: Boolean,
    ) {
        val exo = ensurePlayer(context.applicationContext)
        // Build 74: a new video starts a fresh Up Next chain — the old
        // list's exhaustion does not carry over.
        upNextExhausted = false
        upNextLoadError = null
        deadUpNextSeeds.clear()
        // One source at a time (the same audio-focus rule as radio): a YouTube
        // video starting pauses the phone's own media, and the dashboard page
        // stops its radio stream when YouTube becomes the current source.
        CarInfoListener.pause()
        // Build 67: a brand-new video pushes the current one onto the
        // back stack (Prev goes back to it); a history step already moved
        // the stack, so it must not push again. The video is remembered
        // by id either way, so a later history step can play it even
        // after it left the rendered list.
        if (updateHistory) navStack.playNew(video.id)
        recentVideos[video.id] = video
        while (recentVideos.size > 100) recentVideos.remove(recentVideos.keys.first())
        currentDetails = null
        currentComments = emptyList()
        stallPolicy.onNewVideo()
        recovering = false
        scope.launch {
            val streamSet = runCatching {
                withContext(Dispatchers.IO) {
                    dataSource.streams(video.id)
                }
            }.onFailure {
                // Extractor failures used to be swallowed into the generic message;
                // surface YouTube's own reason instead (bot-gate, private, geo-block…).
                onError(friendlyStreamError(it))
                return@launch
            }.getOrNull() ?: return@launch
            val (videoStreams, audioStreams, subtitles) = streamSet
            lastVideoStreams = videoStreams
            lastAudioStreams = audioStreams
            availableSubtitles = subtitles
            val sources = pickPlaybackSources(videoStreams, audioStreams, effectiveMaxHeight())
            if (sources == null) {
                onError("No playable stream for this video")
                return@launch
            }
            currentSources = sources
            applyDashTrackCap(exo, sources)
            currentVideo = video
            // Build 67: the video (re)asserted playback — the focus gate's
            // clock starts here, with the phone's live state as the
            // already-playing snapshot (a phone that was playing before
            // this video is stale state, never a takeover).
            focusGate.noteYouTubeStarted(
                SystemClock.uptimeMillis(),
                CarInfoListener.info.value.mediaPlaying,
            )
            // Build 65: a video counts as watched once it starts playing —
            // the local watch history that ranks "Up next" like the official
            // app's history-based suggestions (on this phone only).
            YouTubeLibrary.recordWatched(video)
            exo.setMediaSource(buildSource(context.applicationContext, sources))
            exo.prepare()
            exo.setPlaybackParameters(PlaybackParameters(playbackSpeed))
            exo.volume = playerVolume
            // A video that finished loading while the app was backgrounded
            // prepares paused — it must not surprise her with sound when she
            // reopens the app (background gate).
            exo.playWhenReady = backgroundGate.mayAutoPlay()
            applySubtitleSelection()
            onStateChanged?.invoke()
        }
    }

    /** The effective video cap: the driver's pick, else the 720p thermal cap. */
    private fun effectiveMaxHeight(): Int = if (qualityCap > 0) qualityCap else 720

    /**
     * Rebuild the current video's source at the current position, keeping
     * the play/pause intent (build 64: shared by the quality switch and
     * the stall recovery). Re-picks from the retained stream lists at the
     * current cap — no re-extraction, so a quality tap is fast. A no-op
     * when the re-pick is the source already playing.
     */
    private fun rebuildSourceAtPosition(context: Context, exo: ExoPlayer) {
        val sources = pickPlaybackSources(lastVideoStreams, lastAudioStreams, effectiveMaxHeight())
            ?: return
        if (sources == currentSources) {
            applyDashTrackCap(exo, sources)
            return
        }
        val pos = exo.currentPosition
        val wasPlaying = exo.playWhenReady
        currentSources = sources
        applyDashTrackCap(exo, sources)
        exo.setMediaSource(buildSource(context.applicationContext, sources))
        exo.seekTo(pos)
        exo.prepare()
        exo.setPlaybackParameters(PlaybackParameters(playbackSpeed))
        exo.volume = playerVolume
        exo.playWhenReady = wasPlaying && backgroundGate.mayAutoPlay()
        applySubtitleSelection()
    }

    /**
     * Stall recovery (build 64): the player stopped making progress (or
     * reported an IO/source error). Re-resolve the streams fresh — the old
     * URLs may be the throttled/expired ones — and resume AT THE CURRENT
     * POSITION, never from the beginning. Bounded by the policy (3 tries
     * per video); on giving up the screen is told to say so.
     */
    private fun recoverFromStall() {
        val video = currentVideo ?: return
        val exo = player ?: return
        val ctx = appContext ?: return
        if (recovering) return
        val resumeAt = stallPolicy.beginRecovery(exo.currentPosition)
        val wasPlaying = exo.playWhenReady
        recovering = true
        scope.launch {
            val fresh = runCatching {
                withContext(Dispatchers.IO) { dataSource.streams(video.id) }
            }.getOrNull()
            if (fresh == null) {
                recovering = false
                if (stallPolicy.givenUp) {
                    onErrorMessage?.invoke("Video stopped — check the connection and tap play to retry")
                }
                return@launch
            }
            val (videoStreams, audioStreams, subtitles) = fresh
            lastVideoStreams = videoStreams
            lastAudioStreams = audioStreams
            availableSubtitles = subtitles
            val sources = pickPlaybackSources(videoStreams, audioStreams, effectiveMaxHeight())
            if (sources == null) {
                recovering = false
                onErrorMessage?.invoke("Video stopped — no playable stream for this video")
                return@launch
            }
            currentSources = sources
            applyDashTrackCap(exo, sources)
            exo.setMediaSource(buildSource(ctx, sources))
            exo.seekTo(resumeAt)
            exo.prepare()
            exo.setPlaybackParameters(PlaybackParameters(playbackSpeed))
            exo.volume = playerVolume
            exo.playWhenReady = wasPlaying && backgroundGate.mayAutoPlay()
            applySubtitleSelection()
            recovering = false
            onStateChanged?.invoke()
        }
    }

    /** The buffering watchdog: once a second, check whether the player is
     * stuck in BUFFERING without advancing; a stuck player recovers at
     * its position (never from 0). Healthy advancing playback resets the
     * recovery budget, so one bad patch of network cannot spend it all. */
    private val stallWatchdog = object : Runnable {
        override fun run() {
            val exo = player ?: return
            val now = SystemClock.uptimeMillis()
            // Audio-focus gate (build 67), re-evaluated on this tick: a
            // phone start inside the grace is deferred, not dropped — the
            // page's one-shot edge used to swallow exactly that case.
            focusGate.noteYouTubePlaying(exo.isPlaying, now)
            focusGate.notePhonePlaying(CarInfoListener.info.value.mediaPlaying, now)
            if (exo.isPlaying && focusGate.shouldPauseYouTube(now)) {
                pause()
            } else if (exo.isPlaying && focusGate.shouldRetryPhonePause(now)) {
                CarInfoListener.pause()
                focusGate.notePhonePauseRetried(now)
            }
            val buffering = exo.playbackState == Player.STATE_BUFFERING && exo.playWhenReady
            if (buffering && !recovering) {
                if (stallPolicy.notePosition(exo.currentPosition, now, true)) {
                    recoverFromStall()
                }
            } else {
                stallPolicy.notePosition(exo.currentPosition, now, false)
                if (exo.isPlaying) stallPolicy.noteHealthyPlayback()
            }
            mainHandler.postDelayed(this, 1_000L)
        }
    }

    fun play() {
        val exo = player
        if (exo != null && exo.playbackState == Player.STATE_ENDED) {
            // Build 69 (audit): play() on an ENDED player did nothing —
            // ExoPlayer stays ENDED until a seek — so after a video ended
            // (autoplay off) the play button looked dead. Restart from 0.
            exo.seekTo(0)
        }
        exo?.play()
        // Build 67: resuming takes focus back — the gate's clock restarts
        // here, with the phone's live state as the snapshot, so a phone
        // that was already playing when she pressed play is stale state,
        // not a takeover. The pause itself lands when playback actually
        // starts (the listener below), once per start.
        focusGate.noteYouTubeStarted(
            SystemClock.uptimeMillis(),
            CarInfoListener.info.value.mediaPlaying,
        )
        onStateChanged?.invoke()
        onMediaStateChanged?.invoke()
    }

    fun pause() {
        player?.pause()
        onStateChanged?.invoke()
        onMediaStateChanged?.invoke()
    }

    fun release() {
        mainHandler.removeCallbacks(stallWatchdog)
        mainHandler.removeCallbacks(sleepTimerRunnable)
        sleepTimerEndsAtMs = -1L
        player?.release()
        player = null
        currentVideo = null
        currentSources = null
        currentDetails = null
        currentComments = emptyList()
        lastVideoStreams = emptyList()
        lastAudioStreams = emptyList()
        availableSubtitles = emptyList()
        stallPolicy.onNewVideo()
        backgroundGate.onReleased()
        // Build 67: forget the focus gate, the history, and the phone-start
        // callback, so a later dashboard does not inherit a stale owner.
        focusGate.onReleased()
        navStack.clear()
        recentVideos.clear()
        phoneStartedListener?.let { CarInfoListener.removePhonePlaybackStartedListener(it) }
        phoneStartedListener = null
        recovering = false
    }

    /** The phone-start listener, kept so release() can remove the exact
     * instance it registered (build 72: the listener list holds both
     * YouTube's and the local player's callbacks). */
    private var phoneStartedListener: (() -> Unit)? = null

    private fun ensurePlayer(context: Context): ExoPlayer {
        YouTubeLibrary.init(context.applicationContext)
        autoplayEnabled = YouTubeLibrary.autoplayEnabled()
        appContext = context.applicationContext
        // Build 67: the phone session's start edge pauses YouTube (the
        // gate decides whether it is a genuine takeover). Registered once
        // per player; cleared in release().
        if (phoneStartedListener == null) {
            val listener: () -> Unit = { onPhonePlaybackStarted() }
            phoneStartedListener = listener
            CarInfoListener.addPhonePlaybackStartedListener(listener)
        }
        return player ?: ExoPlayer.Builder(context)
            .setAudioAttributes(AudioAttributes.DEFAULT, /* handleAudioFocus= */ true)
            .build()
            .also { exo ->
                exo.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(playing: Boolean) {
                        // Build 67: ANY start of YouTube playback pauses the
                        // phone — the controller's play button, the pill,
                        // the screen's play button all land here, not just
                        // playVideo()'s upfront pause. A phone that ignores
                        // the pause is re-asked by the watchdog's retry.
                        if (playing) CarInfoListener.pause()
                        onStateChanged?.invoke()
                        // Build 71: the dashboard pill hears it too.
                        onMediaStateChanged?.invoke()
                    }

                    override fun onPlaybackStateChanged(state: Int) {
                        // Build 69 — autoplay: a video that ends naturally
                        // starts the next one in the queue when autoplay is
                        // on (the toggle lives on the watch screen, on by
                        // default). With autoplay off the video just ends —
                        // the focus gate forgets the finished video, and
                        // play() restarts it from 0 (see above).
                        if (state == Player.STATE_ENDED) {
                            focusGate.noteYouTubeEnded()
                            val ctx = appContext
                            if (autoplayEnabled && ctx != null && hasNext()) {
                                playNext(ctx)
                            }
                        }
                        onStateChanged?.invoke()
                        // Build 71: buffering / ended also move the pill.
                        onMediaStateChanged?.invoke()
                    }

                    /**
                     * A source/IO error (a 403 segment, a dead stream URL)
                     * recovers at the current position (build 64) instead of
                     * leaving the player dead until a manual seek. Other
                     * errors (a malformed source, a decoder failure) are
                     * reported to the screen instead of retried.
                     */
                    override fun onPlayerError(error: PlaybackException) {
                        val ioError = error.errorCode ==
                            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ||
                            error.errorCode ==
                            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                            error.errorCode ==
                            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
                            error.errorCode ==
                            PlaybackException.ERROR_CODE_IO_UNSPECIFIED
                        if (stallPolicy.onError(ioError) && !recovering) {
                            recoverFromStall()
                        } else if (!ioError || stallPolicy.givenUp) {
                            onErrorMessage?.invoke(
                                "Video stopped (${error.message ?: "playback error"}) — tap play to retry",
                            )
                        }
                        onStateChanged?.invoke()
                    }
                })
                exo.volume = playerVolume
                player = exo
                mainHandler.postDelayed(stallWatchdog, 1_000L)
            }
    }

    /**
     * Cap DASH track selection (thermal cap — the encoder is already the heat
     * bottleneck — plus the driver's own quality pick). Only applied when the
     * VIDEO itself is DASH and was picked at or below 720p: a generated OTF
     * manifest carries a single representation, already picked at or below the
     * cap, so the cap is belt-and-braces there — but capping a single-track
     * progressive source above the cap would leave it with no video track at
     * all, so anything else clears the constraint. [sources] is null before
     * the first video (a quality tap with nothing loaded is a no-op).
     */
    private fun applyDashTrackCap(exo: ExoPlayer, sources: PlaybackSources?) {
        val selector = exo.trackSelector as? DefaultTrackSelector ?: return
        val params = selector.buildUponParameters()
        val cap = if (qualityCap > 0) minOf(qualityCap, 720) else 720
        if (sources?.videoDashManifest != null && sources.videoResolution in 1..720) {
            params.setMaxVideoSize(cap * 16 / 9, cap)
        } else {
            params.clearVideoSizeConstraints()
        }
        selector.setParameters(params)
    }

    private fun buildSource(context: Context, sources: PlaybackSources): MediaSource {
        val httpFactory = DefaultHttpDataSource.Factory().setUserAgent(USER_AGENT)
        val dataFactory = DefaultDataSource.Factory(context, httpFactory)
        val progressiveFactory = ProgressiveMediaSource.Factory(dataFactory)
        // Side-loaded subtitles (build 64) ride the VIDEO item, whichever
        // side the video comes from — DASH and progressive both honour the
        // subtitle configurations, and the track selector (not a rebuild)
        // turns them on/off and picks the language.
        val subs = subtitleConfigs()
        val videoSource: MediaSource = sources.videoDashManifest?.let { manifestXml ->
            dashSource(httpFactory, manifestXml, subs)
        } ?: progressiveFactory.createMediaSource(
            MediaItem.Builder()
                .setUri(sources.videoUrl)
                .setMimeType(sources.videoMimeType.ifBlank { null })
                .setSubtitleConfigurations(subs)
                .build(),
        )
        val audioDash = sources.audioDashManifest
        val audioUrl = sources.audioUrl
        if (audioDash == null && audioUrl == null) return videoSource
        // MergingMediaSource can mix a DASH video with a progressive audio track
        // and vice versa — the two sides are independent MediaSources.
        val audioSource: MediaSource = if (audioDash != null) {
            dashSource(httpFactory, audioDash)
        } else {
            progressiveFactory.createMediaSource(
                MediaItem.Builder()
                    .setUri(audioUrl!!)
                    .setMimeType(sources.audioMimeType?.ifBlank { null })
                    .build(),
            )
        }
        return MergingMediaSource(videoSource, audioSource)
    }

    /**
     * A DashMediaSource from manifest XML bytes. The manifest is served from memory
     * (ByteArrayDataSource); media segments are fetched over HTTP. The generated
     * OTF manifests embed absolute segment URLs, so the synthetic manifest URI
     * they are loaded under is never used to resolve a segment.
     */
    private fun dashSource(
        httpFactory: DefaultHttpDataSource.Factory,
        manifestXml: String,
        subtitleConfigs: List<MediaItem.SubtitleConfiguration> = emptyList(),
    ): DashMediaSource {
        val manifestBytes = manifestXml.toByteArray(Charsets.UTF_8)
        val manifestFactory = DataSource.Factory { ByteArrayDataSource(manifestBytes) }
        val chunkFactory = DefaultDashChunkSource.Factory(httpFactory)
        val factory = DashMediaSource.Factory(chunkFactory, manifestFactory)
        return factory.createMediaSource(
            MediaItem.Builder()
                .setUri(DASH_MANIFEST_URI)
                .setMimeType(MimeTypes.APPLICATION_MPD)
                .setSubtitleConfigurations(subtitleConfigs)
                .build(),
        )
    }
}
