package org.aionlink.open

import android.content.Context
import android.content.SharedPreferences

/**
 * Local YouTube lists, kept on the phone only (SharedPreferences):
 * - Watch Later: videos the driver saved to watch later.
 * - Liked: videos the driver liked here.
 * - Search history: recent searches, shown under the search box.
 * - Watch history (build 65): videos actually played, most recent first —
 *   the local-only basis for history-based "Up next" suggestions (no
 *   account, no sync: the official app's "because you watched" needs a
 *   signed-in account, this one reads the phone's own list instead).
 * - Subscriptions (build 69): channels the driver subscribed to HERE, on
 *   this phone only — the official app's Subscribe needs a signed-in
 *   account, so this is a local bookmark, not a YouTube subscription.
 *   The Library lists them; nothing is ever posted to YouTube.
 * - Autoplay (build 69): whether the next video starts itself when one
 *   ends. On by default, like the official app; the toggle lives on the
 *   watch screen.
 *
 * Nothing syncs anywhere: there is no Google account in this build, by
 * design, so these lists live and die on this phone. A like here is a
 * local bookmark, not a YouTube like — the screen says so where it matters
 * (the Like button's label). Subscriptions, watch-history sync, synced
 * liked videos and posting comments/likes are NOT here: all of them need a
 * signed-in account, so they are left out rather than faked.
 *
 * Storage is one string per list (entries joined by [ENTRY_SEP], fields by
 * [SEP]) so the order — most recent first — survives. The pure encode /
 * decode / toggle helpers are unit-tested; the SharedPreferences shell is
 * thin and guards a missing init by doing nothing.
 */
/** One locally-subscribed channel (build 69): its URL is the key, the
 * name and avatar are what the Library shows. No subscriber count is
 * stored — the Library shows the name only, never a made-up number. */
data class YtChannelRef(
    val url: String,
    val name: String,
    val avatarUrl: String = "",
)

object YouTubeLibrary {
    private const val PREFS = "youtube-library"
    private const val KEY_LIKED = "liked"
    private const val KEY_WATCH_LATER = "watch_later"
    private const val KEY_HISTORY = "search_history"
    private const val KEY_WATCH_HISTORY = "watch_history"
    private const val KEY_SWIPE_HINT = "swipe_hint_shown"
    private const val KEY_SUBSCRIPTIONS = "subscriptions"
    private const val KEY_AUTOPLAY = "autoplay"
    const val MAX_HISTORY = 10
    const val MAX_LIST = 100
    /** Watch history keeps the last 50 played videos, most recent first. */
    const val MAX_WATCH_HISTORY = 50

    /** Field separator inside one stored video entry. */
    internal const val SEP = "\u0001"
    /** Entry separator inside one stored list string. */
    internal const val ENTRY_SEP = "\u0002"

    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        }
    }

    fun likedVideos(): List<YtVideo> = readList(KEY_LIKED)
    fun watchLaterVideos(): List<YtVideo> = readList(KEY_WATCH_LATER)

    fun isLiked(id: String): Boolean = likedVideos().any { it.id == id }
    fun isWatchLater(id: String): Boolean = watchLaterVideos().any { it.id == id }

    /** Toggle a video in the liked list; true when it is liked afterwards. */
    fun toggleLiked(video: YtVideo): Boolean = toggle(KEY_LIKED, video)

    /** Toggle a video in Watch Later; true when it is saved afterwards. */
    fun toggleWatchLater(video: YtVideo): Boolean = toggle(KEY_WATCH_LATER, video)

    private fun toggle(key: String, video: YtVideo): Boolean {
        val (next, nowIn) = toggleInList(readList(key), video)
        writeList(key, next)
        return nowIn
    }

    fun addSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        writeHistory(pushHistory(readHistory(), q))
    }

    fun searchHistory(): List<String> = readHistory()

    fun clearHistory() {
        prefs?.edit()?.remove(KEY_HISTORY)?.apply()
    }

    /** Record a played video in the local watch history (most recent first). */
    fun recordWatched(video: YtVideo) {
        writeList(KEY_WATCH_HISTORY, pushWatched(readList(KEY_WATCH_HISTORY), video))
    }

    /** Videos played on this phone, most recent first — the suggestion basis. */
    fun watchHistory(): List<YtVideo> = readList(KEY_WATCH_HISTORY)

    fun clearWatchHistory() {
        prefs?.edit()?.remove(KEY_WATCH_HISTORY)?.apply()
    }

    /**
     * The "Swipe up for fullscreen" hint (build 67): shown once, the first
     * time a video plays. A plain boolean in the same prefs; false when
     * the library was never initialised (the hint then shows again next
     * time, which is the safe side).
     */
    fun swipeHintShown(): Boolean = prefs?.getBoolean(KEY_SWIPE_HINT, false) ?: false

    fun markSwipeHintShown() {
        prefs?.edit()?.putBoolean(KEY_SWIPE_HINT, true)?.apply()
    }

    /** Channels subscribed to on this phone (build 69), most recent first. */
    fun subscribedChannels(): List<YtChannelRef> = readChannels(KEY_SUBSCRIPTIONS)

    fun isSubscribed(url: String): Boolean =
        url.isNotBlank() && subscribedChannels().any { it.url == url }

    /** Toggle a local subscription; true when subscribed afterwards. */
    fun toggleSubscribed(channel: YtChannelRef): Boolean {
        val (next, nowIn) = toggleChannelInList(readChannels(KEY_SUBSCRIPTIONS), channel)
        prefs?.edit()?.putString(KEY_SUBSCRIPTIONS, encodeChannels(next))?.apply()
        return nowIn
    }

    /**
     * Autoplay (build 69): on by default — a fresh install, or a prefs
     * file that never stored it, plays the next video when one ends,
     * like the official app. Off only when she explicitly switched it off.
     */
    fun autoplayEnabled(): Boolean = prefs?.getBoolean(KEY_AUTOPLAY, true) ?: true

    fun setAutoplayEnabled(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_AUTOPLAY, enabled)?.apply()
    }

    /** Toggle [channel] in [list] (most recent first, capped). Pure, unit-tested. */
    internal fun toggleChannelInList(
        list: List<YtChannelRef>,
        channel: YtChannelRef,
        max: Int = MAX_LIST,
    ): Pair<List<YtChannelRef>, Boolean> {
        if (channel.url.isBlank()) return list to false
        return if (list.any { it.url == channel.url }) {
            list.filter { it.url != channel.url } to false
        } else {
            (listOf(channel) + list).take(max) to true
        }
    }

    /** One channel → one storable entry. Pure, unit-tested. */
    internal fun encodeChannel(c: YtChannelRef): String =
        listOf(c.url, c.name, c.avatarUrl).joinToString(SEP)

    /** One stored entry → a channel, or null when it carries no URL. Pure, unit-tested. */
    internal fun decodeChannel(entry: String): YtChannelRef? {
        val f = entry.split(SEP)
        if (f.isEmpty() || f[0].isBlank()) return null
        return YtChannelRef(
            url = f[0],
            name = f.getOrElse(1) { "" },
            avatarUrl = f.getOrElse(2) { "" },
        )
    }

    internal fun encodeChannels(channels: List<YtChannelRef>): String =
        channels.joinToString(ENTRY_SEP) { encodeChannel(it) }

    private fun readChannels(key: String): List<YtChannelRef> =
        prefs?.getString(key, null)?.let { raw ->
            if (raw.isBlank()) emptyList()
            else raw.split(ENTRY_SEP).mapNotNull { decodeChannel(it) }
        } ?: emptyList()

    /** Prepend [video] to [history] (deduped by id, most recent first, capped). Pure, unit-tested. */
    internal fun pushWatched(
        history: List<YtVideo>,
        video: YtVideo,
        max: Int = MAX_WATCH_HISTORY,
    ): List<YtVideo> {
        if (video.id.isBlank()) return history
        return (listOf(video) + history.filter { it.id != video.id }).take(max)
    }

    private fun readList(key: String): List<YtVideo> =
        prefs?.getString(key, null)?.let { decodeList(it) } ?: emptyList()

    private fun writeList(key: String, videos: List<YtVideo>) {
        prefs?.edit()?.putString(key, encodeList(videos))?.apply()
    }

    private fun readHistory(): List<String> =
        prefs?.getString(KEY_HISTORY, null)
            ?.split(ENTRY_SEP)?.filter { it.isNotBlank() } ?: emptyList()

    private fun writeHistory(history: List<String>) {
        prefs?.edit()?.putString(KEY_HISTORY, history.joinToString(ENTRY_SEP))?.apply()
    }

    /**
     * Toggle [video] in [list] (most recent first, capped): present → removed,
     * absent → prepended. Returns the new list and whether the video is in it
     * afterwards. Pure, unit-tested.
     */
    internal fun toggleInList(
        list: List<YtVideo>,
        video: YtVideo,
        max: Int = MAX_LIST,
    ): Pair<List<YtVideo>, Boolean> {
        return if (list.any { it.id == video.id }) {
            list.filter { it.id != video.id } to false
        } else {
            (listOf(video) + list).take(max) to true
        }
    }

    /** Prepend [query] to [history] (deduped, most recent first, capped). Pure, unit-tested. */
    internal fun pushHistory(
        history: List<String>,
        query: String,
        max: Int = MAX_HISTORY,
    ): List<String> {
        val q = query.trim()
        if (q.isEmpty()) return history
        return (listOf(q) + history.filter { !it.equals(q, ignoreCase = true) }).take(max)
    }

    /** One video → one storable entry. Pure, unit-tested. */
    internal fun encodeVideo(v: YtVideo): String = listOf(
        v.id, v.title, v.uploader, v.durationSec.toString(),
        v.thumbnailUrl, v.viewCountText, v.uploaderUrl,
        // Build 70: avatar + upload date ride along so saved lists
        // (history, Watch Later, liked) render the same cards as fresh
        // results. Appended at the end — older entries without them still
        // decode (getOrElse defaults below).
        v.uploaderAvatarUrl, v.uploadDateText,
    ).joinToString(SEP)

    /** One stored entry → a video, or null when it carries no id. Pure, unit-tested. */
    internal fun decodeVideo(entry: String): YtVideo? {
        val f = entry.split(SEP)
        if (f.isEmpty() || f[0].isBlank()) return null
        return YtVideo(
            id = f[0],
            title = f.getOrElse(1) { "" },
            uploader = f.getOrElse(2) { "" },
            durationSec = f.getOrElse(3) { "0" }.toLongOrNull() ?: 0L,
            thumbnailUrl = f.getOrElse(4) { "" },
            viewCountText = f.getOrElse(5) { "" },
            uploaderUrl = f.getOrElse(6) { "" },
            uploaderAvatarUrl = f.getOrElse(7) { "" },
            uploadDateText = f.getOrElse(8) { "" },
        )
    }

    internal fun encodeList(videos: List<YtVideo>): String =
        videos.joinToString(ENTRY_SEP) { encodeVideo(it) }

    internal fun decodeList(raw: String): List<YtVideo> =
        if (raw.isBlank()) emptyList()
        else raw.split(ENTRY_SEP).mapNotNull { decodeVideo(it) }
}
