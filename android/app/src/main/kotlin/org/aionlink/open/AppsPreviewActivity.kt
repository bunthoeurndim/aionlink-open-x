package org.aionlink.open

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

/**
 * On-phone preview of the web dashboard: the same dashboard page, the same WebView
 * settings and the same phone bridge as the car dashboard, shown on this phone so the
 * owner can try it without the car. Touch, keyboard and pinch work here as on any phone
 * screen; the car shows the same pages through the single-pointer touch path, with no
 * keyboard and no pinch. GPS speed works here too, from the phone's own GPS.
 *
 * Build 52: no native top bar — the WebView fills the whole screen and the dashboard
 * page's own rail ✕ button (visible only in the preview, via the bridge's isPreview)
 * exits. Android back still finishes the preview too.
 */
class AppsPreviewActivity : ComponentActivity() {
    private var shellBanner: TextView? = null
    private var shellLoading: LinearLayout? = null
    private var webView: WebView? = null
    private var bridge: DashboardBridge? = null
    private var homeOverlay: TextView? = null
    private var youTubeView: YouTubeScreenView? = null
    private var youTubeOverlay: StageOverlay? = null
    /** Build 67: the last rect the page passed for YouTube, and whether it
     * is fullscreen — same pattern as the car host (see
     * setYouTubeFullscreen). */
    private var lastYtPlacement: StageOverlay.Placement? = null
    private var ytFullscreen = false
    private var gnavView: WebView? = null
    private var gnavOverlay: StageOverlay? = null
    private var gnavUrl: String? = null
    /** Build 65 — the way back from GNav (same pill as the car host): a
     * small "‹ Back" at the bottom-left of the GNav rect, shown only while
     * GNav is up. Google's own page has no back button, and its sign-in
     * page had none either. Tapping it tells the page to go Home. */
    private var gnavBackButton: TextView? = null
    private var aaMapButton: TextView? = null
    /** Build 81: mini-app test surface — a virtual display at car size
     * shown full-screen in the preview, with a real app launched on it. */
    private var miniAppSurface: SurfaceView? = null
    private var miniAppBack: TextView? = null
    private var miniAppStatus: TextView? = null
    private var miniAppHost: MiniAppHost? = null
    private var miniAppDisplayId = -1
    private var miniAppPkg: String? = null
    /** Build 87: Maps mini-app embedded in the stage (replaces GNav). */
    private var miniView: MiniAppSurfaceView? = null
    private var miniOverlay: StageOverlay? = null
    private var assistive227: AssistiveTouch227? = null // 227
    /** 236: true when Preview is pure DeX standalone (no dashboard). */
    private var dexPreview236 = false
    /** 236: uptime of last Back in pure DeX Preview; double-Back exits. */
    private var lastDexBack236 = 0L
    /** 237: size applied to this Preview; onResume recreates if changed. */
    private var appliedSize237: DisplaySize235? = null
    private var rootView: FrameLayout? = null
    private var themeListener: ((Boolean) -> Unit)? = null
    private val miniViews = mutableMapOf<String, MiniAppSurfaceView>()
    private val miniOverlays = mutableMapOf<String, StageOverlay>()

    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /** Build 72: the Local tab's audio-files permission (READ_MEDIA_AUDIO
     * on Android 13+, READ_EXTERNAL_STORAGE below). The page re-polls
     * localPermission() after the dialog, so the result needs no handling. */
    private val localMusicPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Build 168: Preview opens anyway, shell on or off. Shell is
        // checked first; off = degraded dashboard + plain banner (no
        // modal, no Wi-Fi blocker/hold), shell start in parallel only
        // on real Wi-Fi.
        val shellOn = ShellService.isRunning()
        MiniAppLog.add("preview open shellOn=$shellOn bank=${BankMode.isOn(this)} path=${if (shellOn) "shell-on" else "connecting-shell"}")
        initPreview()
        // Build 177: always auto-connect + verify shell (no manual
        // Shell spike click), any Wi-Fi state; loopback pin needs no
        // Wi-Fi. When shell arrives after degraded open, refresh the
        // dashboard so mini-apps become available without reopening.
        shellBanner?.visibility = View.GONE
        shellLoading?.visibility = if (shellOn) View.GONE else View.VISIBLE
        if (!shellOn) android.os.Handler(mainLooper).postDelayed({
            if (!isFinishing && !isDestroyed && !ShellService.isRunning()) {
                shellLoading?.visibility = View.GONE
                shellBanner?.text = "Shell OFF — dashboard works, mini-apps/sound limited. Start shell on Wi-Fi."
                shellBanner?.visibility = View.VISIBLE
                MiniAppLog.add("preview shell loading timeout: opening degraded")
            }
        }, 20000)
        ShellService.ensureReadyAndVerify(this, "preview") { msg ->
            MiniAppLog.add("preview shell auto: $msg")
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                shellLoading?.visibility = View.GONE
                if (ShellService.isRunning()) {
                    shellBanner?.visibility = View.GONE
                    if (!shellOn && miniAppSurface?.visibility != View.VISIBLE) {
                        MiniAppLog.add("preview shell arrived: refreshing dashboard for mini-apps")
                        webView?.reload()
                    }
                } else { shellBanner?.visibility = View.VISIBLE; shellBanner?.text = "Shell OFF — dashboard works, mini-apps/sound limited. Start shell on Wi-Fi." }
            }
        }
        // Build 193 one truth: poll live binder; late shell clears
        // banner/loading and refreshes dashboard once.
        var wasOn = shellOn
        val poll = object : Runnable { override fun run() {
            if (isFinishing || isDestroyed) return
            val on = ShellService.isRunning()
            if (on) { shellLoading?.visibility = View.GONE; shellBanner?.visibility = View.GONE
                if (!wasOn && miniAppSurface?.visibility != View.VISIBLE) { MiniAppLog.add("preview shell arrived (poll): refreshing dashboard"); webView?.reload() } }
            wasOn = on
            android.os.Handler(mainLooper).postDelayed(this, 1000)
        } }
        android.os.Handler(mainLooper).postDelayed(poll, 1000)
    }

    private fun initPreview() {
        // 236: toggle ON = pure DeX standalone Preview. No dashboard
        // WebView/rail/AssistiveTouch/embedded mini-apps are built.
        if (SamsungDex233.previewPure236(SamsungDex233.enabled(this))) {
            initPureDexPreview236(); return
        }
        MiniAppLog.add("preview236 standard dashboard (DeX toggle OFF)")
        appliedSize237 = DisplaySizePrefs235.standard(this)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (miniAppSurface?.visibility == View.VISIBLE) { closeMiniApp(); return }
                // Build 65: a native view up — back goes Home IN THE PAGE
                // (railTap), so the page hides the view through the bridge
                // and its own state stays in sync. The old code hid the
                // native view directly, leaving the page thinking the
                // screen was open — its next fit() re-send popped the view
                // back up, and on GNav's login page there was no way back
                // at all. Nothing open: back finishes the preview.
                if (youTubeView?.isFullscreen == true) {
                    // Build 67: back exits fullscreen first (official-app
                    // behaviour) — only a second back leaves the screen.
                    youTubeView?.exitFullscreen()
                    return
                }
                if (DashboardBridge.aaFullMap) {
                    webView?.evaluateJavascript("window.__aaSplitMap&&window.__aaSplitMap()", null)
                    return
                }
                if (youTubeOverlay?.isVisible == true || gnavOverlay?.isVisible == true) {
                    webView?.evaluateJavascript("NightMapTest.railTap('home')", null)
                    return
                }
                this@AppsPreviewActivity.finish()
            }
        })
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED) {
            locationPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        // Build 52: no native top bar — the WebView fills the whole screen and the
        // dashboard page's own rail ✕ button (visible only in the preview) exits.
        val root = FrameLayout(this).apply {
            setBackgroundColor(if (DashboardBridge.effectiveLight(this@AppsPreviewActivity)) 0xFFF1F1F3.toInt() else 0xFF0B0F14.toInt())
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        // Edge-to-edge (targetSdk 35): without insets the WebView and
        // shell banner draw UNDER the system nav bar — right edge in
        // landscape (media panel repeat/time clipped), bottom in
        // portrait (banner over nav buttons), emulator 180 shots.
        // Pad root by system bars + cutout so every child (dashboard,
        // banner, loading) sits inside the visible area.
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                    androidx.core.view.WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        // Native YouTube screen (branch feature/native-youtube): embedded in the
        // dashboard's fitted stage by [youTubeOverlay] from the rect the page passes
        // (same inset as the car — right of the rail, below the top chrome — inside
        // the 1920x960 stage). There is no back button on the screen: it already
        // sits inside the dashboard, and the rail beside it is the way back.
        // The YouTube screen is a landscape two-pane layout, so showing it also
        // holds the preview in sensor-landscape (see showYouTube/hideYouTube).
        val ytView = YouTubeScreenView(this).apply {
            visibility = View.GONE
            // Build 67: fullscreen expands the view to the whole screen
            // (see setYouTubeFullscreen) — same pattern as the car host.
            onFullscreenChanged = { full -> runOnUiThread { setYouTubeFullscreen(full) } }
            // Build 70 — the header's EN / ខ្មែរ toggle asks the page to
            // switch language (the page persists it and notifies this
            // screen back through onLanguageChanged).
            onRequestLanguageChange = { lang ->
                runOnUiThread { webView?.evaluateJavascript("setLang('$lang')", null) }
            }
        }
        youTubeView = ytView
        youTubeOverlay = StageOverlay(ytView,
            onShow = { ytView.show() }, onHide = { ytView.hide() })
        // GNav's own WebView (build 61): the full Google Maps page, no bridge,
        // below the YouTube view in z-order; positioned by [gnavOverlay].
        val gnavWebView = AppsWebView.createGnavWebView(this).apply {
            visibility = View.GONE
        }
        gnavView = gnavWebView
        gnavOverlay = StageOverlay(gnavWebView)
        val dashBridge = DashboardBridge(
            this,
            isPreviewMode = true,
            onOpenMiniApp = { pkg ->
                val latch = java.util.concurrent.CountDownLatch(1)
                var ok = false
                runOnUiThread { ok = openMiniApp(pkg); latch.countDown() }
                latch.await(3, java.util.concurrent.TimeUnit.SECONDS)
                ok
            },
            onVoiceText = { text, error ->
                runOnUiThread {
                    val q = { v: String -> "\"" + v.replace("\\", "\\\\")
                        .replace("\"", "\\\"").replace("\n", "\\n") + "\"" }
                    webView?.evaluateJavascript(
                        "window.__voiceResult && __voiceResult(${q(text)}, ${q(error)})", null)
                }
            },
            onExitPreview = { MiniAppLog.add("preview exitPreview (rail)"); finish() },
            onOpenBrowser = { url ->
                webView?.let { web -> bridge?.let { b -> AppsWebView.enterBrowserMode(web, b, url) } }
                homeOverlay?.visibility = View.VISIBLE
            },
            onShowYouTube = { x, y, w, h, scale, stageX, stageY ->
                runOnUiThread { showYouTube(x, y, w, h, scale, stageX, stageY) }
            },
            onHideYouTube = { runOnUiThread { hideYouTube() } },
            onShowGnav = { x, y, w, h, scale, stageX, stageY ->
                runOnUiThread {
                    gnavOverlay?.show(x, y, w, h, scale, stageX, stageY)
                    val density = resources.displayMetrics.density
                    val (mLeft, _) = stageOverlayMargins(x, y, scale, stageX, stageY, density)
                    val mBottom = ((stageY + (y + h) * scale) * density).toInt()
                    gnavBackButton?.layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        leftMargin = mLeft + dp(16)
                        topMargin = (mBottom - dp(72)).coerceAtLeast(0)
                    }
                    gnavBackButton?.visibility = View.VISIBLE
                }
            },
            onHideGnav = { runOnUiThread { gnavOverlay?.hide(); gnavBackButton?.visibility = View.GONE } },
            onShowMiniApp = { pkg, x, y, w, h, scale, stageX, stageY ->
                runOnUiThread {
                    val view = miniViews.getOrPut(pkg) {
                        MiniAppSurfaceView(this, keepAlive = false) { status -> // 224 preview never holds wake locks
                            runOnUiThread {
                                if (status.isBlank()) miniAppStatus?.visibility = View.GONE
                                else { miniAppStatus?.text = status; miniAppStatus?.visibility = View.VISIBLE }
                            }
                        }.also {
                            // 215 z-order: below the pills, as on the car.
                            val pillIndex = gnavBackButton?.let { b -> root.indexOfChild(b) } ?: -1
                            if (pillIndex >= 0) root.addView(it, pillIndex) else root.addView(it)
                        }
                    }
                    val overlay = miniOverlays.getOrPut(pkg) { StageOverlay(view, fitted = true, clickableOnShow = false) } // 215
                    // 218: hide = overlay parking AND view.close()
                    // (wanted=false), so a hidden mini is never
                    // stale-ready/clickable on return.
                    miniOverlays.forEach { (p, o) -> if (p != pkg) { o.hideKeepAlive(); miniViews[p]?.close() } }
                    overlay.show(x, y, w, h, scale, stageX, stageY)
                    assistive227?.show227()
                    view.open(pkg, w.toInt(), h.toInt())
                }
            },
            onHideMiniApp = { runOnUiThread { assistive227?.hide227(); miniOverlays.forEach { (p, o) -> o.hideKeepAlive(); miniViews[p]?.close() } } }, // 218
        onCloseMiniApp = { pkg -> runOnUiThread { miniOverlays.remove(pkg)?.release(); miniViews.remove(pkg)?.destroy() } }, // 215
            onGnavNavigate = { url -> runOnUiThread { navigateGnav(url) } },
            onLanguageChanged = { runOnUiThread { youTubeView?.refreshLanguage() } },
            onRequestLocalMusicPermission = {
                runOnUiThread {
                    localMusicPermission.launch(localMusicPermissionName(android.os.Build.VERSION.SDK_INT))
                }
            },
        )
        bridge = dashBridge
        val web = AppsWebView.createDashboard(this, dashBridge).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }
        webView = web
        applyPreviewScale237(DisplaySizePrefs235.standard(this)) // 237 first open
        DashboardBridge.aaMapTapListener = { runOnUiThread { web.evaluateJavascript("window.__aaFocusMap&&window.__aaFocusMap()", null) } }
        var lastAaPillKey = "" // 221 dedupe (see listener)
        DashboardBridge.aaMapButtonListener = { label, visible, x, y, w, h, scale, stageX, stageY ->
            runOnUiThread {
                val btn = aaMapButton ?: return@runOnUiThread
                // 221: the page re-reports this pill on every media
                // render (~1x/s). Mutating layoutParams/padding and
                // bringToFront() on every report requestLayout()ed
                // the root -- parent of the live mini SurfaceView --
                // once a second (573 zIndex 12<->11 fight, surface
                // destroyed vis=0 after ready). Apply only on a real
                // change; bring to front only on hidden->visible
                // (mini no longer bringToFronts above the pill, 221).
                val density = resources.displayMetrics.density
                val (mLeft, mTop) = stageOverlayMargins(x + w - 220, y + 24, scale, stageX, stageY, density)
                val wantLeft = mLeft.coerceAtLeast(0); val wantTop = mTop.coerceAtLeast(0)
                val wantText = (22 * scale).toFloat().coerceAtLeast(11f)
                val padX = (26 * scale * density).toInt(); val padY = (14 * scale * density).toInt()
                // Key on reported values, not view getters (textSize
                // getter is px, setter is sp -- never equal).
                val key = "$label|$visible|$wantLeft|$wantTop|$wantText|$padX|$padY"
                if (key == lastAaPillKey) return@runOnUiThread
                lastAaPillKey = key
                val wasVisible = btn.visibility == View.VISIBLE
                btn.text = label
                btn.visibility = if (visible) View.VISIBLE else View.GONE
                if (visible) {
                    btn.layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { leftMargin = wantLeft; topMargin = wantTop }
                    btn.textSize = wantText
                    btn.setPadding(padX, padY, padX, padY)
                    if (!wasVisible) btn.bringToFront()
                }
            }
        }
        root.addView(web)
        root.addView(gnavWebView)
        val mini = MiniAppSurfaceView(this, keepAlive = false) { status -> // 224
            runOnUiThread {
                if (status.isBlank()) miniAppStatus?.visibility = View.GONE
                else { miniAppStatus?.text = status; miniAppStatus?.visibility = View.VISIBLE }
            }
        }
        miniView = mini
        miniOverlay = StageOverlay(mini, clickableOnShow = false) // 215
        root.addView(mini)
        gnavBackButton = TextView(this).apply {
            text = "‹ Back"
            textSize = 20f; elevation = 12f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(12), dp(22), dp(12))
            background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(0xCC17181C.toInt()) }
            visibility = View.GONE
            isClickable = true
            setOnClickListener {
                webView?.evaluateJavascript("NightMapTest.railTap('home')", null)
            }
        }.also { root.addView(it) }
        root.addView(ytView)
        aaMapButton = TextView(this).apply {
            text = "Full map"; textSize = 20f; elevation = 12f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(26), dp(14), dp(26), dp(14))
            background = GradientDrawable().apply { cornerRadius = dp(999).toFloat(); setColor(0xFF1A73E8.toInt()) }
            visibility = View.GONE; isClickable = true
            setOnClickListener { webView?.evaluateJavascript("window.__aaToggleFullMap&&window.__aaToggleFullMap()", null) }
        }.also { root.addView(it) }
        homeOverlay = TextView(this).apply {
            text = "⌂ Home"
            textSize = 22f; elevation = 12f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(12), dp(20), dp(12))
            background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(0xCC17181C.toInt()) }
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END,
            ).apply { topMargin = dp(16); rightMargin = dp(16) }
            visibility = View.GONE
            isClickable = true
            setOnClickListener {
                webView?.let { w -> AppsWebView.exitBrowserMode(w, dashBridge) }
                visibility = View.GONE
            }
        }.also { root.addView(it) }
        // Build 81: mini-app overlay (hidden until the page's Google
        // Maps tile asks). The SurfaceView shows the virtual display;
        // touches are scaled to car size and replayed as accessibility
        // gestures on that display — the same path car touches take.
        val miniSurface = SurfaceView(this).apply {
            visibility = View.GONE
            // Build 86: fit the car-shaped 1920x960 screen centered on
            // the phone (build 85 sat left with black on the right).
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER)
            holder.setFixedSize(MiniApp.WIDTH, MiniApp.HEIGHT)
            viewTreeObserver.addOnGlobalLayoutListener {
                val parent = parent as? View ?: return@addOnGlobalLayoutListener
                if (parent.width == 0 || parent.height == 0) return@addOnGlobalLayoutListener
                val fitW = minOf(parent.width, parent.height * 2)
                val fitH = fitW / 2
                if (layoutParams.width != fitW || layoutParams.height != fitH) {
                    layoutParams = FrameLayout.LayoutParams(fitW, fitH, Gravity.CENTER)
                }
            }
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    val pkg = miniAppPkg ?: return
                    miniAppStatus?.text = "Opening Google Maps…"
                    miniAppStatus?.visibility = View.VISIBLE
                    val host = MiniAppHost(this@AppsPreviewActivity, holder.surface, pkg, keepAlive = false) { displayId, error ->
                        if (error != null || displayId < 0) {
                            miniAppStatus?.text = error ?: "App could not open"
                            miniAppStatus?.visibility = View.VISIBLE
                        } else {
                            miniAppDisplayId = displayId
                            miniAppStatus?.text =
                                if (TouchInjectionService.instance == null)
                                    "Maps is up, but touch needs Car touch accessibility ON"
                                else "Mini-app: live touch — tap, drag, pinch"
                            miniAppStatus?.visibility = View.VISIBLE
                        }
                    }
                    miniAppHost = host
                    host.start()
                }
                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    MiniAppLog.add("preview238 pure-dex surface destroyed")
                    miniAppHost?.close(); miniAppHost = null
                    miniAppDisplayId = -1
                }
            })
            setOnTouchListener { view, event ->
                val displayId = miniAppDisplayId
                if (displayId < 0) return@setOnTouchListener true
                val service = TouchInjectionService.instance ?: return@setOnTouchListener true
                val scaleX = 1920f / view.width.coerceAtLeast(1)
                val scaleY = 960f / view.height.coerceAtLeast(1)
                val pointers = (0 until event.pointerCount).map { i ->
                    Triple(event.getPointerId(i), event.getX(i) * scaleX, event.getY(i) * scaleY)
                }
                service.touchMultiDisplay(displayId, event.action, pointers)
                true
            }
        }
        miniAppSurface = miniSurface
        root.addView(miniSurface)
        miniAppStatus = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            maxWidth = (resources.displayMetrics.widthPixels * 9) / 10 // 239 long errors wrap, never clip
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(0xCC17181C.toInt()) }
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            ).apply { topMargin = dp(14) }
            visibility = View.GONE
        }.also { root.addView(it) }
        miniAppBack = TextView(this).apply {
            text = "‹ Dashboard"
            textSize = 20f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(12), dp(22), dp(12))
            background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(0xCC17181C.toInt()) }
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START,
            ).apply { leftMargin = dp(16); bottomMargin = dp(16) }
            visibility = View.GONE
            isClickable = true
            setOnClickListener { closeMiniApp() }
        }.also { root.addView(it) }
        AppsWebView.loadDashboard(web)
        shellBanner = TextView(this).apply {
            text = "Shell OFF — dashboard works, mini-apps/sound limited. Start shell on Wi-Fi."
            textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setBackgroundColor(0xCC8A5A00.toInt())
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply { bottomMargin = dp(12); leftMargin = dp(72); rightMargin = dp(16) }
            visibility = if (ShellService.isRunning()) View.GONE else View.VISIBLE
        }.also { root.addView(it) }
        shellLoading = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setBackgroundColor(0xF20B0F14.toInt()); isClickable = true
            addView(ProgressBar(this@AppsPreviewActivity))
            addView(TextView(this@AppsPreviewActivity).apply {
                text = "Shell connecting… please wait"; textSize = 22f; setTextColor(Color.WHITE)
                gravity = Gravity.CENTER; setPadding(dp(24), dp(20), dp(24), dp(8))
            })
            addView(TextView(this@AppsPreviewActivity).apply {
                text = "Dashboard opens when shell is ready"; textSize = 15f; setTextColor(0xFFB7C0D2.toInt())
                gravity = Gravity.CENTER
            })
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            visibility = if (ShellService.isRunning()) View.GONE else View.VISIBLE
        }.also { root.addView(it) }
        // 227 AssistiveTouch button (Preview parity with car),
        // topmost so it floats over embedded and fullscreen minis.
        // Keyboard audit: onKeyboard -> toolbarKeyboard() ->
        // host.prepareKeyboard(displayId) -> shell
        // prepareKeyboard226 (IME policy LOCAL + Gboard); tapping
        // the mini-app's text field then raises Gboard inside the
        // mini rect. Testable here when shell + mini are ready.
        assistive227 = AssistiveTouch227(this,
            onBack = {
                if (miniAppSurface?.visibility == View.VISIBLE && miniAppDisplayId > 0)
                    miniAppHost?.injectKey(miniAppDisplayId, android.view.KeyEvent.KEYCODE_BACK)
                else miniViews.values.firstOrNull { it.isReady }?.toolbarBack()
            },
            onHome = {
                if (miniAppSurface?.visibility == View.VISIBLE) closeMiniApp()
                else webView?.evaluateJavascript("NightMapTest.railTap('home')", null)
            },
            onKeyboard = {
                if (miniAppSurface?.visibility == View.VISIBLE && miniAppDisplayId > 0)
                    miniAppHost?.prepareKeyboard(miniAppDisplayId)
                else miniViews.values.firstOrNull { it.isReady }?.toolbarKeyboard()
            },
            onClose = {
                if (miniAppSurface?.visibility == View.VISIBLE) closeMiniApp()
                else webView?.evaluateJavascript("NightMapTest.railTap('home')", null)
            },
        ).also { root.addView(it) }
        rootView = root
        setContentView(root)
        // 221: native chrome follows dashboard effective theme, live.
        val listener: (Boolean) -> Unit = { light -> runOnUiThread { applyNativeTheme(light) } }
        themeListener = listener
        DashboardBridge.displayThemeListeners.add(listener)
        applyNativeTheme(DashboardBridge.effectiveLight(this))
        // Build 87: no phone status icons over the preview.
        androidx.core.view.WindowCompat.getInsetsController(window, root)
            .hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
    }


    /** 236 pure DeX Preview: one full-screen surface, shell touch
     *  injection scaled to the 1920x960 DeX display. Android Back
     *  goes into DeX; double-Back exits Preview (no rail/exit UI). */
    private fun initPureDexPreview236() {
        dexPreview236 = true
        appliedSize237 = DisplaySizePrefs235.dex(this)
        MiniAppLog.add("preview236 pure-dex standalone (no dashboard/rail) size=${appliedSize237?.label} dpi=${appliedSize237?.dpi}")
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val now = android.os.SystemClock.uptimeMillis()
                if (now - lastDexBack236 < 2000) { finish(); return }
                lastDexBack236 = now
                if (miniAppDisplayId > 0) miniAppHost?.injectKey(
                    miniAppDisplayId, android.view.KeyEvent.KEYCODE_BACK)
                miniAppStatus?.text = "Samsung DeX — Back again to exit Preview"
                miniAppStatus?.visibility = View.VISIBLE
            }
        })
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val surface = SurfaceView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER)
            holder.setFixedSize(MiniApp.WIDTH, MiniApp.HEIGHT)
            viewTreeObserver.addOnGlobalLayoutListener {
                val parent = parent as? View ?: return@addOnGlobalLayoutListener
                if (parent.width == 0 || parent.height == 0) return@addOnGlobalLayoutListener
                val fitW = minOf(parent.width, parent.height * 2)
                val fitH = fitW / 2
                if (layoutParams.width != fitW || layoutParams.height != fitH) {
                    layoutParams = FrameLayout.LayoutParams(fitW, fitH, Gravity.CENTER)
                }
            }
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    MiniAppLog.add("preview238 pure-dex surface created")
                    miniAppStatus?.text = "Opening Samsung DeX…"
                    miniAppStatus?.visibility = View.VISIBLE
                    val host = MiniAppHost(this@AppsPreviewActivity, holder.surface,
                        SamsungDex233.DEX_HOME_PKG, keepAlive = false, dex234 = true) { displayId, error ->
                        if (error != null || displayId < 0) {
                            miniAppStatus?.text = error ?: "Samsung DeX could not open"
                            miniAppStatus?.visibility = View.VISIBLE
                        } else {
                            miniAppDisplayId = displayId
                            MiniAppLog.add("preview236 pure-dex ready display=$displayId")
                            miniAppStatus?.visibility = View.GONE
                        }
                    }
                    miniAppHost = host
                    host.start()
                }
                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    MiniAppLog.add("preview238 pure-dex surface destroyed")
                    miniAppHost?.close(); miniAppHost = null
                    miniAppDisplayId = -1
                }
            })
            setOnTouchListener { view, event ->
                val displayId = miniAppDisplayId
                if (displayId < 0) return@setOnTouchListener true
                val scaleX = MiniApp.WIDTH.toFloat() / view.width.coerceAtLeast(1)
                val scaleY = MiniApp.HEIGHT.toFloat() / view.height.coerceAtLeast(1)
                val pointers = (0 until event.pointerCount).map { i ->
                    Triple(event.getPointerId(i), event.getX(i) * scaleX, event.getY(i) * scaleY)
                }
                miniAppHost?.touch(displayId, event.action, pointers, event.downTime)
                true
            }
        }
        miniAppSurface = surface
        root.addView(surface)
        miniAppStatus = TextView(this).apply {
            text = "Opening Samsung DeX…"
            textSize = 16f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            maxWidth = (resources.displayMetrics.widthPixels * 9) / 10 // 239 long errors wrap, never clip
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat(); setColor(0xCC17181C.toInt()) }
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(14) }
        }.also { root.addView(it) }
        rootView = root
        setContentView(root)
        androidx.core.view.WindowCompat.getInsetsController(window, root)
            .hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
    }

    /** Load a GNav URL, unless the view already shows it (same rule as the car
     * host: re-showing GNav must not yank the user back to the page's start). */
    private fun navigateGnav(url: String) {
        if (gnavUrl == url) return
        gnavUrl = url
        gnavView?.loadUrl(url)
    }

    /**
     * Show the native YouTube screen (embedded in the stage at the rect the page
     * passes) and hold the preview in landscape while it is up — the screen lays
     * out two-pane (player left, results right) in landscape, and the player is
     * unusable squashed into a portrait phone. SENSOR_LANDSCAPE still lets the user
     * flip between the two landscape orientations. The orientation hold is set only
     * on the hidden -> visible transition: a mere reposition (rotation, rail-style
     * change) must not re-request it. Restored on hide. NOTE: this only works
     * without losing the WebView/YouTube view if the activity handles rotation
     * itself — the manifest needs
     * android:configChanges="orientation|screenSize|screenLayout|keyboardHidden"
     * on this activity, otherwise requesting landscape recreates the activity,
     * reloads the WebView and drops the YouTube view (audio survives: the
     * session is a shared object).
     */
    private fun showYouTube(x: Double, y: Double, w: Double, h: Double, scale: Double, stageX: Double, stageY: Double) {
        val wasVisible = youTubeOverlay?.isVisible == true
        lastYtPlacement = StageOverlay.Placement(x, y, w, h, scale, stageX, stageY)
        // Build 67: a fit() re-send while fullscreen re-applies the
        // fullscreen rect instead of shrinking the view back.
        if (ytFullscreen) setYouTubeFullscreen(true)
        else youTubeOverlay?.show(x, y, w, h, scale, stageX, stageY)
        if (!wasVisible) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    private fun hideYouTube() {
        ytFullscreen = false
        youTubeOverlay?.hide()
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    /**
     * Build 67: true fullscreen covers the WHOLE phone screen. Same
     * derivation as the car host: the YouTube rect is the standalone
     * full-stage rect right of the rail (x = rail width, y = 0), so the
     * stage is x + w wide and h tall, at the same fit scale and origin.
     * Exit restores the page's rect. A no-op while YouTube is hidden.
     */
    private fun setYouTubeFullscreen(full: Boolean) {
        ytFullscreen = full
        if (youTubeOverlay?.isVisible != true) return
        val last = lastYtPlacement ?: return
        if (full) {
            youTubeOverlay?.show(0.0, 0.0, last.x + last.w, last.h, last.scale, last.stageX, last.stageY)
        } else {
            youTubeOverlay?.show(last.x, last.y, last.w, last.h, last.scale, last.stageX, last.stageY)
        }
    }

    /** Build 81: show the mini-app surface; the display + launch happen
     * when its surface is created. False only when Maps is not installed. */
    private fun openMiniApp(pkg: String): Boolean {
        if (packageManager.getLaunchIntentForPackage(pkg) == null) return false
        // Build 82: without Shizuku ready, say why and do NOT cover the
        // dashboard (build 81's stuck layer). The status pill shows the
        // reason; the dashboard stays touchable underneath.
        MiniApp.blockedReason(this)?.let { reason ->
            miniAppStatus?.text = reason
            miniAppStatus?.visibility = View.VISIBLE
            return true
        }
        miniAppPkg = pkg
        assistive227?.show227() // 227: button over fullscreen mini too
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        // 218: force shown state on the legacy fullscreen surface too.
        miniAppSurface?.alpha = 1f
        miniAppSurface?.visibility = View.VISIBLE
        miniAppBack?.visibility = View.VISIBLE
        return true
    }

    private fun closeMiniApp() {
        assistive227?.hide227() // 227
        miniAppPkg = null
        miniAppSurface?.visibility = View.GONE
        miniAppBack?.visibility = View.GONE
        miniAppStatus?.visibility = View.GONE
        miniAppHost?.close(); miniAppHost = null
        miniAppDisplayId = -1
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    override fun onResume() {
        super.onResume(); bridge?.start(); webView?.onResume()
        // 237: display-size changes apply in Preview immediately
        // (owner: size did nothing in Preview -- it was next-connect
        // only and the running host/dashboard never recreated).
        val want237 = DisplaySizePrefs235.forMode(this, dexPreview236)
        if (appliedSize237 != null && appliedSize237 != want237) {
            MiniAppLog.add("preview237 display size ${appliedSize237?.label} -> ${want237.label} (${want237.dpi}dpi) recreating")
            if (dexPreview236) {
                // Recreate pure DeX host at new density.
                miniAppHost?.close(); miniAppHost = null; miniAppDisplayId = -1
                val surf = miniAppSurface
                if (surf != null && surf.holder.surface.isValid) {
                    val host = MiniAppHost(this, surf.holder.surface,
                        SamsungDex233.DEX_HOME_PKG, keepAlive = false, dex234 = true) { displayId, error ->
                        if (error == null && displayId >= 0) {
                            miniAppDisplayId = displayId
                            MiniAppLog.add("preview237 pure-dex resized display=$displayId dpi=${want237.dpi}")
                        } else MiniAppLog.add("preview237 pure-dex resize failed: $error")
                    }
                    miniAppHost = host; host.start()
                }
            } else {
                // Standard: dashboard scale + mini-apps reopen at new dpi.
                applyPreviewScale237(want237)
                miniViews.values.forEach { it.close() }
                miniAppHost?.close(); miniAppHost = null; miniAppDisplayId = -1
                webView?.reload()
            }
        }
        appliedSize237 = want237
    }

    /** 237: Preview dashboard follows Standard display size
     *  (car dashboard gets it via virtual-display dpi). */
    private fun applyPreviewScale237(size: DisplaySize235) {
        val pct = when (size) {
            DisplaySize235.SMALL -> 75
            DisplaySize235.NORMAL -> 100
            DisplaySize235.ZOOMED -> 125
        }
        webView?.setInitialScale(pct)
        webView?.settings?.textZoom = pct
        MiniAppLog.add("preview237 dashboard scale=$pct% size=${size.label}")
    }

    override fun onStart() {
        super.onStart()
        // Build 64: returning to the app clears the background state — the
        // video stays paused where it stopped until she presses play
        // (nothing auto-resumes).
        YouTubeSession.onAppForegrounded()
    }

    // 221: lifecycle in the mini log -- window teardown (finish/
    // background) destroys the mini surface vis=0 exactly like the
    // 573 failure; next diagnostics must tell them apart.
    override fun onPause() {
        MiniAppLog.add("preview onPause finishing=$isFinishing")
        bridge?.stop(); webView?.onPause(); super.onPause()
    }

    override fun onStop() {
        // Build 64: minimizing / switching away / screen off stops YouTube
        // audio. Hiding the YouTube screen for another menu does NOT go
        // through here (the activity stays visible), so audio keeps
        // playing inside the dashboard, as before.
        YouTubeSession.pauseOnAppBackground()
        // Build 72: the same rule for local music.
        LocalMusicPlayer.pauseOnAppBackground()
        super.onStop()
    }

    /** 221: root/WebView bg + Back/Home/status pills + loading follow
     *  the dashboard effective theme (were hardcoded dark: light mode
     *  had dark letterbox and dark pills around a light dashboard). */
    private fun applyNativeTheme(light: Boolean) {
        val bg = if (light) 0xFFF1F1F3.toInt() else 0xFF0B0F14.toInt()
        rootView?.setBackgroundColor(bg)
        webView?.setBackgroundColor(bg)
        val pillBg = if (light) 0xE6FFFFFF.toInt() else 0xCC17181C.toInt()
        val pillFg = if (light) 0xFF17191A.toInt() else Color.WHITE
        listOf(gnavBackButton, homeOverlay, miniAppStatus, miniAppBack).forEach { pill ->
            pill?.setTextColor(pillFg)
            (pill?.background as? GradientDrawable)?.setColor(pillBg)
        }
        shellLoading?.setBackgroundColor(if (light) 0xF2F1F1F3.toInt() else 0xF20B0F14.toInt())
        shellLoading?.let { box ->
            for (i in 0 until box.childCount) (box.getChildAt(i) as? TextView)?.setTextColor(pillFg)
        }
        shellBanner?.setBackgroundColor(if (light) 0xFFFFF3D6.toInt() else 0xCC8A5A00.toInt())
        shellBanner?.setTextColor(if (light) 0xFF6B4A00.toInt() else Color.WHITE)
    }

    /** 221: phone dark/light toggle while Preview is open (uiMode in
     *  configChanges, so no recreate/reload): re-resolve System. */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        webView?.evaluateJavascript(
            "window.NightMapTest&&NightMapTest.setDisplayMode(NightMapTest.displayMode())", null)
        applyNativeTheme(DashboardBridge.effectiveLight(this))
    }

    override fun onDestroy() {
        MiniAppLog.add("preview onDestroy finishing=$isFinishing")
        themeListener?.let { DashboardBridge.displayThemeListeners.remove(it) }
        themeListener = null
        miniAppHost?.close(); miniAppHost = null
        miniViews.values.forEach { it.destroy() }
        miniView?.destroy()
        bridge?.stop()
        youTubeOverlay?.release()
        gnavOverlay?.release()
        gnavUrl = null
        youTubeView?.release()
        youTubeView = null
        youTubeOverlay = null
        gnavView?.let { gnav ->
            gnav.stopLoading()
            (gnav.parent as? ViewGroup)?.removeView(gnav)
            gnav.destroy()
        }
        gnavView = null
        gnavOverlay = null
        DashboardHttpServer.stop()
        webView?.let { web ->
            web.stopLoading()
            (web.parent as? ViewGroup)?.removeView(web)
            web.destroy()
        }
        webView = null
        super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
