package org.aionlink.open

import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.AccountTerminatedException
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PaidContentException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.schabi.newpipe.extractor.exceptions.YoutubeMusicPremiumContentException
import org.schabi.newpipe.extractor.kiosk.KioskInfo
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.comments.CommentsInfo
import org.schabi.newpipe.extractor.comments.CommentsInfoItem
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeOtfDashManifestCreator
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.Stream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.VideoStream

/**
 * Native YouTube screen (branch feature/native-youtube): NewPipeExtractor is ONLY a data
 * pipe — search results, trending and stream URLs. No account, no Google API key, no
 * sign-in, no history sync. The extractor fetches YouTube's pages from the phone itself,
 * so nothing is hosted anywhere and no WebView framing is involved at all.
 *
 * The extractor is GPLv3, same as this repo. Its README requires a [Downloader]
 * implementation (it ships none) and core library desugaring below API 33 (see
 * app/build.gradle.kts). All network work runs on Dispatchers.IO via [YouTubeSession];
 * nothing here touches the main thread or any Android class except OkHttp.
 */

/** One search/trending result: everything the results list needs, nothing more.
 * [uploaderUrl] is the channel's URL — the screen opens the channel view from it.
 * [isShort] is YouTube's own short-form flag ([StreamInfoItem.isShortFormContent]):
 * the Shorts tab lists exactly these, never a duration guess. */
data class YtVideo(
    val id: String,
    val title: String,
    val uploader: String,
    val durationSec: Long,
    val thumbnailUrl: String,
    val viewCountText: String,
    val uploaderUrl: String = "",
    val isShort: Boolean = false,
    /** Largest channel avatar YouTube reports for the uploader ("" when none). */
    val uploaderAvatarUrl: String = "",
    /** YouTube's own relative upload date ("2 years ago", "" when not reported). */
    val uploadDateText: String = "",
)

/** One chapter of a video: its title and where it starts (seconds). */
data class YtChapter(val title: String, val startSec: Long)

/**
 * What the player screen shows under the video: the description, the like /
 * dislike counts YouTube reports (-1 when it reports none — the screen shows
 * nothing rather than a made-up 0), the channel link, and the related videos
 * ("Up next"). All of it comes from the same StreamInfo the stream URLs do.
 * [chapters] is the video's own chapter list (build 69 — the redesign draws
 * them as segments on the progress bar); empty when the video has none.
 */
data class YtDetails(
    val description: String,
    val likeCount: Long,
    val dislikeCount: Long,
    val viewCount: Long,
    val uploaderUrl: String,
    val uploaderSubscriberCount: Long,
    val related: List<YtVideo>,
    val chapters: List<YtChapter> = emptyList(),
)

/** One top-level comment, read-only: posting needs a signed-in account. */
data class YtComment(
    val author: String,
    val text: String,
    /** -1 ([CommentsInfoItem.NO_LIKE_COUNT]) when YouTube reports none. */
    val likeCount: Int,
    val dateText: String,
    val pinned: Boolean,
)

/** A channel page: header + its videos. No subscribe button: subscribing
 * needs a signed-in account, so the screen never shows one. */
data class YtChannel(
    val name: String,
    /** -1 when YouTube does not report a subscriber count. */
    val subscriberCount: Long,
    val description: String,
    val avatarUrl: String,
    val videos: List<YtVideo>,
)

/** One stream URL from the extractor, in extractor-agnostic form (testable without it). */
data class YtStream(
    val url: String,
    val mimeType: String,
    /** Vertical pixels, e.g. 720 for "720p"; 0 when not a video stream. */
    val resolution: Int,
    val isVideoOnly: Boolean,
    /** Average bitrate for audio streams; 0 for video streams. */
    val bitrate: Int,
    /**
     * When true, [url] holds DASH manifest XML generated from an OTF stream, not a
     * playable URL (see [ExtractorYouTubeDataSource.streams]). A manifest must go
     * through a DashMediaSource, never a progressive one.
     */
    val isDashManifest: Boolean = false,
)

/** What ExoPlayer gets: a progressive stream (video+audio in one URL), a
 * video-only URL merged with an audio-only URL, or the same pairs where either
 * side is a DASH manifest ([videoDashManifest]/[audioDashManifest]) instead of a
 * URL. [videoUrl]/[audioUrl] are empty when that side comes from a manifest. */
data class PlaybackSources(
    val videoUrl: String,
    val videoMimeType: String,
    val audioUrl: String?,
    val audioMimeType: String?,
    /** DASH manifest XML for the video track, when the video is DASH-only. */
    val videoDashManifest: String? = null,
    /** DASH manifest XML for the audio track, when the audio is DASH-only. */
    val audioDashManifest: String? = null,
    /** Vertical pixels of the chosen video stream; 0 when unknown. Used by the
     * session to cap DASH track selection at 720p (thermal cap). */
    val videoResolution: Int = 0,
)

/**
 * Pick what to play. DASH video FIRST (build 64): a progressive (muxed)
 * video URL is fetched open-ended, and googlevideo throttles open-ended
 * progressive fetches to roughly the media bitrate (~32 KB/s measured
 * elsewhere, versus 5–22 MB/s for bounded ranged requests) and InnerTube
 * player URLs stop at about 1 MB without a PO token — ~1 MB of 360p
 * progressive video is ~8–9 s, which is exactly the build-63 stall (plays
 * ~9 s, buffer runs dry, a seek opens a fresh request and plays again).
 * DASH segments are bounded per-segment requests, so they are not
 * throttled the same way. Progressive video is kept only as a last resort
 * (better a video that may stall — with the session's stall recovery —
 * than "No playable stream"). The car screen is 960 px high and the
 * encoder is already the thermal bottleneck, so 720p is the cap.
 * Pure function: no extractor, no Android, unit-tested.
 */
fun pickPlaybackSources(
    video: List<YtStream>,
    audio: List<YtStream>,
    maxHeight: Int = 720,
): PlaybackSources? {
    val urlVideo = video.filter { !it.isDashManifest }
    val dashVideo = video.filter { it.isDashManifest }

    val urlAudio = audio.filter { !it.isDashManifest }.maxByOrNull { it.bitrate }
    val dashAudio = audio.filter { it.isDashManifest }.maxByOrNull { it.bitrate }
    val videoOnlyDash = bestVideoOnly(dashVideo, maxHeight)
    val videoOnlyUrl = bestVideoOnly(urlVideo, maxHeight)

    // 1. Video-only DASH manifest + audio (URL audio first, then DASH audio):
    //    bounded segment fetches on the video side, the side that stalls.
    if (videoOnlyDash != null && urlAudio != null) {
        return PlaybackSources(
            "", videoOnlyDash.mimeType, urlAudio.url, urlAudio.mimeType,
            videoDashManifest = videoOnlyDash.url, videoResolution = videoOnlyDash.resolution,
        )
    }
    if (videoOnlyDash != null && dashAudio != null) {
        return PlaybackSources(
            "", videoOnlyDash.mimeType, null, dashAudio.mimeType,
            videoDashManifest = videoOnlyDash.url, audioDashManifest = dashAudio.url,
            videoResolution = videoOnlyDash.resolution,
        )
    }
    // 2. DASH progressive (video+audio in one manifest) needs no separate
    //    audio — still bounded DASH segments, still ahead of any
    //    progressive video.
    val dashProgressive = dashVideo.filter { !it.isVideoOnly && it.resolution in 1..maxHeight }
        .maxByOrNull { it.resolution }
        ?: dashVideo.filter { !it.isVideoOnly }.minByOrNull { it.resolution }
    if (dashProgressive != null) {
        return PlaybackSources(
            "", dashProgressive.mimeType, null, null,
            videoDashManifest = dashProgressive.url, videoResolution = dashProgressive.resolution,
        )
    }
    // 3. Video-only URL + audio — progressive video, throttled, may stall
    //    (the stall recovery below is the net). URL audio first.
    if (videoOnlyUrl != null && urlAudio != null) {
        return PlaybackSources(
            videoOnlyUrl.url, videoOnlyUrl.mimeType, urlAudio.url, urlAudio.mimeType,
            videoResolution = videoOnlyUrl.resolution,
        )
    }
    // 4. Video-only URL + DASH audio (mixed merge).
    if (videoOnlyUrl != null && dashAudio != null) {
        return PlaybackSources(
            videoOnlyUrl.url, videoOnlyUrl.mimeType, null, dashAudio.mimeType,
            audioDashManifest = dashAudio.url, videoResolution = videoOnlyUrl.resolution,
        )
    }
    // 5. Progressive (video+audio in one URL) at or below the cap, else the
    //    lowest progressive stream above it — last resort only.
    val progressive = urlVideo.filter { !it.isVideoOnly && it.resolution in 1..maxHeight }
        .maxByOrNull { it.resolution }
        ?: urlVideo.filter { !it.isVideoOnly }.minByOrNull { it.resolution }
    if (progressive != null) {
        return PlaybackSources(
            progressive.url, progressive.mimeType, null, null,
            videoResolution = progressive.resolution,
        )
    }
    return null
}

/** Best video-only stream: highest at or below the cap, else the lowest above it. */
private fun bestVideoOnly(streams: List<YtStream>, maxHeight: Int): YtStream? =
    streams.filter { it.isVideoOnly && it.resolution in 1..maxHeight }
        .maxByOrNull { it.resolution }
        ?: streams.filter { it.isVideoOnly }.minByOrNull { it.resolution }

/**
 * Map an extractor failure to a short reason the screen can show. The extractor
 * throws specific exceptions for YouTube's playability verdicts (see
 * YoutubeStreamExtractor.checkPlayabilityStatus); surfacing the verdict beats the
 * old behaviour of swallowing every failure into "No playable stream". The verdict
 * is sometimes wrapped — StreamInfo.getInfo rethrows a stream-extraction failure
 * as ContentNotAvailableException with the verdict as its cause — so the cause
 * chain is walked for the specific type. Pure function, unit-tested.
 *
 * Honest limit, stated on the screen rather than faked: if YouTube only serves
 * this video via SABR (its newer streaming protocol, unsupported in extractor
 * 0.27.1) or behind the "confirm you're not a bot" gate, there is no in-app fix
 * short of signing in.
 */
fun friendlyStreamError(e: Throwable): String {
    val verdict = generateSequence(e) { it.cause }.firstOrNull { cause ->
        cause is SignInConfirmNotBotException || cause is AgeRestrictedContentException ||
            cause is PrivateContentException || cause is GeographicRestrictionException ||
            cause is YoutubeMusicPremiumContentException || cause is PaidContentException ||
            cause is AccountTerminatedException || cause is ContentNotAvailableException ||
            cause is ReCaptchaException || cause is StreamInfo.StreamExtractException
    } ?: e
    return when (verdict) {
        is SignInConfirmNotBotException ->
            "YouTube asked to confirm you're not a bot — this video can't play without signing in"
        is AgeRestrictedContentException ->
            "This video is age-restricted and can't play without signing in"
        is PrivateContentException -> "This video is private"
        is GeographicRestrictionException -> "This video isn't available in this country"
        is YoutubeMusicPremiumContentException ->
            "This video needs a YouTube Music Premium subscription"
        is PaidContentException -> "This video is paid content"
        is AccountTerminatedException -> "This channel is no longer available"
        is ContentNotAvailableException -> verdict.message?.takeIf { it.isNotBlank() }
            ?.let { "YouTube says this video is unavailable ($it)" }
            ?: "YouTube says this video is unavailable"
        is ReCaptchaException -> "YouTube asked for a captcha — try again later"
        is StreamInfo.StreamExtractException ->
            "YouTube returned no playable streams for this video"
        else -> e.message?.takeIf { it.isNotBlank() }
            ?: "No playable stream for this video"
    }
}

/** Seconds to "4:32" / "1:05:30"; -1 (live / unknown) renders as "LIVE". Pure, unit-tested. */
fun formatDuration(seconds: Long): String {
    if (seconds < 0) return "LIVE"
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** A count (likes, subscribers) to "1.2K" / "3.4M"; -1 (not reported) renders
 * as "" — the screen shows nothing rather than a made-up 0. Pure, unit-tested. */
fun formatShortCount(count: Long): String = when {
    count < 0 -> ""
    count >= 1_000_000 -> "%.1fM".format(count / 1_000_000.0)
    count >= 1_000 -> "%.1fK".format(count / 1_000.0)
    else -> "$count"
}

/** "https://www.youtube.com/watch?v=abc123&…" → "abc123". Pure, unit-tested. */
fun videoIdFromUrl(url: String): String {
    val query = url.substringAfter("?", "")
    return query.split("&").firstOrNull { it.startsWith("v=") }?.removePrefix("v=") ?: ""
}

fun resolutionOf(text: String?): Int =
    text?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0

/** Minimal OkHttp [Downloader] for the extractor: GET/POST, headers passed through.
 *
 * Two behaviours here matter and are easy to get wrong:
 * - The extractor sets the body's Content-Type itself (NewPipeExtractor's
 *   `postWithContentTypeJson` puts `Content-Type: application/json` in the request
 *   headers for every InnerTube call — search, trending, stream URLs). The body
 *   media type handed to OkHttp MUST be that header's value: OkHttp replaces the
 *   Content-Type header with the body's media type, so hardcoding
 *   `application/x-www-form-urlencoded` here used to send a JSON body labelled as
 *   form data. YouTube answers that with HTTP 400 "Precondition check failed",
 *   whose short error JSON the extractor's lenient parser swallows into an empty
 *   list — which is exactly how search showed "No results." with no error.
 * - A default browser User-Agent is sent when the request carries none (the
 *   extractor never sets one; NewPipe's own downloader sends a browser UA).
 * HTTP errors (>= 400) are thrown as [java.io.IOException] so a failed search
 * reaches the screen's error state instead of silently becoming "No results." */
class OkHttpDownloader(
    private val client: OkHttpClient = OkHttpClient(),
) : Downloader() {
    override fun execute(request: Request): Response {
        val builder = okhttp3.Request.Builder().url(request.url())
        val headers = request.headers()
        headers.forEach { (name, values) ->
            values.forEach { builder.addHeader(name, it) }
        }
        if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            builder.addHeader("User-Agent", DEFAULT_USER_AGENT)
        }
        when (request.httpMethod()) {
            "GET" -> builder.get()
            "HEAD" -> builder.head()
            "POST" -> {
                val data = request.dataToSend()
                builder.post(
                    (data ?: ByteArray(0)).toRequestBody(
                        contentTypeOf(headers).toMediaTypeOrNull(),
                    ),
                )
            }
            else -> builder.get()
        }
        client.newCall(builder.build()).execute().use { response ->
            if (response.code >= 400) {
                throw java.io.IOException(
                    "HTTP ${response.code} ${response.message} for ${request.url()}",
                )
            }
            val body = response.body?.string() ?: ""
            return Response(
                response.code,
                response.message,
                response.headers.toMultimap(),
                body,
                request.url(),
            )
        }
    }

    companion object {
        private const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64; rv:153.0) Gecko/20100101 Firefox/153.0"

        /**
         * The Content-Type the extractor asked for in the request headers, or
         * `application/x-www-form-urlencoded` when it asked for none (plain form
         * posts). Pure function, unit-tested — see [YouTubePlaybackTest].
         */
        fun contentTypeOf(headers: Map<String, List<String>>): String =
            headers.entries.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                ?.value?.firstOrNull()
                ?: "application/x-www-form-urlencoded"
    }
}

/** The extractor calls, behind a small interface so tests can substitute a fake. */
interface YouTubeDataSource {
    fun search(query: String): List<YtVideo>
    fun trending(): List<YtVideo>
    /** Video streams first, audio streams second, playable subtitle tracks
     * third (from the same StreamInfo — no extra fetch), for one video id. */
    fun streams(videoId: String): Triple<List<YtStream>, List<YtStream>, List<YtSubtitle>>
    /** Description, counts, channel link and related videos for one video id. */
    fun details(videoId: String): YtDetails
    /** Top-level comments, newest first as YouTube returns them (max 20). */
    fun comments(videoId: String): List<YtComment>
    /** A channel's header and videos, from its channel URL. */
    fun channel(channelUrl: String): YtChannel
    /** Search suggestions for the typed query (YouTube's own list). */
    fun suggestions(query: String): List<String>
}

/** Real [YouTubeDataSource] on NewPipeExtractor. Call only from Dispatchers.IO. */
class ExtractorYouTubeDataSource : YouTubeDataSource {
    init {
        initExtractorIfNeeded()
    }

    override fun search(query: String): List<YtVideo> {
        val service = ServiceList.YouTube
        val handler = service.searchQHFactory.fromQuery(query)
        val info = SearchInfo.getInfo(service, handler)
        return info.relatedItems
            .filterIsInstance<StreamInfoItem>()
            .mapNotNull { it.toYtVideo() }
            .take(12)
    }

    override fun trending(): List<YtVideo> {
        val service = ServiceList.YouTube
        val kioskId = service.kioskList.defaultKioskId
        val info = KioskInfo.getInfo(service, kioskId)
        return info.relatedItems
            .filterIsInstance<StreamInfoItem>()
            .mapNotNull { it.toYtVideo() }
            .take(12)
    }

    override fun streams(videoId: String): Triple<List<YtStream>, List<YtStream>, List<YtSubtitle>> {
        val service = ServiceList.YouTube
        val info = StreamInfo.getInfo(service, "https://www.youtube.com/watch?v=$videoId")
        val durationSec = info.duration
        // videoStreams is progressive-only; the adaptive video-only formats live in
        // videoOnlyStreams. A normal music video usually has no progressive formats
        // at all, so reading only videoStreams returned nothing playable and the
        // merge path below could never fire.
        val video = (info.videoStreams + info.videoOnlyStreams)
            .mapNotNull { it.toYtStream(durationSec) }
        val audio = info.audioStreams.mapNotNull { it.toYtStream(durationSec) }
        // Subtitles ride the same StreamInfo (no extra fetch): one playable
        // track per language, VTT preferred, timedtext srv tracks rewritten
        // to fmt=vtt (see subtitleChoices).
        val subtitles = subtitleChoices(
            info.subtitles.mapNotNull { sub ->
                val url = sub.content
                if (url.isBlank()) null else RawSubtitle(
                    url = url,
                    suffix = sub.format?.suffix ?: "",
                    languageTag = sub.languageTag ?: "",
                    displayName = sub.displayLanguageName ?: "",
                    autoGenerated = sub.isAutoGenerated,
                )
            },
        )
        return Triple(video, audio, subtitles)
    }

    override fun details(videoId: String): YtDetails {
        val service = ServiceList.YouTube
        val info = StreamInfo.getInfo(service, "https://www.youtube.com/watch?v=$videoId")
        return YtDetails(
            description = info.description.content(),
            likeCount = info.likeCount,
            dislikeCount = info.dislikeCount,
            viewCount = info.viewCount,
            uploaderUrl = info.uploaderUrl ?: "",
            uploaderSubscriberCount = info.uploaderSubscriberCount,
            related = info.relatedItems
                .filterIsInstance<StreamInfoItem>()
                .mapNotNull { it.toYtVideo() }
                .take(12),
            // Build 69 — the video's own chapters (StreamInfo.streamSegments),
            // sorted by start, blank titles dropped; empty when it has none.
            chapters = info.streamSegments.orEmpty()
                .mapNotNull { seg ->
                    val title = seg.title?.trim().orEmpty()
                    if (title.isBlank()) null else YtChapter(title, seg.startTimeSeconds.toLong())
                }
                .sortedBy { it.startSec }
                .distinctBy { it.startSec },
        )
    }

    override fun comments(videoId: String): List<YtComment> {
        val service = ServiceList.YouTube
        val handler = service.commentsLHFactory
            .fromUrl("https://www.youtube.com/watch?v=$videoId")
        val extractor = service.getCommentsExtractor(handler)
        val info = CommentsInfo.getInfo(extractor)
        return info.relatedItems
            .filterIsInstance<CommentsInfoItem>()
            .map {
                YtComment(
                    author = it.uploaderName ?: "",
                    text = it.commentText.content(),
                    likeCount = it.likeCount,
                    dateText = it.textualUploadDate ?: "",
                    pinned = it.isPinned,
                )
            }
            .take(20)
    }

    override fun channel(channelUrl: String): YtChannel {
        val service = ServiceList.YouTube
        val info = ChannelInfo.getInfo(service, channelUrl)
        // ChannelInfo carries no videos itself: they live on the channel's
        // "videos" tab. A tab that fails to load leaves the header standing
        // with an empty list rather than failing the whole channel view.
        val videos = runCatching {
            val tabs = info.tabs
            val videosTab = tabs.firstOrNull { it.url.contains("/videos") }
                ?: tabs.firstOrNull()
                ?: return@runCatching emptyList<YtVideo>()
            ChannelTabInfo.getInfo(service, videosTab).relatedItems
                .filterIsInstance<StreamInfoItem>()
                .mapNotNull { it.toYtVideo() }
                .take(12)
        }.getOrElse { emptyList() }
        return YtChannel(
            name = info.name ?: "",
            subscriberCount = info.subscriberCount,
            description = info.description ?: "",
            avatarUrl = info.avatars.maxByOrNull { it.height }?.url ?: "",
            videos = videos,
        )
    }

    override fun suggestions(query: String): List<String> =
        ServiceList.YouTube.suggestionExtractor.suggestionList(query)

    /**
     * One extractor [Stream] → one [YtStream], or null when it cannot be played.
     *
     * `Stream.getUrl()` is deprecated and returns null for DASH/OTF streams
     * (`isUrl == false`); the content is still the stream URL in that case, but it
     * must be played through DASH, not fetched directly. For those we generate the
     * DASH manifest with the creator the extractor ships
     * ([YoutubeOtfDashManifestCreator]) — it fetches the init segment over the
     * network, so this runs on Dispatchers.IO — and hand the manifest XML on as
     * [YtStream.isDashManifest]. If the manifest cannot be generated the stream is
     * dropped: an OTF URL fed to a progressive source would fail at playback.
     * A missing format just means "unknown type".
     */
    private fun Stream.toYtStream(durationSec: Long): YtStream? {
        val content = this.content
        if (content.isBlank()) return null
        val mime = format?.mimeType ?: ""
        return when (this) {
            is VideoStream -> {
                // getResolution()/isVideoOnly(): the same-named fields are
                // deprecated in the extractor in favour of these methods.
                val res = resolutionOf(getResolution())
                if (isUrl) YtStream(content, mime, res, isVideoOnly(), 0)
                else dashStream(content, mime, res, isVideoOnly(), 0, durationSec)
            }
            is AudioStream -> {
                if (isUrl) YtStream(content, mime, 0, false, averageBitrate)
                else dashStream(content, mime, 0, false, averageBitrate, durationSec)
            }
            else -> null
        }
    }

    private fun Stream.dashStream(
        url: String,
        mime: String,
        resolution: Int,
        videoOnly: Boolean,
        bitrate: Int,
        durationSec: Long,
    ): YtStream? {
        // No itag, no manifest: the creator needs the itag's init/index ranges.
        val item = itagItem ?: return null
        val manifest = runCatching {
            YoutubeOtfDashManifestCreator.fromOtfStreamingUrl(url, item, durationSec)
        }.getOrNull() ?: return null
        return YtStream(manifest, mime, resolution, videoOnly, bitrate, isDashManifest = true)
    }

    private fun StreamInfoItem.toYtVideo(): YtVideo? {
        val id = videoIdFromUrl(url)
        if (id.isBlank()) return null
        val thumb = thumbnails.maxByOrNull { it.height }?.url ?: ""
        val views = viewCount.let { if (it < 0) "" else formatViewCount(it) }
        // Build 70 — the mockup's cards show the channel avatar and the
        // upload date under each thumbnail: both come straight from the
        // list item (largest avatar; YouTube's own relative date text —
        // never computed here, so it can never disagree with YouTube).
        val avatar = uploaderAvatars.maxByOrNull { it.height }?.url ?: ""
        return YtVideo(id, name, uploaderName ?: "", duration, thumb, views, uploaderUrl ?: "", isShortFormContent, avatar, textualUploadDate ?: "")
    }

    private fun formatViewCount(count: Long): String = when {
        count >= 1_000_000 -> "%.1fM views".format(count / 1_000_000.0)
        count >= 1_000 -> "%.1fK views".format(count / 1_000.0)
        else -> "$count views"
    }

    companion object {
        @Volatile private var initialized = false

        /** NewPipe.init is process-wide and must run once, before any service use. */
        @Synchronized
        fun initExtractorIfNeeded() {
            if (initialized) return
            NewPipe.init(OkHttpDownloader())
            initialized = true
        }
    }
}
