package org.aionlink.open

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Surface
import rikka.shizuku.Shizuku

/**
 * Build 82: mini-apps — a real installed app (Google Maps first) on a
 * trusted virtual display the Shizuku service creates on our surface:
 * the car encoder surface in the car, the preview's SurfaceView on the
 * phone. Build 81 tried without Shizuku and Android refused: a normal
 * app may not launch another app on a display it created.
 */
object MiniApp {
    const val GOOGLE_MAPS = "com.google.android.apps.maps"
    const val REVANCED_YOUTUBE = "app.revanced.android.youtube"

    fun isInstalled(context: Context, pkg: String): Boolean = try {
        context.packageManager.getPackageInfo(pkg, 0); true
    } catch (_: Exception) { false }
    const val WIDTH = 1920
    const val HEIGHT = 960

    /** Plain-words reason mini-apps cannot open right now, or null when ready. */
    fun blockedReason(context: Context): String? = when (ShizukuAudio.status(context)) {
        ShizukuStatus.READY -> null
        ShizukuStatus.NOT_INSTALLED -> "Mini-app needs AionLink shell — pair it in settings (one time, Wi-Fi), turn Bank mode OFF, then try again"
        ShizukuStatus.NOT_RUNNING -> "Mini-app needs shell service — turn Bank mode OFF in AionLink, then try again"
        ShizukuStatus.NO_PERMISSION -> "Mini-app needs shell pairing — pair AionLink shell in settings, then try again"
    }
}

/**
 * One mini-app session: bind the Shizuku service, ask it to create the
 * trusted display on [surface] and launch [pkg]. [onResult] runs on the
 * main thread with the display id, or -1 plus a plain-words error.
 */
class MiniAppHost(
    private val context: Context,
    private var surface: Surface,
    private val pkg: String,
    private val width: Int = MiniApp.WIDTH,
    private val height: Int = MiniApp.HEIGHT,
    /** Build 108: true only when hosted for the connected car, so the
     * keep-alive wake lock stops with the car session. Phone-side
     * previews pass false and never hold it. */
    private val keepAlive: Boolean = true,
    private val onResult: (Int, String?) -> Unit,
) : AutoCloseable {

    @Volatile private var closed = false
    init { PerfMonitor.miniAppPkg = pkg }
    private var service: IShizukuAudioService? = null
    private val main = Handler(Looper.getMainLooper())

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (closed) return
            val svc = IShizukuAudioService.Stub.asInterface(binder)
            service = svc
            Thread {
                val raw = try {
                    svc.createMiniAppDisplay(surface, width, height, CarModeDisplay.DENSITY, pkg, keepAlive)
                } catch (error: Exception) { "-13|${error.javaClass.simpleName}: ${error.message}" }
                if (closed) {
                    // Build 108: closed while creating (e.g. car
                    // disconnected) — release display + keep-alive
                    // instead of leaking them until process death.
                    try { svc.releaseMiniAppDisplay() } catch (_: Exception) { }
                    return@Thread
                }
                val displayId = raw?.substringBefore('|')?.toIntOrNull() ?: -13
                val reason = raw?.substringAfter('|', "")?.takeIf { it.isNotBlank() }
                if (displayId >= 0 && reason != null) MiniAppLog.add("launch $pkg display=$displayId $reason")
                main.post {
                    if (displayId >= 0) onResult(displayId, null)
                    else onResult(-1, "Maps could not open (code $displayId) ${reason ?: ""} — screenshot this for Muse")
                }
            }.start()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            if (!closed) main.post { onResult(-1, "Shizuku stopped — mini-app closed") }
        }
    }

    // 213: ONE ordered touch queue. Thread-per-event let binder
    // calls race: MOVE/UP could overtake DOWN, scroll jumped and
    // Maps sometimes ignored the gesture until re-show refocused.
    // Consecutive queued MOVEs coalesce to the latest (scroll
    // stays current, queue never backlogs behind a slow inject).
    private val touchThread = android.os.HandlerThread("AionLink-mini-touch").apply { start() }
    private val touchQueue = Handler(touchThread.looper)
    private val MOVE_TOKEN = Any()

    /** Build 87: forward a touch event to the service for injection. */
    fun touch(displayId: Int, action: Int, pointers: List<Triple<Int, Float, Float>>, downTime: Long) {
        val svc = service
        if (svc == null) { MiniAppLog.add("touch no-service display=$displayId"); return }
        val isDown = action and android.view.MotionEvent.ACTION_MASK ==
            android.view.MotionEvent.ACTION_DOWN
        val isMove = action and android.view.MotionEvent.ACTION_MASK ==
            android.view.MotionEvent.ACTION_MOVE
        if (isMove) touchQueue.removeCallbacksAndMessages(MOVE_TOKEN)
        val task = Runnable {
            try {
                val r = svc.injectTouchResult(displayId, action,
                    pointers.map { it.first }.toIntArray(),
                    pointers.map { it.second }.toFloatArray(),
                    pointers.map { it.third }.toFloatArray(), downTime)
                if (isDown) MiniAppLog.add("touch result $r")
            } catch (e: Exception) {
                if (isDown) MiniAppLog.add("touch error ${e.javaClass.simpleName}: ${e.message}")
            }
        }
        if (isMove) touchQueue.postAtTime(task, MOVE_TOKEN, android.os.SystemClock.uptimeMillis())
        else touchQueue.post(task)
    }

    /** Build 146: re-show after leave/return. The service holds ONE
     * mini display, so opening another app released this one; the
     * old displayId was dead and touch went nowhere (stuck app).
     * Re-ask the service: reuse+refocus if still ours, recreate
     * if taken. */
    fun reshow(newSurface: Surface) {
        surface = newSurface
        val svc = service
        if (svc == null) { start(); return }
        connection.onServiceConnected(null, svc.asBinder())
    }

    fun start() {
        // Own tag/process (build 106): closing sound can no longer
        // kill the mini-app display, and vice versa.
        val own = ShellService.service
        if (own != null) connection.onServiceConnected(null, own.asBinder())
        else Shizuku.bindUserService(
            ShizukuAudio.userServiceArgs(context, ShizukuAudio.TAG_MINIAPP, "miniapp"),
            connection)
    }

    override fun close() {
        if (closed) return
        closed = true
        touchQueue.removeCallbacksAndMessages(null); touchThread.quitSafely() // 213
        try { service?.releaseMiniAppDisplay() } catch (_: Exception) { }
        service = null
        try {
            Shizuku.unbindUserService(
                ShizukuAudio.userServiceArgs(context, ShizukuAudio.TAG_MINIAPP, "miniapp"),
                connection, true)
        } catch (_: Exception) { }
    }
}

/**
 * Build 87: the mini-app surface embedded in the dashboard stage
 * (right of the rail, like YouTube) instead of fullscreen. Owns the
 * Shizuku host for its surface; touch goes through Shizuku input
 * injection — live and multi-finger.
 */
object MiniAppLog {
    private val lines = ArrayDeque<String>()
    @Synchronized fun add(line: String) {
        lines.addLast(line); while (lines.size > 40) lines.removeFirst()
    }
    @Synchronized fun snapshot(): String =
        if (lines.isEmpty()) "Mini-apps: none opened" else "Mini-apps:\n" + lines.joinToString("\n")
}

class MiniAppSurfaceView(
    context: Context,
    private val keepAlive: Boolean = true,
    private val onStatus: (String) -> Unit = {},
) : android.view.SurfaceView(context) {

    private var host: MiniAppHost? = null
    @Volatile private var displayId = -1
    private var displayW = MiniApp.WIDTH
    private var displayH = MiniApp.HEIGHT
    private var hostW = -1
    private var hostH = -1
    private var downTime = 0L
    private var wanted = false
    private var pkg = MiniApp.GOOGLE_MAPS
    private var aaBuffer: MutableList<android.view.MotionEvent>? = null
    private var aaDownX = 0f; private var aaDownY = 0f

    init {
        visibility = GONE
        holder.addCallback(object : android.view.SurfaceHolder.Callback {
            override fun surfaceCreated(holder: android.view.SurfaceHolder) {
                if (wanted) startHost(holder.surface)
            }
            override fun surfaceChanged(holder: android.view.SurfaceHolder, format: Int, width: Int, height: Int) = Unit
            override fun surfaceDestroyed(holder: android.view.SurfaceHolder) = stopHost()
        })
        setOnTouchListener { view, event ->
            if (!wanted) return@setOnTouchListener false
            val id = displayId
            if (id < 0) return@setOnTouchListener true
            // 184: Google surface eats map tap; when media focused, first
            // tap focuses map (drag replays to Google untouched).
            if (pkg == MiniApp.GOOGLE_MAPS && DashboardBridge.aaMediaFocused) {
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        aaBuffer = mutableListOf(android.view.MotionEvent.obtain(event))
                        aaDownX = event.x; aaDownY = event.y; return@setOnTouchListener true
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        val buf = aaBuffer
                        if (buf != null) {
                            if (kotlin.math.hypot(event.x - aaDownX, event.y - aaDownY) > 24f) {
                                downTime = buf[0].downTime
                                buf.forEach { e -> host?.touch(id, e.action, (0 until e.pointerCount).map { i -> Triple(e.getPointerId(i), e.getX(i) * displayW / view.width.coerceAtLeast(1), e.getY(i) * displayH / view.height.coerceAtLeast(1)) }, downTime); e.recycle() }
                                aaBuffer = null
                            } else { buf.add(android.view.MotionEvent.obtain(event)); return@setOnTouchListener true }
                        }
                    }
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                        val buf = aaBuffer; aaBuffer = null
                        if (buf != null) {
                            buf.forEach { it.recycle() }
                            if (event.actionMasked == android.view.MotionEvent.ACTION_UP) {
                                DashboardBridge.aaMediaFocused = false
                                DashboardBridge.aaMapTapListener?.invoke()
                                MiniAppLog.add("aa map tap -> focus map")
                            }
                            return@setOnTouchListener true
                        }
                    }
                }
            }
            if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) downTime = event.downTime
            // 213: dynamic view->display mapping, any screen/frame.
            val pointers = (0 until event.pointerCount).map { i ->
                val (mx, my) = mapMiniPoint(event.getX(i), event.getY(i),
                    view.width, view.height, displayW, displayH)
                Triple(event.getPointerId(i), mx, my)
            }
            if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN)
                MiniAppLog.add("touch down display=$id view=${view.width}x${view.height}")
            host?.touch(id, event.action, pointers, downTime)
            true
        }
    }

    /** Show [pkg] at [w]x[h] design px; starts the host when ready. */
    fun open(pkg: String, w: Int, h: Int) {
        MiniAppLog.add("open $pkg ${w}x$h host=${host != null} display=$displayId")
        // Build 103: size change must recreate display (crush/black box).
        if (host != null && (pkg != this.pkg || w != hostW || h != hostH)) stopHost()
        this.pkg = pkg
        displayW = w.coerceAtLeast(50); displayH = h.coerceAtLeast(50)
        holder.setFixedSize(displayW, displayH)
        wanted = true
        visibility = VISIBLE
        alpha = 1f
        translationX = 0f
        isClickable = true
        isEnabled = true
        MiniApp.blockedReason(context)?.let { MiniAppLog.add("blocked: $it"); visibility = GONE; alpha = 0f; isClickable = false; wanted = false; onStatus(it); return }
        holder.surface?.takeIf { it.isValid }?.let {
            // 213: cap mini-app rendering at car rate (Maps rendered
            // 40fps+ into a 30fps encoder: GPU/CPU/battery waste).
            try { it.setFrameRate(30f, android.view.Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE) }
            catch (_: Exception) { }
            if (host == null) startHost(it) else host?.reshow(it)
        }
    }

    /** Hide but keep the app alive for instant return (build 90). */
    fun close() {
        wanted = false
        alpha = 0f
        translationX = -20000f
        layoutParams = android.widget.FrameLayout.LayoutParams(1, 1).apply {
            leftMargin = -20000; topMargin = -20000
        }
        isClickable = false
        isEnabled = false
    }

    fun destroy() {
        wanted = false
        visibility = GONE
        stopHost()
    }

    private fun startHost(surface: android.view.Surface) {
        if (host != null) return
        onStatus("Opening app…")
        hostW = displayW; hostH = displayH
        val h = MiniAppHost(context, surface, pkg, displayW, displayH, keepAlive) { id, error ->
            MiniAppLog.add("host result id=$id error=$error")
            if (error != null || id < 0) onStatus(error ?: "App could not open")
            else { displayId = id; onStatus("") }
        }
        host = h
        h.start()
    }

    private fun stopHost() {
        host?.close(); host = null
        displayId = -1
    }
}
