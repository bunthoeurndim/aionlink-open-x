package org.aionlink.open

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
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
            }.getOrNull()
            if (sources == null) {
                onError("No playable stream for this video")
                return@launch
            }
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

    private fun buildSource(context: Context, sources: PlaybackSources): androidx.media3.exoplayer.source.MediaSource {
        val httpFactory = DefaultHttpDataSource.Factory().setUserAgent(USER_AGENT)
        val factory = ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context, httpFactory))
        val videoItem = MediaItem.Builder()
            .setUri(sources.videoUrl)
            .setMimeType(sources.videoMimeType.ifBlank { null })
            .build()
        val videoSource = factory.createMediaSource(videoItem)
        val audioUrl = sources.audioUrl ?: return videoSource
        val audioItem = MediaItem.Builder()
            .setUri(audioUrl)
            .setMimeType(sources.audioMimeType?.ifBlank { null })
            .build()
        return MergingMediaSource(videoSource, factory.createMediaSource(audioItem))
    }
}
