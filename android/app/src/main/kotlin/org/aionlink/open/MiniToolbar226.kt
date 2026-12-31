package org.aionlink.open

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 226: floating mini-app toolbar (owner request): Back / Home /
 * Keyboard / Close, always reachable over a fullscreen mini-app
 * that has no back of its own. Collapses to a small handle after
 * [AUTO_COLLAPSE_MS] so it never covers the app while driving;
 * tapping the handle re-opens it. Text labels, not glyphs (65:
 * glyphs rendered wrong on the car pipeline).
 */
class MiniToolbar226(
    context: Context,
    private val onBack: () -> Unit,
    private val onHome: () -> Unit,
    private val onKeyboard: () -> Unit,
    private val onClose: () -> Unit,
) : LinearLayout(context) {

    private val buttons = mutableListOf<TextView>()
    private var expanded = true
    private val collapse = Runnable { setExpanded(false) }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        elevation = 12f // above mini surface (4), same as pills
        setPadding(dp(10), dp(8), dp(10), dp(8))
        background = GradientDrawable().apply {
            cornerRadius = dp(999).toFloat(); setColor(0xCC17181C.toInt())
        }
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
        ).apply { bottomMargin = dp(18) }
        visibility = View.GONE
        addButton("Back") { onBack() }
        addButton("Home") { onHome() }
        addButton("Keyboard") { onKeyboard() }
        addButton("Close") { onClose() }
        setOnClickListener { if (!expanded) setExpanded(true) }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun addButton(label: String, action: () -> Unit) {
        val b = TextView(context).apply {
            text = label; textSize = 19f; setTextColor(Color.WHITE)
            gravity = Gravity.CENTER; isClickable = true
            setPadding(dp(22), dp(12), dp(22), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(999).toFloat(); setColor(0x33FFFFFF)
            }
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
                .apply { leftMargin = dp(6); rightMargin = dp(6) }
            setOnClickListener { action(); poke() }
        }
        buttons += b; addView(b)
    }

    /** Show expanded and restart the auto-collapse timer. */
    fun show226() {
        visibility = View.VISIBLE
        setExpanded(true)
    }
    fun hide226() {
        removeCallbacks(collapse)
        visibility = View.GONE
    }
    private fun poke() {
        removeCallbacks(collapse)
        postDelayed(collapse, AUTO_COLLAPSE_MS)
    }
    private fun setExpanded(on: Boolean) {
        expanded = on
        buttons.forEach { it.visibility = if (on) View.VISIBLE else View.GONE }
        if (on) poke() else removeCallbacks(collapse)
        // Collapsed = small handle pill (padding only, tap to open).
        setPadding(dp(if (on) 10 else 34), dp(8), dp(if (on) 10 else 34), dp(8))
        requestLayout()
    }
    val isExpanded226: Boolean get() = expanded

    companion object { const val AUTO_COLLAPSE_MS = 5000L }
}

/** 226 pure wheel logic: middle key (85) short press = play/pause,
 *  long press (>=600ms) = Back, media suppressed. */
internal object WheelMiddle226 {
    const val LONG_MS = 600L
    fun isLong(downAt: Long, upAt: Long): Boolean = downAt > 0 && upAt - downAt >= LONG_MS
}
