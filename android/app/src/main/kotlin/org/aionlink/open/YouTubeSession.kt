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

    /** Title / playing / position for the screen's own status line. */
    var onStateChanged: (() -> Unit)? = null

    val isPlaying: Boolean get() = player?.isPlaying == true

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
     * Step to the next / previous video in [currentList] (the list the screen last
     * rendered). False when there is no list, no current video, or nothing in that
     * direction — the bridge reports it honestly instead of pretending to step.
     */
    fun playNext(context: Context): Boolean = stepInList(context, +1)
    fun playPrev(context: Context): Boolean = stepInList(context, -1)

    private fun stepInList(context: Context, dir: Int): Boolean {
        val list = currentList
        val cur = currentVideo ?: return false
        val idx = list.indexOfFirst { it.id == cur.id }
        if (idx < 0 || list.size < 2) return false
        val next = idx + dir
        if (next !in list.indices) return false
        playVideo(context, list[next]) {}
        return true
    }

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

    fun playVideo(context: Context, video: YtVideo, onError: (String) -> Unit) {
        val exo = ensurePlayer(context.applicationContext)
        // One source at a time (the same audio-focus rule as radio): a YouTube
        // video starting pauses the phone's own media, and the dashboard page
        // stops its radio stream when YouTube becomes the current source.
        CarInfoListener.pause()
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
        player?.play()
        onStateChanged?.invoke()
    }

    fun pause() {
        player?.pause()
        onStateChanged?.invoke()
    }

    fun release() {
        mainHandler.removeCallbacks(stallWatchdog)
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
        recovering = false
    }

    private fun ensurePlayer(context: Context): ExoPlayer {
        YouTubeLibrary.init(context.applicationContext)
        appContext = context.applicationContext
        return player ?: ExoPlayer.Builder(context)
            .setAudioAttributes(AudioAttributes.DEFAULT, /* handleAudioFocus= */ true)
            .build()
            .also { exo ->
                exo.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(playing: Boolean) {
                        onStateChanged?.invoke()
                    }

                    override fun onPlaybackStateChanged(state: Int) {
                        onStateChanged?.invoke()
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
