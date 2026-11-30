package org.aionlink.open

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import org.aionlink.projection.UibcEvent

/**
 * Turns the receiver's touchscreen events into gestures on the phone. Samsung injects with a system-only
 * API; a regular app must use the user-enabled accessibility gesture API instead. Only the first pointer is
 * followed (taps, long presses, swipes and drags); multi-touch pinch is not reproduced. Keys map to global
 * actions (back, home, recents). Nothing is read from the screen or other apps.
 */
class TouchInjectionService : AccessibilityService() {
    companion object {
        @Volatile var instance: TouchInjectionService? = null; private set
        private const val ACTION_DOWN = 0
        private const val ACTION_UP = 1
        private const val ACTION_MOVE = 2
        private const val ACTION_CANCEL = 3
    }

    private class Stroke(val path: Path, val startedAt: Long, var lastX: Float, var lastY: Float)
    private var stroke: Stroke? = null

    override fun onServiceConnected() { instance = this }
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    fun openCarLauncher() {
        startActivity(Intent(this, CarLauncherActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /**
     * Build 66: the back/home pill used to live here as a system-overlay
     * window ([showCarButtons] / [hideCarButtons], a
     * TYPE_ACCESSIBILITY_OVERLAY added through the phone's
     * WindowManager). It is gone: that window could never be placed on
     * the car's virtual display — its END|BOTTOM gravity landed it at
     * the left edge, mid-screen, in Naomi's build-65 car photo — and
     * its "⌂" text glyph rendered as a plain X there. The pill now
     * lives IN the dashboard view ([CarDashboardView.carButtonsPill]),
     * laid out by the same pass as the WebView, with vector icons and
     * a × to hide it; this service only still performs the back action
     * and opens the car launcher for it. In mirror mode the car's own
     * floating back/close buttons (the [X | ←] pill in Naomi's photos,
     * drawn by the head unit over any projection) cover the same job.
     */

    /**
     * [x]/[y] are pixels of [displayId]: the phone screen (mirror) or AionLink's virtual display, where an embedded
     * Open Headunit lives. Gestures on another display need Android 11 (GestureDescription.setDisplayId).
     * Returns false when the gesture cannot be sent. Called on the main thread.
     */
    fun touch(action: Int, x: Float, y: Float, displayId: Int = android.view.Display.DEFAULT_DISPLAY): Boolean {
        if (displayId != android.view.Display.DEFAULT_DISPLAY && android.os.Build.VERSION.SDK_INT < 30) return false
        when (action and 0xFF) {
            ACTION_DOWN -> stroke = Stroke(Path().apply { moveTo(x, y) }, SystemClock.uptimeMillis(), x, y)
            ACTION_MOVE -> stroke?.let { if (it.lastX != x || it.lastY != y) { it.path.lineTo(x, y); it.lastX = x; it.lastY = y } }
            ACTION_UP -> stroke?.let { current ->
                stroke = null
                if (current.lastX != x || current.lastY != y) current.path.lineTo(x, y)
                val duration = (SystemClock.uptimeMillis() - current.startedAt).coerceIn(1L, GestureDescription.getMaxGestureDuration())
                val builder = GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(current.path, 0, duration))
                if (android.os.Build.VERSION.SDK_INT >= 30) builder.setDisplayId(displayId)
                return dispatchGesture(builder.build(), null, null)
            }
            ACTION_CANCEL -> stroke = null
        }
        return true
    }

    fun key(event: UibcEvent.Key) {
        if (event.action != ACTION_UP) return
        when (event.keyCode) {
            4 -> performGlobalAction(GLOBAL_ACTION_BACK)
            3 -> performGlobalAction(GLOBAL_ACTION_HOME)
            187 -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        }
    }
}
