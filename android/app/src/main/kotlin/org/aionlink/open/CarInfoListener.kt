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

        fun granted(context: Context): Boolean =
            Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
                ?.contains(ComponentName(context, CarInfoListener::class.java).flattenToString()) == true

        fun playPause() = controller?.let { c ->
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
        fun next() = controller?.transportControls?.skipToNext()
        fun previous() = controller?.transportControls?.skipToPrevious()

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
         */
        fun playQueueIndex(index: Int): Boolean {
            val c = controller ?: return false
            val items = c.queue ?: return false
            if (index !in items.indices) return false
            val actions = c.playbackState?.actions ?: 0L
            val mediaId = items[index].description?.mediaId
            return try {
                when (queueJumpStrategy(actions, !mediaId.isNullOrBlank())) {
                    QueueJump.SKIP_TO_QUEUE_ITEM -> {
                        c.transportControls.skipToQueueItem(items[index].queueId)
                        true
                    }
                    QueueJump.PLAY_FROM_MEDIA_ID -> {
                        c.transportControls.playFromMediaId(mediaId, null)
                        true
                    }
                    QueueJump.NO_JUMP -> stepQueueTo(c, index)
                }
            } catch (_: Exception) { false }
        }

        /**
         * Walk the queue with Next/Prev until the tapped row is current. Each step
         * is verified against the session's live active row (re-read after a short
         * settle), the target is re-located by queue id every step (a live queue
         * can shift under us), and the walk stops honestly — false — when the
         * session ignores a skip, the target leaves the queue, or the bounded step
         * count runs out. Runs on the bridge thread (not the UI thread), so the
         * short sleeps cannot ANR the app; the page's queue tap waits at most
         * ~1.5 s for the answer.
         */
        private fun stepQueueTo(c: MediaController, targetIndex: Int): Boolean {
            var items = c.queue ?: return false
            if (targetIndex !in items.indices) return false
            val targetQueueId = items[targetIndex].queueId
            var steps = 0
            while (steps < MAX_QUEUE_STEPS) {
                items = c.queue ?: return false
                val target = items.indexOfFirst { it.queueId == targetQueueId }
                if (target < 0) return false
                val current = currentQueueIndex(c) ?: return false
                if (current == target) return true
                val plan = queueStepPlan(c.playbackState?.actions ?: 0L, current, target) ?: return false
                if (plan.first == QueueStep.NEXT) c.transportControls.skipToNext()
                else c.transportControls.skipToPrevious()
                steps++
                try { Thread.sleep(QUEUE_STEP_DELAY_MS) } catch (_: InterruptedException) { return false }
            }
            items = c.queue ?: return false
            val target = items.indexOfFirst { it.queueId == targetQueueId }
            if (target < 0) return false
            return currentQueueIndex(c) == target
        }

        /** The session's current row: active queue id first, current track's media id second. */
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
            return null
        }
        fun seekTo(positionMs: Long) = controller?.transportControls?.seekTo(positionMs.coerceAtLeast(0L))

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

        /** Dismiss one notification, on the phone as well as in the local list. False when unknown. */
        fun dismissNotification(key: String): Boolean {
            if (mutableInfo.value.notifications.none { it.key == key }) return false
            try { instance?.cancelNotification(key) } catch (_: Exception) { }
            updateNotifications { removeNotification(it, key) }
            return true
        }

        /** Clear every captured notification, on the phone as well as locally. */
        fun clearNotifications(): Boolean {
            try { instance?.cancelAllNotifications() } catch (_: Exception) { }
            updateNotifications { emptyList() }
            return true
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
        val chosen = sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: sessions.firstOrNull()
        if (chosen?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(callback)
            controller = chosen
            chosen?.registerCallback(callback, main)
        }
        publishMedia()
    }

    private fun publishMedia() {
        val c = controller
        val metadata = c?.metadata
        val label = c?.packageName?.let { name ->
            try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(name, 0)).toString() } catch (_: Exception) { null }
        }
        // Album art: prefer the full art, fall back to the display icon; scaled down so the
        // dashboard holds one small bitmap, not a full-resolution cover. Live streams have no
        // duration, so the dashboard hides the progress bar for them.
        val art = try {
            (metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON))?.let { bmp ->
                val scale = minOf(240f / bmp.width, 240f / bmp.height)
                if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
            }
        } catch (_: Exception) { null }
        val state = c?.playbackState
        mutableInfo.value = mutableInfo.value.copy(
            mediaTitle = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE),
            mediaArtist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
            mediaPlaying = state?.state == PlaybackState.STATE_PLAYING,
            mediaApp = label,
            mediaArt = art,
            mediaDurationMs = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L,
            mediaPositionMs = (state?.position ?: -1L).coerceAtLeast(0L),
            mediaPositionAtMs = SystemClock.elapsedRealtime())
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
