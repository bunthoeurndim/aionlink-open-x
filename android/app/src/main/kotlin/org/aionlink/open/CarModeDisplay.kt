package org.aionlink.open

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
import org.aionlink.projection.UibcEvent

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

    /** 234: toggle ON = pure DeX: full car display, NO dashboard
     *  Presentation/WebView/rail/AssistiveTouch at all. OFF =
     *  Standard dashboard exactly as before. Decided once at
     *  session start; toggling applies next connect. */
    @Volatile var dexPure234 = false
        private set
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
            PerfMonitor.videoTargetFps = fps; PerfMonitor.videoTargetBitrate = bitrate // 210
            Thread({ drain(encoder) }, "AionLink-car-h264").apply { isDaemon = true; start() }
            // In direct mode the other app is the sole producer for the encoder's Surface.
            // External content: the producer draws into a GL relay that rescales into the encoder surface.
            if (externalContent) { relay = SurfaceRelay(input, width, height); watchThermal(); return } // 209 relay first
            dexPure234 = SamsungDex233.pureDex234(SamsungDex233.enabled(context), externalContent)
            if (dexPure234 && startPureDex234(input)) { watchThermal(); return } // blocked shell -> Standard below
            // 226: dashboard keyboard must show ON THE CAR, never the
            // phone. That needs a TRUSTED display + IME policy LOCAL
            // (shell-set, read back). App uid may be refused TRUSTED:
            // fall back to the proven flags and the Keyboard button
            // then refuses instead of falling back to the phone.
            val dm226 = context.getSystemService(DisplayManager::class.java)
            // 235: Standard display size (default Normal=240).
            val size235 = DisplaySizePrefs235.standard(context)
            onNote("displaySize235 standard=${size235.label} dpi=${size235.dpi}")
            val virtual = try {
                dm226.createVirtualDisplay("AionLink-car", width, height, size235.dpi, input,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or
                    1024 /* TRUSTED */ or 2048 /* OWN_DISPLAY_GROUP */ or 16384 /* OWN_FOCUS */)
                    ?: error("No virtual display")
            } catch (e: Exception) {
                onNote("226 dashboard trusted display refused (${e.javaClass.simpleName}); keyboard stays gated")
                dm226.createVirtualDisplay("AionLink-car", width, height, size235.dpi, input,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION)
                    ?: error("No virtual display")
            }
            // 226: ask shell to set IME policy LOCAL + Gboard, log readback.
            Thread {
                try {
                    val r = ShellService.service?.prepareKeyboard226(virtual.display.displayId)
                    onNote("226 dashboard $r")
                } catch (e: Exception) { onNote("226 dashboard keyboard policy failed ${e.javaClass.simpleName}") }
            }.start()
            display = virtual
            presentation = if (!externalContent) object : Presentation(context, virtual.display) {
                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                    setContentView(CarDashboardView(getContext(), onNote, audioRoute,
                        onOpenMiniApp = { pkg -> openMiniApp(pkg) }).also { dashboard = it })
                }
                override fun onStop() { dashboard?.release(); super.onStop() }
            }.also { it.show() }
            // External content: a black placeholder window makes AionLink present on the display while the other
            // app's activity is opened; it is removed afterwards because presentation windows sit above activities.
            else Presentation(context, virtual.display).apply {
                setContentView(View(context).apply { setBackgroundColor(android.graphics.Color.BLACK) })
                show()
            }
            watchThermal() // 209 after relay/presentation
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

    /** 215 overlay-audit view-tree dump (main thread); null in
     *  Lite/Mirror where no AionLink dashboard view exists. */
    fun overlayAudit(): String? = dashboard?.overlayAudit()

    /** External content only: drop the placeholder once the other app's activity is on the display. Main thread. */
    fun removePlaceholder() {
        if (externalContent) { presentation?.dismiss(); presentation = null }
    }

    /** Build 82: a mini-app (real installed app) is on the car screen,
     * on its own trusted display created by the Shizuku service on the
     * same encoder surface. The dashboard display is detached from the
     * surface while the mini-app is up so frames never interleave. */
    @Volatile var miniAppActive = false
        private set
    @Volatile private var miniAppDisplayId = -1
    private var miniAppHost: MiniAppHost? = null
    private var miniAppPill: Presentation? = null

    /** 234 pure DeX host on the encoder surface, full frame.
     *  No dashboard display is created, so Home/mini switching
     *  cannot resize/recreate the DeX display (233 off-screen)
     *  and nothing relaunches over DeX Recents (multitask). */
    private fun startPureDex234(encoderSurface: Surface): Boolean {
        MiniApp.blockedReason(context)?.let { onNote("dex234 blocked: $it -- Standard dashboard instead"); dexPure234 = false; return false }
        miniAppActive = true
        val host = MiniAppHost(context, encoderSurface, SamsungDex233.DEX_HOME_PKG,
            width, height, keepAlive = true, dex234 = true) { displayId, error ->
            if (error != null || displayId < 0) {
                onNote("dex234 could not open: ${error ?: displayId} -- toggle DeX off and reconnect for Standard")
                miniAppActive = false; miniAppDisplayId = -1
            } else {
                miniAppDisplayId = displayId
                PerfMonitor.miniAppPkg = SamsungDex233.DEX_HOME_PKG
                onNote("dex234 pure DeX on car screen (display $displayId, ${width}x$height, no rail)")
            }
        }
        miniAppHost = host
        host.start()
        return true
    }

    fun openMiniApp(pkg: String): Boolean {
        if (dexPure234) return false // 234 DeX owns the whole screen
        val virtual = display ?: return false
        val encoderSurface = surface ?: return false
        if (externalContent || miniAppActive) return false
        MiniApp.blockedReason(context)?.let { onNote(it); return false }
        // Detach the dashboard first: one producer on the surface.
        presentation?.hide()
        virtual.surface = null
        miniAppActive = true
        val host = MiniAppHost(context, encoderSurface, pkg) { displayId, error ->
            if (error != null || displayId < 0) {
                onNote(error ?: "Mini-app could not open")
                closeMiniApp()
            } else {
                miniAppDisplayId = displayId
                showMiniAppPill(displayId)
                PerfMonitor.miniAppPkg = pkg // 210
                onNote("Mini-app $pkg opened on the car screen (display $displayId)")
            }
        }
        miniAppHost = host
        host.start()
        return true
    }

    private fun showMiniAppPill(displayId: Int) {
        val dm = context.getSystemService(DisplayManager::class.java)
        val target = dm.getDisplay(displayId) ?: return
        val pill = object : Presentation(context, target) {
            override fun onCreate(savedInstanceState: Bundle?) {
                super.onCreate(savedInstanceState)
                // 227: AssistiveTouch button on the mini display
                // itself. Window is button-sized (NOT_TOUCH_MODAL:
                // every other touch reaches the mini-app) and
                // expands to full display only while the menu is
                // open, so an outside tap closes it. NOT_FOCUSABLE:
                // never steals IME focus from the mini-app.
                val assistive = AssistiveTouch227(getContext(),
                    onBack = { miniAppHost?.injectKey(displayId, android.view.KeyEvent.KEYCODE_BACK) },
                    onHome = { closeMiniApp() },
                    onKeyboard = { miniAppHost?.prepareKeyboard(displayId) },
                    onClose = { closeMiniApp() },
                    windowMode = true, hostW = MiniApp.WIDTH, hostH = MiniApp.HEIGHT)
                setContentView(assistive)
                window?.setGravity(Gravity.TOP or Gravity.START)
                window?.addFlags(
                    android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
                var lastBounds = ""
                assistive.onWindowBounds227 = { x, y, w, h ->
                    val key = "$x,$y,$w,$h"
                    if (key != lastBounds) {
                        lastBounds = key
                        window?.setLayout(w, h)
                        window?.attributes = window?.attributes?.apply {
                            this.x = x; this.y = y
                        }
                    }
                }
                assistive.show227()
            }
        }
        miniAppPill = pill
        pill.show()
    }

    /** Back to the dashboard; the mini-app display is released. */
    fun closeMiniApp() {
        if (dexPure234) return // 234 exit = disconnect / toggle off + reconnect
        if (!miniAppActive) return
        miniAppActive = false; PerfMonitor.miniAppPkg = null // 210
        miniAppDisplayId = -1
        miniAppPill?.dismiss(); miniAppPill = null
        miniAppHost?.close(); miniAppHost = null
        display?.surface = surface
        presentation?.show()
        onNote("Mini-app closed; dashboard back on the car screen")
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
        // 209: apply CURRENT thermal status at start (owner hot
        // minutes into mini-app; listener alone waits for change).
        try { applyThermal(power.currentThermalStatus) } catch (_: Exception) {}
    }

    private fun applyThermal(status: Int) {
        // 213: ladder starts at LIGHT (owner thermal=2/MODERATE
        // for most of drive, CPU 55-101%): shed bitrate earlier.
        val step = when {
            status >= PowerManager.THERMAL_STATUS_SEVERE -> 3
            status >= PowerManager.THERMAL_STATUS_MODERATE -> 2
            status >= PowerManager.THERMAL_STATUS_LIGHT -> 1
            else -> 0
        }
        if (step == thermalStep || !running) return
        val target = when (step) { 3 -> bitrate / 2; 2 -> bitrate * 6 / 10; 1 -> bitrate * 85 / 100; else -> bitrate }
        try { codec?.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, target) }) }
        catch (_: IllegalStateException) { return }
        thermalStep = step // 209 latch only after success
        val halfFrames = step == 3 && !keepFullFpsWhenHot
        relay?.frameDivisor = if (halfFrames) 2 else 1
        onNote("Thermal: state $status; video ${target / 1000} kbps" + if (halfFrames && relay != null) ", half frames" else "")
    }

    fun requestKeyframe() {
        codec?.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
    }

    /** UIBC touch in the encoded frame, which is the virtual display itself. Main thread only. */
    /**
     * Build 76 — every finger the car sends, as one multi-pointer
     * MotionEvent, so pinch zoom reaches the Home map and GNav. Before,
     * only the first pointer was synthesized and two-finger zoom did
     * nothing. A lifting finger the car omits from a pointer-up event is
     * appended at its last position, as Android expects it listed.
     */
    private var lastPointerIds: List<Int> = emptyList()
    private var miniTouchLatched: Boolean? = null
    private var latchedMiniView: MiniAppSurfaceView? = null // 224 latch target object
    private val lastPointerCoords = mutableMapOf<Int, Pair<Float, Float>>()

    fun touch(action: Int, rawPointers: List<UibcEvent.Pointer>, frameW: Int = 0, frameH: Int = 0) {
        // 213: rescale declared car frame -> actual display size
        // (1920x972 frame vs 1920x960 display drifted scroll).
        val pointers = if (frameW > 0 && frameH > 0 && (frameW != width || frameH != height))
            rawPointers.map { val (mx, my) = mapFramePoint(it.x.toFloat(), it.y.toFloat(), frameW, frameH, width, height)
                UibcEvent.Pointer(it.id, mx.toInt(), my.toInt()) }
            else rawPointers
        // Build 81: while a mini-app is up, car touches are replayed
        // as accessibility gestures on the car display (the pill is
        // on that display too, so it stays tappable).
        if (miniAppActive) {
            val displayId = miniAppDisplayId
            if (displayId < 0) return
            if (dexPure234) {
                // 234: full-frame coordinates map 1:1 to DeX display;
                // shell injection via host queue (232 async MOVE).
                if ((action and 0xFF) == MotionEvent.ACTION_DOWN) downTime = SystemClock.uptimeMillis()
                miniAppHost?.touch(displayId, action,
                    pointers.map { Triple(it.id, it.x.toFloat(), it.y.toFloat()) }, downTime)
                return
            }
            val service = TouchInjectionService.instance
            if (service == null) {
                onNote("Mini-app touch needs Car touch accessibility on")
                return
            }
            service.touchMultiDisplay(displayId, action,
                pointers.map { Triple(it.id, it.x.toFloat(), it.y.toFloat()) })
            return
        }
        val root = presentation?.window?.decorView ?: return
        if (pointers.isEmpty()) return
        // Build 91: route car touch straight to a visible mini-app.
        if ((action and 0xFF) == MotionEvent.ACTION_DOWN) { miniTouchLatched = null; latchedMiniView = null }
        // 224: once latched, MOVE/UP/CANCEL go to the same view even
        // outside its rect, else the mini app never receives UP.
        // 227: assistive button/menu over the mini rect is native;
        // DOWN on it (or anywhere while its menu is open, so the
        // outside tap closes the menu) goes to root dispatch,
        // never to the mini latch.
        val onToolbar = (action and 0xFF) == MotionEvent.ACTION_DOWN &&
            pointers.firstOrNull()?.let { dashboard?.assistiveContains227(it.x, it.y) } == true
        // 231: Full-map pill sits INSIDE the mini rect; without this
        // exclusion the latch sent its tap to Maps and the pill
        // click never fired (owner: Full map doesn't work).
        val onAaPill231 = (action and 0xFF) == MotionEvent.ACTION_DOWN &&
            pointers.firstOrNull()?.let { dashboard?.aaMapContains231(it.x, it.y) } == true
        val miniTarget = if (onToolbar || onAaPill231) null
            else if (miniTouchLatched == true) latchedMiniView
            else if (miniTouchLatched == false) null else dashboard?.visibleMiniView()?.takeIf { v ->
            // Build 99: only touches INSIDE the mini-app go to it;
            // rail/strip taps must reach the dashboard page.
            val p0 = pointers.first()
            val sx0 = if (v.scaleX != 0f) v.scaleX else 1f
            val sy0 = if (v.scaleY != 0f) v.scaleY else 1f
            p0.x >= v.left && p0.x <= v.left + v.width * sx0 &&
                p0.y >= v.top && p0.y <= v.top + v.height * sy0
        }
        if ((action and 0xFF) == MotionEvent.ACTION_DOWN) {
            miniTouchLatched = miniTarget != null; latchedMiniView = miniTarget
        }
        if (miniTarget != null) {
            val now2 = SystemClock.uptimeMillis()
            if ((action and 0xFF) == MotionEvent.ACTION_DOWN) downTime = now2
            val props2 = pointers.map { p ->
                MotionEvent.PointerProperties().apply { id = p.id.coerceIn(0, 31); toolType = MotionEvent.TOOL_TYPE_FINGER }
            }.toTypedArray()
            val sx = if (miniTarget.scaleX != 0f) miniTarget.scaleX else 1f
            val sy = if (miniTarget.scaleY != 0f) miniTarget.scaleY else 1f
            val coords2 = pointers.map { p ->
                MotionEvent.PointerCoords().apply {
                    x = (p.x - miniTarget.left) / sx; y = (p.y - miniTarget.top) / sy
                    pressure = 1f; size = 1f
                }
            }.toTypedArray()
            val ev2 = MotionEvent.obtain(downTime, now2, touchEventAction(action, pointers.map { it.id }, lastPointerIds),
                pointers.size, props2, coords2, 0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0)
            miniTarget.dispatchTouchEvent(ev2)
            ev2.recycle()
            // 213: keep pointer bookkeeping in mini path too, else
            // pointer-up index inference uses stale ids after scroll.
            val masked2 = action and 0xFF
            lastPointerIds = if (masked2 == TOUCH_UP || masked2 == TOUCH_CANCEL) emptyList()
                else pointers.map { it.id }
            pointers.forEach { lastPointerCoords[it.id] = it.x.toFloat() to it.y.toFloat() }
            if (masked2 == TOUCH_UP || masked2 == TOUCH_CANCEL) {
                lastPointerCoords.clear(); miniTouchLatched = null; latchedMiniView = null // 224
            }
            return
        }
        val now = SystemClock.uptimeMillis()
        val masked = action and 0xFF
        if (masked == MotionEvent.ACTION_DOWN) downTime = now
        var pts = pointers
        if (masked == TOUCH_POINTER_UP) {
            val missing = lastPointerIds.filter { id -> pointers.none { it.id == id } }
            if (missing.isNotEmpty()) {
                pts = pointers + missing.map { id ->
                    val c = lastPointerCoords[id] ?: (0f to 0f)
                    UibcEvent.Pointer(id, c.first.toInt(), c.second.toInt())
                }
            }
        }
        val eventAction = touchEventAction(action, pts.map { it.id }, lastPointerIds)
        val props = pts.map { p ->
            MotionEvent.PointerProperties().apply {
                id = p.id.coerceIn(0, 31)
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }.toTypedArray()
        val coords = pts.map { p ->
            MotionEvent.PointerCoords().apply {
                x = p.x.toFloat(); y = p.y.toFloat(); pressure = 1f; size = 1f
            }
        }.toTypedArray()
        val event = MotionEvent.obtain(downTime, now, eventAction, pts.size, props, coords, 0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0)
        root.dispatchTouchEvent(event)
        event.recycle()
        lastPointerIds = if (masked == TOUCH_UP || masked == TOUCH_CANCEL) emptyList()
            else pts.map { it.id }.filter { id ->
                !(masked == TOUCH_POINTER_UP && id == pts[(eventAction shr 8) and 0xFF].id)
            }
        pts.forEach { lastPointerCoords[it.id] = it.x.toFloat() to it.y.toFloat() }
        if (masked == TOUCH_UP || masked == TOUCH_CANCEL) lastPointerCoords.clear()
    }

    /**
     * The car's back key (UIBC): with a native view up (YouTube / GNav) it
     * goes back to Home in the dashboard — build 65: GNav's Google login
     * page had no way back at all, and this key used to do nothing.
     * Otherwise it still does nothing (it never reaches the phone).
     */
    /** 226 wheel middle long-press / toolbar Back routing. */
    fun toolbarBack226() {
        main.post {
            val id = miniAppDisplayId
            when {
                miniAppActive && id > 0 ->
                    miniAppHost?.injectKey(id, android.view.KeyEvent.KEYCODE_BACK)
                dashboard?.visibleMiniView() != null ->
                    dashboard?.visibleMiniView()?.toolbarBack()
                else -> dashboard?.handleBackKey()
            }
        }
    }

    /** 242: wheel media key into the pure-DeX display (focused
     *  DeX app receives it). Only used when no MediaSession took
     *  the key -- see ProjectionSession.dispatchMediaKey. */
    fun mediaKey242(keyCode: Int, action: Int): Boolean {
        if (!dexPure234 || miniAppDisplayId <= 0) return false
        // injectKey sends DOWN+UP; fire on DOWN only.
        if (action != android.view.KeyEvent.ACTION_DOWN) return true
        miniAppHost?.injectKey(miniAppDisplayId, keyCode)
        return true
    }

    fun key(keyCode: Int) {
        if (keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            main.post {
                when {
                    dexPure234 && miniAppDisplayId > 0 ->
                        miniAppHost?.injectKey(miniAppDisplayId, android.view.KeyEvent.KEYCODE_BACK)
                    miniAppActive -> closeMiniApp()
                    else -> dashboard?.handleBackKey()
                }
            }
        }
    }

    // 246 (owner: screen off, wait a while, car image gone):
    // repeat-previous-frame should emit an access unit every
    // ~66ms even for a static scene, so >3s with NO access unit
    // is a real producer/encoder stall (display group dozed),
    // not a static picture. Log it (diagnostics __3 could not
    // prove the stage: units/frames were cumulative only) and
    // request a keyframe so the receiver recovers when frames
    // resume. Dashboard/DeX only: external-content (Lite) has
    // repeatFrames=false and may legitimately pause.
    @Volatile private var lastAccessUnit246At = 0L
    private var lastImageWatchdog246At = 0L
    private fun drain(encoder: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        var config: ByteArray? = null
        lastAccessUnit246At = SystemClock.elapsedRealtime()
        try {
            while (running) {
                val drainStart = SystemClock.elapsedRealtime() // 210 encode timing
                val index = encoder.dequeueOutputBuffer(info, 100_000)
                if (index < 0) {
                    val now246 = SystemClock.elapsedRealtime()
                    if (!externalContent && now246 - lastAccessUnit246At > 3_000 &&
                        now246 - lastImageWatchdog246At > 5_000) {
                        lastImageWatchdog246At = now246
                        // 247: name panel/keyguard stage at stall
                        // (__4 stalls had no screen state at all).
                        val pm247 = try { context.getSystemService(android.os.PowerManager::class.java)?.isInteractive } catch (_: Exception) { null }
                        val kg247 = try { context.getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked } catch (_: Exception) { null }
                        onNote("imageWatchdog246 noAccessUnitMs=${now246 - lastAccessUnit246At}" +
                            " dexPure=$dexPure234 miniActive=$miniAppActive keyframeRequested=true" +
                            " panelInteractive247=$pm247 keyguardLocked247=$kg247")
                        try { requestKeyframe() } catch (_: Exception) { }
                    }
                    continue
                }
                lastAccessUnit246At = SystemClock.elapsedRealtime()
                PerfMonitor.onEncodedFrame(info.size, SystemClock.elapsedRealtime() - drainStart) // 210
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
        miniAppActive = false
        miniAppDisplayId = -1
        miniAppPill?.dismiss(); miniAppPill = null
        miniAppHost?.close(); miniAppHost = null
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
    private val onOpenMiniApp: (String) -> Boolean = { false },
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
    /** Build 87: Google Maps mini-app embedded in the stage (replaces GNav). */
    private val miniView = MiniAppSurfaceView(context) { status ->
        if (status.isNotBlank()) onAppsNote(status)
    }
    private val miniOverlay = StageOverlay(miniView, clickableOnShow = false) // 215
    private val miniViews = mutableMapOf<String, MiniAppSurfaceView>()
    private val miniOverlays = mutableMapOf<String, StageOverlay>()
    /** Build 67: the last rect the page passed for YouTube, and whether it
     * is fullscreen. Fullscreen expands the view to the whole stage (see
     * [setYouTubeFullscreen]); while it is up, the page's fit() re-sends
     * must not shrink the view back to the rail-side rect. */
    private var lastYtPlacement: StageOverlay.Placement? = null
    private var ytFullscreen = false
    /** Build 65 — the way back from GNav: a small "‹ Back" pill at the
     * bottom-left of the GNav rect, shown only while GNav is up. Google's
     * own page has no back button, and its sign-in page had none either —
     * the driver was trapped. Tapping it tells the PAGE to go Home
     * (railTap), so the page hides the native view through the bridge and
     * its own state stays in sync; hiding the native view directly would
     * leave the page thinking GNav is open, and its next fit() re-send
     * would pop the view back up. Positioned from the same placement the
     * page passes for the view itself. */
    /** 208: native Full map/Split pill above Google surface. */
    private val aaMapButton: TextView = TextView(context).apply {
        text = "Full map"; textSize = 20f; elevation = 12f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        setPadding(dp(26), dp(14), dp(26), dp(14))
        background = GradientDrawable().apply { cornerRadius = dp(999).toFloat(); setColor(0xFF1A73E8.toInt()) }
        visibility = View.GONE; isClickable = true
        setOnClickListener { MiniAppLog.add("aaMapButton231 click label=$text"); webView.evaluateJavascript("window.__aaToggleFullMap&&window.__aaToggleFullMap()", null) }
    }
    /** 227 AssistiveTouch button over embedded mini-apps. */
    private val assistive227 = AssistiveTouch227(context,
        onBack = { visibleMiniView()?.toolbarBack() },
        onHome = { webView.evaluateJavascript("NightMapTest.railTap('home')", null) },
        onKeyboard = { visibleMiniView()?.toolbarKeyboard() ?: dashboardKeyboard226() },
        onClose = { webView.evaluateJavascript("NightMapTest.railTap('home')", null) })

    /** 226 dashboard (WebView) keyboard: only when shell readback
     *  proves IME policy LOCAL on this display; otherwise refuse --
     *  fallback would put Gboard on the phone while driving. */
    fun dashboardKeyboard226() {
        val displayId = display?.displayId ?: -1
        Thread {
            val r = try { ShellService.service?.prepareKeyboard226(displayId) } catch (_: Exception) { null }
            MiniAppLog.add("dashboard keyboard226 display=$displayId $r")
            if (r != null && r.contains("policyAfter=0")) main.post {
                webView.isFocusable = true; webView.isFocusableInTouchMode = true
                webView.requestFocus()
                val imm = context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                val shown = imm?.showSoftInput(webView, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                MiniAppLog.add("dashboard keyboard226 showSoftInput=$shown focus=${webView.hasFocus()}")
            } else main.post {
                onAppsNote("Keyboard blocked: car display IME policy not LOCAL (would show on phone) — see diagnostics")
            }
        }.start()
    }

    private val gnavBackButton: TextView = TextView(context).apply {
        text = "‹ Back"
        textSize = 20f; elevation = 12f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setPadding(dp(22), dp(12), dp(22), dp(12))
        background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(0xCC17181C.toInt()) }
        visibility = View.GONE
        isClickable = true
        setOnClickListener { handleBackKey() }
    }
    /** Quote a string as a JS string literal for evaluateJavascript. */
    private fun jsQuote(s: String): String =
        "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"")
            .replace("\n", "\\n").replace("\r", "\\r") + "\""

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
        onShowMiniApp = { pkg, x, y, w, h, scale, stageX, stageY ->
            main.post {
                val view = miniViews.getOrPut(pkg) {
                    // 215 z-order: mini surfaces sit BELOW the pills
                    // (gnavBack/home/aaMapButton). Appending + bringToFront
                    // put them above every pill, visually and for touch,
                    // and fought aaMapButton.bringToFront nondeterministically.
                    MiniAppSurfaceView(context) { }.also {
                        val pillIndex = indexOfChild(gnavBackButton)
                        if (pillIndex >= 0) addView(it, pillIndex) else addView(it)
                    }
                }
                val overlay = miniOverlays.getOrPut(pkg) { StageOverlay(view, fitted = true, clickableOnShow = false) } // 215
                // 218: hide = overlay parking AND view.close()
                // (wanted=false); no stale-ready/clickable on return.
                miniOverlays.forEach { (p, o) -> if (p != pkg) { o.hideKeepAlive(); miniViews[p]?.close() } }
                MiniAppLog.add("car show $pkg rect=$x,$y ${w}x$h scale=$scale")
                overlay.show(x, y, w, h, scale, stageX, stageY)
                assistive227.show227()
                // 215: no bringToFront — pills stay above the mini surface.
                view.open(pkg, kotlin.math.round(w).toInt(), kotlin.math.round(h).toInt()) // 213 round, not truncate
            }
        },
        onHideMiniApp = { main.post { assistive227.hide227(); miniOverlays.forEach { (p, o) -> o.hideKeepAlive(); miniViews[p]?.close() } } }, // 218
        onCloseMiniApp = { pkg -> main.post { miniOverlays.remove(pkg)?.release(); miniViews.remove(pkg)?.destroy() } }, // 215: destroy() also removeView
        onOpenMiniApp = { pkg ->
            // Bridge calls arrive on a WebView thread; launching and
            // hiding the presentation must happen on main. The page
            // only needs a yes/no for its toast, so answer after the
            // main-thread attempt with a short wait.
            val latch = java.util.concurrent.CountDownLatch(1)
            var ok = false
            main.post { ok = try { onOpenMiniApp(pkg) } catch (_: Exception) { false }; latch.countDown() }
            latch.await(3, java.util.concurrent.TimeUnit.SECONDS)
            ok
        },
        onVoiceText = { text, error ->
            main.post {
                webView.evaluateJavascript(
                    "window.__voiceResult && __voiceResult(${jsQuote(text)}, ${jsQuote(error)})", null)
            }
        },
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
        elevation = 12f // 219: pills above mini surface (elev 4)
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
    private var themeListener: ((Boolean) -> Unit)? = null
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
     * The rail (the dashboard WebView underneath) is covered, so nothing
     * but the video shows; the PlayerView fits the video inside without
     * cropping, so a 16:9 video on the 2:1 car stage still has slim side
     * bars, exactly like the official app. Exit restores the page's
     * rect. A no-op while
     * YouTube is hidden — the flag is what matters then, so a re-show
     * while fullscreen restores the fullscreen rect (see onShowYouTube).
     */
    private fun setYouTubeFullscreen(full: Boolean) {
        ytFullscreen = full
        if (!youTubeOverlay.isVisible) return
        val last = lastYtPlacement ?: return
        if (full) {
            youTubeOverlay.show(0.0, 0.0, last.x + last.w, last.h, last.scale, last.stageX, last.stageY)
        } else {
            youTubeOverlay.show(last.x, last.y, last.w, last.h, last.scale, last.stageX, last.stageY)
        }
    }

    /** 215: touch latch target only when the mini surface is READY
     *  (host displayId>0). A not-ready surface must not latch the
     *  gesture; the dashboard page receives it instead. */
    /** 227: car touch DOWN on the assistive button/menu (or
     *  anywhere while the menu is open) must not latch to mini. */
    fun assistiveContains227(x: Int, y: Int): Boolean =
        assistive227.contains227(x, y)

    /** 231: DOWN inside the native Full-map/Split pill must reach
     *  root dispatch (its click), never latch to the mini-app. */
    fun aaMapContains231(x: Int, y: Int): Boolean =
        aaMapButton.visibility == View.VISIBLE &&
        x >= aaMapButton.left && x <= aaMapButton.right &&
        y >= aaMapButton.top && y <= aaMapButton.bottom

    fun visibleMiniView(): MiniAppSurfaceView? =
        miniViews.entries.firstOrNull {
            // 224 stale-ready guard: actually visible/enabled/attached
            // with a valid surface, not just placement + displayId.
            miniOverlays[it.key]?.isVisible == true && it.value.isReady &&
                it.value.visibility == View.VISIBLE && it.value.isEnabled &&
                it.value.isAttachedToWindow && it.value.holder.surface?.isValid == true
        }?.value

    /** 215 overlay-audit: every child with z index, visibility, alpha,
     *  clickable and rect, plus mini host state. Main thread only. */
    fun overlayAudit(): String {
        val lines = mutableListOf<String>()
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val vis = when (child.visibility) {
                View.VISIBLE -> "VISIBLE"; View.INVISIBLE -> "INVISIBLE"; else -> "GONE"
            }
            lines += "z=$i ${child.javaClass.simpleName} vis=$vis alpha=${child.alpha} " +
                "clickable=${child.isClickable} rect=${child.left},${child.top} ${child.width}x${child.height}"
        }
        miniViews.forEach { (pkg, view) ->
            lines += "mini[$pkg] overlayVisible=${miniOverlays[pkg]?.isVisible} ${view.auditState}"
        }
        lines += "legacyMini ${miniView.auditState}"
        return lines.joinToString("\n")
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
        if (DashboardBridge.aaFullMap) {
            webView.evaluateJavascript("window.__aaSplitMap&&window.__aaSplitMap()", null)
            return true
        }
        if (!youTubeOverlay.isVisible && !gnavOverlay.isVisible && !miniOverlay.isVisible &&
            miniOverlays.values.none { it.isVisible }) return false // 226 embedded minis
        webView.evaluateJavascript("NightMapTest.railTap('home')", null)
        return true
    }

    init {
        addView(webView)
        DashboardBridge.aaMapTapListener = { main.post { webView.evaluateJavascript("window.__aaFocusMap&&window.__aaFocusMap()", null) } }
        var lastAaPillKey = "" // 221 dedupe (see listener)
        DashboardBridge.aaMapButtonListener = { label, visible, x, y, w, h, scale, stageX, stageY ->
            main.post {
                // 221: same dedupe as Preview -- the page re-reports
                // this pill ~1x/s; only a real change may mutate
                // layout / bringToFront (root relayout churn next to
                // the live mini SurfaceView, 573 surface destroyed).
                val density = resources.displayMetrics.density
                val (mLeft, mTop) = stageOverlayMargins(x + w - 220, y + 24, scale, stageX, stageY, density)
                val wantLeft = mLeft.coerceAtLeast(0); val wantTop = mTop.coerceAtLeast(0)
                val wantText = (22 * scale).toFloat().coerceAtLeast(11f)
                val padX = (26 * scale * density).toInt(); val padY = (14 * scale * density).toInt()
                val key = "$label|$visible|$wantLeft|$wantTop|$wantText|$padX|$padY"
                if (key == lastAaPillKey) return@post
                lastAaPillKey = key
                val wasVisible = aaMapButton.visibility == View.VISIBLE
                aaMapButton.text = label
                aaMapButton.visibility = if (visible) View.VISIBLE else View.GONE
                if (visible) {
                    aaMapButton.layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { leftMargin = wantLeft; topMargin = wantTop }
                    aaMapButton.textSize = wantText
                    aaMapButton.setPadding(padX, padY, padX, padY)
                    if (!wasVisible) aaMapButton.bringToFront()
                }
            }
        }
        addView(gnavView)
        addView(miniView)
        addView(gnavBackButton)
        addView(youTubeView)
        addView(homeOverlay)
        addView(aaMapButton)
        addView(assistive227)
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
        // 221: native chrome follows dashboard effective theme, live.
        val listener: (Boolean) -> Unit = { light -> main.post { applyNativeTheme(light) } }
        themeListener = listener
        DashboardBridge.displayThemeListeners.add(listener)
        applyNativeTheme(DashboardBridge.effectiveLight(context))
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

    /** 221: car root/WebView bg + Back/Home pills follow the dashboard
     *  effective theme (were hardcoded dark around a light dashboard).
     *  Full-map pill stays AA blue in both. */
    private fun applyNativeTheme(light: Boolean) {
        val bg = if (light) 0xFFF1F1F3.toInt() else 0xFF101112.toInt()
        setBackgroundColor(bg)
        webView.setBackgroundColor(bg)
        val pillBg = if (light) 0xE6FFFFFF.toInt() else 0xCC17181C.toInt()
        val pillFg = if (light) 0xFF17191A.toInt() else Color.WHITE
        gnavBackButton.setTextColor(pillFg)
        (gnavBackButton.background as? GradientDrawable)?.setColor(pillBg)
        (homeOverlay.background as? GradientDrawable)?.setColor(pillBg)
        for (i in 0 until homeOverlay.childCount) {
            when (val child = homeOverlay.getChildAt(i)) {
                is TextView -> child.setTextColor(pillFg)
                is ImageView -> child.setColorFilter(pillFg)
            }
        }
    }

    /** 221: phone dark/light toggle while the car dashboard is up:
     *  re-resolve System in the page (its matchMedia may not fire on
     *  the Presentation) and restyle native chrome. */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        webView.evaluateJavascript(
            "window.NightMapTest&&NightMapTest.setDisplayMode(NightMapTest.displayMode())", null)
        applyNativeTheme(DashboardBridge.effectiveLight(context))
    }

    fun release() {
        themeListener?.let { DashboardBridge.displayThemeListeners.remove(it) }
        themeListener = null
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
        // 215: destroy() removeViews each mini surface; clear the maps
        // so no dead SurfaceView or overlay bookkeeping survives.
        miniViews.values.forEach { it.destroy() }
        miniViews.clear()
        miniOverlays.values.forEach { it.release() }
        miniOverlays.clear()
        miniView.destroy()
        miniOverlay.release()
        gnavBackButton.visibility = View.GONE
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
