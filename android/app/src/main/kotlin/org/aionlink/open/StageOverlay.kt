package org.aionlink.open

import android.view.View
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Build 62: a native view positioned inside the dashboard's fitted stage.
 *
 * GNav (full Google Maps page) and YouTube are native views ABOVE the dashboard WebView,
 * so only the page knows where they belong. Build 61 laid them out at the FITTED size
 * (design size x the fit scale) — but a native view renders its own content at native
 * scale, so on the phone preview Google's UI and the YouTube screen both came out ~2x
 * the dashboard's scale ("too big", "not fully display fit"): the dashboard's text is
 * drawn at design size and scaled down by fit(), while the native view's text was drawn
 * at fitted size and not scaled at all.
 *
 * Build 62 is the v0.6.4 embed fix, for native views: the view is laid out at the
 * DESIGN size (the dashboard's own 1920x960 coordinates, treated as dp) and scaled by
 * the fit scale about its top-left corner — exactly like the dashboard stage itself.
 * Google then renders at the dashboard's own scale (1760 CSS px wide, not 750), and
 * the YouTube screen's layout fits the viewpoint fully with nothing cut off. The host
 * adds the view itself, in z-order (dashboard WebView < GNav view < YouTube view <
 * home overlay) — this class never adds or removes it, it only positions it and tracks
 * visibility.
 *
 * Build 63 corrects the margins: the build-62 code added the stage origin to the
 * UNSCALED design offset, so on the phone preview (fit scale ~0.4) every native view
 * sat ~150-250 dp too far right and down and ran off the stage's right/bottom edge
 * (the build-62 screenshots: YouTube's Trending list cut off, GNav's tiles offset).
 * The design offset is scaled, the stage origin is not: on-screen dp =
 * (stage + designRect * scale). The margin math is a pure function
 * ([stageOverlayMargins]) so the rule is unit-tested, not just eyeballed.
 *
 * Showing is idempotent: a re-show with the same design rect, scale and stage origin
 * does nothing, and a re-show with a moved rect only repositions (no reload, no
 * re-attach) — the page re-sends the rect from fit() on rotation, rail-style change
 * and resize, and that must not disturb the view. [onShow] fires only on the
 * hidden -> visible transition (YouTube's show() re-attaches the player, so it must
 * not run on a mere reposition); [onHide] fires only on the visible -> hidden
 * transition.
 */
/**
 * The on-screen box of a design rect, in dp, for a stage whose top-left is at
 * (stageX, stageY) dp with fit scale [scale]: the design offset is scaled, the
 * stage origin is not — on-screen dp = (stage + designRect * scale). Pure,
 * unit-tested ([StageOverlayTest]).
 */
fun stageOverlayMargins(
    x: Double, y: Double, scale: Double, stageX: Double, stageY: Double, density: Float,
): Pair<Int, Int> {
    val s = scale.toFloat().takeIf { it > 0f && it.isFinite() } ?: 1f
    return (((stageX + x * s) * density).toInt() to ((stageY + y * s) * density).toInt())
}

class StageOverlay(
    private val view: View,
    private val onShow: () -> Unit = {},
    private val onHide: () -> Unit = {},
    /** Build 92: lay out at fitted size, no view scale (mini-app surfaces:
     *  an oversize scaled SurfaceView ate touches and showed black). */
    private val fitted: Boolean = false,
    /** Build 215: mini-app surfaces pass false — the view itself owns
     *  clickable, enabled only once its host display is ready. A
     *  fit() re-show must not re-arm a not-ready transparent surface. */
    private val clickableOnShow: Boolean = true,
) {
    /**
     * One placement: the rect in the dashboard's DESIGN coordinates (dp), the fit
     * scale to apply, and the stage's top-left in the host's dp (the page's
     * lastFit.stageLeft/stageTop). The view's on-screen box is
     * (stage + designRect) * scale.
     */
    data class Placement(
        val x: Double, val y: Double, val w: Double, val h: Double,
        val scale: Double, val stageX: Double, val stageY: Double,
    ) {
        fun sameAs(other: Placement) =
            abs(x - other.x) < 0.5 && abs(y - other.y) < 0.5 &&
            abs(w - other.w) < 0.5 && abs(h - other.h) < 0.5 &&
            abs(scale - other.scale) < 0.001 &&
            abs(stageX - other.stageX) < 0.5 && abs(stageY - other.stageY) < 0.5
    }

    /** Last placement applied; null while hidden. */
    private var lastPlacement: Placement? = null

    val isVisible: Boolean get() = lastPlacement != null

    /**
     * Show the view at the design rect, scaled by [scale] about its top-left corner
     * and offset by the stage origin — or reposition it if already shown.
     */
    fun show(x: Double, y: Double, w: Double, h: Double, scale: Double, stageX: Double, stageY: Double) {
        val placement = Placement(x, y, w, h, scale, stageX, stageY)
        val density = view.resources.displayMetrics.density
        val s = scale.toFloat().takeIf { it > 0f && it.isFinite() } ?: 1f
        val (mLeft, mTop) = stageOverlayMargins(x, y, scale, stageX, stageY, density)
        val layoutScale = if (fitted) s else 1f
        val wantW = (w * layoutScale * density).toInt().coerceAtLeast(1)
        val wantH = (h * layoutScale * density).toInt().coerceAtLeast(1)
        val wantScale = if (fitted) 1f else s
        // 218: idempotent ONLY if the actual view still matches the
        // shown state. 217 trusted lastPlacement alone: a view hidden
        // outside this overlay (MiniApp close()/blocked path:
        // INVISIBLE/GONE, alpha 0, 1x1 parked at -20000) kept its
        // placement, so a same-rect re-show early-returned and never
        // restored visibility/alpha/rect -- host alive (display id,
        // touch inject ok) but surface destroyed/invisible, Preview
        // mini-app never appeared. Validate reality, not bookkeeping.
        val lp = view.layoutParams as? FrameLayout.LayoutParams
        val alreadyShown = isVisible && lastPlacement?.sameAs(placement) == true &&
            view.visibility == View.VISIBLE && view.alpha == 1f &&
            view.translationX == 0f && view.translationY == 0f &&
            view.scaleX == wantScale && view.scaleY == wantScale &&
            view.isEnabled && (!clickableOnShow || view.isClickable) &&
            lp != null && lp.width == wantW && lp.height == wantH &&
            lp.leftMargin == mLeft && lp.topMargin == mTop
        if (alreadyShown) return
        val wasShown = isVisible && view.visibility == View.VISIBLE
        view.layoutParams = FrameLayout.LayoutParams(wantW, wantH).apply {
            leftMargin = mLeft
            topMargin = mTop
        }
        view.pivotX = 0f
        view.pivotY = 0f
        view.scaleX = wantScale
        view.scaleY = wantScale
        lastPlacement = placement
        // 218: force the full shown state, every non-idempotent show.
        // clickableOnShow=false (mini surfaces) still leaves clickable
        // to the view: MiniAppSurfaceView.open() arms it only when
        // its host display is ready (215 gating unchanged).
        view.alpha = 1f
        view.translationX = 0f
        view.translationY = 0f
        if (clickableOnShow) view.isClickable = true
        view.isEnabled = true
        view.visibility = View.VISIBLE
        if (!wasShown) onShow()
    }

    fun hide() {
        // 215: never trust bookkeeping over actual view state. A view
        // made VISIBLE outside show() (open() order differs by host)
        // must still hide; onHide fires only on a real transition.
        val wasVisible = isVisible
        lastPlacement = null
        view.visibility = View.GONE
        view.isClickable = false
        view.isEnabled = false
        view.alpha = 0f
        if (wasVisible) onHide()
    }

    /** Hide without destroying the surface (mini-app keep-alive). */
    fun hideKeepAlive() {
        // 215: always apply to the view (no early-return trust), and
        // visibility=GONE on top of parking: a SurfaceView's
        // SurfaceFlinger layer does not follow alpha/translation, and
        // any relayout before the next show() could resurrect the
        // parked surface at a stale rect. GONE risk: it may destroy
        // the surface (surfaceDestroyed) — MiniAppSurfaceView keeps
        // its host across that and re-shows on the new surface; if
        // device test shows keep-alive broken, drop the GONE line
        // and keep parking only (see PATCH.md fallback).
        val wasVisible = isVisible
        lastPlacement = null
        // 217: NO GONE (215 destroyed surface, host churn/code -12
        // in Preview). INVISIBLE + parking below keeps host alive.
        view.visibility = View.INVISIBLE
        // Build 93: alpha alone left the surface on top eating touches
        // and showing black; park it fully off-screen instead.
        view.alpha = 0f
        view.translationX = -20000f
        // Build 155: SurfaceView alpha/translation alone did not hide the
        // surface on Preview (Maps popped over Settings). Shrink to 1x1
        // parked off-screen too; show() recomputes the real layout.
        view.layoutParams = FrameLayout.LayoutParams(1, 1).apply {
            leftMargin = -20000; topMargin = -20000
        }
        view.isClickable = false
        view.isEnabled = false
        if (wasVisible) onHide()
    }

    /** Drop the bookkeeping and disarm the view (the host owns removal). */
    fun release() {
        lastPlacement = null
        view.visibility = View.GONE
        view.isClickable = false
        view.isEnabled = false
        view.alpha = 0f
    }
}
