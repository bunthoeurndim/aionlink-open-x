package org.aionlink.open

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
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

    /** Title / playing / position for the screen's own status line. */
    var onStateChanged: (() -> Unit)? = null

    val isPlaying: Boolean get() = player?.isPlaying == true
    val positionMs: Long get() = player?.currentPosition ?: 0L
    val durationMs: Long get() = player?.duration?.takeIf { it > 0 } ?: 0L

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

    fun playVideo(context: Context, video: YtVideo, onError: (String) -> Unit) {
        val exo = ensurePlayer(context.applicationContext)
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
            applyDashTrackCap(exo, sources)
            currentVideo = video
            exo.setMediaSource(buildSource(context.applicationContext, sources))
            exo.prepare()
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
    }

    private fun ensurePlayer(context: Context): ExoPlayer {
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
     * Cap DASH track selection at 1280x720 (thermal cap — the encoder is already
     * the heat bottleneck). Only applied when the VIDEO itself is DASH and was
     * picked at or below 720p: a generated OTF manifest carries a single
     * representation, already picked at or below the cap, so the cap is
     * belt-and-braces there — but capping a single-track progressive source above
     * the cap would leave it with no video track at all, so anything else clears
     * the constraint.
     */
    private fun applyDashTrackCap(exo: ExoPlayer, sources: PlaybackSources) {
        val selector = exo.trackSelector as? DefaultTrackSelector ?: return
        val params = selector.buildUponParameters()
        if (sources.videoDashManifest != null && sources.videoResolution in 1..720) {
            params.setMaxVideoSize(1280, 720)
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
