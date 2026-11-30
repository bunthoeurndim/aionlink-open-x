package org.aionlink.open

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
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
    private var webView: WebView? = null
    private var bridge: DashboardBridge? = null
    private var homeOverlay: TextView? = null
    private var youTubeView: YouTubeScreenView? = null
    private var youTubeOverlay: StageOverlay? = null
    private var gnavView: WebView? = null
    private var gnavOverlay: StageOverlay? = null
    private var gnavUrl: String? = null

    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // A native view up: back hides the topmost one (playback continues as
                // audio for YouTube) instead of finishing the preview. The page
                // still thinks the screen is open, but its fit() re-send dedupes
                // on the unchanged rect, so the view stays hidden until the user
                // re-opens the screen (forced re-send) or the fit moves.
                if (youTubeOverlay?.isVisible == true) {
                    hideYouTube()
                    return
                }
                if (gnavOverlay?.isVisible == true) {
                    gnavOverlay?.hide()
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
            setBackgroundColor(0xFF0B0F14.toInt())
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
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
            onExitPreview = { finish() },
            onOpenBrowser = { url ->
                webView?.let { web -> bridge?.let { b -> AppsWebView.enterBrowserMode(web, b, url) } }
                homeOverlay?.visibility = View.VISIBLE
            },
            onShowYouTube = { x, y, w, h, scale, stageX, stageY ->
                runOnUiThread { showYouTube(x, y, w, h, scale, stageX, stageY) }
            },
            onHideYouTube = { runOnUiThread { hideYouTube() } },
            onShowGnav = { x, y, w, h, scale, stageX, stageY ->
                runOnUiThread { gnavOverlay?.show(x, y, w, h, scale, stageX, stageY) }
            },
            onHideGnav = { runOnUiThread { gnavOverlay?.hide() } },
            onGnavNavigate = { url -> runOnUiThread { navigateGnav(url) } },
        )
        bridge = dashBridge
        val web = AppsWebView.createDashboard(this, dashBridge).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }
        webView = web
        root.addView(web)
        root.addView(gnavWebView)
        root.addView(ytView)
        homeOverlay = TextView(this).apply {
            text = "⌂ Home"
            textSize = 22f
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
        AppsWebView.loadDashboard(web)
        setContentView(root)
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
        youTubeOverlay?.show(x, y, w, h, scale, stageX, stageY)
        if (!wasVisible) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    private fun hideYouTube() {
        youTubeOverlay?.hide()
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    override fun onResume() { super.onResume(); bridge?.start(); webView?.onResume() }

    override fun onStart() {
        super.onStart()
        // Build 64: returning to the app clears the background state — the
        // video stays paused where it stopped until she presses play
        // (nothing auto-resumes).
        YouTubeSession.onAppForegrounded()
    }

    override fun onPause() { bridge?.stop(); webView?.onPause(); super.onPause() }

    override fun onStop() {
        // Build 64: minimizing / switching away / screen off stops YouTube
        // audio. Hiding the YouTube screen for another menu does NOT go
        // through here (the activity stays visible), so audio keeps
        // playing inside the dashboard, as before.
        YouTubeSession.pauseOnAppBackground()
        super.onStop()
    }

    override fun onDestroy() {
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
