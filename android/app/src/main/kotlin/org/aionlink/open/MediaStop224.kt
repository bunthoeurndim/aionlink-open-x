package org.aionlink.open

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent

/** Build 224: owner rule — car disconnect stops ALL media players,
 * nothing keeps playing through the phone speaker. Pause (not
 * transport stop) so position/queue survive for next drive; never
 * KEYCODE_MEDIA_PLAY_PAUSE (toggle could START a paused player).
 * Internal dashboard players + every active MediaSession via the
 * already-granted notification listener (CarInfoListener); fallback
 * KEYCODE_MEDIA_PAUSE dispatch when sessions are unavailable.
 * Second pass at 1.2 s catches focus-regain auto-resume; cancelled
 * by a new session via [cancelPending]. */
object MediaStop224 {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var generation = 0

    fun cancelPending() { generation++ }

    fun pauseAllOnDisconnect(context: Context, reason: String, log: (String) -> Unit) {
        val gen = ++generation
        pausePass(context, reason, log, pass = 1)
        main.postDelayed({
            if (gen == generation) pausePass(context, reason, log, pass = 2)
            else log("media-stop224 second pass skipped: new session started")
        }, 1200)
    }

    private fun pausePass(context: Context, reason: String, log: (String) -> Unit, pass: Int) {
        var paused = 0
        try { if (YouTubeSession.isPlaying) { YouTubeSession.pause(); paused++; log("media-stop224 pass=$pass internal youtube paused") } } catch (e: Exception) { log("media-stop224 youtube error ${e.javaClass.simpleName}") }
        try { if (LocalMusicPlayer.isPlaying) { LocalMusicPlayer.pause(); paused++; log("media-stop224 pass=$pass internal local paused") } } catch (e: Exception) { log("media-stop224 local error ${e.javaClass.simpleName}") }
        var sessionsSeen = -1
        try {
            val mgr = context.getSystemService(MediaSessionManager::class.java)
            val sessions = mgr?.getActiveSessions(ComponentName(context, CarInfoListener::class.java)).orEmpty()
            sessionsSeen = sessions.size
            for (c in sessions) {
                val state = c.playbackState?.state
                if (state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING ||
                    state == PlaybackState.STATE_FAST_FORWARDING || state == PlaybackState.STATE_REWINDING) {
                    try { c.transportControls.pause(); paused++; log("media-stop224 pass=$pass paused pkg=${c.packageName} state=$state") }
                    catch (e: Exception) { log("media-stop224 pause failed pkg=${c.packageName} ${e.javaClass.simpleName}") }
                }
            }
        } catch (e: Exception) { log("media-stop224 sessions unavailable ${e.javaClass.simpleName}: ${e.message}") }
        if (sessionsSeen <= 0) {
            // No session access (listener not granted): pause-key to
            // the system's active session. PAUSE only, never toggle.
            try {
                val audio = context.getSystemService(AudioManager::class.java)
                val now = SystemClock.uptimeMillis()
                audio?.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE, 0))
                audio?.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE, 0))
                log("media-stop224 pass=$pass fallback KEYCODE_MEDIA_PAUSE dispatched sessions=$sessionsSeen")
            } catch (e: Exception) { log("media-stop224 fallback failed ${e.javaClass.simpleName}") }
        }
        log("media-stop224 pass=$pass done reason=$reason paused=$paused sessions=$sessionsSeen")
    }
}
