package org.aionlink.open

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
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
 * Layout, like the official YouTube app: search at the top with category chips
 * underneath, then the player on the left and the video list on the right
 * ("Up next" — the related videos — once something plays). Under the player:
 * title, channel row (tap the name for the channel's videos), actions (Like,
 * Watch Later, Share), Quality / Speed, the description, and the comments.
 * There is NO "Back to dashboard" button: this screen already sits inside the
 * dashboard, and the rail beside it is the way back.
 *
 * What works WITHOUT a Google account (there is no sign-in in this build, by
 * design): search + suggestions, Trending and the preset chips, related
 * videos, comments (read-only), channel view, description, like/dislike
 * counts (shown, not posted), quality, playback speed, fullscreen, search
 * history on the phone, and a local Watch Later / liked list on the phone.
 * What is deliberately NOT here: Subscribe (needs an account), posting a
 * comment or a like (needs an account), and any synced history or liked
 * videos — those would need sign-in, so they are left out rather than
 * shown as dead buttons. A like here is a local bookmark only.
 *
 * The host puts this view on top of the WebView as a STANDALONE full-stage screen
 * (build 63, like Weather): the whole stage right of the rail, rail visible and
 * tappable beside it, no dashboard chrome floating over it — positioned by
 * [StageOverlay] from a rect the page passes over the bridge. Before build 63 it
 * sat embedded in the stage below the top chrome; the owner asked for the
 * standalone form, and the embedded rect is what left the Trending list cut off
 * at the right edge on the phone preview.
 *
 * Hiding the view never stops playback: [YouTubeSession] keeps the ExoPlayer, the
 * PlayerView is detached (audio continues), and showing the view again re-attaches
 * the same player, so the video resumes where it left off. No parked lock anywhere
 * on this screen: YouTube while driving is allowed (owner's rule).
 */
/**
 * Build 68 — a PlayerView that lets the screen see every touch in its
 * subtree. Build 67 put an OnTouchListener on exo_content_frame, which
 * never fires: the frame is not clickable (no android:clickable in the
 * media3-ui 1.7.1 layout, PlayerView never makes it clickable, and
 * AspectRatioFrameLayout adds no touch handling), and Android only calls
 * an OnTouchListener on a clickable view — and even a clickable frame
 * would lose the stream to its clickable surface child, which claims
 * ACTION_DOWN first. dispatchTouchEvent on the PlayerView itself sees
 * every event before any child, so the gesture detector and the swipe
 * tracker are fed here; super.dispatchTouchEvent keeps all existing
 * behaviour (controller buttons, tap-to-show, surface clicks).
 */
private class GesturePlayerView(context: Context) : PlayerView(context) {
    var onPlayerTouch: ((MotionEvent) -> Unit)? = null
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        onPlayerTouch?.invoke(event)
        return super.dispatchTouchEvent(event)
    }
}

class YouTubeScreenView(
    context: Context,
) : FrameLayout(context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val uiHandler = Handler(Looper.getMainLooper())
    private val playerView = GesturePlayerView(context).apply {
        useController = true
        setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
        // The styled controller's own fullscreen button is dead unless a
        // listener is set (build 64 audit: build 62 claimed fullscreen,
        // but only the custom button below was wired). It toggles the same
        // fullscreen as the custom button.
        setFullscreenButtonClickListener { setFullscreen(!isFullscreen) }
        // Build 68: gestures are fed from dispatchTouchEvent (see
        // GesturePlayerView) — the build-67 content-frame listener never
        // received a touch.
        onPlayerTouch = { event ->
            playerGestureDetector.onTouchEvent(event)
            feedSwipe(event)
        }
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
    private val suggestBox = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        setBackgroundColor(Color.parseColor("#1A1B20"))
    }
    private val statusText = TextView(context).apply {
        textSize = 16f
        setTextColor(Color.parseColor("#B9BCC6"))
    }
    /* Build 63: the player is a black box until a video is tapped — on the
       phone preview that read as a broken player ("12 results — tap one to
       play" over black). The placeholder says what to do instead, and hides
       the moment a video starts (play()) or when the screen re-opens with a
       video already loaded (show()). */
    private val emptyPlayerText = TextView(context).apply {
        text = "Tap a video to play"
        textSize = 18f
        setTextColor(Color.parseColor("#8E8E93"))
        gravity = Gravity.CENTER
    }
    private val nowPlayingText = TextView(context).apply {
        textSize = 18f
        setTypeface(null, Typeface.BOLD)
        setTextColor(Color.WHITE)
    }
    private val channelRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        visibility = View.GONE
    }
    private val channelNameText = TextView(context).apply {
        textSize = 17f
        setTypeface(null, Typeface.BOLD)
        setTextColor(Color.WHITE)
    }
    private val channelSubsText = TextView(context).apply {
        textSize = 15f
        setTextColor(Color.parseColor("#B9BCC6"))
    }
    private val actionsRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        visibility = View.GONE
    }
    private val likeButton = Button(context).apply {
        textSize = 16f
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.parseColor("#222329"))
    }
    private val dislikeText = TextView(context).apply {
        textSize = 16f
        setTextColor(Color.parseColor("#B9BCC6"))
        setPadding(dp(12), dp(8), dp(12), dp(8))
    }
    private val watchLaterButton = Button(context).apply {
        textSize = 16f
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.parseColor("#222329"))
    }
    private val shareButton = Button(context).apply {
        text = "Share"
        textSize = 16f
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.parseColor("#222329"))
    }
    private val optionsRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        visibility = View.GONE
    }
    private val qualityButton = Button(context).apply {
        textSize = 16f
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.parseColor("#222329"))
    }
    private val speedButton = Button(context).apply {
        text = "Speed: 1x"
        textSize = 16f
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.parseColor("#222329"))
    }
    /* Build 67: NO custom fullscreen button here. The PlayerView styled
       controller's own fullscreen button is the ONE fullscreen toggle
       (wired since build 64): the options-row "Fullscreen" button only
       ever entered, and the "Exit fullscreen" overlay only ever exited,
       so the screen had three fullscreen controls and none of them
       covered the whole display. Both custom buttons are deleted. */
    /* Build 64 — full official-style transport (audit: build 62's screen
       had NO working Next/Prev — the PlayerView controller hides its own
       next/prev buttons for a single-item player — and NO volume control
       at all, and NO subtitles. These are native buttons in their own row
       under the player, shown when a video starts; each one really acts
       (Next/Prev step the list, the slider drives the player volume,
       Subtitles opens the language picker). */
    private val transportRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        visibility = View.GONE
    }
    private val prevButton = Button(context).apply {
        text = "‹ Prev"
        textSize = 16f
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.parseColor("#222329"))
    }
    private val nextButton = Button(context).apply {
        text = "Next ›"
        textSize = 16f
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.parseColor("#222329"))
    }
    private val subtitlesButton = Button(context).apply {
        text = "Subtitles: Off"
        textSize = 16f
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.parseColor("#222329"))
    }
    private val volumeLabel = TextView(context).apply {
        text = "Vol"
        textSize = 16f
        setTextColor(Color.WHITE)
        setPadding(dp(12), dp(8), dp(4), dp(8))
    }
    private val volumeSlider = SeekBar(context).apply {
        max = 100
        progress = (YouTubeSession.playerVolume * 100).toInt()
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    }
    private val descText = TextView(context).apply {
        textSize = 15f
        setTextColor(Color.parseColor("#D7D9DF"))
        maxLines = 3
    }
    private val descToggle = Button(context).apply {
        text = "Show more"
        textSize = 15f
        setTextColor(Color.parseColor("#8AB4F8"))
        setBackgroundColor(Color.TRANSPARENT)
        visibility = View.GONE
    }
    private val commentsHeader = Button(context).apply {
        textSize = 16f
        setTypeface(null, Typeface.BOLD)
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.TRANSPARENT)
        gravity = Gravity.START
        visibility = View.GONE
    }
    private val commentsBox = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
    }
    private val channelBackButton = Button(context).apply {
        text = "‹ Back to video"
        textSize = 16f
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.parseColor("#222329"))
        visibility = View.GONE
    }
    /** Chrome buttons re-texted by [refreshLanguage], with their English label. */
    private val chromeButtons = mutableListOf<Pair<Button, String>>()

    private val rightHeader = TextView(context).apply {
        textSize = 18f
        setTypeface(null, Typeface.BOLD)
        setTextColor(Color.WHITE)
    }
    private val resultsBox = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
    }
    private var trendingLoaded = false
    /**
     * Build 67: true fullscreen covers the WHOLE display — the host
     * expands this view to the full stage (car) / full screen (preview)
     * when it changes, through [onFullscreenChanged]. The old
     * "fullscreen" only filled this view's own rect (right of the rail,
     * with the root's padding and the search bar and chips still showing
     * above the player), which is why it never looked full screen.
     * Read by the hosts, so Android back exits fullscreen first instead
     * of leaving the screen.
     */
    var isFullscreen = false
        private set

    /** The host re-lays this view out when fullscreen changes (see above). */
    var onFullscreenChanged: ((Boolean) -> Unit)? = null
    private var commentsLoaded = false
    private var commentsOpen = false
    private var descOpen = false
    private var inChannel = false
    private var suggestRunnable: Runnable? = null
    /* Build 67 gestures (swipe + double-tap, official-app style): the
       tap/double-tap detector and the swipe tracker. Build 68: both are
       fed from the PlayerView's dispatchTouchEvent (see GesturePlayerView)
       — the build-67 listener on exo_content_frame never received a touch,
       so neither the swipe nor the tap/double-tap ever fired on a device. */
    private lateinit var playerGestureDetector: GestureDetector
    private val swipeTracker = PlayerSwipeTracker()

    private val playerGestureListener = object : GestureDetector.SimpleOnGestureListener() {
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            // A single tap toggles play/pause — with the detector's own
            // double-tap timeout behind it, so a double-tap never also
            // toggles. The controller's visibility toggles separately
            // (PlayerView's own tap handling), as before.
            if (YouTubeSession.currentVideo == null) return false
            togglePlayPause()
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            val video = YouTubeSession.currentVideo ?: return false
            val zone = doubleTapZone(e.x, playerView.width.toFloat())
            if (zone == DoubleTapZone.CENTER) {
                togglePlayPause()
                return true
            }
            val target = doubleTapSeekTarget(
                zone,
                (YouTubeSession.positionMs / 1000L).toInt(),
                (YouTubeSession.durationMs / 1000L).toInt(),
            )
            YouTubeSession.seekTo(target)
            showSeekFeedback(zone)
            return true
        }
    }
    /** "−10s" / "+10s" feedback, shown briefly on a double-tap seek. */
    private val seekBackText = TextView(context).apply {
        text = "−10s"
        textSize = 28f
        setTypeface(null, Typeface.BOLD)
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setBackgroundColor(Color.parseColor("#80000000"))
        setPadding(dp(24), dp(16), dp(24), dp(16))
        visibility = View.GONE
    }
    private val seekForwardText = TextView(context).apply {
        text = "+10s"
        textSize = 28f
        setTypeface(null, Typeface.BOLD)
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setBackgroundColor(Color.parseColor("#80000000"))
        setPadding(dp(24), dp(16), dp(24), dp(16))
        visibility = View.GONE
    }
    /** "Swipe up for fullscreen", shown once, the first time a video plays. */
    private val swipeHintText = TextView(context).apply {
        text = "Swipe up for fullscreen"
        textSize = 18f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setBackgroundColor(Color.parseColor("#CC17181C"))
        setPadding(dp(20), dp(12), dp(20), dp(12))
        visibility = View.GONE
    }
    /* Build 65: the Quality / Speed / Subtitles pickers are AlertDialogs —
       window-level dialogs owned by the Activity, NOT children of this
       view. Hiding the view used to leave an open picker on top of every
       other menu (the view went GONE, the dialog stayed). Track the open
       one and dismiss it in hide()/release(), and hide the PlayerView
       controller too (its own settings popup is window-level as well). */
    private var activeDialog: AlertDialog? = null
    private fun showDialog(builder: AlertDialog.Builder): AlertDialog {
        activeDialog?.dismiss()
        val dialog = builder.create()
        dialog.setOnDismissListener { if (activeDialog === dialog) activeDialog = null }
        activeDialog = dialog
        dialog.show()
        return dialog
    }
    private fun dismissActiveDialog() {
        try { activeDialog?.dismiss() } catch (_: Exception) { }
        activeDialog = null
    }
    private lateinit var bodyRow: LinearLayout
    private lateinit var leftCol: LinearLayout
    private lateinit var rightCol: LinearLayout
    private lateinit var infoScroll: ScrollView
    private lateinit var resultsScroll: ScrollView
    private lateinit var playerWrap: FrameLayout
    /* Build 67: fullscreen hides the header, chips and status too (not
       just the details/list columns) and drops the root padding, so the
       player truly fills the view. These were locals in init; they are
       fields now so relayout() can reach them. */
    private lateinit var rootLayout: LinearLayout
    private lateinit var headerRow: LinearLayout
    private lateinit var chipsRow: HorizontalScrollView

    init {
        setBackgroundColor(Color.parseColor("#101012"))
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            setPadding(dp(20), dp(16), dp(20), dp(16))
        }
        rootLayout = root
        // Header: search only — no back button: this screen IS inside the
        // dashboard, and the rail beside it is the way back.
        val header = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        headerRow = header
        val go = Button(context).apply {
            text = "Search"
            textSize = 20f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#2FBF9A"))
            setOnClickListener { runSearch(searchBox.text.toString()) }
        }
        chromeButtons += go to "Search"
        searchBox.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        searchBox.setOnEditorActionListener { _, _, _ -> runSearch(searchBox.text.toString()); true }
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                suggestRunnable?.let { uiHandler.removeCallbacks(it) }
                val q = s?.toString() ?: ""
                if (q.isEmpty()) {
                    renderHistoryRows()
                    return
                }
                val r = Runnable {
                    YouTubeSession.suggest(q) { list -> renderSuggestRows(list) }
                }
                suggestRunnable = r
                uiHandler.postDelayed(r, 300)
            }
        })
        searchBox.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                if (searchBox.text.isEmpty()) renderHistoryRows() else renderSuggestRows(emptyList())
            } else {
                suggestRunnable?.let { uiHandler.removeCallbacks(it) }
            }
        }
        header.addView(searchBox)
        header.addView(go)
        root.addView(header)
        root.addView(suggestBox)
        // Preset chips: the car has no keyboard, so these search without typing.
        val chips = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }
        chipsRow = chips
        val chipRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Trending" to null, "Music" to "music", "Kids songs" to "kids songs", "News" to "news", "Cartoons" to "cartoons").forEach { (label, query) ->
            val chip = Button(context).apply {
                text = label
                textSize = 18f
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.parseColor("#222329"))
                setOnClickListener {
                    hideSuggestBox()
                    if (query == null) loadTrending() else runSearch(query)
                }
            }
            chromeButtons += chip to label
            chipRow.addView(chip)
        }
        val libraryChip = Button(context).apply {
            text = "Library"
            textSize = 18f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#222329"))
            setOnClickListener { hideSuggestBox(); showLibrary() }
        }
        chromeButtons += libraryChip to "Library"
        chipRow.addView(libraryChip)
        chips.addView(chipRow)
        root.addView(chips)
        root.addView(statusText)
        // Body: player + video details on the left, the list on the right.
        // relayout() switches it between stacked (portrait) and two-pane
        // (landscape) — see below — and fullscreen (player only).
        bodyRow = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            )
        }
        leftCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        playerWrap = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(320),
            ).apply { topMargin = dp(12) }
        }
        playerWrap.addView(playerView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        playerWrap.addView(emptyPlayerText, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        // Build 67: double-tap feedback on the tapped side, and the
        // one-time swipe hint, both floating over the player.
        playerWrap.addView(seekBackText, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.START))
        playerWrap.addView(seekForwardText, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.END))
        playerWrap.addView(swipeHintText, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM).apply {
            bottomMargin = dp(72)
        })
        leftCol.addView(playerWrap)
        // Video details, scrollable under the player: title, channel, actions,
        // quality/speed/fullscreen, description, comments.
        val infoBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        infoBox.addView(nowPlayingText.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) }
        })
        channelRow.addView(channelNameText.apply {
            setOnClickListener { openChannel() }
        })
        channelRow.addView(channelSubsText.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = dp(8) }
        })
        infoBox.addView(channelRow)
        infoBox.addView(channelBackButton.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) }
            setOnClickListener { exitChannel() }
        })
        actionsRow.addView(likeButton)
        actionsRow.addView(dislikeText)
        actionsRow.addView(watchLaterButton)
        actionsRow.addView(shareButton)
        infoBox.addView(actionsRow.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) }
        })
        optionsRow.addView(qualityButton)
        optionsRow.addView(speedButton)
        infoBox.addView(optionsRow.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) }
        })
        // Build 64 transport row: Prev / Next / Subtitles / volume slider.
        transportRow.addView(prevButton)
        transportRow.addView(nextButton)
        transportRow.addView(subtitlesButton)
        transportRow.addView(volumeLabel)
        transportRow.addView(volumeSlider)
        infoBox.addView(transportRow.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) }
        })
        infoBox.addView(descText.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12) }
        })
        infoBox.addView(descToggle)
        infoBox.addView(commentsHeader.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12) }
            setOnClickListener { toggleComments() }
        })
        infoBox.addView(commentsBox)
        infoScroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            ).apply { topMargin = dp(4) }
            addView(infoBox)
        }
        leftCol.addView(infoScroll)
        rightCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        rightCol.addView(rightHeader)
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
        likeButton.setOnClickListener { toggleLike() }
        watchLaterButton.setOnClickListener { toggleWatchLater() }
        shareButton.setOnClickListener { shareCurrent() }
        qualityButton.setOnClickListener { pickQuality() }
        speedButton.setOnClickListener { pickSpeed() }
        // Build 64 transport: Next/Prev step the list the screen last
        // rendered (same list the dashboard pill steps); a dead end says
        // so instead of silently doing nothing.
        prevButton.setOnClickListener {
            if (!YouTubeSession.playPrev(context)) toast("No previous video in this list")
        }
        nextButton.setOnClickListener {
            if (!YouTubeSession.playNext(context)) toast("No next video in this list")
        }
        subtitlesButton.setOnClickListener { pickSubtitles() }
        volumeSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) YouTubeSession.setVolume(progress / 100f)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        descToggle.setOnClickListener {
            descOpen = !descOpen
            descText.maxLines = if (descOpen) Int.MAX_VALUE else 3
            descToggle.text = if (descOpen) "Show less" else "Show more"
        }
        relayout()
        YouTubeSession.onStateChanged = { renderNowPlaying() }
        YouTubeSession.onErrorMessage = { statusText.text = it }
        // Build 66: hide the PlayerView's built-in settings gear once the
        // controller view exists (see hideBuiltInSettingsButton).
        playerView.post { hideBuiltInSettingsButton() }
        // Build 67: swipe up/down + double-tap seek on the player surface.
        // Build 68: fed from GesturePlayerView.dispatchTouchEvent, not from
        // a content-frame listener (which never fired).
        playerGestureDetector = GestureDetector(context, playerGestureListener)
    }

    /** Build 68: feed one touch event to the swipe tracker; a recognised swipe toggles fullscreen. */
    private fun feedSwipe(event: MotionEvent) {
        if (YouTubeSession.currentVideo == null) return
        val swipe = swipeTracker.feed(
            event.actionMasked, event.x, event.y,
            playerView.width.toFloat(), playerView.height.toFloat(),
            dp(80).toFloat(),
        ) ?: return
        when (swipe) {
            PlayerSwipe.UP -> if (!isFullscreen) setFullscreen(true)
            PlayerSwipe.DOWN -> if (isFullscreen) setFullscreen(false)
        }
    }

    private fun togglePlayPause() {
        if (YouTubeSession.isPlaying) YouTubeSession.pause() else YouTubeSession.play()
    }

    /** "−10s" / "+10s" on the tapped side, fading out after a beat. */
    private fun showSeekFeedback(zone: DoubleTapZone) {
        val view = when (zone) {
            DoubleTapZone.SEEK_BACK -> seekBackText
            DoubleTapZone.SEEK_FORWARD -> seekForwardText
            DoubleTapZone.CENTER -> return
        }
        val other = if (view === seekBackText) seekForwardText else seekBackText
        other.visibility = View.GONE
        view.alpha = 1f
        view.visibility = View.VISIBLE
        view.animate().alpha(0f).setStartDelay(450).setDuration(350)
            .withEndAction { view.visibility = View.GONE }
            .start()
    }

    /**
     * "Swipe up for fullscreen", once — the first time a video actually
     * plays. The flag lives in the phone's local library prefs, so she
     * sees it exactly once, not on every video.
     */
    private fun maybeShowSwipeHint() {
        if (!YouTubeSession.isPlaying) return
        if (YouTubeLibrary.swipeHintShown()) return
        YouTubeLibrary.markSwipeHintShown()
        swipeHintText.alpha = 1f
        swipeHintText.visibility = View.VISIBLE
        swipeHintText.animate().alpha(0f).setStartDelay(2500).setDuration(500)
            .withEndAction { swipeHintText.visibility = View.GONE }
            .start()
    }

    /**
     * Build 66: hide the PlayerView's built-in settings (gear) button.
     * Its Speed/Audio popup is a window-level PopupWindow that does not
     * dismiss on gear re-tap or outside tap in the car — it stuck over
     * "Up next" in Naomi's build-65 photo. Speed / quality / subtitles
     * live on our own buttons below the player (AlertDialog pickers,
     * which dismiss on choice, outside tap and back, and which build 65
     * already dismisses on hide). Media3 1.7.1 has no
     * setShowSettingsButton, so the gear view itself is hidden (id
     * exo_settings, present in the media3-ui AAR). The controller view
     * is inflated by the time show() runs; the post() from init covers
     * the first open.
     */
    private fun hideBuiltInSettingsButton() {
        try {
            playerView.findViewById<View>(androidx.media3.ui.R.id.exo_settings)?.visibility = View.GONE
        } catch (_: Exception) {
        }
    }

    /**
     * Landscape two-pane (player left, list right); portrait stays stacked.
     * Fullscreen hides everything but the player — and, build 67, the
     * header, chips and status too, with the root padding dropped, so the
     * player truly fills the view. The HOST expands the view to the whole
     * display on top of this (see [onFullscreenChanged]); relayout alone
     * only ever filled this view's own rect, which is why build 66's
     * fullscreen still showed the rail beside it and a frame around it.
     * Called from init, from [show] (the configuration may have changed
     * while hidden) and from [onConfigurationChanged] (when the host
     * handles rotation instead of recreating — the manifest line for that
     * is reported with the build, not set here).
     */
    private fun relayout() {
        val landscape =
            resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (isFullscreen) {
            headerRow.visibility = View.GONE
            chipsRow.visibility = View.GONE
            statusText.visibility = View.GONE
            suggestBox.visibility = View.GONE
            rootLayout.setPadding(0, 0, 0, 0)
            bodyRow.orientation = LinearLayout.VERTICAL
            leftCol.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
            )
            playerWrap.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
            ).apply { topMargin = 0 }
            infoScroll.visibility = View.GONE
            rightCol.visibility = View.GONE
            return
        }
        headerRow.visibility = View.VISIBLE
        chipsRow.visibility = View.VISIBLE
        statusText.visibility = View.VISIBLE
        rootLayout.setPadding(dp(20), dp(16), dp(20), dp(16))
        infoScroll.visibility = View.VISIBLE
        rightCol.visibility = View.VISIBLE
        if (landscape) {
            bodyRow.orientation = LinearLayout.HORIZONTAL
            leftCol.layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f,
            )
            rightCol.layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f,
            ).apply { leftMargin = dp(16) }
            playerWrap.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 2f,
            ).apply { topMargin = dp(12) }
            // The details scroll takes the column's remaining third.
            infoScroll.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            ).apply { topMargin = dp(4) }
        } else {
            bodyRow.orientation = LinearLayout.VERTICAL
            leftCol.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            rightCol.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            ).apply { topMargin = dp(8) }
            playerWrap.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(320),
            ).apply { topMargin = dp(12) }
            /* The column is WRAP_CONTENT in portrait, so a weighted scroll
               would measure 0 — give the details a fixed scrolling height. */
            infoScroll.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(300),
            ).apply { topMargin = dp(4) }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        relayout()
    }

    private fun setFullscreen(on: Boolean) {
        if (on == isFullscreen) return
        isFullscreen = on
        // The controller's own fullscreen button is the ONE toggle: keep
        // its icon (enter/exit) in step with the state.
        try { playerView.setFullscreenButtonState(on) } catch (_: Exception) { }
        // The host expands this view to the whole display (or restores
        // it); relayout fills the view itself.
        onFullscreenChanged?.invoke(on)
        relayout()
    }

    /** Exit fullscreen from outside the player (Android back, swipe down). */
    fun exitFullscreen() = setFullscreen(false)

    /**
     * Re-text the chrome in the saved dashboard language (build 68).
     * Only the five strings with an exact dashboard-dictionary entry
     * translate — "Search", "Show less", "Music", "News", "Up next" —
     * everything else stays English; no translation is ever invented.
     * Called from [show], and live from the dashboard's language switch
     * via the bridge's onLanguageChanged (the host posts it to main).
     */
    fun refreshLanguage() {
        val lang = DashboardLanguage.get(context)
        chromeButtons.forEach { (b, en) -> b.text = youtubeChrome(en, lang) }
        descToggle.text = if (descOpen) youtubeChrome("Show less", lang) else "Show more"
        val h = rightHeader.text.toString()
        if (h == "Up next" || h == "បន្ទាប់") rightHeader.text = youtubeChrome("Up next", lang)
    }

    /** First show: trending, so the car screen is useful with no keyboard. */
    fun show() {
        relayout()
        refreshLanguage()
        visibility = View.VISIBLE
        YouTubeSession.attachView(playerView)
        hideBuiltInSettingsButton()
        emptyPlayerText.visibility = if (YouTubeSession.currentVideo == null) View.VISIBLE else View.GONE
        if (YouTubeSession.currentVideo != null) {
            transportRow.visibility = View.VISIBLE
            volumeSlider.progress = (YouTubeSession.playerVolume * 100).toInt()
        }
        if (!trendingLoaded) loadTrending()
        renderNowPlaying()
    }

    /** Hide only — playback continues as audio; [show] resumes the video.
     * Build 65: an open settings picker (Quality / Speed / Subtitles) is
     * dismissed here, and the player controller hidden, so NOTHING visual
     * from YouTube can linger on top of the next menu. Build 67: leaving
     * fullscreen too — a hidden view must never come back fullscreen. */
    fun hide() {
        if (isFullscreen) setFullscreen(false)
        dismissActiveDialog()
        try { playerView.hideController() } catch (_: Exception) { }
        YouTubeSession.detachView(playerView)
        visibility = View.GONE
    }

    fun release() {
        dismissActiveDialog()
        scope.cancel()
        YouTubeSession.detachView(playerView)
        YouTubeSession.release()
    }

    private fun loadTrending() {
        trendingLoaded = true
        statusText.text = "Loading trending…"
        YouTubeSession.loadTrending(
            onResult = { renderResults(it, "Trending"); maybeShowRecommended() },
            onError = { statusText.text = "YouTube is unavailable right now (${it}). Try a search." },
        )
    }

    /**
     * Build 65 — history-based suggestions on the YouTube home: when the
     * phone has a watch history, the most recent watched video's related
     * videos (re-ranked with the history) go on top of Trending as
     * "Recommended for you". With no history there is no section — the
     * screen never fakes one. Skipped while a video is playing, so the
     * details load cannot clobber the playing video's details.
     */
    private fun maybeShowRecommended() {
        if (YouTubeSession.currentVideo != null) return
        val last = YouTubeSession.watchHistory().firstOrNull() ?: return
        YouTubeSession.loadDetails(last,
            onResult = { details ->
                // The user may have moved on (search, another video) since
                // the call started — only prepend while Trending is showing.
                if (rightHeader.text != "Trending") return@loadDetails
                val ranked = YouTubeSession.rankedRelated(last, details)
                val picks = ranked.videos.filter { it.id != last.id }.take(4)
                if (picks.isEmpty()) return@loadDetails
                resultsBox.addView(sectionLabel("Recommended for you"), 0)
                picks.forEachIndexed { i, v -> resultsBox.addView(resultRow(v), i + 1) }
            },
            onError = { /* no recommendations — Trending stands on its own */ },
        )
    }

    private fun runSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        hideSuggestBox()
        searchBox.clearFocus()
        YouTubeSession.recordSearch(q)
        statusText.text = "Searching for “$q”…"
        resultsBox.removeAllViews()
        YouTubeSession.search(
            q,
            onResult = { renderResults(it, "Results for “$q”") },
            onError = { statusText.text = "Search failed (${it}). Check the connection and try again." },
        )
    }

    /** Suggestions under the search box (YouTube's own list); empty when none. */
    private fun renderSuggestRows(list: List<String>) {
        if (!searchBox.hasFocus()) return
        suggestBox.removeAllViews()
        if (list.isEmpty()) { suggestBox.visibility = View.GONE; return }
        list.take(6).forEach { s ->
            suggestBox.addView(suggestRow(s) { runSearch(s) })
        }
        suggestBox.visibility = View.VISIBLE
    }

    /** Past searches on this phone, under the search box while it is empty. */
    private fun renderHistoryRows() {
        if (!searchBox.hasFocus()) return
        suggestBox.removeAllViews()
        val history = YouTubeSession.searchHistory()
        if (history.isEmpty()) { suggestBox.visibility = View.GONE; return }
        history.forEach { h ->
            suggestBox.addView(suggestRow(h) { runSearch(h) })
        }
        val clear = TextView(context).apply {
            text = "Clear search history"
            textSize = 16f
            setTextColor(Color.parseColor("#8AB4F8"))
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener {
                YouTubeSession.clearSearchHistory()
                suggestBox.visibility = View.GONE
            }
        }
        suggestBox.addView(clear)
        suggestBox.visibility = View.VISIBLE
    }

    private fun suggestRow(text: String, onTap: () -> Unit): View {
        return TextView(context).apply {
            this.text = text
            textSize = 18f
            setTextColor(Color.WHITE)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener { onTap() }
        }
    }

    private fun hideSuggestBox() {
        suggestRunnable?.let { uiHandler.removeCallbacks(it) }
        suggestBox.visibility = View.GONE
    }

    private fun renderResults(videos: List<YtVideo>, header: String) {
        // Leaving the channel view re-renders the video details (which also
        // re-points the Next/Prev list at the related videos) — so drop the
        // channel first, THEN claim the list for this render.
        exitChannel()
        YouTubeSession.currentList = videos
        rightHeader.text = header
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

    /** The local Library: Watch Later and liked videos, both on this phone only. */
    private fun showLibrary() {
        exitChannel()
        rightHeader.text = "Library — on this phone"
        resultsBox.removeAllViews()
        statusText.text = "Saved on this phone — nothing leaves the device"
        val later = YouTubeSession.watchLaterVideos()
        val liked = YouTubeSession.likedVideos()
        val history = YouTubeSession.watchHistory()
        /* Build 65 — watch history, on this phone only: what she played,
           most recent first. It is the basis for the history-based "Up
           next" suggestions, and the screen says so when it is empty
           instead of showing a blank list. */
        resultsBox.addView(sectionLabel("Watch history"))
        if (history.isEmpty()) {
            resultsBox.addView(TextView(context).apply {
                text = "No watch history yet — videos you play will appear here, and shape your recommendations."
                textSize = 16f
                setTextColor(Color.parseColor("#B9BCC6"))
                setPadding(dp(4), dp(12), dp(4), dp(12))
            })
        } else {
            history.take(10).forEach { resultsBox.addView(resultRow(it)) }
            resultsBox.addView(TextView(context).apply {
                text = "Clear watch history"
                textSize = 16f
                setTextColor(Color.parseColor("#8AB4F8"))
                setPadding(dp(4), dp(12), dp(4), dp(12))
                setOnClickListener {
                    YouTubeSession.clearWatchHistory()
                    showLibrary()
                }
            })
        }
        if (later.isEmpty() && liked.isEmpty()) {
            resultsBox.addView(TextView(context).apply {
                text = "Nothing saved yet — tap “+ Watch Later” or “Like” on a video."
                textSize = 16f
                setTextColor(Color.parseColor("#B9BCC6"))
                setPadding(dp(4), dp(12), dp(4), dp(12))
            })
            return
        }
        if (later.isNotEmpty()) {
            resultsBox.addView(sectionLabel("Watch Later"))
            later.forEach { resultsBox.addView(resultRow(it)) }
        }
        if (liked.isNotEmpty()) {
            resultsBox.addView(sectionLabel("Liked"))
            liked.forEach { resultsBox.addView(resultRow(it)) }
        }
    }

    private fun sectionLabel(text: String): View = TextView(context).apply {
        this.text = text
        textSize = 17f
        setTypeface(null, Typeface.BOLD)
        setTextColor(Color.WHITE)
        setPadding(dp(4), dp(16), dp(4), dp(4))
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
        loadThumb(thumb, video.thumbnailUrl)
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

    private fun loadThumb(thumb: ImageView, url: String) {
        if (url.isBlank()) return
        scope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                runCatching {
                    URL(url).openConnection().apply {
                        connectTimeout = 8000
                        readTimeout = 8000
                    }.getInputStream().use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
            }
            if (bitmap != null) thumb.setImageBitmap(bitmap)
        }
    }

    private fun play(video: YtVideo) {
        hideSuggestBox()
        emptyPlayerText.visibility = View.GONE
        // Playing from the channel view leaves it (the new video's details
        // take over the under-player area when they load).
        inChannel = false
        channelBackButton.visibility = View.GONE
        nowPlayingText.text = video.title
        statusText.text = "Loading “${video.title}”…"
        // Build 64: the transport row (Prev/Next/Subtitles/volume) belongs
        // to the playing video — show it on play, with the session volume.
        transportRow.visibility = View.VISIBLE
        volumeSlider.progress = (YouTubeSession.playerVolume * 100).toInt()
        refreshTransport()
        commentsLoaded = false
        commentsOpen = false
        commentsBox.visibility = View.GONE
        commentsHeader.visibility = View.GONE
        descOpen = false
        descText.maxLines = 3
        descToggle.visibility = View.GONE
        YouTubeSession.playVideo(context, video) { error ->
            statusText.text = "Could not play this video ($error)."
        }
        // Details (description, counts, related) load behind the video.
        YouTubeSession.loadDetails(video,
            onResult = { renderDetails(video, it) },
            onError = { statusText.text = "Video details unavailable (${it})." },
        )
    }

    /** Fill the under-player area from the loaded details. */
    private fun renderDetails(video: YtVideo, details: YtDetails) {
        if (YouTubeSession.currentVideo?.id != video.id) return
        statusText.text = ""
        nowPlayingText.text = video.title
        // Channel row: name opens the channel view; subs only when reported.
        channelNameText.text = video.uploader.ifBlank { "YouTube" }
        val subs = formatShortCount(details.uploaderSubscriberCount)
        channelSubsText.text = if (subs.isBlank()) "" else "· $subs subscribers"
        channelRow.visibility = View.VISIBLE
        // Like is a LOCAL bookmark (no account): the count is YouTube's own,
        // the toggle only saves the video on this phone.
        refreshLikeButton(video, details.likeCount)
        val dis = formatShortCount(details.dislikeCount)
        dislikeText.text = if (dis.isBlank()) "Dislike" else "Dislike · $dis"
        watchLaterButton.text =
            if (YouTubeSession.isWatchLater(video.id)) "Saved" else "+ Watch Later"
        actionsRow.visibility = View.VISIBLE
        refreshQualityButton()
        speedButton.text = "Speed: ${speedLabel(YouTubeSession.playbackSpeed)}"
        optionsRow.visibility = View.VISIBLE
        // Description, collapsed to 3 lines with a Show more toggle.
        // Build 66: plain text, not the raw HTML YouTube sends (the car
        // showed the anchor tags themselves in Naomi's build-65 photo).
        val d = stripHtmlToPlainText(details.description)
        descText.text = if (d.isBlank()) "No description." else d
        descToggle.visibility = if (d.isBlank()) View.GONE else View.VISIBLE
        descToggle.text = "Show more"
        // Comments header: the count comes from the load below, so the header
        // reads "Comments" until the list arrives.
        commentsHeader.text = "Comments"
        commentsHeader.visibility = View.VISIBLE
        // "Up next": the related videos take over the right column, and
        // Next/Prev step through them. Build 65: the list is re-ranked with
        // the LOCAL watch history (rankedRelated) — same-channel and
        // same-topic videos she has watched before float up, already-watched
        // videos sink to the end — and the section it leans on is headed
        // "Because you watched …", the way the official app's history-based
        // suggestions read. With no matching history there is no
        // because-line, just "Up next".
        if (details.related.isNotEmpty()) {
            val ranked = YouTubeSession.rankedRelated(video, details)
            YouTubeSession.currentList = ranked.videos
            rightHeader.text = youtubeChrome("Up next", DashboardLanguage.get(context))
            resultsBox.removeAllViews()
            val because = ranked.becauseVideo
            if (because != null) {
                val becauseRows = ranked.videos.filter { v ->
                    v.id != video.id &&
                        (v.uploader.isNotBlank() && v.uploader == because.uploader ||
                            (topicWords(v.title) intersect topicWords(because.title)).isNotEmpty())
                }
                if (becauseRows.isNotEmpty()) {
                    resultsBox.addView(sectionLabel("Because you watched “${because.title}”"))
                    becauseRows.take(5).forEach { resultsBox.addView(resultRow(it)) }
                    val rest = ranked.videos.filter { it !in becauseRows }
                    if (rest.isNotEmpty()) {
                        resultsBox.addView(sectionLabel("More like this"))
                        rest.forEach { resultsBox.addView(resultRow(it)) }
                    }
                } else {
                    ranked.videos.forEach { resultsBox.addView(resultRow(it)) }
                }
            } else {
                ranked.videos.forEach { resultsBox.addView(resultRow(it)) }
            }
        }
        refreshTransport()
    }

    private fun refreshLikeButton(video: YtVideo, likeCount: Long) {
        val count = formatShortCount(likeCount)
        val liked = YouTubeSession.isLiked(video.id)
        likeButton.text = when {
            liked && count.isNotBlank() -> "Liked · $count"
            liked -> "Liked"
            count.isNotBlank() -> "Like · $count"
            else -> "Like"
        }
    }

    /** Like toggles the LOCAL liked list only — it never posts to YouTube. */
    private fun toggleLike() {
        val video = YouTubeSession.currentVideo ?: return
        YouTubeSession.toggleLiked(video)
        val details = YouTubeSession.currentDetails
        if (details != null) refreshLikeButton(video, details.likeCount)
        else likeButton.text = if (YouTubeSession.isLiked(video.id)) "Liked" else "Like"
    }

    private fun toggleWatchLater() {
        val video = YouTubeSession.currentVideo ?: return
        val saved = YouTubeSession.toggleWatchLater(video)
        watchLaterButton.text = if (saved) "Saved" else "+ Watch Later"
        toast(if (saved) "Saved to Watch Later on this phone" else "Removed from Watch Later")
    }

    private fun shareCurrent() {
        val video = YouTubeSession.currentVideo ?: return
        try {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, "https://www.youtube.com/watch?v=${video.id}")
            }
            context.startActivity(Intent.createChooser(send, "Share video"))
        } catch (_: Exception) {
            toast("Sharing is not available here")
        }
    }

    private fun refreshQualityButton() {
        val choices = YouTubeSession.availableQualities()
        qualityButton.text = if (choices.isEmpty()) {
            val res = YouTubeSession.videoResolution
            if (res > 0) "Quality: ${res}p" else "Quality: Auto"
        } else {
            "Quality: ${YouTubeSession.qualityLabel()}"
        }
    }

    private fun pickQuality() {
        val choices = YouTubeSession.availableQualities()
        if (choices.isEmpty()) {
            toast("Only one quality is available for this video")
            return
        }
        val labels = choices.map { if (it == 0) "Auto" else "${it}p" }.toTypedArray()
        val checked = choices.indexOf(YouTubeSession.qualityCap).coerceAtLeast(0)
        AlertDialog.Builder(context)
            .setTitle("Quality")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                YouTubeSession.setQuality(choices[which])
                refreshQualityButton()
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .let { showDialog(it) }
    }

    private fun speedLabel(speed: Float): String =
        if (speed == 1f) "1x" else speed.toString().removeSuffix(".0") + "x"

    private fun pickSpeed() {
        val speeds = floatArrayOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
        val labels = speeds.map { "Speed: ${speedLabel(it)}" }.toTypedArray()
        val checked = speeds.indexOfFirst { it == YouTubeSession.playbackSpeed }.coerceAtLeast(3)
        AlertDialog.Builder(context)
            .setTitle("Playback speed")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                YouTubeSession.setPlaybackSpeed(speeds[which])
                speedButton.text = "Speed: ${speedLabel(YouTubeSession.playbackSpeed)}"
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .let { showDialog(it) }
    }

    private fun toggleComments() {
        val video = YouTubeSession.currentVideo ?: return
        if (commentsOpen) {
            commentsOpen = false
            commentsBox.visibility = View.GONE
            commentsHeader.text = "Comments (${YouTubeSession.currentComments.size})"
            return
        }
        commentsOpen = true
        commentsBox.visibility = View.VISIBLE
        if (commentsLoaded) {
            commentsHeader.text = "Comments (${YouTubeSession.currentComments.size})"
            return
        }
        commentsHeader.text = "Comments — loading…"
        YouTubeSession.loadComments(video,
            onResult = {
                commentsLoaded = true
                commentsHeader.text = "Comments (${it.size})"
                renderComments(it)
            },
            onError = {
                commentsHeader.text = "Comments"
                commentsBox.removeAllViews()
                commentsBox.addView(TextView(context).apply {
                    text = "Comments are turned off for this video, or could not be loaded."
                    textSize = 15f
                    setTextColor(Color.parseColor("#B9BCC6"))
                    setPadding(dp(4), dp(8), dp(4), dp(8))
                })
            },
        )
    }

    private fun renderComments(comments: List<YtComment>) {
        commentsBox.removeAllViews()
        if (comments.isEmpty()) {
            commentsBox.addView(TextView(context).apply {
                text = "No comments yet."
                textSize = 15f
                setTextColor(Color.parseColor("#B9BCC6"))
                setPadding(dp(4), dp(8), dp(4), dp(8))
            })
            return
        }
        comments.forEach { c ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(4), dp(10), dp(4), dp(10))
            }
            val head = TextView(context).apply {
                text = listOf(c.author, c.dateText).filter { it.isNotBlank() }.joinToString(" · ") +
                    if (c.likeCount >= 0) " · ${formatShortCount(c.likeCount.toLong())} likes" else ""
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
            }
            val body = TextView(context).apply {
                text = (if (c.pinned) "Pinned — " else "") + c.text
                textSize = 15f
                setTextColor(Color.parseColor("#D7D9DF"))
            }
            row.addView(head)
            row.addView(body)
            commentsBox.addView(row)
        }
    }

    /** Open the channel view: header info under the player, its videos on the right. */
    private fun openChannel() {
        val video = YouTubeSession.currentVideo ?: return
        val url = YouTubeSession.currentDetails?.uploaderUrl?.takeIf { it.isNotBlank() }
            ?: video.uploaderUrl.takeIf { it.isNotBlank() }
            ?: return
        statusText.text = "Loading channel…"
        YouTubeSession.loadChannel(url,
            onResult = { renderChannel(it) },
            onError = { statusText.text = "Channel unavailable (${it})." },
        )
    }

    private fun renderChannel(channel: YtChannel) {
        inChannel = true
        statusText.text = ""
        channelBackButton.visibility = View.VISIBLE
        val subs = formatShortCount(channel.subscriberCount)
        channelNameText.text = channel.name
        channelSubsText.text = if (subs.isBlank()) "" else "· $subs subscribers"
        channelRow.visibility = View.VISIBLE
        val d = stripHtmlToPlainText(channel.description)
        descText.text = if (d.isBlank()) "No channel description." else d
        descToggle.visibility = if (d.isBlank()) View.GONE else View.VISIBLE
        rightHeader.text = channel.name
        resultsBox.removeAllViews()
        if (channel.videos.isEmpty()) {
            resultsBox.addView(TextView(context).apply {
                text = "No videos listed for this channel."
                textSize = 16f
                setTextColor(Color.parseColor("#B9BCC6"))
                setPadding(dp(4), dp(12), dp(4), dp(12))
            })
            return
        }
        channel.videos.forEach { resultsBox.addView(resultRow(it)) }
    }

    private fun exitChannel() {
        if (!inChannel) return
        inChannel = false
        channelBackButton.visibility = View.GONE
        // The video details return under the player on the next render.
        val video = YouTubeSession.currentVideo ?: return
        val details = YouTubeSession.currentDetails ?: return
        renderDetails(video, details)
    }

    private fun renderNowPlaying() {
        val video = YouTubeSession.currentVideo ?: return
        // Build 66: "Paused" only when the player really is paused.
        // While it is buffering (loading, or stalled mid-video) isPlaying
        // is false too, and the old line said "Paused" — Naomi's build-65
        // photo shows exactly that over a spinner. Calling it "Loading…"
        // also stops the tap-play-twice loop: tapping play on a loading
        // player PAUSES it (playWhenReady was already true), so she had
        // to press play again to start it.
        val state = when {
            YouTubeSession.isPlaying -> "Playing"
            YouTubeSession.isBuffering -> "Loading…"
            else -> "Paused"
        }
        nowPlayingText.text = "$state — ${video.title}"
        refreshTransport()
        maybeShowSwipeHint()
    }

    /** Prev/Next enabled state + the Subtitles button label, from the live
     * session (list, subtitle tracks, on/off + language). Called on every
     * state change and on play, so the buttons never claim a step that
     * is not there. Build 67: the session answers hasNext/hasPrev — its
     * own index math used to disable Next whenever the current video was
     * not in the list, which is the normal case for a related list. */
    private fun refreshTransport() {
        prevButton.isEnabled = YouTubeSession.hasPrev()
        nextButton.isEnabled = YouTubeSession.hasNext()
        subtitlesButton.text = when {
            YouTubeSession.availableSubtitles.isEmpty() -> "Subtitles: None"
            !YouTubeSession.subtitlesEnabled -> "Subtitles: Off"
            else -> {
                val lang = YouTubeSession.subtitleLanguage
                val track = YouTubeSession.availableSubtitles
                    .firstOrNull { it.languageTag == lang }
                    ?: YouTubeSession.availableSubtitles.firstOrNull()
                "Subtitles: ${track?.label ?: "On"}"
            }
        }
        subtitlesButton.isEnabled = YouTubeSession.availableSubtitles.isNotEmpty()
    }

    /** Subtitle picker (build 64): Off plus one row per language the video
     * offers ("English", "English (auto)" for auto-captions). The pick
     * applies at once through the track selector — no rebuild. */
    private fun pickSubtitles() {
        val tracks = YouTubeSession.availableSubtitles
        if (tracks.isEmpty()) {
            toast("No subtitles for this video")
            return
        }
        val labels = arrayOf("Off") + tracks.map { it.label }.toTypedArray()
        val checked = if (!YouTubeSession.subtitlesEnabled) 0
        else tracks.indexOfFirst { it.languageTag == YouTubeSession.subtitleLanguage }
            .takeIf { it >= 0 }?.plus(1) ?: 1
        AlertDialog.Builder(context)
            .setTitle("Subtitles")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                if (which == 0) {
                    YouTubeSession.setSubtitlesEnabled(false)
                } else {
                    YouTubeSession.selectSubtitleLanguage(tracks[which - 1].languageTag)
                }
                refreshTransport()
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .let { showDialog(it) }
    }

    private fun toast(msg: String) {
        try {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
