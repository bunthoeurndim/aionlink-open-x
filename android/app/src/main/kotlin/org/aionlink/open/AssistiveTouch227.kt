package org.aionlink.open

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.hypot

/**
 * 227: Apple AssistiveTouch-like floating button replacing the 226
 * bottom toolbar bar (owner: big bar covers the mini-app).
 * Behaviour copied from AssistiveTouch (Apple Support): small
 * translucent circular button floats over the app, drag it anywhere
 * and it snaps to the nearest edge on release, it fades to idle
 * opacity when untouched, one tap opens a compact menu, tapping
 * outside the menu closes it. Menu grid: Back / Home / Keyboard /
 * Close. 228: restyled to Apple's actual look (owner screenshots):
 * concentric-ring button, dark translucent rounded-square menu,
 * white line icon over a small label per action, no cell boxes.
 * Icons are canvas-drawn paths, not glyphs/emoji (65: glyphs
 * rendered wrong on the car pipeline). Position persists as a fraction of the host
 * size, so car embedded, car fullscreen and Preview share one spot.
 *
 * Two host shapes:
 * - embedded/Preview: MATCH_PARENT overlay in the dashboard root.
 *   Touches outside button/menu return false from dispatch, so the
 *   mini-app/dashboard below still gets them; only while the menu
 *   is open is an outside tap consumed (it closes the menu).
 * - fullscreen mini ([windowMode]): the Presentation window is
 *   exactly button-sized (NOT_TOUCH_MODAL, so every other touch
 *   reaches the mini-app) and expands to the full display only
 *   while the menu is open, so the outside tap can close it.
 *   [onWindowBounds227] reports the window rect the host must set.
 * Movement is translation only (x/y), never layout margins: no
 * root relayout next to the live mini SurfaceView (221 lesson).
 */
class AssistiveTouch227(
    context: Context,
    private val onBack: () -> Unit,
    private val onHome: () -> Unit,
    private val onKeyboard: () -> Unit,
    private val onClose: () -> Unit,
    private val windowMode: Boolean = false,
    private val hostW: Int = 0,
    private val hostH: Int = 0,
) : FrameLayout(context) {

    private val prefs = context.getSharedPreferences("assistive227", Context.MODE_PRIVATE)
    private var fracX = prefs.getFloat("fx", 1f)
    private var fracY = prefs.getFloat("fy", 0.45f)
    private var posX = 0f
    private var posY = 0f
    private var positioned = false
    private var menuOpen = false
    private var closing = false
    private var dragging = false
    private var downPX = 0f; private var downPY = 0f
    private var startX = 0f; private var startY = 0f
    private var snapAnim: ValueAnimator? = null
    private val buttonSize = dp(BUTTON_DP)
    private val menuW = dp(232); private val menuH = dp(232) // 228: Apple square menu

    /** Fullscreen host: window rect to apply (x, y, w, h) in display px. */
    var onWindowBounds227: ((Int, Int, Int, Int) -> Unit)? = null
        set(value) { field = value; if (windowMode) notifyBounds() }

    val isMenuOpen227: Boolean get() = menuOpen
    val buttonX227: Float get() = posX
    val buttonY227: Float get() = posY
    val buttonAlpha227: Float get() = button.alpha

    // Object expression, not a SAM lambda: inside `Runnable { }`
    // `this` is the enclosing view, so re-posting `this` does not
    // type-check. Here `this` is the Runnable itself, and the
    // stable val identity keeps removeCallbacks(idle) working.
    private val idle: Runnable = object : Runnable {
        override fun run() {
            if (dragging) { postDelayed(this, 1000); return }
            if (!menuOpen && visibility == View.VISIBLE)
                button.animate().alpha(IDLE_ALPHA).setDuration(400).start()
        }
    }

    private val button: View = View(context).apply {
        contentDescription = "Mini-app menu"
        elevation = 12f
        // 228 Apple rings: dark translucent outer circle, grey
        // ring, lighter inner circle, white centre dot.
        background = LayerDrawable(arrayOf(
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(0x8C2C2C2E.toInt())
                setStroke(dp(1), 0x40FFFFFF)
            },
            GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x8C8E8E93.toInt()) },
            GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xB3AEAEB2.toInt()) },
            GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xF2FFFFFF.toInt()) },
        )).apply {
            val i1 = (buttonSize * 0.20f).toInt()
            val i2 = (buttonSize * 0.32f).toInt()
            val i3 = (buttonSize * 0.42f).toInt()
            setLayerInset(1, i1, i1, i1, i1)
            setLayerInset(2, i2, i2, i2, i2)
            setLayerInset(3, i3, i3, i3, i3)
        }
        layoutParams = LayoutParams(buttonSize, buttonSize, Gravity.TOP or Gravity.START)
        setOnTouchListener { _, ev -> onButtonTouch(ev) }
    }

    private val menu: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        elevation = 14f
        setPadding(dp(14), dp(14), dp(14), dp(14))
        // 228 Apple menu: dark translucent rounded square, hairline
        // light stroke, no cell boxes inside.
        background = GradientDrawable().apply {
            cornerRadius = dp(32).toFloat(); setColor(0xD92C2C2E.toInt())
            setStroke(dp(1), 0x26FFFFFF)
        }
        layoutParams = LayoutParams(menuW, menuH, Gravity.TOP or Gravity.START)
        visibility = View.GONE
        addView(menuRow(AssistiveIcon228.BACK to ("Back" to onBack), AssistiveIcon228.HOME to ("Home" to onHome)))
        addView(menuRow(AssistiveIcon228.KEYBOARD to ("Keyboard" to onKeyboard), AssistiveIcon228.CLOSE to ("Close" to onClose)))
    }

    init {
        elevation = 12f // above mini surface (4), same as pills
        isClickable = false; isFocusable = false
        clipChildren = false; clipToPadding = false
        layoutParams = if (windowMode)
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        else LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        visibility = View.GONE
        addView(menu); addView(button)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun menuRow(
        a: Pair<Int, Pair<String, () -> Unit>>,
        b: Pair<Int, Pair<String, () -> Unit>>,
    ): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            listOf(a, b).forEach { (icon, labelAction) ->
                val (label, action) = labelAction
                // 228 Apple cell: white line icon over small label,
                // transparent at rest, soft highlight only pressed.
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    isClickable = true
                    contentDescription = label
                    background = StateListDrawable().apply {
                        addState(intArrayOf(android.R.attr.state_pressed),
                            GradientDrawable().apply {
                                cornerRadius = dp(20).toFloat()
                                setColor(0x33FFFFFF)
                            })
                        addState(intArrayOf(), GradientDrawable().apply {
                            cornerRadius = dp(20).toFloat()
                            setColor(Color.TRANSPARENT)
                        })
                    }
                    layoutParams = LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                    addView(AssistiveIcon228(context, icon).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
                    })
                    addView(TextView(context).apply {
                        text = label; textSize = 12f
                        setTextColor(0xE6FFFFFF.toInt())
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT)
                            .apply { topMargin = dp(6) }
                    })
                    setOnClickListener { closeMenu227(); action() }
                })
            }
        }

    private fun parentW() = when {
        windowMode && hostW > 0 -> hostW
        width > 0 -> width
        else -> resources.displayMetrics.widthPixels
    }
    private fun parentH() = when {
        windowMode && hostH > 0 -> hostH
        height > 0 -> height
        else -> resources.displayMetrics.heightPixels
    }

    private fun ensurePositioned() {
        val pw = parentW(); val ph = parentH()
        if (pw <= buttonSize || ph <= buttonSize) return
        if (!positioned) {
            posX = fracX.coerceIn(0f, 1f) * (pw - buttonSize)
            posY = fracY.coerceIn(0f, 1f) * (ph - buttonSize)
            positioned = true
        }
        applyPos()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (windowMode || w <= buttonSize || h <= buttonSize) return
        // Rotation/resize: keep the same relative spot (edge stays edge).
        if (positioned) {
            posX = fracX.coerceIn(0f, 1f) * (w - buttonSize)
            posY = fracY.coerceIn(0f, 1f) * (h - buttonSize)
            applyPos()
        } else ensurePositioned()
    }

    /** Place button (and menu) from posX/posY; translation only. */
    private fun applyPos() {
        val pw = parentW(); val ph = parentH()
        posX = posX.coerceIn(0f, (pw - buttonSize).coerceAtLeast(0).toFloat())
        posY = posY.coerceIn(0f, (ph - buttonSize).coerceAtLeast(0).toFloat())
        // Window origin: button-sized window sits on the button;
        // menu-open window is the full display at 0,0.
        val ox = if (windowMode && !menuOpen && !closing) posX else 0f
        val oy = if (windowMode && !menuOpen && !closing) posY else 0f
        button.x = posX - ox; button.y = posY - oy
        if (menuOpen || closing) {
            val (mx, my) = AssistiveSnap227.menuPos(
                posX, posY, pw, ph, buttonSize, menuW, menuH, dp(12), dp(8))
            menu.x = mx - ox; menu.y = my - oy
        }
        if (windowMode) notifyBounds()
    }

    private fun notifyBounds() {
        val cb = onWindowBounds227 ?: return
        if (menuOpen || closing) cb(0, 0, parentW(), parentH())
        else cb(posX.toInt(), posY.toInt(), buttonSize, buttonSize)
    }

    fun show227() {
        visibility = View.VISIBLE
        ensurePositioned()
        if (!positioned) post { ensurePositioned() }
        wake227()
        if (windowMode) notifyBounds()
    }

    fun hide227() {
        removeCallbacks(idle); snapAnim?.cancel()
        menuOpen = false; closing = false; dragging = false
        menu.animate().cancel(); menu.visibility = View.GONE
        visibility = View.GONE
    }

    private fun wake227() {
        button.animate().cancel(); button.alpha = 1f
        removeCallbacks(idle)
        if (!menuOpen) postDelayed(idle, IDLE_MS)
    }

    fun openMenu227() {
        if (menuOpen) return
        closing = false; menuOpen = true
        removeCallbacks(idle)
        button.animate().cancel(); button.alpha = 1f
        menu.animate().cancel()
        menu.visibility = View.VISIBLE
        applyPos() // expands the fullscreen window, places the menu
        // Grow/fade out of the button (AssistiveTouch-style).
        menu.pivotX = (posX + buttonSize / 2f) - menu.x
        menu.pivotY = (posY + buttonSize / 2f) - menu.y
        menu.scaleX = 0.6f; menu.scaleY = 0.6f; menu.alpha = 0f
        menu.animate().scaleX(1f).scaleY(1f).alpha(1f)
            .setDuration(MENU_MS).setInterpolator(DecelerateInterpolator()).start()
    }

    fun closeMenu227(animate: Boolean = true) {
        if (!menuOpen) return
        menuOpen = false
        if (animate) {
            closing = true
            menu.animate().scaleX(0.7f).scaleY(0.7f).alpha(0f)
                .setDuration(140).setInterpolator(DecelerateInterpolator())
                .withEndAction {
                    closing = false
                    if (!menuOpen) { menu.visibility = View.GONE; applyPos() }
                }.start()
        } else {
            closing = false; menu.visibility = View.GONE; applyPos()
        }
        if (visibility == View.VISIBLE) wake227()
    }

    /** Car touch latch exclusion (227): a DOWN on the button/menu --
     *  or anywhere while the menu is open, so the outside tap closes
     *  it instead of latching to the mini-app -- goes to root
     *  dispatch, never to the mini surface. */
    fun contains227(x: Int, y: Int): Boolean {
        if (visibility != View.VISIBLE) return false
        if (menuOpen || closing) return true
        return x >= posX && x <= posX + buttonSize &&
            y >= posY && y <= posY + buttonSize
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (visibility != View.VISIBLE) return false
        if (ev.actionMasked == MotionEvent.ACTION_DOWN && (menuOpen || closing)) {
            // ev is in overlay coords = display coords while the menu
            // is open in every host (fullscreen window is full-size).
            val inButton = ev.x >= posX && ev.x <= posX + buttonSize &&
                ev.y >= posY && ev.y <= posY + buttonSize
            val inMenu = ev.x >= menu.x && ev.x <= menu.x + menuW &&
                ev.y >= menu.y && ev.y <= menu.y + menuH
            if (!inButton && !inMenu) { closeMenu227(); return true }
        }
        // Menu closed + outside the button: children miss and this
        // returns false, so the mini-app/dashboard below gets it.
        return super.dispatchTouchEvent(ev)
    }

    private fun onButtonTouch(ev: MotionEvent): Boolean {
        // Pointer in host coords: pos + offset inside the button.
        // Holds embedded (button.x=pos) and windowMode (window at pos,
        // button.x=0), and for synthetic car events (root coords).
        val px = posX + ev.x; val py = posY + ev.y
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                snapAnim?.cancel(); dragging = false
                downPX = px; downPY = py; startX = posX; startY = posY
                button.animate().cancel(); button.alpha = 1f
                removeCallbacks(idle)
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = px - downPX; val dy = py - downPY
                if (!dragging && hypot(dx, dy) >
                    ViewConfiguration.get(context).scaledTouchSlop) dragging = true
                if (dragging) { posX = startX + dx; posY = startY + dy; applyPos() }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) snapToEdge()
                else if (ev.actionMasked == MotionEvent.ACTION_UP)
                    if (menuOpen) closeMenu227() else openMenu227()
                dragging = false
                if (!menuOpen) wake227()
            }
        }
        return true
    }

    private fun snapToEdge() {
        val (tx, ty) = AssistiveSnap227.snap(
            posX, posY, parentW(), parentH(), buttonSize, dp(10))
        persist(tx, ty)
        val sx = posX; val sy = posY
        snapAnim?.cancel()
        snapAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = SNAP_MS; interpolator = DecelerateInterpolator()
            addUpdateListener {
                val t = it.animatedValue as Float
                posX = sx + (tx - sx) * t; posY = sy + (ty - sy) * t
                applyPos()
            }
            start()
        }
    }

    private fun persist(x: Float, y: Float) {
        val pw = parentW(); val ph = parentH()
        if (pw > buttonSize) fracX = (x / (pw - buttonSize)).coerceIn(0f, 1f)
        if (ph > buttonSize) fracY = (y / (ph - buttonSize)).coerceIn(0f, 1f)
        prefs.edit().putFloat("fx", fracX).putFloat("fy", fracY).apply()
    }

    companion object {
        const val BUTTON_DP = 64
        const val IDLE_MS = 3000L
        const val IDLE_ALPHA = 0.4f
        const val SNAP_MS = 220L
        const val MENU_MS = 180L
    }
}


/** 228: Apple-style white line icons, canvas-drawn (no glyphs). */
internal class AssistiveIcon228(context: Context, private val kind: Int) : View(context) {
    companion object {
        const val BACK = 0; const val HOME = 1
        const val KEYBOARD = 2; const val CLOSE = 3
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val d = resources.displayMetrics.density
        paint.strokeWidth = 2.2f * d
        val cx = w / 2f; val cy = h / 2f; val u = w / 34f // design units
        when (kind) {
            BACK -> { // chevron, Apple back style
                val p = Path().apply {
                    moveTo(cx + 5f * u, cy - 10f * u)
                    lineTo(cx - 6f * u, cy)
                    lineTo(cx + 5f * u, cy + 10f * u)
                }
                canvas.drawPath(p, paint)
            }
            HOME -> { // house outline
                val p = Path().apply {
                    moveTo(cx - 11f * u, cy + 1f * u)
                    lineTo(cx, cy - 11f * u)
                    lineTo(cx + 11f * u, cy + 1f * u)
                    moveTo(cx - 8f * u, cy - 2f * u)
                    lineTo(cx - 8f * u, cy + 10f * u)
                    lineTo(cx + 8f * u, cy + 10f * u)
                    lineTo(cx + 8f * u, cy - 2f * u)
                }
                canvas.drawPath(p, paint)
            }
            KEYBOARD -> { // rounded rect + key dots + space bar
                canvas.drawRoundRect(
                    RectF(cx - 14f * u, cy - 9f * u, cx + 14f * u, cy + 9f * u),
                    3f * u, 3f * u, paint)
                for (row in 0..1) for (col in 0..4)
                    canvas.drawCircle(cx + (col - 2) * 5.2f * u,
                        cy + (row * 5.5f - 4.5f) * u, 1.1f * u, fill)
                canvas.drawLine(cx - 6f * u, cy + 5.5f * u,
                    cx + 6f * u, cy + 5.5f * u, paint)
            }
            else -> { // CLOSE: X
                canvas.drawLine(cx - 8f * u, cy - 8f * u, cx + 8f * u, cy + 8f * u, paint)
                canvas.drawLine(cx + 8f * u, cy - 8f * u, cx - 8f * u, cy + 8f * u, paint)
            }
        }
    }
}

/** 227 pure geometry: nearest-edge snap + menu placement (unit-tested). */
internal object AssistiveSnap227 {
    fun snap(x: Float, y: Float, pw: Int, ph: Int, size: Int, margin: Int): Pair<Float, Float> {
        val maxX = (pw - size).coerceAtLeast(0).toFloat()
        val maxY = (ph - size).coerceAtLeast(0).toFloat()
        val m = margin.toFloat()
        // Clamp inside the margin first, so a corner drop parks
        // with margin on both axes, never flush to the corner.
        val cx = x.coerceIn(m.coerceAtMost(maxX / 2), (maxX - m).coerceAtLeast(maxX / 2))
        val cy = y.coerceIn(m.coerceAtMost(maxY / 2), (maxY - m).coerceAtLeast(maxY / 2))
        val dL = cx - m; val dR = (maxX - m) - cx
        val dT = cy - m; val dB = (maxY - m) - cy
        // Nearest edge wins; ties prefer a side edge (landscape car).
        return when (minOf(dL, dR, dT, dB)) {
            dL -> m.coerceIn(0f, maxX) to cy
            dR -> (maxX - m).coerceIn(0f, maxX) to cy
            dT -> cx to m.coerceIn(0f, maxY)
            else -> cx to (maxY - m).coerceIn(0f, maxY)
        }
    }

    /** Menu beside the button, toward screen centre, clamped inside. */
    fun menuPos(
        posX: Float, posY: Float, pw: Int, ph: Int, size: Int,
        menuW: Int, menuH: Int, gap: Int, margin: Int,
    ): Pair<Float, Float> {
        val cx = posX + size / 2f
        val mx = if (cx < pw / 2f) posX + size + gap else posX - gap - menuW
        val my = posY + size / 2f - menuH / 2f
        return mx.coerceIn(margin.toFloat(), (pw - menuW - margin).coerceAtLeast(margin).toFloat()) to
            my.coerceIn(margin.toFloat(), (ph - menuH - margin).coerceAtLeast(margin).toFloat())
    }
}

/** 226 pure wheel logic: middle key (85) short press = play/pause,
 *  long press (>=600ms) = Back, media suppressed. */
internal object WheelMiddle226 {
    const val LONG_MS = 600L
    fun isLong(downAt: Long, upAt: Long): Boolean = downAt > 0 && upAt - downAt >= LONG_MS
}
