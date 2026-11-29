package org.aionlink.open

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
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
    private var player: ExoPlayer? = null
    private var dataSource: YouTubeDataSource = ExtractorYouTubeDataSource()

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
    fun availableQualities(): List<Int> {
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

    /** Set the quality cap (0 = Auto); applies at once when the video is DASH. */
    fun setQuality(maxHeight: Int) {
        qualityCap = if (maxHeight <= 0) 0 else maxHeight.coerceIn(240, 720)
        player?.let { applyDashTrackCap(it, currentSources) }
        onStateChanged?.invoke()
    }

    /** Title / playing / position for the screen's own status line. */
    var onStateChanged: (() -> Unit)? = null

    val isPlaying: Boolean get() = player?.isPlaying == true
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

    fun playVideo(context: Context, video: YtVideo, onError: (String) -> Unit) {
        val exo = ensurePlayer(context.applicationContext)
        // One source at a time (the same audio-focus rule as radio): a YouTube
        // video starting pauses the phone's own media, and the dashboard page
        // stops its radio stream when YouTube becomes the current source.
        CarInfoListener.pause()
        currentDetails = null
        currentComments = emptyList()
        scope.launch {
            val sources = runCatching {
                withContext(Dispatchers.IO) {
                    val (videoStreams, audioStreams) = dataSource.streams(video.id)
                    pickPlaybackSources(videoStreams, audioStreams)
                }
            }.onFailure {
                // Extractor failures used to be swallowed into the generic message;
                // surface YouTube's own reason instead (bot-gate, private, geo-block…).
                onError(friendlyStreamError(it))
                return@launch
            }.getOrNull()
            if (sources == null) {
                onError("No playable stream for this video")
                return@launch
            }
            currentSources = sources
            applyDashTrackCap(exo, sources)
            currentVideo = video
            exo.setMediaSource(buildSource(context.applicationContext, sources))
            exo.prepare()
            exo.setPlaybackParameters(PlaybackParameters(playbackSpeed))
            exo.play()
            onStateChanged?.invoke()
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
        player?.release()
        player = null
        currentVideo = null
        currentSources = null
        currentDetails = null
        currentComments = emptyList()
    }

    private fun ensurePlayer(context: Context): ExoPlayer {
        YouTubeLibrary.init(context.applicationContext)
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
                })
                player = exo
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
        val videoSource: MediaSource = sources.videoDashManifest?.let { manifestXml ->
            dashSource(httpFactory, manifestXml)
        } ?: progressiveFactory.createMediaSource(
            MediaItem.Builder()
                .setUri(sources.videoUrl)
                .setMimeType(sources.videoMimeType.ifBlank { null })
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
    ): DashMediaSource {
        val manifestBytes = manifestXml.toByteArray(Charsets.UTF_8)
        val manifestFactory = DataSource.Factory { ByteArrayDataSource(manifestBytes) }
        val chunkFactory = DefaultDashChunkSource.Factory(httpFactory)
        val factory = DashMediaSource.Factory(chunkFactory, manifestFactory)
        return factory.createMediaSource(
            MediaItem.Builder()
                .setUri(DASH_MANIFEST_URI)
                .setMimeType(MimeTypes.APPLICATION_MPD)
                .build(),
        )
    }
}
