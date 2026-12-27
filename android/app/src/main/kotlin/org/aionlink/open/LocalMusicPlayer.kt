package org.aionlink.open

import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Base64
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.io.ByteArrayOutputStream

/**
 * Build 72 — the dashboard's OWN music player for audio files on the
 * phone (MP3 / FLAC / … in the Music / Downloads folders), fully
 * offline. The Media screen's Phone tab drives the phone's media
 * session; the Local tab drives this player, and the Home pill shows
 * whichever source owns the sound ("Phone — [track]" vs "Local —
 * [track]").
 *
 * One ExoPlayer, one media item at a time: Next / Prev / repeat /
 * shuffle are explicit in code ([localNextIndex] / [localPrevIndex])
 * instead of hidden in an ExoPlayer playlist, so the page's list and
 * the player's next track can never drift apart. Repeat and shuffle
 * are the player's own (ExoPlayer supports both natively), so unlike
 * the phone session they are always readable — the Media screen's
 * buttons never grey out while Local owns the sound.
 *
 * One source at a time, like everything else: starting a local track
 * pauses the phone session and YouTube ([playTrack]); the phone
 * starting playback pauses local (the [CarInfoListener] edge, the
 * same one YouTube uses); the page stops the radio stream when local
 * starts, and pauses local when a video starts. The player never
 * invents data: the list is exactly what MediaStore returns, a file
 * that fails to play reports its real failure in the state JSON, and
 * album art is the file's own embedded art (else the track-initial
 * tile the page draws — never a borrowed cover).
 *
 * Audio files only: other apps' offline downloads (Spotify / YouTube
 * Music) are locked inside those apps and never appear in MediaStore,
 * so they can never be listed or played here.
 */
object LocalMusicPlayer {
    /** Cap on the library: the list JSON must stay small enough for the bridge. */
    const val MAX_TRACKS = 2000

    private const val PREFS = "aionlink-dashboard"
    private const val KEY_PERMISSION_ASKED = "local_music_permission_asked"
    private const val KEY_LAST_INDEX = "local_music_last_index"
    private const val KEY_LAST_POSITION_MS = "local_music_last_position_ms"

    private var player: ExoPlayer? = null
    private var appContext: Context? = null
    private val backgroundGate = YouTubeBackgroundGate()

    /** The loaded library (empty until [loadTracks] runs with permission). */
    @Volatile var tracks: List<LocalTrack> = emptyList()
        private set

    /** Index into [tracks] of the loaded track, -1 when nothing is loaded. */
    @Volatile var currentIndex: Int = -1
        private set

    /** Last playback failure, "" when the last play worked. Shown by the page. */
    @Volatile var lastError: String = ""
        private set

    /** The dashboard's own repeat / shuffle modes (see DashboardBridgeData). */
    @Volatile var repeatMode: Int = REPEAT_MODE_NONE
        private set
    @Volatile var shuffleMode: Int = SHUFFLE_MODE_NONE
        private set

    /** The shuffle play order (a permutation of the track indices); the
     * library order when shuffle is off. Rebuilt when shuffle turns on. */
    @Volatile var shuffleOrder: List<Int> = emptyList()
        private set

    /** The dashboard host's media push (CarModeDisplay sets it, like
     * YouTubeSession.onMediaStateChanged): the Home pill hears local
     * starts / pauses / ends at once instead of waiting for the 1 s poll. */
    var onMediaStateChanged: (() -> Unit)? = null

    private var phoneStartedListener: (() -> Unit)? = null
    private var artCacheTrackId: Long = -1L
    private var artCacheUri: String = ""

    val isPlaying: Boolean get() = player?.isPlaying == true
    val currentTrack: LocalTrack? get() = tracks.getOrNull(currentIndex)
    val positionMs: Long get() = player?.currentPosition?.coerceAtLeast(0L) ?: 0L
    val durationMs: Long get() {
        val d = player?.duration ?: 0L
        return if (d > 0L) d else (currentTrack?.durationSec ?: 0L) * 1000L
    }

    /** The car dashboard (virtual display) is live right now — the
     * background gate must not pause local music mid-drive. */
    fun setCarDashboardActive(active: Boolean) = backgroundGate.setCarDashboardActive(active)

    /** The app left the foreground: pause local music (never resume).
     * The car dashboard reports its lifetime via
     * [setCarDashboardActive], so backgrounding the phone mid-drive
     * does not stop the car screen's audio — the same rule as YouTube. */
    fun pauseOnAppBackground() {
        if (backgroundGate.onBackgrounded(isPlaying)) pause()
    }

    fun onAppForegrounded() = backgroundGate.onForegrounded()

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, localMusicPermissionName(Build.VERSION.SDK_INT)) ==
            PackageManager.PERMISSION_GRANTED

    /** "granted" / "denied" / "unknown": unknown means the runtime
     * permission has never been asked for — the page then shows the
     * Allow-access card, not the empty list. */
    fun permissionState(context: Context): String = when {
        hasPermission(context) -> "granted"
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_PERMISSION_ASKED, false) -> "denied"
        else -> "unknown"
    }

    /** Record that the permission dialog was shown (called by the bridge
     * when it fires the host's request callback), so a later "unknown"
     * can become an honest "denied". */
    fun markPermissionRequested(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_PERMISSION_ASKED, true).apply()
    }

    /**
     * Load the phone's audio library from MediaStore (IS_MUSIC files,
     * title order). Returns the list — [] when the permission is not
     * granted, so the page shows its honest empty state instead of a
     * fake one. The result is cached in [tracks]; call again to refresh
     * (e.g. after the permission is granted).
     */
    fun loadTracks(context: Context): List<LocalTrack> {
        if (!hasPermission(context)) {
            tracks = emptyList()
            return tracks
        }
        val found = mutableListOf<LocalTrack>()
        try {
            val uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DURATION,
                // Build 73: the file path, so localTrackFromRow can drop
                // recordings and voice chats (WhatsApp voice notes and
                // recorder files are flagged IS_MUSIC=1 by Samsung).
                @Suppress("DEPRECATION") MediaStore.Audio.Media.DATA,
            )
            val selection = "${MediaStore.Audio.Media.IS_MUSIC} = 1"
            val sort = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
            context.contentResolver.query(uri, projection, selection, null, sort)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(MediaStore.Audio.Media._ID)
                val titleIdx = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                val artistIdx = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val albumIdx = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                val albumIdIdx = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
                val durIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                @Suppress("DEPRECATION") val dataIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                while (cursor.moveToNext() && found.size < MAX_TRACKS) {
                    val row = mapOf<String, Any?>(
                        "id" to if (idIdx >= 0) cursor.getLong(idIdx) else null,
                        "title" to if (titleIdx >= 0) cursor.getString(titleIdx) else null,
                        "artist" to if (artistIdx >= 0) cursor.getString(artistIdx) else null,
                        "album" to if (albumIdx >= 0) cursor.getString(albumIdx) else null,
                        "albumId" to if (albumIdIdx >= 0) cursor.getLong(albumIdIdx) else null,
                        "duration" to if (durIdx >= 0) cursor.getLong(durIdx) else null,
                        "path" to if (dataIdx >= 0) cursor.getString(dataIdx) else null,
                    )
                    localTrackFromRow(row)?.let { found += it }
                }
            }
        } catch (_: Exception) {
            // A provider failure reads as an empty library, never a crash.
            tracks = emptyList()
            return tracks
        }
        // A track that vanished since the list loaded must not stay
        // selected: the index is only kept when it still points at the
        // same track.
        val keptIndex = if (currentIndex in found.indices) currentIndex else -1
        if (keptIndex < 0 && currentIndex >= 0) {
            player?.stop()
            currentIndex = -1
        }
        tracks = found
        return tracks
    }

    /**
     * Start the track at [index], from [positionMs] (0 = from the
     * start; the page passes the saved position when resuming). One
     * source at a time: the phone session and YouTube pause first, so
     * local music takes the sound. False when there is no such track.
     */
    fun playTrack(context: Context, index: Int, positionMs: Long = 0L): Boolean {
        if (tracks.isEmpty()) loadTracks(context)
        val list = tracks
        if (index !in list.indices) return false
        val exo = ensurePlayer(context)
        // Audio focus: a local start pauses the phone and YouTube —
        // the same rule as a video start (YouTubeSession's listener).
        CarInfoListener.pause()
        YouTubeSession.pause()
        val track = list[index]
        lastError = ""
        currentIndex = index
        artCacheTrackId = -1L
        artCacheUri = ""
        try {
            exo.setMediaItem(MediaItem.fromUri(Uri.parse(track.uri)))
            exo.prepare()
            if (positionMs > 0L) exo.seekTo(positionMs.coerceAtLeast(0L))
            exo.play()
        } catch (_: Exception) {
            lastError = "This file could not be played"
            onMediaStateChanged?.invoke()
            return false
        }
        saveResume(context, index, positionMs)
        onMediaStateChanged?.invoke()
        return true
    }

    /** Play / pause the loaded track; with nothing loaded, start the
     * first track (or the saved resume track). False when the library
     * is empty. */
    fun playPause(context: Context): Boolean {
        if (tracks.isEmpty()) loadTracks(context)
        val exo = player
        if (exo == null || currentIndex !in tracks.indices) {
            val resume = savedResume(context)
            val start = if (resume.first in tracks.indices) resume.first else 0
            if (tracks.isEmpty()) return false
            return playTrack(context, start, resume.second)
        }
        if (exo.isPlaying) pause() else play()
        return true
    }

    fun play() {
        val exo = player ?: return
        if (exo.playbackState == Player.STATE_ENDED) exo.seekTo(0)
        exo.play()
        onMediaStateChanged?.invoke()
    }

    fun pause() {
        player?.pause()
        onMediaStateChanged?.invoke()
    }

    /** Next track in the current order (shuffle order when shuffle is
     * on). False when the list ends and repeat is off. */
    fun next(context: Context): Boolean {
        val next = localNextIndex(currentIndex, tracks.size, repeatMode, shuffleOrder) ?: return false
        return playTrack(context, next)
    }

    /** Previous track. False when at the first track and repeat is off. */
    fun prev(context: Context): Boolean {
        val prev = localPrevIndex(currentIndex, tracks.size, repeatMode, shuffleOrder) ?: return false
        return playTrack(context, prev)
    }

    fun seekTo(seconds: Int) {
        player?.seekTo(seconds.coerceAtLeast(0) * 1000L)
        onMediaStateChanged?.invoke()
    }

    fun setRepeatMode(mode: Int): Boolean {
        repeatMode = when (mode) {
            REPEAT_MODE_ONE, REPEAT_MODE_ALL -> mode
            else -> REPEAT_MODE_NONE
        }
        return true
    }

    /** Shuffle on/off. Turning it on builds a fresh play order; the
     * current track stays where it is — the order only decides what
     * Next / Prev step to. */
    fun setShuffleMode(on: Boolean): Boolean {
        shuffleMode = if (on) SHUFFLE_MODE_ALL else SHUFFLE_MODE_NONE
        shuffleOrder = if (on && tracks.size > 1) {
            val rest = tracks.indices.filter { it != currentIndex }.shuffled()
            if (currentIndex in tracks.indices) listOf(currentIndex) + rest else rest
        } else {
            emptyList()
        }
        return true
    }

    /** The state JSON the bridge serves ([localNowPlayingJson]). */
    fun stateJson(context: Context): String {
        val track = currentTrack
        val first = localNextIndex(currentIndex, tracks.size, repeatMode, shuffleOrder)
        val second = first?.let { localNextIndex(it, tracks.size, repeatMode, shuffleOrder) }
        return localNowPlayingJson(
            title = track?.title ?: "",
            artist = track?.artist ?: "",
            album = track?.album ?: "",
            isPlaying = isPlaying,
            positionSec = positionMs / 1000L,
            durationSec = durationMs / 1000L,
            hasTrack = track != null,
            index = currentIndex,
            art = artDataUri(context, track),
            repeatMode = repeatMode,
            shuffleMode = shuffleMode,
            upNext = listOfNotNull(first, second),
            permission = permissionState(context),
            error = lastError,
        )
    }

    /** The current track's album art as a small data URI, "" when the
     * file has none (the page then draws the track-initial tile).
     * Cached per track — decoding on every 1 s poll would churn. */
    private fun artDataUri(context: Context, track: LocalTrack?): String {
        if (track == null || track.albumId < 0) return ""
        if (track.id == artCacheTrackId) return artCacheUri
        artCacheTrackId = track.id
        artCacheUri = ""
        try {
            val uri = ContentUris.withAppendedId(
                Uri.parse("content://media/external/audio/albumart"), track.albumId)
            // Build 73: decode sampled, not full-size. The old code decoded
            // the whole embedded cover first and only then scaled it down —
            // a big cover could exhaust memory mid-decode and crash the app
            // (OutOfMemoryError is an Error, not an Exception, so the old
            // catch never caught it). Read the bytes once, sample down to
            // ~1024 px during decode, and catch Throwable so a bad cover
            // reads as "no art", never a crash.
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return ""
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return ""
            var sample = 1
            while (bounds.outWidth / sample > 1024 || bounds.outHeight / sample > 1024) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return ""
            val scale = artScaleToFit(bmp.width, bmp.height, 1024)
            val sized = if (scale < 1f) {
                android.graphics.Bitmap.createScaledBitmap(
                    bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true)
            } else bmp
            val out = ByteArrayOutputStream()
            sized.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, out)
            artCacheUri = "data:image/jpeg;base64," +
                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } catch (_: Throwable) {
            artCacheUri = ""
        }
        return artCacheUri
    }

    /** Last local track + position, for the session save (the page
     * passes them back when resuming). */
    fun savedResume(context: Context): Pair<Int, Long> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_LAST_INDEX, -1) to prefs.getLong(KEY_LAST_POSITION_MS, 0L)
    }

    private fun saveResume(context: Context, index: Int, positionMs: Long) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt(KEY_LAST_INDEX, index)
            .putLong(KEY_LAST_POSITION_MS, positionMs.coerceAtLeast(0L))
            .apply()
    }

    private fun ensurePlayer(context: Context): ExoPlayer {
        appContext = context.applicationContext
        if (phoneStartedListener == null) {
            // The phone starting playback pauses local music — the
            // exact edge YouTube uses (build 67), so a phone start is
            // never left playing over local music until the page's
            // 1 s poll notices it.
            val listener: () -> Unit = { pause() }
            phoneStartedListener = listener
            CarInfoListener.addPhonePlaybackStartedListener(listener)
        }
        return player ?: ExoPlayer.Builder(context)
            .setAudioAttributes(AudioAttributes.DEFAULT, /* handleAudioFocus= */ true)
            .build()
            .also { exo ->
                exo.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(playing: Boolean) {
                        // A local start pauses the phone — the same rule
                        // as a video start (YouTubeSession's listener):
                        // the pill, the Media screen and the local
                        // screen's play button all land here.
                        if (playing) CarInfoListener.pause()
                        onMediaStateChanged?.invoke()
                    }

                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_ENDED) {
                            val ctx = appContext
                            if (ctx != null) {
                                when {
                                    // Repeat one: the same track again.
                                    repeatMode == REPEAT_MODE_ONE -> {
                                        exo.seekTo(0)
                                        exo.play()
                                    }
                                    // Repeat all / off: step on, or stop
                                    // at the end of the list.
                                    else -> {
                                        val next = localNextIndex(
                                            currentIndex, tracks.size, repeatMode, shuffleOrder)
                                        if (next != null) playTrack(ctx, next)
                                    }
                                }
                            }
                        }
                        onMediaStateChanged?.invoke()
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        lastError = "This file could not be played (${error.message ?: "playback error"})"
                        onMediaStateChanged?.invoke()
                    }
                })
                player = exo
            }
    }

    fun release() {
        phoneStartedListener?.let { CarInfoListener.removePhonePlaybackStartedListener(it) }
        phoneStartedListener = null
        player?.release()
        player = null
        currentIndex = -1
        lastError = ""
        onMediaStateChanged = null
    }
}
