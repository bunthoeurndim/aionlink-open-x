package org.aionlink.open

import android.accessibilityservice.AccessibilityService
import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Car mode: AionLink's own dashboard drawn on a private virtual display and encoded to H.264, with no screen capture.
 * The 6 Nov 2026 test showed such a display keeps drawing and encoding for 10 minutes with the phone screen off and
 * locked. Experimental external-content mode uses the same private display without the dashboard; access and
 * visibility of another app require Android approval and remain unverified. Touches are implemented for the dashboard only.
 */
class CarModeDisplay(
    private val context: Context, private val width: Int, private val height: Int, private val fps: Int, private val bitrate: Int,
    private val onAccessUnit: (ByteArray, Long, Boolean) -> Unit, private val onError: (String) -> Unit,
    private val externalContent: Boolean = false,
    /** Owner override: keep every frame at SEVERE thermal state instead of drawing one in two. */
    private val keepFullFpsWhenHot: Boolean = false,
    /** Diagnostic notes, such as thermal adjustments. */
    private val onNote: (String) -> Unit = {},
    /** What the dashboard's Media page reports as the sound route. */
    private val audioRoute: () -> String = { "Car speakers via Bluetooth" },
) : AutoCloseable {
    companion object {
        /** Larger than the car's 160 dpi so text and buttons are comfortable at arm's length (1920x960 → 1280x640 dp). */
        const val DENSITY = 240
        /** Request code for the local-music audio-files permission
         * (build 72). The result needs no handling here — the page
         * re-polls localPermission() and sees the grant. */
        const val REQUEST_LOCAL_MUSIC = 7201
        /** Request code for the fine-location permission (build 73).
         * Same pattern: the page re-polls getLocation() and sees the
         * fix, so no result handling here. */
        const val REQUEST_LOCATION = 7202
    }

    private val main = Handler(Looper.getMainLooper())
    private var codec: MediaCodec? = null
    private var surface: Surface? = null
    private var display: VirtualDisplay? = null
    private var presentation: Presentation? = null
    private var relay: SurfaceRelay? = null
    private var dashboard: CarDashboardView? = null
    private var downTime = 0L
    @Volatile private var running = false
    private var thermalListener: PowerManager.OnThermalStatusChangedListener? = null
    private var thermalStep = 0

    /** Main thread only. */
    fun start() {
        try {
            val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec = encoder
            encoder.configure(ScreenEncoder.format(width, height, fps, bitrate, repeatFrames = !externalContent, variableBitrate = true),
                null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val input = encoder.createInputSurface(); surface = input
            encoder.start()
            running = true
            Thread({ drain(encoder) }, "AionLink-car-h264").apply { isDaemon = true; start() }
            watchThermal()
            // In direct mode the other app is the sole producer for the encoder's Surface.
            // External content: the producer draws into a GL relay that rescales into the encoder surface.
            if (externalContent) { relay = SurfaceRelay(input, width, height); return }
            val virtual = context.getSystemService(DisplayManager::class.java).createVirtualDisplay(
                "AionLink-car", width, height, DENSITY, input,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
            ) ?: error("No virtual display")
            display = virtual
            presentation = if (!externalContent) object : Presentation(context, virtual.display) {
                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                    setContentView(CarDashboardView(getContext(), onNote, audioRoute).also { dashboard = it })
                }
                override fun onStop() { dashboard?.release(); super.onStop() }
            }.also { it.show() }
            // External content: a black placeholder window makes AionLink present on the display while the other
            // app's activity is opened; it is removed afterwards because presentation windows sit above activities.
            else Presentation(context, virtual.display).apply {
                setContentView(View(context).apply { setBackgroundColor(android.graphics.Color.BLACK) })
                show()
            }
        } catch (error: Exception) {
            close()
            throw error
        }
    }

    /** Only the display owner can request launching a consenting activity on this private display. */
    fun externalDisplayId(): Int? = if (externalContent) display?.display?.displayId else null

    fun externalInputSurface(): Surface? = if (externalContent) relay?.input else null

    /** Frames the GL relay passed to the encoder (external content only). */
    val relayedFrames: Long get() = relay?.framesDrawn ?: 0
    fun isExternalContent(): Boolean = externalContent

    /** External content only: drop the placeholder once the other app's activity is on the display. Main thread. */
    fun removePlaceholder() {
        if (externalContent) { presentation?.dismiss(); presentation = null }
    }

    /**
     * Android's thermal status (API 29): MODERATE lowers the bitrate to 70 %; SEVERE or worse to 50 % and, with
     * external content, draws one of every two frames (15 fps at 30). Restores both when the phone cools down.
     * When [keepFullFpsWhenHot] is on, SEVERE still halves the bitrate but keeps every frame.
     */
    private fun watchThermal() {
        val power = context.getSystemService(PowerManager::class.java) ?: return
        val listener = PowerManager.OnThermalStatusChangedListener { status -> applyThermal(status) }
        thermalListener = listener
        power.addThermalStatusListener(context.mainExecutor, listener)
    }

    private fun applyThermal(status: Int) {
        val step = when {
            status >= PowerManager.THERMAL_STATUS_SEVERE -> 2
            status >= PowerManager.THERMAL_STATUS_MODERATE -> 1
            else -> 0
        }
        if (step == thermalStep || !running) return
        thermalStep = step
        val target = when (step) { 2 -> bitrate / 2; 1 -> bitrate * 7 / 10; else -> bitrate }
        try { codec?.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, target) }) }
        catch (_: IllegalStateException) { return }
        val halfFrames = step == 2 && !keepFullFpsWhenHot
        relay?.frameDivisor = if (halfFrames) 2 else 1
        onNote("Thermal: state $status; video ${target / 1000} kbps" + if (halfFrames && relay != null) ", half frames" else "")
    }

    fun requestKeyframe() {
        codec?.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
    }

    /** UIBC touch in the encoded frame, which is the virtual display itself. Main thread only. */
    fun touch(action: Int, x: Float, y: Float) {
        val root = presentation?.window?.decorView ?: return
        val now = SystemClock.uptimeMillis()
        if (action and 0xFF == MotionEvent.ACTION_DOWN) downTime = now
        val event = MotionEvent.obtain(downTime, now, action and 0xFF, x, y, 0)
        event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
        root.dispatchTouchEvent(event)
        event.recycle()
    }

    /**
     * The car's back key (UIBC): with a native view up (YouTube / GNav) it
     * goes back to Home in the dashboard — build 65: GNav's Google login
     * page had no way back at all, and this key used to do nothing.
     * Otherwise it still does nothing (it never reaches the phone).
     */
    fun key(keyCode: Int) {
        if (keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            main.post { dashboard?.handleBackKey() }
        }
    }

    private fun drain(encoder: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        var config: ByteArray? = null
        try {
            while (running) {
                val index = encoder.dequeueOutputBuffer(info, 100_000)
                if (index < 0) continue
                try {
                    val buffer = encoder.getOutputBuffer(index)
                    if (buffer != null && info.size > 0) {
                        val bytes = ByteArray(info.size)
                        buffer.position(info.offset); buffer.limit(info.offset + info.size); buffer.get(bytes)
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) config = bytes
                        else {
                            val key = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
                            val csd = config
                            onAccessUnit(if (key && csd != null && !startsWithSps(bytes)) csd + bytes else bytes, info.presentationTimeUs, key)
                        }
                    }
                } finally { encoder.releaseOutputBuffer(index, false) }
            }
        } catch (error: Exception) { if (running) onError("CAR_ENCODER_${error.javaClass.simpleName}") }
    }

    private fun startsWithSps(bytes: ByteArray): Boolean {
        val offset = when {
            bytes.size > 4 && bytes[0] == 0.toByte() && bytes[1] == 0.toByte() && bytes[2] == 1.toByte() -> 3
            bytes.size > 5 && bytes[0] == 0.toByte() && bytes[1] == 0.toByte() && bytes[2] == 0.toByte() && bytes[3] == 1.toByte() -> 4
            else -> return false
        }
        return bytes[offset].toInt() and 0x1f == 7
    }

    /** Main thread only. */
    override fun close() {
        running = false
        thermalListener?.let { listener ->
            try { context.getSystemService(PowerManager::class.java)?.removeThermalStatusListener(listener) } catch (_: Exception) { }
        }
        thermalListener = null
        relay?.close(); relay = null
        presentation?.dismiss(); presentation = null
        dashboard = null
        // The dashboard's release() already stops the server via onStop; this is
        // belt-and-braces for any path where release() never ran (a no-op otherwise).
        DashboardHttpServer.stop()
        display?.release(); display = null
        surface?.release(); surface = null
        codec?.let { try { it.stop() } catch (_: IllegalStateException) { }; it.release() }; codec = null
    }
}

/** The car dashboard is now the web dashboard (assets/carhome/dashboard.html): clock, GPS
 * speed, media with controls, navigation, weather and the app grid, drawn on the virtual
 * display by one WebView. The page polls DashboardBridge for live phone data, and the bridge
 * pushes a "media" event when playback starts, so the Dynamic Island pill pops up. The native
 * dashboard cards and the separate Apps launcher are gone — the dashboard's app grid is the
 * launcher now. The WebView is created once per session and destroyed with it. */
class CarDashboardView(
    context: Context,
    private val onAppsNote: (String) -> Unit = {},
    private val audioRoute: () -> String = { "Car speakers via Bluetooth" },
) : FrameLayout(context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** Main-thread handler for the bridge callbacks (onShowYouTube/onHideYouTube can
     * arrive off the main thread). Same pattern as CarModeDisplay's `main` above —
     * this class is a separate View and has no access to that one. */
    private val main = Handler(Looper.getMainLooper())
    /** Native YouTube screen (branch feature/native-youtube): a native view on top of
     * the WebView, embedded in the dashboard's fitted stage by [youTubeOverlay] from the
     * rect the page passes — right of the rail, below the top chrome — so the rail stays
     * visible and tappable beside it and the user can jump to another menu while
     * YouTube keeps playing as audio. The view starts GONE with dummy params; the
     * overlay sets real ones on show. */
    private val youTubeView: YouTubeScreenView = YouTubeScreenView(context).apply {
        visibility = View.GONE
        // Build 67: fullscreen expands the view to the whole stage (see
        // setYouTubeFullscreen) — the controller's fullscreen button is
        // the one toggle, and this is where its state lands.
        onFullscreenChanged = { full -> main.post { setYouTubeFullscreen(full) } }
        // Build 70 — the header's EN / ខ្មែរ toggle asks the page to
        // switch language (the page persists it and notifies this
        // screen back through onLanguageChanged).
        onRequestLanguageChange = { lang ->
            main.post { webView.evaluateJavascript("setLang('$lang')", null) }
        }
    }
    /** GNav's own WebView (build 61): the full Google Maps page, no bridge. Below the
     * YouTube view in z-order, above the dashboard WebView; positioned by [gnavOverlay]
     * from the rect the page passes. [gnavUrl] is the last URL the page asked for —
     * navigating to the same URL again is a no-op, so re-showing GNav never yanks the
     * user back to the start of the page they were panning. */
    private val gnavView: WebView = AppsWebView.createGnavWebView(context).apply {
        visibility = View.GONE
    }
    private var gnavUrl: String? = null
    private val youTubeOverlay = StageOverlay(youTubeView,
        onShow = { youTubeView.show() }, onHide = { youTubeView.hide() })
    private val gnavOverlay = StageOverlay(gnavView)
    /** Build 67: the last rect the page passed for YouTube, and whether it
     * is fullscreen. Fullscreen expands the view to the whole stage (see
     * [setYouTubeFullscreen]); while it is up, the page's fit() re-sends
     * must not shrink the view back to the rail-side rect. */
    private var lastYtPlacement: StageOverlay.Placement? = null
    private var ytFullscreen = false
    private var pillWasVisibleBeforeFullscreen = false
    /** Build 65 — the way back from GNav: a small "‹ Back" pill at the
     * bottom-left of the GNav rect, shown only while GNav is up. Google's
     * own page has no back button, and its sign-in page had none either —
     * the driver was trapped. Tapping it tells the PAGE to go Home
     * (railTap), so the page hides the native view through the bridge and
     * its own state stays in sync; hiding the native view directly would
     * leave the page thinking GNav is open, and its next fit() re-send
     * would pop the view back up. Positioned from the same placement the
     * page passes for the view itself. */
    private val gnavBackButton: TextView = TextView(context).apply {
        text = "‹ Back"
        textSize = 20f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setPadding(dp(22), dp(12), dp(22), dp(12))
        background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(0xCC17181C.toInt()) }
        visibility = View.GONE
        isClickable = true
        setOnClickListener { handleBackKey() }
    }
    private val bridge: DashboardBridge = DashboardBridge(
        context, audioRoute,
        onOpenBrowser = { url ->
            AppsWebView.enterBrowserMode(webView, bridge, url)
            homeOverlay.visibility = View.VISIBLE
        },
        onShowYouTube = { x, y, w, h, scale, stageX, stageY ->
            main.post {
                lastYtPlacement = StageOverlay.Placement(x, y, w, h, scale, stageX, stageY)
                // Build 67: a fit() re-send while fullscreen re-applies the
                // fullscreen rect instead of shrinking the view back.
                if (ytFullscreen) setYouTubeFullscreen(true)
                else youTubeOverlay.show(x, y, w, h, scale, stageX, stageY)
            }
        },
        onHideYouTube = { main.post { hideYouTube() } },
        onShowGnav = { x, y, w, h, scale, stageX, stageY ->
            main.post {
                gnavOverlay.show(x, y, w, h, scale, stageX, stageY)
                // Build 65: the Back pill rides the GNav rect's bottom-left.
                val density = resources.displayMetrics.density
                val (mLeft, mTop) = stageOverlayMargins(x, y, scale, stageX, stageY, density)
                val mBottom = ((stageY + (y + h) * scale) * density).toInt()
                gnavBackButton.layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    leftMargin = mLeft + dp(16)
                    topMargin = (mBottom - dp(72)).coerceAtLeast(0)
                }
                gnavBackButton.visibility = View.VISIBLE
            }
        },
        onHideGnav = { main.post { gnavOverlay.hide(); gnavBackButton.visibility = View.GONE } },
        onGnavNavigate = { url -> main.post { navigateGnav(url) } },
        onLanguageChanged = { main.post { youTubeView.refreshLanguage() } },
        onRequestLocalMusicPermission = {
            // Build 72: the dashboard's Local tab asked for the
            // audio-files permission. The system dialog is requested
            // from the host activity on the virtual display — it may
            // appear on the car screen or on the phone; either way the
            // page re-polls localPermission() and sees the grant, so
            // no result handling is needed here. No host activity
            // (or any failure) leaves the page's honest "grant it on
            // the phone" state in place.
            main.post {
                try {
                    val host = CarDisplayHostActivity.currentActivity() ?: return@post
                    androidx.core.app.ActivityCompat.requestPermissions(
                        host,
                        arrayOf(localMusicPermissionName(Build.VERSION.SDK_INT)),
                        CarModeDisplay.REQUEST_LOCAL_MUSIC,
                    )
                } catch (_: Exception) { }
            }
        },
    )
    private val webView: WebView = AppsWebView.createDashboard(context, bridge).apply {
        layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
    }
    /** Home, shown only while the dashboard browser is open (third-party main document).
     * Build 66: the house is a vector drawable, not the "⌂" text glyph — that
     * glyph rendered as a plain X on the car's display pipeline (Naomi's
     * build-65 photo of the back/home pill), so text glyphs are not trusted
     * for icons here. */
    private val homeOverlay: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(20), dp(12), dp(20), dp(12))
        background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(0xCC17181C.toInt()) }
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END,
        ).apply { topMargin = dp(16); rightMargin = dp(16) }
        visibility = View.GONE
        isClickable = true
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_car_home)
            layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
        })
        addView(TextView(context).apply {
            text = "Home"
            textSize = 22f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = dp(8) }
        })
        setOnClickListener {
            AppsWebView.exitBrowserMode(webView, bridge)
            visibility = View.GONE
        }
    }
    /**
     * Build 66 — the car's back/home buttons, IN the dashboard view.
     * The old system-overlay pill (TouchInjectionService.showCarButtons(),
     * a TYPE_ACCESSIBILITY_OVERLAY window added through the phone's
     * WindowManager) could never be placed on the car's virtual display:
     * its END|BOTTOM gravity landed it at the left edge, mid-screen, in
     * Naomi's build-65 car photo — and its "⌂" text glyph rendered as a
     * plain X there. This pill is a normal child of CarDashboardView, so
     * it is laid out by the same pass as the WebView itself: right edge,
     * above the map controls (the literal bottom-right corner is the
     * speed card's spot — right:30px bottom:30px in the page — and the
     * map controls stack above it to ~448px from the bottom, so 320dp
     * up is the first free spot in the bottom-right area), small, with
     * vector icons (never text glyphs) and a × to hide it for the
     * session. Back goes through the accessibility service's global
     * back when it is running, else the dashboard's own back handling;
     * Home opens the car launcher, else the dashboard Home. A press
     * dims its button briefly, as the old pill did.
     */
    private val carButtonsPill: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(0xCC17181C.toInt()) }
        setPadding(dp(4), dp(4), dp(4), dp(4))
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.END or Gravity.BOTTOM,
        ).apply { rightMargin = dp(16); bottomMargin = dp(320) }
        fun iconButton(icon: Int, onClick: () -> Unit) = ImageView(context).apply {
            setImageResource(icon)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setOnClickListener { onClick() }
            setOnTouchListener { view, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> view.alpha = 0.55f
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.alpha = 1f
                }
                false
            }
        }
        val divider = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(1), dp(28)).apply {
                gravity = Gravity.CENTER_VERTICAL
                marginStart = dp(2); marginEnd = dp(2)
            }
            setBackgroundColor(0x55FFFFFF.toInt())
        }
        val divider2 = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(1), dp(28)).apply {
                gravity = Gravity.CENTER_VERTICAL
                marginStart = dp(2); marginEnd = dp(2)
            }
            setBackgroundColor(0x55FFFFFF.toInt())
        }
        addView(iconButton(R.drawable.ic_car_back) {
            val service = TouchInjectionService.instance
            if (service == null || !service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)) {
                handleBackKey()
            }
        })
        addView(divider)
        addView(iconButton(R.drawable.ic_car_home) {
            val service = TouchInjectionService.instance
            if (service == null) {
                webView.evaluateJavascript("NightMapTest.railTap('home')", null)
            } else {
                service.openCarLauncher()
            }
        })
        addView(divider2)
        addView(iconButton(R.drawable.ic_car_close) { visibility = View.GONE })
    }
    private var lastPlaying = false
    private var lastNotificationsVersion = 0

    /** Load a GNav URL, unless the view already shows it (see [gnavUrl]). Main thread. */
    private fun navigateGnav(url: String) {
        if (gnavUrl == url) return
        gnavUrl = url
        gnavView.loadUrl(url)
    }

    private fun hideYouTube() {
        ytFullscreen = false
        youTubeOverlay.hide()
    }

    /**
     * Build 67: true fullscreen covers the WHOLE stage. The view is
     * re-laid out at the full stage rect (0, 0, stageW, stageH), derived
     * from the last page rect — the YouTube rect is the standalone
     * full-stage rect right of the rail (x = rail width, y = 0), so the
     * stage is x + w wide and h tall, at the same fit scale and origin.
     * The rail (the dashboard WebView underneath) and the back/home pill
     * are covered, so nothing but the video shows; the PlayerView fits
     * the video inside without cropping, so a 16:9 video on the 2:1 car
     * stage still has slim side bars, exactly like the official app.
     * Exit restores the page's rect (and the pill). A no-op while
     * YouTube is hidden — the flag is what matters then, so a re-show
     * while fullscreen restores the fullscreen rect (see onShowYouTube).
     */
    private fun setYouTubeFullscreen(full: Boolean) {
        ytFullscreen = full
        if (!youTubeOverlay.isVisible) return
        val last = lastYtPlacement ?: return
        if (full) {
            pillWasVisibleBeforeFullscreen = carButtonsPill.visibility == View.VISIBLE
            carButtonsPill.visibility = View.GONE
            youTubeOverlay.show(0.0, 0.0, last.x + last.w, last.h, last.scale, last.stageX, last.stageY)
        } else {
            if (pillWasVisibleBeforeFullscreen) carButtonsPill.visibility = View.VISIBLE
            youTubeOverlay.show(last.x, last.y, last.w, last.h, last.scale, last.stageX, last.stageY)
        }
    }

    /**
     * Back from a native view (GNav's "‹ Back" pill, the car's back key):
     * tell the PAGE to go Home (railTap), so the page hides the native
     * view through the bridge and its own state stays in sync. Hiding the
     * native view directly would leave the page thinking the screen is
     * open, and its next fit() re-send would pop the view back up. True
     * when a native view was open.
     */
    fun handleBackKey(): Boolean {
        // Build 67: back exits fullscreen first (official-app behaviour) —
        // only a second back leaves the screen for Home.
        if (youTubeView.isFullscreen) {
            youTubeView.exitFullscreen()
            return true
        }
        if (!youTubeOverlay.isVisible && !gnavOverlay.isVisible) return false
        webView.evaluateJavascript("NightMapTest.railTap('home')", null)
        return true
    }

    init {
        addView(webView)
        addView(gnavView)
        addView(gnavBackButton)
        addView(youTubeView)
        addView(homeOverlay)
        addView(carButtonsPill)
        // Build 64: the car dashboard is live on the virtual display, so
        // the app-background rule must NOT pause YouTube while it is up —
        // backgrounding the phone mid-drive is "still in dashboard".
        YouTubeSession.setCarDashboardActive(true)
        LocalMusicPlayer.setCarDashboardActive(true)
        // Build 73, issue 6: the map and the speed gauge need the phone's
        // location — ask once when the dashboard opens, instead of leaving
        // "No GPS fix" until the owner finds the button in Advanced
        // options. The dialog may appear on the car screen or the phone;
        // either way the page re-polls getLocation() and sees the fix, so
        // no result handling is needed here. Already granted: no-op.
        if (context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) {
            main.post {
                try {
                    val host = CarDisplayHostActivity.currentActivity() ?: return@post
                    androidx.core.app.ActivityCompat.requestPermissions(
                        host,
                        arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION),
                        CarModeDisplay.REQUEST_LOCATION,
                    )
                } catch (_: Exception) { }
            }
        }
        // Build 71, issue 1: the Home pill must hear YouTube state
        // changes, not just phone-session changes (the collector below
        // only pushes on the phone session). A video starting, pausing,
        // buffering or ending pushes 'media' into the page at once, so
        // the pill reflects YouTube promptly instead of waiting for the
        // 1 s poll — and instead of never updating while the phone
        // session sits still.
        YouTubeSession.onMediaStateChanged = {
            webView.evaluateJavascript("PhoneBridge._push('media')", null)
        }
        // Build 72: the same push for local music — a local start,
        // pause or track end moves the pill at once.
        LocalMusicPlayer.onMediaStateChanged = {
            webView.evaluateJavascript("PhoneBridge._push('media')", null)
        }
        AppsWebView.loadDashboard(webView)
        bridge.start()
        onAppsNote("Web dashboard opened")
        scope.launch {
            CarInfoListener.info.collect { info ->
                if (info.mediaPlaying && !lastPlaying) {
                    webView.evaluateJavascript("PhoneBridge._push('media')", null)
                }
                lastPlaying = info.mediaPlaying
                if (info.notificationsVersion != lastNotificationsVersion) {
                    lastNotificationsVersion = info.notificationsVersion
                    webView.evaluateJavascript("PhoneBridge._push('notifications')", null)
                }
            }
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    fun release() {
        scope.cancel()
        bridge.stop()
        YouTubeSession.onMediaStateChanged = null
        LocalMusicPlayer.onMediaStateChanged = null
        // Build 64: the car dashboard is gone — the background rule applies
        // again (a later dashboard re-registers itself in init).
        YouTubeSession.setCarDashboardActive(false)
        LocalMusicPlayer.setCarDashboardActive(false)
        youTubeOverlay.release()
        gnavOverlay.release()
        gnavBackButton.visibility = View.GONE
        carButtonsPill.visibility = View.GONE
        gnavUrl = null
        youTubeView.release()
        gnavView.stopLoading()
        (gnavView.parent as? ViewGroup)?.removeView(gnavView)
        gnavView.destroy()
        DashboardHttpServer.stop()
        webView.stopLoading()
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.destroy()
    }
}
