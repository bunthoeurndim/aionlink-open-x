package org.aionlink.open

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the car dashboard shows; kept in memory only and never exported. */
data class CarInfo(
    val mediaTitle: String? = null, val mediaArtist: String? = null, val mediaPlaying: Boolean = false,
    val mediaApp: String? = null, val navTitle: String? = null, val navText: String? = null, val navIcon: Bitmap? = null,
    val mediaArt: Bitmap? = null, val mediaDurationMs: Long = 0L, val mediaPositionMs: Long = 0L,
    /** [android.os.SystemClock.elapsedRealtime] when [mediaPositionMs] was read, so the dashboard can advance it. */
    val mediaPositionAtMs: Long = 0L,
    /** Build 68 — the session's repeat/shuffle state ([REPEAT_MODE_*] / [SHUFFLE_MODE_*]) and whether the dashboard can send the command. The framework PlaybackState cannot READ the mode (see DashboardBridgeData), so the mode is the last one the dashboard set — NONE until it sets one — and "supported" means a session is active, not that the app reports the action. The Media page greys the buttons out with no session, and never claims a state it did not set. */
    val mediaRepeatMode: Int = REPEAT_MODE_NONE,
    val mediaShuffleMode: Int = SHUFFLE_MODE_NONE,
    val mediaRepeatSupported: Boolean = false,
    val mediaShuffleSupported: Boolean = false,
    /** Recent non-navigation notifications, newest first (max [MAX_NOTIFICATIONS]). */
    val notifications: List<NotificationItem> = emptyList(),
    /** Bumps whenever [notifications] changes, so the dashboard can push on arrival. */
    val notificationsVersion: Int = 0
)

/**
 * Notification access granted by the owner lets the car dashboard read the active media session (title, artist,
 * play/pause/skip) and the ongoing navigation notification of Maps or Waze. This is the public Android route for a
 * companion display; no screen content is captured. Nothing read here is logged or exported.
 */
class CarInfoListener : NotificationListenerService() {
    companion object {
        private val NAVIGATION = setOf("com.google.android.apps.maps", "com.waze", "com.google.android.apps.mapslite")
        private val mutableInfo = MutableStateFlow(CarInfo())
        val info = mutableInfo.asStateFlow()
        @Volatile private var controller: MediaController? = null
        @Volatile private var instance: CarInfoListener? = null
        val connected get() = instance != null

        /**
         * Called on the main thread when the phone's own media session
         * STARTS playing (a false→true transition of its playback state).
         * Build 67: the audio-focus gate's exact edge — [YouTubeSession]
         * pauses on it, instead of the dashboard page having to notice the
         * start on its once-a-second poll. Build 72: a LIST, not one slot
         * — the local player pauses on the same edge, and one slot could
         * only hold YouTube. Listeners register when their player exists
         * and remove themselves when it is released. Null-safe by
         * construction: a stale state that merely keeps reporting "playing"
         * never fires this, because there is no transition.
         */
        private val phonePlaybackStartedListeners = mutableListOf<() -> Unit>()

        fun addPhonePlaybackStartedListener(listener: () -> Unit) {
            synchronized(phonePlaybackStartedListeners) {
                if (!phonePlaybackStartedListeners.contains(listener)) {
                    phonePlaybackStartedListeners += listener
                }
            }
        }

        fun removePhonePlaybackStartedListener(listener: () -> Unit) {
            synchronized(phonePlaybackStartedListeners) {
                phonePlaybackStartedListeners -= listener
            }
        }

        fun granted(context: Context): Boolean =
            Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
                ?.contains(ComponentName(context, CarInfoListener::class.java).flattenToString()) == true

        // Build 172: refresh session choice before EVERY transport command.
        // Mini-app playback starts on virtual display without always firing
        // sessions-changed, so controller was stale and next went nowhere.
        private fun fresh(): MediaController? { instance?.refreshSessions(); return controller }
        private fun mediaButton(c: MediaController, key: Int) {
            val now = SystemClock.uptimeMillis()
            c.dispatchMediaButtonEvent(android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_DOWN, key, 0))
            c.dispatchMediaButtonEvent(android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_UP, key, 0))
        }
        fun playPause() = fresh()?.let { c ->
            if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
        }
        /** Pause only (never resumes): the dashboard stream player frees audio focus this way. */
        fun pause() {
            // Build 64: refresh the session choice first — the controller
            // is only re-chosen on session-change events, so a stale one
            // would send the pause at the wrong app (or at none) and the
            // phone session would keep reporting "playing", which the
            // dashboard page used to read as "the phone took the session
            // back" and pause YouTube for it.
            instance?.refreshSessions()
            controller?.let { c ->
                if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause()
            }
        }
        fun next(): Boolean { val c = fresh() ?: return false
            val acts = c.playbackState?.actions ?: 0L
            FallbackLog.add("media next pkg=${c.packageName} actions=$acts")
            if (acts and PlaybackState.ACTION_SKIP_TO_NEXT != 0L) c.transportControls.skipToNext()
            else mediaButton(c, android.view.KeyEvent.KEYCODE_MEDIA_NEXT)
            return true }
        fun previous(): Boolean { val c = fresh() ?: return false
            val acts = c.playbackState?.actions ?: 0L
            if (acts and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L) c.transportControls.skipToPrevious()
            else mediaButton(c, android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            return true }
        /** Like: session custom action (like/favorite/thumb) else thumb rating. */
        fun toggleLike(): Boolean { val c = fresh() ?: return false
            val custom = c.playbackState?.customActions?.firstOrNull {
                val a = (it.action + " " + (it.name ?: "")).lowercase()
                "like" in a || "favorite" in a || "favourite" in a || "thumb" in a }
            return try { if (custom != null) c.transportControls.sendCustomAction(custom, null)
                else c.transportControls.setRating(android.media.Rating.newThumbRating(true)); true
            } catch (_: Exception) { false } }

        /**
         * Play the media session queue row at [index] (the dashboard Media page's queue
         * tap, via DashboardBridge.mediaPlayIndex). False when there is no queue, the
         * row is out of range, or the session refuses the jump — the page treats the
         * result as the answer, so a silent no-op is not an option here.
         *
         * The jump follows what the session actually supports ([queueJumpStrategy]):
         * skipToQueueItem when the session advertises it, playFromMediaId when the
         * row carries an id and that is advertised, and — build 63 — a Next/Prev
         * walk ([stepQueueTo]) when it advertises neither (YT Music): step from the
         * current row toward the tapped row, verifying each step against the
         * session's live active row, and stop honestly when the session ignores a
         * skip, the target leaves the queue, or the bounded step count runs out.
         * The old code called skipToQueueItem and returned true unconditionally —
         * that call is fire-and-forget and many media apps leave the base callback
         * a no-op, so the tap silently did nothing while the dashboard reported
         * success.
         *
         * Build 65, why the build-63 walk still failed on YT Music: the walk
         * needed the CURRENT row to step from, and YT Music often reports
         * neither an active queue id nor a media id the queue recognises, so
         * [currentQueueIndex] returned null and the walk gave up before its
         * first step; and its fixed 150 ms settle was shorter than YT Music's
         * async session update, so steps were issued against a stale active
         * row and the bounded walk ran out. Now the page passes the row it
         * rendered as playing ([currentHint]), the walk waits for each step
         * to land before issuing the next, and when the session still will
         * not move, the tap falls back to opening that track in YT Music
         * itself (last resort — the media id is the video id, so the app
         * opens straight onto the track and the dashboard session follows
         * it). A tap that does nothing except a toast is not acceptable.
         */
        fun playQueueIndex(index: Int): Boolean = playQueueIndex(index, -1, null)

        fun playQueueIndex(index: Int, currentHint: Int, context: Context?): Boolean {
            val c = controller ?: return false
            val items = c.queue ?: return false
            if (index !in items.indices) return false
            val actions = c.playbackState?.actions ?: 0L
            val mediaId = items[index].description?.mediaId
            val played = try {
                when (queueJumpStrategy(actions, !mediaId.isNullOrBlank())) {
                    QueueJump.SKIP_TO_QUEUE_ITEM -> {
                        c.transportControls.skipToQueueItem(items[index].queueId)
                        true
                    }
                    QueueJump.PLAY_FROM_MEDIA_ID -> {
                        c.transportControls.playFromMediaId(mediaId, null)
                        true
                    }
                    QueueJump.NO_JUMP -> stepQueueTo(c, index, currentHint)
                }
            } catch (_: Exception) { false }
            if (played) return true
            // Last resort: the session will not move to the row at all. Open
            // that track in YT Music itself (the row's media id is the video
            // id) — the app plays it and the dashboard media session follows
            // the new track, so the tap still plays what she tapped.
            if (context != null && !mediaId.isNullOrBlank() && isYouTubeVideoId(mediaId)) {
                return openTrackInYouTubeMusic(context, mediaId)
            }
            return false
        }

        /** Open a track in the YT Music app, straight onto that video id. */
        private fun openTrackInYouTubeMusic(context: Context, videoId: String): Boolean {
            return try {
                val intent = android.content.Intent(
                    android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse("https://music.youtube.com/watch?v=$videoId"),
                ).apply {
                    setPackage("com.google.android.apps.youtube.music")
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            } catch (_: Exception) { false }
        }

        /**
         * Walk the queue with Next/Prev until the tapped row is current.
         * Build 76: the walk TRACKS ITS OWN POSITION. Before, every
         * iteration re-derived the start row from the session or the
         * page's hint; when the session would not say its row (YT Music
         * often reports neither an active queue id nor a recognisable
         * media id), the start was the stale hint every time, the
         * row-change verification was defeated, and the final check
         * failed even when the phone had reached the target — the first
         * step landed, the walk aborted, and the tap ended in a toast.
         * Now: position starts from the session/hint once; a reported
         * row is adopted as truth; a session that never reports rows is
         * walked blind by counting steps with a settle delay; a session
         * that does report but does not move ends the walk honestly.
         * The target is re-located by queue id every step (a live queue
         * can shift under us). Runs on the bridge thread, so the waits
         * cannot ANR the app. Outcome logged for diagnostics.
         */
        private fun stepQueueTo(c: MediaController, targetIndex: Int, currentHint: Int): Boolean {
            var items = c.queue ?: return false
            if (targetIndex !in items.indices) return false
            val targetQueueId = items[targetIndex].queueId
            var position = resolveQueueStart(currentQueueIndex(c), currentHint) ?: run {
                FallbackLog.add("queue walk: no start row (hint=$currentHint)")
                return false
            }
            val sessionReportsRow = currentQueueIndex(c) != null
            var steps = 0
            while (steps < MAX_QUEUE_STEPS) {
                items = c.queue ?: return false
                val target = items.indexOfFirst { it.queueId == targetQueueId }
                if (target < 0) return false
                if (position == target) {
                    FallbackLog.add("queue walk: reached row $target in $steps steps (reports=$sessionReportsRow)")
                    return true
                }
                val plan = queueStepPlan(c.playbackState?.actions ?: 0L, position, target) ?: return false
                val dir = if (plan.first == QueueStep.NEXT) 1 else -1
                if (dir > 0) c.transportControls.skipToNext() else c.transportControls.skipToPrevious()
                // Wait for the step to land. A reported row is truth; no
                // report from a reporting session means the step failed;
                // a silent session is trusted after a settle delay.
                val before = position
                var landed: Int? = null
                repeat(8) {
                    if (landed == null) {
                        try { Thread.sleep(100) } catch (_: InterruptedException) { return false }
                        val now = currentQueueIndex(c)
                        if (now != null && now != before) landed = now
                    }
                }
                position = when {
                    landed != null -> landed!!
                    sessionReportsRow -> {
                        FallbackLog.add("queue walk: step from $before never landed (target $target)")
                        return false
                    }
                    else -> before + dir
                }
                steps++
            }
            items = c.queue ?: return false
            val target = items.indexOfFirst { it.queueId == targetQueueId }
            val ok = target >= 0 && (position == target || currentQueueIndex(c) == target)
            FallbackLog.add("queue walk: ended position=$position target=$target ok=$ok")
            return ok
        }

        /**
         * The session's current row: active queue id first, current track's
         * media id second, and — build 65 — the current track's TITLE third:
         * YT Music often reports neither an id the queue recognises, while
         * its metadata title does match the row (the page renders the same
         * queue, so the title is a real signal, not a guess).
         */
        private fun currentQueueIndex(c: MediaController): Int? {
            val items = c.queue ?: return null
            val activeId = c.playbackState?.activeQueueItemId ?: -1L
            if (activeId >= 0) {
                val i = items.indexOfFirst { it.queueId == activeId }
                if (i >= 0) return i
            }
            val currentMediaId = c.metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)
            if (!currentMediaId.isNullOrBlank()) {
                val i = items.indexOfFirst { it.description?.mediaId == currentMediaId }
                if (i >= 0) return i
            }
            val currentTitle = c.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
            if (!currentTitle.isNullOrBlank()) {
                val i = items.indexOfFirst {
                    it.description?.title?.toString()?.trim()?.equals(currentTitle.trim(), ignoreCase = true) == true
                }
                if (i >= 0) return i
            }
            return null
        }
        fun seekTo(positionMs: Long) = fresh()?.transportControls?.seekTo(positionMs.coerceAtLeast(0L))

        /**
         * Build 68 — repeat / shuffle control for the Media page's buttons.
         * [mode] is a [REPEAT_MODE_*] / [SHUFFLE_MODE_*] value. The
         * framework has no setRepeatMode API, so this sends the custom
         * action the compat library uses (see DashboardBridgeData):
         * MediaSessionCompat sessions (YT Music, Spotify, most music apps)
         * honor it; pure-framework sessions ignore it silently. True when
         * a session is active and the command was issued — the call is
         * fire-and-forget, the app never confirms — and the dashboard
         * remembers the mode it set, because the session's own mode cannot
         * be read back.
         */
        fun setRepeatMode(mode: Int): Boolean {
            val c = controller ?: return false
            return try {
                val args = android.os.Bundle().apply { putInt(SET_REPEAT_MODE_ARG, mode) }
                c.transportControls.sendCustomAction(SET_REPEAT_MODE_ACTION, args)
                mutableInfo.value = mutableInfo.value.copy(mediaRepeatMode = mode)
                true
            } catch (_: Exception) { false }
        }

        fun setShuffleMode(mode: Int): Boolean {
            val c = controller ?: return false
            return try {
                val args = android.os.Bundle().apply { putInt(SET_SHUFFLE_MODE_ARG, mode) }
                c.transportControls.sendCustomAction(SET_SHUFFLE_MODE_ACTION, args)
                mutableInfo.value = mutableInfo.value.copy(mediaShuffleMode = mode)
                true
            } catch (_: Exception) { false }
        }

        /** The media session's queue, if it shares one, with the active row's index; null otherwise. */
        fun mediaQueue(): Pair<List<QueueTrack>, Int>? {
            val c = controller ?: return null
            val items = c.queue ?: return null
            if (items.isEmpty()) return null
            val activeId = c.playbackState?.activeQueueItemId ?: -1L
            val tracks = items.map { item ->
                val d = item.description
                val durMs = d.extras?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
                QueueTrack(d.title?.toString() ?: "", d.subtitle?.toString() ?: "", (durMs / 1000L).coerceAtLeast(0L), d.mediaId ?: "")
            }
            return tracks to items.indexOfFirst { it.queueId == activeId }.coerceAtLeast(0)
        }

        fun recentNotifications(): List<NotificationItem> = mutableInfo.value.notifications

        /**
         * Build 152: keys the driver cleared, with their post time. Android
         * cancel is async and apps re-post/update the same notification, so
         * a cleared row used to re-enter the list (and the badge) seconds
         * after Clear all. A re-post of the same key at the same/older post
         * time is suppressed; a genuinely newer post still shows.
         */
        private val clearedKeys = mutableMapOf<String, Long>()

        @Synchronized private fun markCleared(items: List<NotificationItem>) {
            items.forEach { clearedKeys[it.key] = maxOf(clearedKeys[it.key] ?: 0L, it.postTimeMs) }
            while (clearedKeys.size > 200) clearedKeys.remove(clearedKeys.keys.first())
        }

        @Synchronized fun wasCleared(key: String, postTimeMs: Long): Boolean =
            isClearedRepost(clearedKeys[key], postTimeMs)

        /** Dismiss one notification, on the phone as well as in the local list. False when unknown. */
        fun dismissNotification(key: String): Boolean {
            val item = mutableInfo.value.notifications.firstOrNull { it.key == key } ?: return false
            markCleared(listOf(item))
            try { instance?.cancelNotification(key) } catch (_: Exception) { }
            updateNotifications { removeNotification(it, key) }
            return instance != null
        }

        /**
         * Clear every captured notification, on the phone as well as locally.
         * Cancels each key individually plus cancel-all (some Samsung/group
         * rows survive cancel-all alone). False when the listener is not
         * connected (permission revoked / not yet rebound after an update):
         * the page then hides rows locally and the badge still resets, and
         * a rebind is requested so the next clear reaches the phone.
         */
        fun clearNotifications(): Boolean {
            val items = mutableInfo.value.notifications
            markCleared(items)
            val listener = instance
            if (listener == null) {
                FallbackLog.add("clearNotifications: listener not connected, ${items.size} hidden locally, rebind requested")
                updateNotifications { emptyList() }
                return false
            }
            items.forEach { item -> try { listener.cancelNotification(item.key) } catch (_: Exception) { } }
            try { listener.cancelAllNotifications() } catch (_: Exception) { }
            updateNotifications { emptyList() }
            FallbackLog.add("clearNotifications: cleared ${items.size}")
            return true
        }

        /** Ask Android to rebind the listener (after an update switched it off). */
        fun requestRebind(context: Context) {
            try {
                NotificationListenerService.requestRebind(
                    ComponentName(context, CarInfoListener::class.java))
            } catch (_: Exception) { }
        }

        /** Replace the notification list, bumping the version only when it actually changed. */
        private fun updateNotifications(transform: (List<NotificationItem>) -> List<NotificationItem>) {
            val old = mutableInfo.value
            val next = transform(old.notifications)
            if (next != old.notifications) {
                mutableInfo.value = old.copy(notifications = next, notificationsVersion = old.notificationsVersion + 1)
            }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publishMedia()
        override fun onPlaybackStateChanged(state: PlaybackState?) = publishMedia()
        override fun onSessionDestroyed() = refreshSessions()
    }
    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { refreshSessions() }

    override fun onListenerConnected() {
        instance = this
        try {
            getSystemService(MediaSessionManager::class.java)
                .addOnActiveSessionsChangedListener(sessionsChanged, ComponentName(this, CarInfoListener::class.java), main)
        } catch (_: SecurityException) { }
        refreshSessions()
        try { activeNotifications?.forEach(::onNotificationPosted) } catch (_: SecurityException) { }
    }

    override fun onListenerDisconnected() {
        try { getSystemService(MediaSessionManager::class.java).removeOnActiveSessionsChangedListener(sessionsChanged) } catch (_: Exception) { }
        controller?.unregisterCallback(callback); controller = null
        if (instance === this) instance = null
    }

    private fun refreshSessions() {
        val sessions = try {
            getSystemService(MediaSessionManager::class.java).getActiveSessions(ComponentName(this, CarInfoListener::class.java))
        } catch (_: SecurityException) { emptyList() }
        // Build 67: the dashboard's OWN media session never counts as the
        // phone's music (see chooseSessionIndex) — the WebView's <audio>
        // element surfaces one while a radio stream plays, and driving it
        // would make the pill report the stream as phone music and the
        // focus gate mistake a radio start for the phone taking over.
        val chosenIndex = chooseSessionIndex(
            sessions.map { it.packageName ?: "" },
            sessions.map { it.playbackState?.state == PlaybackState.STATE_PLAYING },
            packageName,
        )
        val chosen = chosenIndex?.let { sessions[it] }
        if (chosen?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(callback)
            controller = chosen
            chosen?.registerCallback(callback, main)
            // Build 68: a different session knows nothing of the last
            // mode the dashboard set on the old one — reset to unknown
            // (NONE) rather than showing a stale state.
            mutableInfo.value = mutableInfo.value.copy(
                mediaRepeatMode = REPEAT_MODE_NONE, mediaShuffleMode = SHUFFLE_MODE_NONE)
        }
        publishMedia()
    }

    private fun publishMedia() {
        val c = controller
        val metadata = c?.metadata
        val wasPlaying = mutableInfo.value.mediaPlaying
        val label = c?.packageName?.let { name ->
            try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(name, 0)).toString() } catch (_: Exception) { null }
        }
        // Album art, build 68: take the LARGEST bitmap the session offers
        // (its full cover, not the small display icon) and keep it sharp —
        // the old code downscaled everything to 240 px, which blurred the
        // big now-playing card. Capped at 1024 px on the longest side so
        // one cover cannot eat the dashboard's memory.
        val art = try {
            val candidates = listOf(
                metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART),
                metadata?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON),
                metadata?.description?.iconBitmap,
            )
            val best = largestArtIndex(candidates.map { it?.let { b -> b.width to b.height } })
            candidates.getOrNull(best)?.let { bmp ->
                val scale = artScaleToFit(bmp.width, bmp.height, 1024)
                if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
            }
        } catch (_: Exception) { null }
        val state = c?.playbackState
        val nowPlaying = state?.state == PlaybackState.STATE_PLAYING
        mutableInfo.value = mutableInfo.value.copy(
            mediaTitle = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE),
            mediaArtist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
            mediaPlaying = nowPlaying,
            mediaApp = label,
            mediaArt = art,
            mediaDurationMs = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L,
            mediaPositionMs = (state?.position ?: -1L).coerceAtLeast(0L),
            mediaPositionAtMs = SystemClock.elapsedRealtime(),
            // Build 68: the mode cannot be read from the framework state
            // (see DashboardBridgeData), so publishMedia never overwrites
            // the last-set mode — only whether a session is active, which
            // is what "supported" means here.
            mediaRepeatSupported = c != null,
            mediaShuffleSupported = c != null)
        // Build 67: the phone's session STARTED playing — the exact edge
        // the audio-focus gate waits on. A stale session that merely keeps
        // reporting "playing" never crosses false→true, so it never fires.
        if (nowPlaying && !wasPlaying) {
            val listeners = synchronized(phonePlaybackStartedListeners) {
                phonePlaybackStartedListeners.toList()
            }
            listeners.forEach { listener ->
                try { listener() } catch (_: Exception) { }
            }
        }
    }

    override fun onNotificationPosted(notification: StatusBarNotification) {
        if (notification.packageName in NAVIGATION) {
            val extras = notification.notification.extras
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            if (title == null && text == null) return
            val icon = try {
                (notification.notification.getLargeIcon()?.loadDrawable(this) as? BitmapDrawable)?.bitmap
            } catch (_: Exception) { null }
            mutableInfo.value = mutableInfo.value.copy(navTitle = title, navText = text, navIcon = icon)
            return
        }
        // General notifications for the dashboard's Alerts screen (real phone
        // data only — no fake rows). Navigation packages never land here.
        val extras = notification.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        if (!shouldKeepNotification(notification.packageName, notification.isOngoing, title, text, packageName, false)) return
        if (wasCleared(notification.key, notification.postTime)) return
        val app = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(notification.packageName, 0)).toString()
        } catch (_: Exception) { notification.packageName }
        val item = NotificationItem(
            key = notification.key, pkg = notification.packageName, app = app,
            sender = title!!.trim(), text = text!!.trim(), postTimeMs = notification.postTime)
        updateNotifications { mergeNotifications(it, item) }
    }

    override fun onNotificationRemoved(notification: StatusBarNotification) {
        if (notification.packageName in NAVIGATION && notification.isOngoing)
            mutableInfo.value = mutableInfo.value.copy(navTitle = null, navText = null, navIcon = null)
        updateNotifications { removeNotification(it, notification.key) }
    }
}
