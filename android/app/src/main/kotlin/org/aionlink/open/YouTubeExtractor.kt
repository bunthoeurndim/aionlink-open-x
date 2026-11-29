package org.aionlink.open

import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.kiosk.KioskInfo
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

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

/** One search/trending result: everything the results list needs, nothing more. */
data class YtVideo(
    val id: String,
    val title: String,
    val uploader: String,
    val durationSec: Long,
    val thumbnailUrl: String,
    val viewCountText: String,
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
)

/** What ExoPlayer gets: a progressive stream (video+audio in one URL), or a
 * video-only URL merged with an audio-only URL. */
data class PlaybackSources(
    val videoUrl: String,
    val videoMimeType: String,
    val audioUrl: String?,
    val audioMimeType: String?,
)

/**
 * Pick what to play. Prefer a progressive (video+audio) stream at or below [maxHeight]
 * — the car screen is 960 px high and the encoder is already the thermal bottleneck, so
 * 720p is the cap. Fall back to the lowest progressive stream above the cap, then to a
 * video-only + audio-only merge. Pure function: no extractor, no Android, unit-tested.
 */
fun pickPlaybackSources(
    video: List<YtStream>,
    audio: List<YtStream>,
    maxHeight: Int = 720,
): PlaybackSources? {
    val progressive = video.filter { !it.isVideoOnly && it.resolution in 1..maxHeight }
        .maxByOrNull { it.resolution }
        ?: video.filter { !it.isVideoOnly }.minByOrNull { it.resolution }
    if (progressive != null) {
        return PlaybackSources(progressive.url, progressive.mimeType, null, null)
    }
    val videoOnly = video.filter { it.isVideoOnly && it.resolution in 1..maxHeight }
        .maxByOrNull { it.resolution }
        ?: video.filter { it.isVideoOnly }.minByOrNull { it.resolution }
    val audioOnly = audio.maxByOrNull { it.bitrate }
    if (videoOnly != null && audioOnly != null) {
        return PlaybackSources(videoOnly.url, videoOnly.mimeType, audioOnly.url, audioOnly.mimeType)
    }
    return null
}

/** Seconds to "4:32" / "1:05:30"; -1 (live / unknown) renders as "LIVE". Pure, unit-tested. */
fun formatDuration(seconds: Long): String {
    if (seconds < 0) return "LIVE"
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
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
    /** Video streams first, audio streams second, for one video id. */
    fun streams(videoId: String): Pair<List<YtStream>, List<YtStream>>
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

    override fun streams(videoId: String): Pair<List<YtStream>, List<YtStream>> {
        val service = ServiceList.YouTube
        val info = StreamInfo.getInfo(service, "https://www.youtube.com/watch?v=$videoId")
        // url and format are @Nullable on the extractor's Java API: a stream with no
        // URL is unplayable, so drop it; a missing format just means "unknown type".
        val video = info.videoStreams.mapNotNull {
            val url = it.url ?: return@mapNotNull null
            YtStream(url, it.format?.mimeType ?: "", resolutionOf(it.resolution), it.isVideoOnly, 0)
        }
        val audio = info.audioStreams.mapNotNull {
            val url = it.url ?: return@mapNotNull null
            YtStream(url, it.format?.mimeType ?: "", 0, false, it.averageBitrate)
        }
        return video to audio
    }

    private fun StreamInfoItem.toYtVideo(): YtVideo? {
        val id = videoIdFromUrl(url)
        if (id.isBlank()) return null
        val thumb = thumbnails.maxByOrNull { it.height }?.url ?: ""
        val views = viewCount.let { if (it < 0) "" else formatViewCount(it) }
        return YtVideo(id, name, uploaderName ?: "", duration, thumb, views)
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
