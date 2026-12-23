package org.aionlink.open

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import android.widget.PopupMenu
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
 * Build 69 — the redesign (approved by the owner): tabs across the top —
 * Home (big-card feed + category chips), Shorts (short-form feed), Library
 * (subscriptions, watch history, Watch Later, liked) — and the watch screen
 * a video tap enters: player + details + a reorderable Up Next queue, a
 * chapter bar under the player, an autoplay toggle, a sleep timer, and a
 * miniplayer that keeps playing while she browses another tab. Subscribing
 * is local (on this phone only), like the local Like and Watch Later.
 *
 * What works WITHOUT a Google account (there is no sign-in in this build, by
 * design): search + suggestions, Trending and the preset chips, related
 * videos, comments (read-only), channel view, description, like/dislike
 * counts (shown, not posted), quality, playback speed, fullscreen, search
 * history on the phone, and a local Watch Later / liked list on the phone.
 * What is deliberately NOT here: Subscribe (needs an account), posting a
 * comment or a like (needs an account), and any synced history or liked
 * videos — those would need sign-in, so they are left out rather than
 * shown as dead buttons. A like here is a local bookmark only. Build 69
 * adds a LOCAL Subscribe (a bookmark on this phone, never posted) — the
 * no-account rule still holds: nothing here ever signs in or syncs.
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
 *
 * Build 69 — two guards on that feed (the build-68 crash and pausing):
 * the feed is wrapped in try/catch and gated by [PlayerGestureGate], so
 * a gesture can never crash the player and touches that start on a
 * controller button never reach the detector at all (see the screen's
 * [isTouchOnControllerControl]).
 */
private class GesturePlayerView(context: Context) : PlayerView(context) {
    var onPlayerTouch: ((MotionEvent) -> Unit)? = null
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        try { onPlayerTouch?.invoke(event) } catch (_: Exception) { }
        return try {
            super.dispatchTouchEvent(event)
        } catch (_: Exception) {
            // Build 70: a child throwing mid-dispatch (a view detached by
            // a layout change under the finger, a controller mid-inflate)
            // must never kill the app — swallow the broken stream.
            true
        }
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
        // fullscreen as the swipe — through the same guard (build 70), so
        // a button tap racing a swipe cannot stack two transitions.
        setFullscreenButtonClickListener { requestFullscreenNow(!isFullscreen) }
        // Build 68: gestures are fed from dispatchTouchEvent (see
        // GesturePlayerView) — the build-67 content-frame listener never
        // received a touch. Build 69: the feed is GATED (see below) — only
        // a gesture that started on the bare player surface reaches the
        // detector/tracker, and the fullscreen transition is requested,
        // never run mid-dispatch.
        onPlayerTouch = { event ->
            try {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        if (gestureGate.onDown(isTouchOnControllerControl(event.rawX, event.rawY))) {
                            playerGestureDetector.onTouchEvent(event)
                            feedSwipe(event)
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (gestureGate.feeding) {
                            playerGestureDetector.onTouchEvent(event)
                            feedSwipe(event)
                        }
                        gestureGate.onEnd()
                        // Build 70: the gesture is over — a swipe that
                        // queued a fullscreen transition may run it now,
                        // after dispatch, with no touch stream in flight.
                        runPendingFullscreen()
                    }
                    else -> {
                        if (gestureGate.feeding) {
                            playerGestureDetector.onTouchEvent(event)
                            feedSwipe(event)
                        }
                    }
                }
            } catch (_: Exception) {
                // A gesture must never crash the player (build 69): the
                // worst a bad touch does here is nothing.
                gestureGate.onEnd()
            }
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
        textSize = 24f
        setTypeface(null, Typeface.BOLD)
        setTextColor(Color.WHITE)
    }
    /** Build 70 — the channel avatar slot in the shared channel row
     * (mockup: a 52dp photo left of the channel name). */
    private val channelAvatarSlot = FrameLayout(context).apply {
        layoutParams = LinearLayout.LayoutParams(dp(52), dp(52))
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

    /** Build 70 — the mockup's category chips (All … Kids). */
    private var selectedChipLabel: String = "All"
    private val categoryChips = mutableListOf<Pair<Button, String>>()

    /** The active category chip is white-on-dark (mockup); the rest are dark. */
    private fun refreshChips() {
        categoryChips.forEach { (chip, label) ->
            val selected = label == selectedChipLabel
            chip.background = roundedBg(
                if (selected) Color.WHITE else Color.parseColor("#222329"), 12,
            )
            chip.setTextColor(if (selected) Color.parseColor("#0A0E0D") else Color.WHITE)
            chip.setPadding(dp(22), 0, dp(22), 0)
        }
    }

    /** Build 70 — the header language toggle (mockup): EN / ខ្មែរ. */
    private lateinit var langEnButton: Button
    private lateinit var langKmButton: Button

    /** Build 70 — the host runs the page's setLang() for the header toggle. */
    var onRequestLanguageChange: ((String) -> Unit)? = null

    /** Build 70 — the header toggle's target language, via the host. */
    private fun requestLanguageChange(lang: String) {
        // The page owns the language: setLang() calls
        // PhoneBridge.setLanguage, which persists and notifies this
        // screen back via onLanguageChanged — so ask the host to run it
        // on the page. Set it directly too, so the native chrome follows
        // even if the page is not ready; the refresh is idempotent.
        try { onRequestLanguageChange?.invoke(lang) } catch (_: Exception) { }
        DashboardLanguage.set(context, lang)
        refreshLanguage()
    }

    /**
     * Build 69 — the redesign's tabs. HOME is the feed (big cards +
     * category chips), SHORTS is the short-form feed, LIBRARY is the
     * on-this-phone lists, WATCH is the playing video (player + details +
     * reorderable Up Next). WATCH has no tab button: a video tap enters
     * it, and the miniplayer brings it back. The tab row is Home /
     * Shorts / Library, like the official app's bottom tabs.
     */
    private enum class Tab { HOME, SHORTS, LIBRARY, WATCH }
    private var currentTab: Tab = Tab.HOME
    private var shortsLoaded = false
    private var shortsVideos: List<YtVideo> = emptyList()
    /** Build 70 — the focused short in the Shorts viewer. */
    private var shortsIndex: Int = 0
    /** The Home feed as last rendered, so returning to Home re-renders
     * it instead of leaving the previous tab's list on screen. */
    private var homeVideos: List<YtVideo> = emptyList()
    private var homeHeader: String = "Trending"
    private var upNextBecause: YtVideo? = null
    private var chaptersForVideoId: String? = null
    private val chapterSegmentViews = mutableListOf<View>()
    private var miniplayerDismissed = false
    private var sleepTimerSetMinutes: Int = 0
    private var sleepLabelRunnable: Runnable? = null
    private var currentChannelUrl: String = ""
    private var currentChannelName: String = ""
    private var currentChannelAvatar: String = ""

    /** Build 70 — the mockup's bottom tab bar (Home / Shorts / Library):
     * an icon glyph over the label, the active tab green. The tabs live
     * at the BOTTOM of the YouTube stage, inside it, near the driver's
     * hand — the mockup's layout note — while the car's left rail still
     * switches car apps. */
    private val tabRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_HORIZONTAL
        setBackgroundColor(Color.parseColor("#0D1210"))
    }
    private val homeTabGlyph = TextView(context).apply {
        text = "⌂"
        textSize = 26f
        gravity = Gravity.CENTER
    }
    private val homeTabLabel = TextView(context).apply {
        text = "Home"
        textSize = 14f
        setTypeface(null, Typeface.BOLD)
        gravity = Gravity.CENTER
    }
    private val homeTabButton = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(dp(130), dp(80))
            .apply { leftMargin = dp(65); rightMargin = dp(65) }
        addView(homeTabGlyph)
        addView(homeTabLabel)
        setOnClickListener { switchTab(Tab.HOME) }
    }
    private val shortsTabGlyph = TextView(context).apply {
        text = "ϟ"
        textSize = 26f
        gravity = Gravity.CENTER
    }
    private val shortsTabLabel = TextView(context).apply {
        text = "Shorts"
        textSize = 14f
        setTypeface(null, Typeface.BOLD)
        gravity = Gravity.CENTER
    }
    private val shortsTabButton = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(dp(130), dp(80))
            .apply { leftMargin = dp(65); rightMargin = dp(65) }
        addView(shortsTabGlyph)
        addView(shortsTabLabel)
        setOnClickListener { switchTab(Tab.SHORTS) }
    }
    private val libraryTabGlyph = TextView(context).apply {
        text = "▤"
        textSize = 26f
        gravity = Gravity.CENTER
    }
    private val libraryTabLabel = TextView(context).apply {
        text = "Library"
        textSize = 14f
        setTypeface(null, Typeface.BOLD)
        gravity = Gravity.CENTER
    }
    private val libraryTabButton = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(dp(130), dp(80))
            .apply { leftMargin = dp(65); rightMargin = dp(65) }
        addView(libraryTabGlyph)
        addView(libraryTabLabel)
        setOnClickListener { switchTab(Tab.LIBRARY) }
    }
    /** Tab labels re-texted by [refreshLanguage], with their English label. */
    private val tabLabels = listOf(
        homeTabLabel to "Home",
        shortsTabLabel to "Shorts",
        libraryTabLabel to "Library",
    )
    /** Build 70 — the mockup's miniplayer: a floating card (not a bar),
     * right-aligned, 430dp wide: a 16:9 thumbnail on top, a red progress
     * strip at its bottom, and a row with the title + play, expand and
     * close round buttons. It keeps playing while she browses, like the
     * official app's miniplayer. */
    private val miniplayerBar = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        background = roundedBg(Color.parseColor("#1A1B20"), 16)
    }
    private val miniplayerThumb = ImageView(context).apply {
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(242),
        )
        setBackgroundColor(Color.parseColor("#222329"))
        scaleType = ImageView.ScaleType.CENTER_CROP
    }
    /** The miniplayer's red progress strip (mockup: 5dp, at its bottom). */
    private val miniplayerProgress = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(0, dp(5))
        setBackgroundColor(Color.parseColor("#FF0000"))
    }
    private val miniplayerRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(dp(12), dp(8), dp(12), dp(12))
    }
    private val miniplayerTitle = TextView(context).apply {
        textSize = 16f
        setTypeface(null, Typeface.BOLD)
        setTextColor(Color.WHITE)
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { rightMargin = dp(12) }
    }
    private val miniplayerPlayButton = Button(context).apply {
        text = "❚❚"
        textSize = 16f
        setTextColor(Color.WHITE)
        background = circleBg(Color.parseColor("#222329"))
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        setOnClickListener { togglePlayPause() }
    }
    private val miniplayerWatchButton = Button(context).apply {
        text = "↗"
        textSize = 18f
        setTextColor(Color.WHITE)
        background = circleBg(Color.parseColor("#222329"))
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            .apply { leftMargin = dp(8) }
        setOnClickListener { switchTab(Tab.WATCH) }
    }
    private val miniplayerCloseButton = Button(context).apply {
        text = "✕"
        textSize = 16f
        setTextColor(Color.WHITE)
        background = circleBg(Color.TRANSPARENT)
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            .apply { leftMargin = dp(8) }
        setOnClickListener {
            YouTubeSession.pause()
            miniplayerDismissed = true
            renderMiniplayer()
        }
    }
    /** Autoplay toggle (build 69): above Up Next, on the watch screen. */
    private val autoplayButton = Button(context).apply {
        text = "Autoplay: On"
        textSize = 16f
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.parseColor("#222329"))
        visibility = View.GONE
        setOnClickListener {
            YouTubeSession.setAutoplayEnabled(!YouTubeSession.autoplayEnabled)
            refreshAutoplayButton()
            toast(if (YouTubeSession.autoplayEnabled) "Autoplay on — the next video will play" else "Autoplay off")
        }
    }
    /** Sleep timer (build 69): in the options row, under the player. */
    private val sleepButton = Button(context).apply {
        text = "Sleep: Off"
        textSize = 16f
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.parseColor("#222329"))
        setOnClickListener { pickSleepTimer() }
    }
    /** Subscribe (build 69): local only — the channel row's button. */
    private val subscribeButton = Button(context).apply {
        text = "Subscribe"
        textSize = 16f
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.parseColor("#222329"))
        visibility = View.GONE
        setOnClickListener {
            if (currentChannelUrl.isBlank()) return@setOnClickListener
            val sub = YouTubeSession.toggleSubscribed(
                YtChannelRef(currentChannelUrl, currentChannelName, currentChannelAvatar),
            )
            refreshSubscribeButton()
            toast(if (sub) "Subscribed on this phone" else "Unsubscribed")
        }
    }
    /** Chapters (build 69): a segmented bar under the player + the
     * current chapter's title. Only when the video has chapters. */
    private val chapterBar = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        visibility = View.GONE
    }
    private val chapterTitle = TextView(context).apply {
        textSize = 15f
        setTextColor(Color.parseColor("#B9BCC6"))
        visibility = View.GONE
    }

    private val rightHeader = TextView(context).apply {
        textSize = 18f
        setTypeface(null, Typeface.BOLD)
        setTextColor(Color.WHITE)
    }
    /** Build 70 — the Up Next / channel header row, a field so the
     * Home feed can hide it while the grid is shown. */
    private lateinit var upNextHeaderRow: LinearLayout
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
       so neither the swipe nor the tap/double-tap ever fired on a device.
       Build 69: the feed is gated to surface touches only (see
       [PlayerGestureGate] and [isTouchOnControllerControl]) — and there
       is NO single-tap handler any more. Build 68's onSingleTapConfirmed
       toggled play/pause on EVERY clean tap anywhere on the PlayerView,
       including taps on the controller's own buttons (the styled
       controller is a full-size overlay: its play/pause, fullscreen,
       settings and seek-bar controls sit ON the player), so tapping the
       fullscreen button entered fullscreen AND paused the video ~300 ms
       later, and tapping play to resume paused it again — "the video
       keeps pausing". A single tap now does only what the PlayerView
       itself does with it: show/hide the controller, exactly like the
       official app. Double-tap (centre toggle, sides seek) stays. */
    private lateinit var playerGestureDetector: GestureDetector
    private val swipeTracker = PlayerSwipeTracker()
    private val gestureGate = PlayerGestureGate()
    /** Build 70 — the queued fullscreen transition (see [requestFullscreen]). */
    private val pendingFullscreen = PendingFullscreen()

    private val playerGestureListener = object : GestureDetector.SimpleOnGestureListener() {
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
        val act = context as? android.app.Activity
        if (act == null || (!act.isFinishing && !act.isDestroyed)) {
            try { dialog.show() } catch (_: Exception) { }
        }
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
        // Build 70 — the mockup's header: red play mark + "YouTube KH",
        // a centred pill search bar, the EN / ខ្មែរ toggle, and the
        // on-this-device avatar. No Go button: search submits from the
        // keyboard's search key, a suggestion tap, or a chip, like the
        // mockup (the car has no keyboard; suggestions and chips are the
        // tap path).
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        headerRow = header
        val logo = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        logo.addView(TextView(context).apply {
            text = "▶"
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = roundedBg(Color.parseColor("#FF0000"), 8)
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
        })
        logo.addView(TextView(context).apply {
            text = "YouTube"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = dp(10) }
        })
        logo.addView(TextView(context).apply {
            text = "KH"
            textSize = 12f
            setTextColor(Color.parseColor("#B9BCC6"))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = dp(2) }
        })
        header.addView(logo)
        val searchPill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBg(Color.parseColor("#222329"), 28)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { leftMargin = dp(24); rightMargin = dp(16) }
            setPadding(dp(16), dp(4), dp(16), dp(4))
        }
        searchPill.addView(TextView(context).apply {
            text = "⌕"
            textSize = 20f
            setTextColor(Color.parseColor("#8E8E93"))
        })
        searchBox.setBackgroundColor(Color.TRANSPARENT)
        searchBox.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { leftMargin = dp(10) }
        searchPill.addView(searchBox)
        header.addView(searchPill)
        val langToggle = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg(Color.parseColor("#222329"), 24)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        langEnButton = Button(context).apply {
            text = "EN"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { requestLanguageChange("en") }
        }
        langKmButton = Button(context).apply {
            text = "ខ្មែរ"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { requestLanguageChange("km") }
        }
        langToggle.addView(langEnButton)
        langToggle.addView(langKmButton)
        header.addView(langToggle)
        header.addView(TextView(context).apply {
            text = "N"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#062315"))
            gravity = Gravity.CENTER
            background = circleBg(Color.parseColor("#2FBF9A"))
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { leftMargin = dp(16) }
        })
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
        root.addView(header)
        root.addView(suggestBox)
        // Build 69 — tabs: Home / Shorts / Library (the redesign). Watch
        // has no button: a video tap enters it, the miniplayer brings it
        // back. The tabs re-text with the dashboard language like the
        // other chrome (only the five dictionary strings translate).
        // Build 70 — the tabs live at the BOTTOM of the stage (mockup),
        // added after the miniplayer below, not here.
        // Build 70 — the mockup's category chips: All, Music, Gaming,
        // News, Live, Podcasts, Cooking, Travel, Kids. They search (the
        // car has no keyboard), except All, which loads Trending. The
        // active chip is white-on-dark, like the mockup.
        val chips = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }
        chipsRow = chips
        val chipRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(
            "All" to null, "Music" to "music", "Gaming" to "gaming",
            "News" to "news", "Live" to "live streams", "Podcasts" to "podcasts",
            "Cooking" to "cooking", "Travel" to "travel", "Kids" to "kids songs",
        ).forEach { (label, query) ->
            val chip = Button(context).apply {
                text = label
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
                setOnClickListener {
                    hideSuggestBox()
                    selectedChipLabel = label
                    refreshChips()
                    if (query == null) loadTrending() else runSearch(query)
                }
            }
            chromeButtons += chip to label
            categoryChips += chip to label
            chipRow.addView(chip.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(46),
                ).apply { rightMargin = dp(12) }
            })
        }
        chips.addView(chipRow)
        root.addView(chips)
        refreshChips()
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
        channelRow.addView(channelAvatarSlot)
        channelRow.addView(channelNameText.apply {
            setOnClickListener { openChannel() }
        })
        channelRow.addView(channelSubsText.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = dp(8) }
        })
        // Build 69 — local Subscribe (on this phone only, never posted to
        // YouTube): beside the channel name, in the video view and the
        // channel view alike (both use this row).
        channelRow.addView(subscribeButton.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = dp(12) }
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
        // Build 69 — sleep timer, beside Quality / Speed.
        optionsRow.addView(sleepButton)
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
        // Build 69 — chapters as a segmented bar under the player, with
        // the current chapter's title. Only when the video has chapters.
        infoBox.addView(chapterBar.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12) }
        })
        infoBox.addView(chapterTitle.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(4) }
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
        // Build 69 — the list header row: the section title plus the
        // autoplay toggle, which only shows on the watch screen (Up Next).
        upNextHeaderRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        rightHeader.layoutParams = LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
        )
        upNextHeaderRow.addView(rightHeader)
        upNextHeaderRow.addView(autoplayButton)
        rightCol.addView(upNextHeaderRow)
        resultsScroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
            )
            addView(resultsBox)
            // Build 74 — endless Up Next: reaching the bottom of the
            // queue loads the next batch (the session guards double
            // loads and exhaustion; a batch that arrives re-renders and
            // the scroll position is restored so the user stays put).
            viewTreeObserver.addOnScrollChangedListener {
                if (currentTab == Tab.WATCH && !canScrollVertically(1)) {
                    val y = scrollY
                    YouTubeSession.loadMoreUpNext(
                        context, autoPlayFirst = false,
                        onResult = {
                            renderUpNext()
                            post { scrollTo(0, y) }
                        },
                        onError = {},
                    )
                }
            }
        }
        rightCol.addView(resultsScroll)
        bodyRow.addView(leftCol)
        bodyRow.addView(rightCol)
        root.addView(bodyRow)
        // Build 70 — the bottom tab bar (mockup): the last row in the
        // root flow, under a divider.
        root.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1),
            ).apply { topMargin = dp(12) }
            setBackgroundColor(Color.parseColor("#2A3631"))
        })
        tabRow.addView(homeTabButton)
        tabRow.addView(shortsTabButton)
        tabRow.addView(libraryTabButton)
        root.addView(tabRow.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(80),
            )
        })
        addView(root)
        // Build 70 — the mockup's floating miniplayer card: it floats over
        // the feed at the bottom-right, above the tab bar, instead of
        // taking a row in the layout.
        miniplayerRow.addView(miniplayerTitle)
        miniplayerRow.addView(miniplayerPlayButton)
        miniplayerRow.addView(miniplayerWatchButton)
        miniplayerRow.addView(miniplayerCloseButton)
        miniplayerBar.addView(miniplayerThumb)
        miniplayerBar.addView(miniplayerProgress)
        miniplayerBar.addView(miniplayerRow)
        addView(miniplayerBar, FrameLayout.LayoutParams(
            dp(430), ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            gravity = Gravity.END or Gravity.BOTTOM
            rightMargin = dp(26)
            bottomMargin = dp(104)
        })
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
        // Build 69 — the sleep timer pauses the video on expiry: say so
        // and reset the button.
        YouTubeSession.onSleepTimerFired = {
            toast("Sleep timer — video paused")
            renderSleepButton()
        }
        // Build 66: hide the PlayerView's built-in settings gear once the
        // controller view exists (see hideBuiltInSettingsButton); build 74
        // wires the controller's own next/prev the same way.
        playerView.post { hideBuiltInSettingsButton(); syncPlayerControllerNav() }
        // Build 67: swipe up/down + double-tap seek on the player surface.
        // Build 68: fed from GesturePlayerView.dispatchTouchEvent, not from
        // a content-frame listener (which never fired).
        playerGestureDetector = GestureDetector(context, playerGestureListener)
    }

    /**
     * Build 69 (Bug 2) — is this touch point on one of the PlayerView
     * controller's own controls? The styled controller is a full-size
     * overlay over the player, so a point on it is also a point on the
     * PlayerView — the screen must tell the two apart before feeding the
     * gesture detector. A control is any VISIBLE, clickable descendant of
     * the controller view (the play/pause, prev/next, rewind/ffwd,
     * fullscreen, settings, subtitle and overflow buttons, the seek bar):
     * the controller root itself is skipped — a tap on its empty area is
     * a surface tap (the PlayerView's own tap handling toggles the
     * controller there). Coordinates are compared on screen, so no
     * ancestor walk is needed. False when there is no controller (it is
     * inflated lazily) or it is not showing.
     */
    private fun isTouchOnControllerControl(rawX: Float, rawY: Float): Boolean {
        val controller = try {
            playerView.findViewById<ViewGroup>(androidx.media3.ui.R.id.exo_controller)
        } catch (_: Exception) {
            null
        } ?: return false
        if (controller.visibility != View.VISIBLE) return false
        val loc = IntArray(2)
        return isPointOnClickableDescendant(controller, rawX, rawY, loc)
    }

    private fun isPointOnClickableDescendant(
        parent: ViewGroup,
        rawX: Float,
        rawY: Float,
        loc: IntArray,
    ): Boolean {
        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i) ?: continue
            if (child.visibility != View.VISIBLE) continue
            if (child.isClickable) {
                child.getLocationOnScreen(loc)
                if (rawX >= loc[0] && rawX < loc[0] + child.width &&
                    rawY >= loc[1] && rawY < loc[1] + child.height
                ) return true
            }
            if (child is ViewGroup && isPointOnClickableDescendant(child, rawX, rawY, loc)) {
                return true
            }
        }
        return false
    }

    /**
     * Build 69 (Bug 1) — feed one touch event to the swipe tracker; a
     * recognised swipe REQUESTS a fullscreen transition instead of
     * running it. Build 68 ran setFullscreen() synchronously from inside
     * dispatchTouchEvent (the tracker recognises the swipe on MOVE,
     * mid-gesture), so relayout() mutated the dispatching view's
     * ancestors — layout params on the player wrapper, visibility on
     * the sibling columns, padding on the root — while the framework was
     * still dispatching that very touch stream, and the host resize was
     * posted on top of it. That is the crash: the controller-button path
     * never crashed because an onClick runs AFTER dispatch completes.
     *
     * Build 69 deferred the transition with `playerView.post` — but a
     * post runs on the next main-loop pass, i.e. BETWEEN the gesture's
     * MOVE events, still mid-gesture, with the finger still down and the
     * player resizing under it. The crash came back on build 69, so
     * build 70 defers further: the swipe only QUEUES the transition
     * ([PendingFullscreen]), and it runs from [runPendingFullscreen]
     * after the gesture ENDS (ACTION_UP/CANCEL), when no touch stream
     * is in flight at all. A second request while one is queued or in
     * flight is dropped — the first wins.
     */
    private fun feedSwipe(event: MotionEvent) {
        if (YouTubeSession.currentVideo == null) return
        val swipe = swipeTracker.feed(
            event.actionMasked, event.x, event.y,
            playerView.width.toFloat(), playerView.height.toFloat(),
            dp(80).toFloat(),
        ) ?: return
        when (swipe) {
            PlayerSwipe.UP -> if (!isFullscreen) requestFullscreen(true)
            PlayerSwipe.DOWN -> if (isFullscreen) requestFullscreen(false)
        }
    }

    /** The swipe path: queue the transition — it runs at gesture end. */
    private fun requestFullscreen(on: Boolean) {
        if (on == isFullscreen) return
        if (!pendingFullscreen.queue(on)) return
        // The rest of this gesture must not be re-classified against a
        // resized player: the tracker is dropped now, and the transition
        // runs only after ACTION_UP/CANCEL (see runPendingFullscreen).
        swipeTracker.reset()
        gestureGate.onEnd()
    }

    /**
     * The button / back-key path: queue and run on the next main-loop
     * pass. An onClick already runs after dispatch, so one post is
     * enough here — and the queue still drops a tap that races a swipe.
     */
    private fun requestFullscreenNow(on: Boolean) {
        if (on == isFullscreen) return
        if (!pendingFullscreen.queue(on)) return
        runPendingFullscreen()
    }

    /**
     * Run a queued fullscreen transition — only ever called after the
     * gesture is over (or from an onClick path). Posted on the main
     * handler, NOT on the view: a post on a detached view never runs,
     * which would strand the transition in flight forever; the handler
     * runs and drops it cleanly instead. The whole transition is
     * guarded: a fullscreen change must never crash the app.
     */
    private fun runPendingFullscreen() {
        uiHandler.post {
            val target = pendingFullscreen.take() ?: return@post
            try {
                if (isAttachedToWindow && YouTubeSession.currentVideo != null) {
                    setFullscreen(target)
                }
            } catch (_: Exception) {
                // A fullscreen transition must never crash the app: the
                // transition is best-effort; the screen stays usable.
            } finally {
                pendingFullscreen.complete()
            }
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
     * Build 74 — the PlayerView's styled controller hides its own
     * next/prev buttons for a single-item player (media3 only shows
     * them when the timeline has more than one window), so the
     * in-player buttons were dead even though the screen's own transport
     * row works. Force them visible when the session can step that way
     * and wire them to the session's Next/Prev — replacing the
     * controller's own seekToNext/seekToPrevious listeners, which do
     * nothing on a single-item timeline. Re-applied on every state
     * change (see renderNowPlaying) because the controller re-hides
     * them whenever the timeline updates; a missing controller view
     * (not inflated yet) is a no-op.
     */
    private fun syncPlayerControllerNav() {
        try {
            val next = playerView.findViewById<View>(androidx.media3.ui.R.id.exo_next) ?: return
            val prev = playerView.findViewById<View>(androidx.media3.ui.R.id.exo_prev) ?: return
            next.visibility = if (YouTubeSession.hasNext()) View.VISIBLE else View.GONE
            prev.visibility = if (YouTubeSession.hasPrev()) View.VISIBLE else View.GONE
            next.setOnClickListener { YouTubeSession.playNext(context) }
            prev.setOnClickListener { YouTubeSession.playPrev(context) }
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
     *
     * Build 69 — tab-aware: the browse tabs (Home / Shorts / Library)
     * hide the player column so the feed takes the whole stage, and the
     * category chips only show on Home; the miniplayer bar shows at the
     * bottom whenever a video is loaded and the watch screen is not the
     * current tab. Hiding the player column does NOT detach the player —
     * the video keeps playing as audio, exactly like hide().
     */
    private fun relayout() {
        val landscape =
            resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (isFullscreen) {
            headerRow.visibility = View.GONE
            tabRow.visibility = View.GONE
            chipsRow.visibility = View.GONE
            statusText.visibility = View.GONE
            suggestBox.visibility = View.GONE
            miniplayerBar.visibility = View.GONE
            rootLayout.setPadding(0, 0, 0, 0)
            bodyRow.orientation = LinearLayout.VERTICAL
            leftCol.visibility = View.VISIBLE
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
        tabRow.visibility = View.VISIBLE
        // The category chips are the Home feed's categories.
        chipsRow.visibility = if (currentTab == Tab.HOME) View.VISIBLE else View.GONE
        statusText.visibility = View.VISIBLE
        rootLayout.setPadding(dp(20), dp(16), dp(20), dp(16))
        renderMiniplayer()
        if (currentTab != Tab.WATCH) {
            // Browse tabs: the feed takes the whole stage.
            bodyRow.orientation = LinearLayout.VERTICAL
            leftCol.visibility = View.GONE
            rightCol.visibility = View.VISIBLE
            rightCol.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
            )
            return
        }
        leftCol.visibility = View.VISIBLE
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
        // Build 69 (Bug 2): entering or exiting fullscreen must never
        // change playback state — capture the intent before the relayout
        // and restore it after, so a playing video stays playing across
        // the transition (and a paused one stays paused). The restore
        // only fires for the same video, so a pause the driver made
        // during the transition is never undone.
        val video = YouTubeSession.currentVideo
        val wasPlaying = YouTubeSession.isPlaying
        isFullscreen = on
        try {
            // The controller's own fullscreen button is the ONE toggle:
            // keep its icon (enter/exit) in step with the state.
            try { playerView.setFullscreenButtonState(on) } catch (_: Exception) { }
            // The host expands this view to the whole display (or
            // restores it); relayout fills the view itself. A host that
            // throws must not take the player down with it.
            try { onFullscreenChanged?.invoke(on) } catch (_: Exception) { }
            relayout()
            if (video != null && wasPlaying &&
                YouTubeSession.currentVideo?.id == video.id && !YouTubeSession.isPlaying
            ) {
                try { YouTubeSession.play() } catch (_: Exception) { }
            }
        } catch (_: Exception) {
            // Build 70: the whole transition is guarded — worst case the
            // layout is stale until the next relayout(), never a crash.
        }
    }

    /** Exit fullscreen from outside the player (Android back, swipe down). */
    fun exitFullscreen() = requestFullscreenNow(false)

    /**
     * Build 69 — switch tabs. Home loads Trending the first time; Shorts
     * loads its feed the first time and re-renders from the cache after
     * that; Library re-renders every time (a like or a subscribe made on
     * the watch screen must be there when she opens it); Watch is only
     * entered with a video loaded (a tap, or the miniplayer's Watch
     * button) — with nothing loaded the tab does nothing.
     */
    private fun switchTab(tab: Tab) {
        if (tab == Tab.WATCH && YouTubeSession.currentVideo == null) return
        if (tab == currentTab) {
            // Re-entering the same tab re-renders it (Library refreshes).
            if (tab == Tab.LIBRARY) showLibrary()
            return
        }
        currentTab = tab
        when (tab) {
            Tab.HOME -> if (!trendingLoaded) loadTrending() else renderHomeFeed()
            Tab.SHORTS -> showShorts()
            Tab.LIBRARY -> showLibrary()
            Tab.WATCH -> renderUpNext()
        }
        refreshTabs()
        relayout()
    }

    /** The active tab reads as the green one (mockup: green icon + label). */
    private fun refreshTabs() {
        val on = Color.parseColor("#2FBF9A")
        val off = Color.parseColor("#8E8E93")
        homeTabGlyph.setTextColor(if (currentTab == Tab.HOME) on else off)
        homeTabLabel.setTextColor(if (currentTab == Tab.HOME) on else off)
        shortsTabGlyph.setTextColor(if (currentTab == Tab.SHORTS) on else off)
        shortsTabLabel.setTextColor(if (currentTab == Tab.SHORTS) on else off)
        libraryTabGlyph.setTextColor(if (currentTab == Tab.LIBRARY) on else off)
        libraryTabLabel.setTextColor(if (currentTab == Tab.LIBRARY) on else off)
    }

    /**
     * Build 69 — the miniplayer: the playing video's bar at the bottom
     * while browsing another tab. Shown whenever a video is loaded and
     * the watch screen is not current (and she did not close it); the
     * play/pause label follows the live state, so it is re-rendered on
     * every state change. Hidden in fullscreen (the player is the whole
     * screen there) — relayout() hides it before this runs.
     */
    private fun renderMiniplayer() {
        val video = YouTubeSession.currentVideo
        if (video == null || currentTab == Tab.WATCH || miniplayerDismissed || isFullscreen) {
            miniplayerBar.visibility = View.GONE
            return
        }
        miniplayerBar.visibility = View.VISIBLE
        miniplayerTitle.text = video.title
        miniplayerPlayButton.text = if (YouTubeSession.isPlaying) "❚❚" else "▶"
        loadThumb(miniplayerThumb, video.thumbnailUrl)
        // Build 70 — the red progress strip: live position over duration.
        val dur = YouTubeSession.durationMs
        val pos = YouTubeSession.positionMs
        val frac = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
        miniplayerProgress.layoutParams = LinearLayout.LayoutParams(
            (dp(430) * frac).toInt().coerceAtLeast(if (frac > 0f) dp(8) else 0), dp(5),
        )
    }

    /** The autoplay toggle's label + visibility (watch screen only). */
    private fun refreshAutoplayButton() {
        autoplayButton.text =
            if (YouTubeSession.autoplayEnabled) "Autoplay: On" else "Autoplay: Off"
        autoplayButton.visibility = if (currentTab == Tab.WATCH) View.VISIBLE else View.GONE
    }

    /** The sleep timer button's label, from the live remaining time. */
    private fun renderSleepButton() {
        val min = YouTubeSession.sleepTimerRemainingMin
        sleepButton.text = if (min <= 0) "Sleep: Off" else "Sleep: ${min}m"
        // While the timer runs, re-render the label every 30 s so the
        // countdown moves; a single stored runnable, never stacked.
        sleepLabelRunnable?.let { uiHandler.removeCallbacks(it) }
        if (min > 0) {
            val r = Runnable { renderSleepButton() }
            sleepLabelRunnable = r
            uiHandler.postDelayed(r, 30_000L)
        } else {
            sleepLabelRunnable = null
        }
    }

    /** The sleep timer picker: Off / 10 / 15 / 30 / 45 / 60 minutes. */
    private fun pickSleepTimer() {
        val options = arrayOf("Off", "10 minutes", "15 minutes", "30 minutes", "45 minutes", "60 minutes")
        val minutes = intArrayOf(0, 10, 15, 30, 45, 60)
        val checked = minutes.indexOf(sleepTimerSetMinutes).coerceAtLeast(0)
        AlertDialog.Builder(context)
            .setTitle("Sleep timer")
            .setSingleChoiceItems(options, checked) { dialog, which ->
                sleepTimerSetMinutes = minutes[which]
                YouTubeSession.setSleepTimer(minutes[which])
                renderSleepButton()
                toast(
                    if (minutes[which] == 0) "Sleep timer off"
                    else "Video will pause in ${minutes[which]} minutes",
                )
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .let { showDialog(it) }
    }

    /** The Subscribe button's label + visibility, for the channel shown now. */
    private fun refreshSubscribeButton() {
        if (currentChannelUrl.isBlank()) {
            subscribeButton.visibility = View.GONE
            return
        }
        subscribeButton.visibility = View.VISIBLE
        subscribeButton.text =
            if (YouTubeSession.isSubscribed(currentChannelUrl)) "Subscribed ✓" else "Subscribe"
    }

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
        tabLabels.forEach { (v, en) -> v.text = youtubeChrome(en, lang) }
        searchBox.hint = youtubeChrome("Search", lang)
        val enOn = lang != "km"
        langEnButton.background = pillToggleBg(enOn)
        langKmButton.background = pillToggleBg(!enOn)
        langEnButton.setTextColor(if (enOn) Color.parseColor("#062315") else Color.parseColor("#B9BCC6"))
        langKmButton.setTextColor(if (!enOn) Color.parseColor("#062315") else Color.parseColor("#B9BCC6"))
        descToggle.text = if (descOpen) youtubeChrome("Show less", lang) else "Show more"
        val h = rightHeader.text.toString()
        if (h == "Up next" || h == "បន្ទាប់") rightHeader.text = youtubeChrome("Up next", lang)
    }

    /** First show: trending, so the car screen is useful with no keyboard. */
    fun show() {
        relayout()
        refreshLanguage()
        refreshTabs()
        refreshAutoplayButton()
        renderSleepButton()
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
        sleepLabelRunnable?.let { uiHandler.removeCallbacks(it) }
        sleepLabelRunnable = null
        try { playerView.hideController() } catch (_: Exception) { }
        YouTubeSession.detachView(playerView)
        visibility = View.GONE
    }

    fun release() {
        dismissActiveDialog()
        sleepLabelRunnable?.let { uiHandler.removeCallbacks(it) }
        sleepLabelRunnable = null
        scope.cancel()
        YouTubeSession.detachView(playerView)
        YouTubeSession.release()
    }

    private fun loadTrending() {
        trendingLoaded = true
        statusText.text = "Loading trending…"
        YouTubeSession.loadTrending(
            // The user may have left Home while Trending loaded — only
            // render it while Home is still the tab.
            onResult = { if (currentTab == Tab.HOME) { renderResults(it, "Trending"); maybeShowRecommended() } },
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
                // Build 70 — the recommended strip is the mockup's grid
                // too: small cards, two to a row on the car stage, with
                // the same avatar/title/meta structure as the Home feed.
                resultsBox.addView(sectionLabel("Recommended for you"), 0)
                resultsBox.addView(feedGridRow(picks), 1)
                layoutGridThumbs()
            },
            onError = { /* no recommendations — Trending stands on its own */ },
        )
    }

    /**
     * Build 69 — the Shorts tab: YouTube's own short-form videos, from
     * Trending topped up by a "shorts" search when Trending carries too
     * few (see [YouTubeSession.loadShorts]). Tapping one plays it in the
     * player with the shorts list as the queue, so Prev/Next step through
     * the shorts. An empty list says so instead of showing long videos
     * as if they were shorts.
     */
    private fun showShorts() {
        exitChannel()
        rightHeader.text = "Shorts"
        resultsBox.removeAllViews()
        refreshAutoplayButton()
        if (shortsLoaded) {
            renderShortsList()
            return
        }
        statusText.text = "Loading Shorts…"
        YouTubeSession.loadShorts(
            onResult = { videos ->
                shortsLoaded = true
                shortsVideos = videos
                if (currentTab == Tab.SHORTS) renderShortsList()
            },
            onError = { statusText.text = "Shorts are unavailable right now (${it})." },
        )
    }

    /**
     * Build 70 — the mockup's Shorts viewer: a centred 9:16 card with
     * the channel row and title at its bottom, an action rail (Like,
     * Share) and up/down nav beside it, and a "More Shorts" side list.
     * Dislike and Comments are omitted, not faked: there is no local
     * dislike storage, and comments belong to the watch screen. Tapping
     * the card (or moving up/down) plays the short in the main player.
     */
    private fun renderShortsList() {
        exitChannel()
        rightHeader.text = "Shorts"
        upNextHeaderRow.visibility = View.VISIBLE
        setResultsPadding(dp(16), dp(8), dp(16), dp(24))
        resultsBox.removeAllViews()
        if (shortsVideos.isEmpty()) {
            statusText.text = "No Shorts found right now — try again later."
            return
        }
        statusText.text = "${shortsVideos.size} Shorts — tap one to play"
        shortsIndex = shortsIndex.coerceIn(0, shortsVideos.size - 1)
        val video = shortsVideos[shortsIndex]
        val viewer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        // The 9:16 card (420dp wide, 747dp tall).
        val card = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(420), dp(747))
        }
        val thumb = ImageView(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(Color.parseColor("#222329"))
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        loadThumb(thumb, video.thumbnailUrl)
        card.addView(thumb)
        val bottom = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            ).apply { leftMargin = dp(16); rightMargin = dp(16); bottomMargin = dp(16) }
        }
        val chanRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        chanRow.addView(channelAvatarView(video.uploaderAvatarUrl, video.uploader, 46))
        chanRow.addView(TextView(context).apply {
            text = video.uploader
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = dp(10); gravity = Gravity.CENTER_VERTICAL }
        })
        bottom.addView(chanRow)
        bottom.addView(TextView(context).apply {
            text = video.title
            textSize = 17f
            setTextColor(Color.WHITE)
            maxLines = 2
            setPadding(0, dp(10), 0, 0)
        })
        card.addView(bottom)
        card.setOnClickListener { play(video) }
        viewer.addView(card)
        // The action rail: Like (real, persisted) and Share (real intent).
        val rail = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT,
            ).apply { leftMargin = dp(20) }
        }
        val liked = YouTubeSession.isLiked(video.id)
        rail.addView(shortsActionButton(if (liked) "♥" else "♡", if (liked) "Liked" else "Like") {
            val now = YouTubeSession.toggleLiked(video)
            toast(if (now) "Liked on this phone" else "Like removed")
            renderShortsList()
        })
        rail.addView(shortsActionButton("↗", "Share") { shareVideo(video) })
        viewer.addView(rail)
        // Up/down nav: moving plays the next short, like swiping Shorts.
        val nav = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT,
            ).apply { leftMargin = dp(16) }
        }
        nav.addView(shortsActionButton("↑", "Previous") {
            if (shortsIndex > 0) {
                shortsIndex--
                renderShortsList()
                play(shortsVideos[shortsIndex])
            }
        })
        nav.addView(shortsActionButton("↓", "Next") {
            if (shortsIndex < shortsVideos.size - 1) {
                shortsIndex++
                renderShortsList()
                play(shortsVideos[shortsIndex])
            }
        })
        viewer.addView(nav)
        // The "More Shorts" side list.
        val side = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(dp(400), ViewGroup.LayoutParams.MATCH_PARENT)
                .apply { leftMargin = dp(32) }
        }
        side.addView(TextView(context).apply {
            text = "More Shorts"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(12))
        })
        shortsVideos.forEachIndexed { i, v ->
            if (i == shortsIndex) return@forEachIndexed
            side.addView(shortsSideRow(v) {
                shortsIndex = i
                renderShortsList()
                play(v)
            })
        }
        viewer.addView(side)
        resultsBox.addView(viewer)
    }

    /** One round Shorts action button (rail / nav): glyph over a label. */
    private fun shortsActionButton(glyph: String, label: String, onTap: () -> Unit): View {
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(10))
            setOnClickListener { onTap() }
        }
        col.addView(TextView(context).apply {
            text = glyph
            textSize = 24f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = circleBg(Color.parseColor("#222329"))
            layoutParams = LinearLayout.LayoutParams(dp(62), dp(62))
        })
        col.addView(TextView(context).apply {
            text = label
            textSize = 14f
            setTextColor(Color.parseColor("#B9BCC6"))
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, 0)
        })
        return col
    }

    /** One "More Shorts" side item: 74×118 thumb + title + channel · views. */
    private fun shortsSideRow(video: YtVideo, onTap: () -> Unit): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(8))
            setOnClickListener { onTap() }
        }
        val thumb = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(74), dp(118))
            setBackgroundColor(Color.parseColor("#222329"))
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        loadThumb(thumb, video.thumbnailUrl)
        row.addView(thumb)
        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { leftMargin = dp(12) }
        }
        texts.addView(TextView(context).apply {
            text = video.title
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 2
        })
        texts.addView(TextView(context).apply {
            text = listOf(video.uploader, video.viewCountText)
                .filter { it.isNotBlank() }.joinToString(" · ")
            textSize = 14f
            setTextColor(Color.parseColor("#B9BCC6"))
        })
        row.addView(texts)
        return row
    }

    /** Share any video (the Shorts rail shares the focused short). */
    private fun shareVideo(video: YtVideo) {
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

    private fun runSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        hideSuggestBox()
        searchBox.clearFocus()
        // Search results are a feed: they land on the Home tab, from
        // whichever tab the search was typed in.
        if (currentTab != Tab.HOME) {
            currentTab = Tab.HOME
            refreshTabs()
            relayout()
        }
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
        homeVideos = videos
        homeHeader = header
        renderHomeFeed()
    }

    /** The Home feed from its cache (Trending or the last search). */
    private fun renderHomeFeed() {
        // Leaving the channel view re-renders the video details (which also
        // re-points the Next/Prev list at the related videos) — so drop the
        // channel first, THEN claim the list for this render.
        exitChannel()
        YouTubeSession.currentList = homeVideos
        rightHeader.text = homeHeader
        // Build 70 — the mockup's Home has no section header above the
        // grid: chips, then cards. The header row stays for Up Next and
        // the channel view.
        upNextHeaderRow.visibility = View.GONE
        resultsBox.removeAllViews()
        setResultsPadding(dp(32), dp(24), dp(32), dp(40))
        if (homeVideos.isEmpty()) {
            statusText.text = "No results."
            return
        }
        statusText.text = "${homeVideos.size} results — tap one to play"
        addGridRows(homeVideos)
        layoutGridThumbs()
    }

    /** Columns for the feed grid from the feed's measured width (dp). */
    private fun gridColumnCount(): Int {
        val wDp = if (resultsBox.width > 0) (resultsBox.width / resources.displayMetrics.density).toInt() else 0
        return feedGridColumns(wDp)
    }

    /** Append grid rows for [videos] (mockup: 4 across on the car stage). */
    private fun addGridRows(videos: List<YtVideo>) {
        chunkFeed(videos, gridColumnCount()).forEach { rowVideos ->
            resultsBox.addView(feedGridRow(rowVideos))
        }
    }

    /** One grid row: up to a row's cards, 26dp apart, 30dp below. */
    private fun feedGridRow(videos: List<YtVideo>): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = "feedGridRow"
        }
        videos.forEach { video ->
            val card = feedCard(video)
            card.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { leftMargin = dp(13); rightMargin = dp(13); bottomMargin = dp(30) }
            row.addView(card)
        }
        return row
    }

    /**
     * Build 70 — one Home feed card, exactly the mockup's card: a 16:9
     * thumbnail (duration pill — or a red LIVE badge — bottom-right),
     * then a meta row of channel avatar + title (2 lines) + channel ·
     * views · date, and a ⋮ menu with Save to Watch Later. The whole
     * card is ONE unit built from ONE video, so a title can never sit
     * over another video's thumbnail: build 69's stacked list made each
     * card taller than the viewport, so a scrolled feed read as
     * title / image / title / image with the pairings crossed. The grid
     * keeps every card compact and self-contained, several visible at
     * once, with a clear 30dp gutter between rows.
     */
    private fun feedCard(video: YtVideo): View {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            tag = "feedCard"
            setOnClickListener { play(video) }
        }
        val thumbWrap = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(200),
            )
        }
        val thumb = ImageView(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(Color.parseColor("#222329"))
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        loadThumb(thumb, video.thumbnailUrl)
        thumbWrap.addView(thumb)
        val live = video.durationSec < 0
        thumbWrap.addView(TextView(context).apply {
            text = feedBadgeText(video.durationSec)
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(9), dp(3), dp(9), dp(3))
            background = roundedBg(
                if (live) Color.parseColor("#FF0000") else Color.parseColor("#D6000000"), 7,
            )
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.END,
            ).apply { rightMargin = dp(10); bottomMargin = dp(10) }
        })
        card.addView(thumbWrap)
        val meta = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(14) }
        }
        meta.addView(channelAvatarView(video.uploaderAvatarUrl, video.uploader, 44))
        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { leftMargin = dp(13) }
        }
        texts.addView(TextView(context).apply {
            text = video.title
            textSize = 17.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 2
        })
        val secondLine = listOf(video.viewCountText, video.uploadDateText)
            .filter { it.isNotBlank() }.joinToString(" · ")
        val subLines = listOf(video.uploader, secondLine).filter { it.isNotBlank() }
        texts.addView(TextView(context).apply {
            text = subLines.joinToString("\n")
            textSize = 14.5f
            setTextColor(Color.parseColor("#B9BCC6"))
            setPadding(0, dp(5), 0, 0)
        })
        meta.addView(texts)
        meta.addView(TextView(context).apply {
            text = "⋮"
            textSize = 20f
            setTextColor(Color.parseColor("#B9BCC6"))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            setOnClickListener { showCardMenu(it, video) }
        })
        card.addView(meta)
        return card
    }

    /**
     * Build 70 — a channel avatar (mockup: round photo left of the
     * title). The real avatar when YouTube reports one; otherwise the
     * channel's initial on a green tile — never a borrowed cover.
     */
    private fun channelAvatarView(avatarUrl: String, name: String, sizeDp: Int): View {
        if (avatarUrl.isBlank()) {
            return TextView(context).apply {
                text = name.firstOrNull()?.uppercase() ?: "▶"
                textSize = 18f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#062315"))
                gravity = Gravity.CENTER
                background = circleBg(Color.parseColor("#2FBF9A"))
                layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
            }
        }
        return ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
            background = circleBg(Color.parseColor("#2A3631"))
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
        }.also { loadThumb(it, avatarUrl) }
    }

    /** Build 70 — a feed card's ⋮ menu (mockup): Save to Watch Later. */
    private fun showCardMenu(anchor: View, video: YtVideo) {
        try {
            val menu = PopupMenu(context, anchor)
            val saved = YouTubeSession.isWatchLater(video.id)
            menu.menu.add(if (saved) "Remove from Watch Later" else "Save to Watch Later")
            menu.setOnMenuItemClickListener {
                val now = YouTubeSession.toggleWatchLater(video)
                toast(if (now) "Saved to Watch Later on this phone" else "Removed from Watch Later")
                true
            }
            menu.show()
        } catch (_: Exception) {
            // A menu must never crash the feed.
        }
    }

    /**
     * Build 70 — size the grid thumbnails to each card's true 16:9
     * height once laid out. Runs after the layout pass; a card with no
     * width yet keeps the fixed height from [feedCard].
     */
    private fun layoutGridThumbs() {
        resultsBox.post {
            for (i in 0 until resultsBox.childCount) {
                val row = resultsBox.getChildAt(i) as? LinearLayout ?: continue
                if (row.tag != "feedGridRow") continue
                for (j in 0 until row.childCount) {
                    val card = row.getChildAt(j) as? LinearLayout ?: continue
                    if (card.tag != "feedCard") continue
                    val thumbWrap = card.getChildAt(0) as? FrameLayout ?: continue
                    val w = card.width
                    if (w <= 0) continue
                    val h = (w * 9 / 16).coerceIn(dp(120), dp(400))
                    val lp = thumbWrap.layoutParams
                    if (lp.height != h) {
                        lp.height = h
                        thumbWrap.layoutParams = lp
                    }
                }
            }
        }
    }

    /** The feed/list area's padding for the current render (grid vs list). */
    private fun setResultsPadding(left: Int, top: Int, right: Int, bottom: Int) {
        resultsBox.setPadding(left, top, right, bottom)
    }

    /**
     * Build 69 — one Up Next row: the small row plus ↑ / ↓ buttons that
     * move the video in the queue (the redesign's reorderable queue).
     * The buttons stop at the ends; the move re-renders the queue, and
     * Next follows the new order because the move updates the session's
     * current list. A tap on the row itself plays the video.
     */
    /** Fill the shared channel row's avatar slot (mockup: 52dp photo). */
    private fun setChannelAvatar(avatarUrl: String, name: String) {
        channelAvatarSlot.removeAllViews()
        channelAvatarSlot.addView(channelAvatarView(avatarUrl, name, 52))
    }

    /** One Up Next row (mockup: number, 168dp thumb, title, sub, ↑/↓). */
    private fun queueRow(video: YtVideo, index: Int, total: Int): View {
        // Build 70 — the mockup's Up Next row: its number, and a
        // green-dim highlight on the video playing now.
        val now = video.id == YouTubeSession.currentVideo?.id
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(8), dp(4), dp(8))
            if (now) setBackgroundColor(Color.parseColor("#1A2B26"))
            setOnClickListener { play(video) }
        }
        row.addView(TextView(context).apply {
            text = "${index + 1}"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (now) Color.parseColor("#2FBF9A") else Color.parseColor("#B9BCC6"))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(36), ViewGroup.LayoutParams.MATCH_PARENT)
        })
        val thumb = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(168), dp(90))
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
        val up = Button(context).apply {
            text = "↑"
            textSize = 18f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#222329"))
            isEnabled = index > 0
            setOnClickListener { reorderUpNext(index, index - 1) }
        }
        val down = Button(context).apply {
            text = "↓"
            textSize = 18f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#222329"))
            isEnabled = index < total - 1
            setOnClickListener { reorderUpNext(index, index + 1) }
        }
        row.addView(thumb)
        row.addView(texts)
        row.addView(up)
        row.addView(down)
        return row
    }

    private fun reorderUpNext(from: Int, to: Int) {
        YouTubeSession.moveInCurrentList(from, to)
        renderUpNext()
        refreshTransport()
    }

    /**
     * Build 69 — the watch screen's Up Next: the session's current list
     * as one flat, reorderable queue (the ranked order from
     * [renderDetails], with the "Because you watched" line on top when
     * the ranking leans on one watched video). Re-rendered after every
     * reorder, so the buttons always show the live order.
     */
    private fun renderUpNext() {
        val list = YouTubeSession.currentList
        rightHeader.text = youtubeChrome("Up next", DashboardLanguage.get(context))
        upNextHeaderRow.visibility = View.VISIBLE
        setResultsPadding(dp(16), dp(8), dp(16), dp(24))
        resultsBox.removeAllViews()
        refreshAutoplayButton()
        if (list.isEmpty()) {
            resultsBox.addView(TextView(context).apply {
                text = "Nothing up next yet."
                textSize = 16f
                setTextColor(Color.parseColor("#B9BCC6"))
                setPadding(dp(4), dp(12), dp(4), dp(12))
            })
            return
        }
        upNextBecause?.let { because ->
            resultsBox.addView(TextView(context).apply {
                text = "Because you watched “${because.title}”"
                textSize = 16f
                setTextColor(Color.parseColor("#B9BCC6"))
                setPadding(dp(4), dp(8), dp(4), dp(8))
            })
        }
        list.forEachIndexed { i, v -> resultsBox.addView(queueRow(v, i, list.size)) }
    }

    /** The local Library: Watch Later and liked videos, both on this phone only. */
    private fun showLibrary() {
        exitChannel()
        rightHeader.text = "Library — on this phone"
        upNextHeaderRow.visibility = View.VISIBLE
        setResultsPadding(dp(16), dp(8), dp(16), dp(24))
        resultsBox.removeAllViews()
        refreshAutoplayButton()
        statusText.text = "Saved on this phone — nothing leaves the device"
        // Build 70 — local subscriptions as the mockup's subs row: round
        // avatars with names (a green dot counts nothing — the count is
        // the channel's videos, shown on its page). A tap opens the
        // channel's videos.
        val subs = YouTubeSession.subscribedChannels()
        resultsBox.addView(sectionLabel("Subscriptions"))
        if (subs.isEmpty()) {
            resultsBox.addView(TextView(context).apply {
                text = "No subscriptions yet — tap “Subscribe” on a channel."
                textSize = 16f
                setTextColor(Color.parseColor("#B9BCC6"))
                setPadding(dp(4), dp(12), dp(4), dp(12))
            })
        } else {
            val subsRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(4), dp(4), dp(4), dp(12))
            }
            subs.forEach { ch ->
                val chip = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(10), dp(4), dp(10), dp(4))
                    setOnClickListener { openChannelUrl(ch.url, ch.name, ch.avatarUrl) }
                }
                chip.addView(channelAvatarView(ch.avatarUrl, ch.name.ifBlank { ch.url }, 82))
                chip.addView(TextView(context).apply {
                    text = ch.name.ifBlank { ch.url }
                    textSize = 15f
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    setPadding(0, dp(8), 0, 0)
                })
                subsRow.addView(chip)
            }
            resultsBox.addView(subsRow)
        }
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
            // Build 70 — history as the mockup's horizontal grid cards.
            addGridRows(history.take(10))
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
            addGridRows(later)
        }
        if (liked.isNotEmpty()) {
            resultsBox.addView(sectionLabel("Liked"))
            addGridRows(liked)
        }
        layoutGridThumbs()
    }

    private fun sectionLabel(text: String): View = TextView(context).apply {
        this.text = text
        textSize = 17f
        setTypeface(null, Typeface.BOLD)
        setTextColor(Color.WHITE)
        setPadding(dp(4), dp(16), dp(4), dp(4))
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
        // Build 69 — playing a video enters the watch screen (from any
        // tab: feed, Shorts, Library, Up Next) and re-arms the miniplayer
        // for the next time she browses away.
        miniplayerDismissed = false
        if (currentTab != Tab.WATCH) {
            currentTab = Tab.WATCH
            refreshTabs()
        }
        relayout()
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
        setChannelAvatar(video.uploaderAvatarUrl, video.uploader)
        val subs = formatShortCount(details.uploaderSubscriberCount)
        channelSubsText.text = if (subs.isBlank()) "" else "· $subs subscribers"
        channelRow.visibility = View.VISIBLE
        // Build 69 — the channel shown here is the one Subscribe acts on.
        currentChannelUrl = details.uploaderUrl.takeIf { it.isNotBlank() }
            ?: video.uploaderUrl
        currentChannelName = video.uploader
        currentChannelAvatar = video.uploaderAvatarUrl
        refreshSubscribeButton()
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
        // because-line, just "Up next". Build 69: the queue is one flat,
        // reorderable list (see renderUpNext) — the because-line stays as
        // a single label above it, not a section split, so the ↑/↓ order
        // is the order Next follows.
        if (details.related.isNotEmpty()) {
            val ranked = YouTubeSession.rankedRelated(video, details)
            YouTubeSession.currentList = ranked.videos
            upNextBecause = ranked.becauseVideo
            renderChapters(details)
            if (currentTab == Tab.WATCH) renderUpNext()
        } else {
            renderChapters(details)
        }
        refreshTransport()
    }

    /**
     * Build 69 — the chapter bar: the video's chapters as segments on a
     * progress bar under the player, sized by their share of the video;
     * tapping a segment seeks to it. Only when the video has chapters
     * and the duration is known (the details can arrive before the
     * player's metadata does — [maybeRenderChapters] retries from the
     * state change). The current segment is highlighted on every state
     * change.
     */
    private fun renderChapters(details: YtDetails) {
        val videoId = YouTubeSession.currentVideo?.id ?: return
        val duration = YouTubeSession.durationMs / 1000L
        val segments = chapterSegments(details.chapters, duration)
        chapterBar.removeAllViews()
        chapterSegmentViews.clear()
        chaptersForVideoId = videoId
        if (segments.isEmpty()) {
            chapterBar.visibility = View.GONE
            chapterTitle.visibility = View.GONE
            return
        }
        chapterBar.visibility = View.VISIBLE
        chapterTitle.visibility = View.VISIBLE
        segments.forEachIndexed { i, seg ->
            val v = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(10), seg.weight).apply {
                    if (i > 0) leftMargin = dp(2)
                }
                setBackgroundColor(Color.parseColor("#3A3B42"))
                setOnClickListener { YouTubeSession.seekTo(seg.startSec.toInt()) }
            }
            chapterSegmentViews.add(v)
            chapterBar.addView(v)
        }
        highlightChapter()
    }

    /** Build the chapter bar once the duration is known, and keep the highlight live. */
    private fun maybeRenderChapters() {
        val details = YouTubeSession.currentDetails ?: return
        val videoId = YouTubeSession.currentVideo?.id ?: return
        if (details.chapters.size < 2) return
        if (chaptersForVideoId == videoId && chapterSegmentViews.isNotEmpty()) {
            highlightChapter()
            return
        }
        renderChapters(details)
    }

    /** Highlight the chapter playing now, and name it under the bar. */
    private fun highlightChapter() {
        val details = YouTubeSession.currentDetails ?: return
        if (chapterSegmentViews.isEmpty()) return
        val idx = chapterAt(details.chapters, YouTubeSession.positionMs / 1000L)
        chapterSegmentViews.forEachIndexed { i, v ->
            v.setBackgroundColor(
                if (i == idx) Color.parseColor("#2FBF9A") else Color.parseColor("#3A3B42"),
            )
        }
        chapterTitle.text = if (idx >= 0) "Chapter: ${details.chapters[idx].title}" else ""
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
        shareVideo(video)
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
        openChannelUrl(url, video.uploader, "")
    }

    /** Open a channel by URL — from a video's channel row or a Library subscription. */
    private fun openChannelUrl(url: String, name: String, avatarUrl: String) {
        currentChannelUrl = url
        currentChannelName = name
        currentChannelAvatar = avatarUrl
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
        setChannelAvatar(channel.avatarUrl, channel.name)
        channelSubsText.text = if (subs.isBlank()) "" else "· $subs subscribers"
        channelRow.visibility = View.VISIBLE
        // Build 69 — the channel view's Subscribe button: the loaded
        // channel is the one shown (its URL is the one opened above).
        currentChannelName = channel.name
        currentChannelAvatar = channel.avatarUrl
        refreshSubscribeButton()
        val d = stripHtmlToPlainText(channel.description)
        descText.text = if (d.isBlank()) "No channel description." else d
        descToggle.visibility = if (d.isBlank()) View.GONE else View.VISIBLE
        rightHeader.text = channel.name
        upNextHeaderRow.visibility = View.VISIBLE
        setResultsPadding(dp(32), dp(24), dp(32), dp(40))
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
        // Build 70 — the channel's videos are the mockup's grid too.
        addGridRows(channel.videos)
        layoutGridThumbs()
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
        // Build 74: a failed load-more surfaces once here (the screen
        // clears the flag after showing it).
        val loadErr = YouTubeSession.upNextLoadError
        if (loadErr != null) {
            statusText.text = loadErr
            YouTubeSession.upNextLoadError = null
        }
        refreshTransport()
        // Build 74: the PlayerView's own next/prev buttons (see
        // syncPlayerControllerNav) are re-shown on every state change.
        syncPlayerControllerNav()
        maybeShowSwipeHint()
        // Build 69 — the redesign's live pieces: the miniplayer follows
        // the playing state, the chapter highlight follows the position
        // (and the bar builds once the duration is known), the sleep
        // countdown and the autoplay toggle stay labelled.
        renderMiniplayer()
        maybeRenderChapters()
        renderSleepButton()
        refreshAutoplayButton()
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

    /** A solid rounded-rectangle background (mockup cards, chips, pills). */
    private fun roundedBg(color: Int, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = dp(radiusDp).toFloat() }

    /** A solid circular background (avatars, round buttons). */
    private fun circleBg(color: Int): GradientDrawable =
        GradientDrawable().apply { setColor(color); shape = GradientDrawable.OVAL }

    /** The header language toggle's pill: green when selected, clear when not. */
    private fun pillToggleBg(selected: Boolean): GradientDrawable =
        GradientDrawable().apply {
            setColor(if (selected) Color.parseColor("#2FBF9A") else Color.TRANSPARENT)
            cornerRadius = dp(20).toFloat()
        }
}
