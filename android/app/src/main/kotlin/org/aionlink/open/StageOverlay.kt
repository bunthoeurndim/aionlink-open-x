package org.aionlink.open

import android.view.View
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Build 61: a native view positioned inside the dashboard's fitted stage.
 *
 * GNav (full Google Maps page) and YouTube are native views ABOVE the dashboard WebView,
 * so only the page knows where they belong: it passes each one a rect in CSS px, which
 * on Android is 1:1 with dp, and this class turns it into layout params on the host's
 * FrameLayout (density converts dp to physical px). The host adds the view itself, in
 * z-order (dashboard WebView < GNav view < YouTube view < home overlay) — this class
 * never adds or removes it, it only positions it and tracks visibility.
 *
 * Showing is idempotent: a re-show with the same rect does nothing, and a re-show with
 * a moved rect only repositions (no reload, no re-attach) — the page re-sends the rect
 * from fit() on rotation, rail-style change and resize, and that must not disturb the
 * view. [onShow] fires only on the hidden -> visible transition (YouTube's show()
 * re-attaches the player, so it must not run on a mere reposition); [onHide] fires
 * only on the visible -> hidden transition.
 */
class StageOverlay(
    private val view: View,
    private val onShow: () -> Unit = {},
    private val onHide: () -> Unit = {},
) {
    data class Rect(val x: Double, val y: Double, val w: Double, val h: Double) {
        fun sameAs(other: Rect) =
            abs(x - other.x) < 0.5 && abs(y - other.y) < 0.5 &&
            abs(w - other.w) < 0.5 && abs(h - other.h) < 0.5
    }

    /** Last rect applied, in dp; null while hidden. */
    private var lastRect: Rect? = null

    val isVisible: Boolean get() = lastRect != null

    /** Show the view at the rect, or reposition it if already shown. */
    fun show(x: Double, y: Double, w: Double, h: Double) {
        val rect = Rect(x, y, w, h)
        val wasVisible = isVisible
        if (wasVisible && lastRect?.sameAs(rect) == true) return
        val density = view.resources.displayMetrics.density
        view.layoutParams = FrameLayout.LayoutParams(
            (w * density).toInt().coerceAtLeast(1),
            (h * density).toInt().coerceAtLeast(1),
        ).apply {
            leftMargin = (x * density).toInt()
            topMargin = (y * density).toInt()
        }
        lastRect = rect
        if (!wasVisible) {
            view.visibility = View.VISIBLE
            onShow()
        }
    }

    fun hide() {
        if (!isVisible) return
        lastRect = null
        view.visibility = View.GONE
        onHide()
    }

    /** Drop the bookkeeping without touching the view (the host owns removal). */
    fun release() { lastRect = null }
}
