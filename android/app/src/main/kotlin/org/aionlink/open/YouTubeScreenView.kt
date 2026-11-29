package org.aionlink.open

import android.content.Context
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL

/**
 * Native YouTube screen, shown as an overlay on the dashboard (car virtual display and
 * phone preview alike). Classic views — no Compose here, the dashboard hosts are plain
 * FrameLayouts and the car display draws whatever view is on top.
 *
 * Layout, top to bottom: back button + search box, preset chips (the car has no
 * keyboard, so a tap on a chip searches without typing), the player, the now-playing
 * line, and a scrolling results list with thumbnails. In landscape (the car
 * virtual display is 1920x960, and the phone preview can rotate) it becomes
 * two-pane — player left, results right — via [relayout]; portrait stays stacked.
 * The host puts this view on top of the WebView inside the dashboard's fitted stage
 * (right of the rail, below the top chrome), positioned by [StageOverlay] from a rect
 * the page passes over the bridge — the rail stays visible and tappable beside it, so
 * the user can jump to another menu while a video plays and come back to it.
 *
 * Hiding the view never stops playback: [YouTubeSession] keeps the ExoPlayer, the
 * PlayerView is detached (audio continues), and showing the view again re-attaches
 * the same player, so the video resumes where it left off. No parked lock anywhere
 * on this screen: YouTube while driving is allowed (owner's rule).
 */
class YouTubeScreenView(
    context: Context,
    /** Called when the user taps "‹ Dashboard". The host hides this view. */
    private val onBack: () -> Unit,
) : FrameLayout(context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val playerView = PlayerView(context).apply {
        useController = true
        setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
    }
    private val searchBox = EditText(context).apply {
        hint = "Search YouTube"
        inputType = InputType.TYPE_CLASS_TEXT
        textSize = 20f
        setTextColor(Color.WHITE)
        setHintTextColor(Color.parseColor("#8E8E93"))
        setBackgroundColor(Color.parseColor("#222329"))
        setPadding(dp(16), dp(10), dp(16), dp(10))
    }
    private val statusText = TextView(context).apply {
        textSize = 16f
        setTextColor(Color.parseColor("#B9BCC6"))
    }
    private val nowPlayingText = TextView(context).apply {
        textSize = 18f
        setTypeface(null, Typeface.BOLD)
        setTextColor(Color.WHITE)
    }
    private val resultsBox = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
    }
    private var trendingLoaded = false
    private lateinit var bodyRow: LinearLayout
    private lateinit var leftCol: LinearLayout
    private lateinit var rightCol: LinearLayout
    private lateinit var resultsScroll: ScrollView

    init {
        setBackgroundColor(Color.parseColor("#101012"))
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            setPadding(dp(20), dp(16), dp(20), dp(16))
        }
        // Header: back + search.
        val header = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val back = Button(context).apply {
            text = "‹ Dashboard"
            textSize = 20f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#222329"))
            setOnClickListener { onBack() }
        }
        val go = Button(context).apply {
            text = "Search"
            textSize = 20f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#2FBF9A"))
            setOnClickListener { runSearch(searchBox.text.toString()) }
        }
        searchBox.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        searchBox.setOnEditorActionListener { _, _, _ -> runSearch(searchBox.text.toString()); true }
        header.addView(back)
        header.addView(searchBox)
        header.addView(go)
        root.addView(header)
        // Preset chips: the car has no keyboard, so these search without typing.
        val chips = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }
        val chipRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Trending" to null, "Music" to "music", "Kids songs" to "kids songs", "News" to "news", "Cartoons" to "cartoons").forEach { (label, query) ->
            val chip = Button(context).apply {
                text = label
                textSize = 18f
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.parseColor("#222329"))
                setOnClickListener {
                    if (query == null) loadTrending() else runSearch(query)
                }
            }
            chipRow.addView(chip)
        }
        chips.addView(chipRow)
        root.addView(chips)
        root.addView(statusText)
        // Body: player + now-playing in the left pane, results in the right pane.
        // relayout() switches it between stacked (portrait) and two-pane
        // (landscape) — see below.
        bodyRow = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            )
        }
        leftCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        // Player: fixed height in portrait; fills the left pane in landscape
        // (the 16:9 video letterboxes inside it).
        playerView.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(320),
        ).apply { topMargin = dp(12) }
        leftCol.addView(playerView)
        leftCol.addView(nowPlayingText.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) }
        })
        rightCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        resultsScroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
            )
            addView(resultsBox)
        }
        rightCol.addView(resultsScroll)
        bodyRow.addView(leftCol)
        bodyRow.addView(rightCol)
        root.addView(bodyRow)
        addView(root)
        relayout()
        YouTubeSession.onStateChanged = { renderNowPlaying() }
    }

    /**
     * Landscape two-pane (player left, results right); portrait stays stacked as
     * before. Called from init, from [show] (the configuration may have changed
     * while hidden) and from [onConfigurationChanged] (when the host handles
     * rotation instead of recreating — the manifest line for that is reported
     * with the build, not set here).
     */
    private fun relayout() {
        val landscape =
            resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (landscape) {
            bodyRow.orientation = LinearLayout.HORIZONTAL
            leftCol.layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f,
            )
            rightCol.layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f,
            ).apply { leftMargin = dp(16) }
            playerView.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            )
        } else {
            bodyRow.orientation = LinearLayout.VERTICAL
            leftCol.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            rightCol.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            ).apply { topMargin = dp(8) }
            playerView.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(320),
            ).apply { topMargin = dp(12) }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        relayout()
    }

    /** First show: trending, so the car screen is useful with no keyboard. */
    fun show() {
        relayout()
        visibility = View.VISIBLE
        YouTubeSession.attachView(playerView)
        if (!trendingLoaded) loadTrending()
        renderNowPlaying()
    }

    /** Hide only — playback continues as audio; [show] resumes the video. */
    fun hide() {
        YouTubeSession.detachView(playerView)
        visibility = View.GONE
    }

    fun release() {
        scope.cancel()
        YouTubeSession.detachView(playerView)
        YouTubeSession.release()
    }

    private fun loadTrending() {
        trendingLoaded = true
        statusText.text = "Loading trending…"
        YouTubeSession.loadTrending(
            onResult = { renderResults(it) },
            onError = { statusText.text = "YouTube is unavailable right now (${it}). Try a search." },
        )
    }

    private fun runSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        statusText.text = "Searching for “$q”…"
        resultsBox.removeAllViews()
        YouTubeSession.search(
            q,
            onResult = { renderResults(it) },
            onError = { statusText.text = "Search failed (${it}). Check the connection and try again." },
        )
    }

    private fun renderResults(videos: List<YtVideo>) {
        resultsBox.removeAllViews()
        if (videos.isEmpty()) {
            statusText.text = "No results."
            return
        }
        statusText.text = "${videos.size} results — tap one to play"
        videos.forEach { video ->
            resultsBox.addView(resultRow(video))
        }
    }

    private fun resultRow(video: YtVideo): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(8), dp(4), dp(8))
            setOnClickListener { play(video) }
        }
        val thumb = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(160), dp(90))
            setBackgroundColor(Color.parseColor("#222329"))
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        if (video.thumbnailUrl.isNotBlank()) {
            scope.launch {
                val bitmap = withContext(Dispatchers.IO) {
                    runCatching {
                        URL(video.thumbnailUrl).openConnection().apply {
                            connectTimeout = 8000
                            readTimeout = 8000
                        }.getInputStream().use { BitmapFactory.decodeStream(it) }
                    }.getOrNull()
                }
                if (bitmap != null) thumb.setImageBitmap(bitmap)
            }
        }
        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { leftMargin = dp(12) }
        }
        val title = TextView(context).apply {
            text = video.title
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 2
        }
        val meta = TextView(context).apply {
            text = listOf(video.uploader, formatDuration(video.durationSec), video.viewCountText)
                .filter { it.isNotBlank() }.joinToString(" · ")
            textSize = 15f
            setTextColor(Color.parseColor("#B9BCC6"))
        }
        texts.addView(title)
        texts.addView(meta)
        row.addView(thumb)
        row.addView(texts)
        return row
    }

    private fun play(video: YtVideo) {
        nowPlayingText.text = video.title
        statusText.text = "Loading “${video.title}”…"
        YouTubeSession.playVideo(context, video) { error ->
            statusText.text = "Could not play this video ($error)."
        }
    }

    private fun renderNowPlaying() {
        val video = YouTubeSession.currentVideo ?: return
        val state = if (YouTubeSession.isPlaying) "Playing" else "Paused"
        nowPlayingText.text = "$state — ${video.title}"
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
