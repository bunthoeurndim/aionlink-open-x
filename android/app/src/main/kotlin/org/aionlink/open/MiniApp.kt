package org.aionlink.open

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Build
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

/** 233: Samsung-only DeX presentation opt-in. Default OFF =
 * Standard mini-app; ON = pure DeX standalone (car + Preview).
 * Non-Samsung devices never see or use it, even if pref copied. */
object SamsungDex233 {
    /** 234: sentinel pkg for the pure-DeX host -- no app is
     *  force-launched; DeX home/taskbar owns the display. */
    const val DEX_HOME_PKG = "aionlink.dex.home234"
    /** 234: pure DeX only for the car Dashboard session, never
     *  Lite/Mirror/external content, never embedded mini rect. */
    fun pureDex234(enabled: Boolean, externalContent: Boolean): Boolean =
        enabled && !externalContent
    /** 236: Preview follows the same toggle: ON = pure DeX
     *  standalone, OFF = Standard dashboard. enabled() already
     *  applies the Samsung gate. */
    fun previewPure236(enabled: Boolean): Boolean = enabled
    private const val PREFS = "aionlink_presentation"
    private const val KEY = "samsung_dex_233"
    fun isSamsung(manufacturer: String? = Build.MANUFACTURER,
                  brand: String? = Build.BRAND): Boolean =
        manufacturer.equals("samsung", true) || brand.equals("samsung", true)
    /** 238: DeX/desktop settings writes+cleanup are Samsung-only.
     *  Non-Samsung Standard must never touch them (237 restore
     *  deleted force_desktop_mode_on_external_displays). */
    fun dexSettingsAllowed238(manufacturer: String? = Build.MANUFACTURER,
                              brand: String? = Build.BRAND): Boolean =
        isSamsung(manufacturer, brand)
    fun enabled(context: Context): Boolean = isSamsung() &&
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)
    fun setEnabled(context: Context, enabled: Boolean) {
        if (!isSamsung()) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY, enabled).apply()
    }
}

/** 235: display size for the wide car screen. Density only --
 *  pixel size/touch mapping unchanged. Small = 0.75x density
 *  (more content), Normal = proven 240dpi, Zoomed = 1.25x
 *  (bigger text/touch targets). Dynamic rule: DeX defaults
 *  Small (desktop needs room), Standard defaults Normal;
 *  each mode's override is saved separately. */
enum class DisplaySize235(val dpi: Int, val label: String) {
    SMALL(180, "Small"), NORMAL(240, "Normal"), ZOOMED(300, "Zoomed")
}

/** 239: shell handshake decision. __28: create returned null in
 *  1-6ms on every attempt while prepareBankMode on the same
 *  binder worked -- the create transaction never dispatched to
 *  the 238 implementation (stale shell process from an older
 *  build is the strong hypothesis; shell survives app updates).
 *  PROCEED only on a 241 serviceInfo (240 shell lacks the __30 screen-off DeX hold/decors re-assert and -1650ms audio offset -- it must restart too); own-shell stale -> restart
 *  it once; Shizuku-bound stale -> proceed+log (version bump in
 *  userServiceArgs is Shizuku's restart lever, not ours). */
object ShellHandshake239 {
    enum class Decision { PROCEED, RESTART_OWN_SHELL, PROCEED_STALE_LOG }
    fun decide(info: String?, ownShell: Boolean): Decision = when {
        info != null && info.startsWith("247 ") -> Decision.PROCEED
        ownShell -> Decision.RESTART_OWN_SHELL
        else -> Decision.PROCEED_STALE_LOG
    }
}

object DisplaySizePrefs235 {
    private const val PREFS = "aionlink_presentation"
    private const val KEY_STANDARD = "display_size_standard_235"
    private const val KEY_DEX = "display_size_dex_235"
    fun defaultFor(dex: Boolean): DisplaySize235 =
        if (dex) DisplaySize235.SMALL else DisplaySize235.NORMAL
    fun parse(stored: String?, dex: Boolean): DisplaySize235 =
        DisplaySize235.values().firstOrNull { it.name == stored } ?: defaultFor(dex)
    fun standard(context: Context): DisplaySize235 = parse(
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_STANDARD, null), dex = false)
    fun dex(context: Context): DisplaySize235 = parse(
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_DEX, null), dex = true)
    fun forMode(context: Context, dex: Boolean): DisplaySize235 =
        if (dex) dex(context) else standard(context)
    fun setStandard(context: Context, size: DisplaySize235) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_STANDARD, size.name).apply()
    }
    fun setDex(context: Context, size: DisplaySize235) {
        if (!SamsungDex233.isSamsung()) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_DEX, size.name).apply()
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
    /** 234: true ONLY for the pure full-screen DeX host.
     *  Embedded mini-apps (Standard Dashboard/Preview) always
     *  pass false, so DeX can never start inside the mini rect
     *  (233: off-screen switching Home/mini, multitask stuck). */
    private val dex234: Boolean = false,
    private val onResult: (Int, String?) -> Unit,
) : AutoCloseable {

    @Volatile private var closed = false
    // 238: result delivered exactly once (watchdog vs late binder
    // reply); timedOut late success must release its display.
    @Volatile private var resultDelivered238 = false
    @Volatile private var timedOut238 = false
    @Volatile private var createGen238 = 0 // 238 reshow = new generation
    init { PerfMonitor.miniAppPkg = pkg }
    private fun label238(): String = when (pkg) {
        SamsungDex233.DEX_HOME_PKG -> "Samsung DeX"
        MiniApp.GOOGLE_MAPS -> "Maps"
        else -> try {
            context.packageManager.getApplicationLabel(
                context.packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (_: Exception) { pkg.substringAfterLast('.') }
    }
    private fun deliver238(id: Int, error: String?, gen: Int = createGen238) {
        synchronized(this) { if (gen != createGen238 || resultDelivered238) return; resultDelivered238 = true }
        if (error != null && PerfMonitor.miniAppPkg == pkg) PerfMonitor.miniAppPkg = null
        main.post { if (!closed) onResult(id, error) }
    }
    private var service: IShizukuAudioService? = null
    @Volatile private var ownShell239 = false // 239 restart lever only for own shell
    private val main = Handler(Looper.getMainLooper())

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (closed) return
            val svc = IShizukuAudioService.Stub.asInterface(binder)
            service = svc
            val gen238 = ++createGen238
            synchronized(this@MiniAppHost) { resultDelivered238 = false; timedOut238 = false }
            Thread {
                val t0 = System.currentTimeMillis()
                MiniAppLog.add("host238 create begin pkg=$pkg dex=$dex234 ${width}x$height")
                // 239 handshake before create (see ShellHandshake239).
                var svc239 = svc
                val info239 = try { svc239.serviceInfo239() } catch (e: Exception) { "probe-error ${e.javaClass.simpleName}" }
                MiniAppLog.add("host241 shell info=$info239 own=$ownShell239 pkg=$pkg")
                when (ShellHandshake239.decide(info239, ownShell239)) {
                    ShellHandshake239.Decision.RESTART_OWN_SHELL -> {
                        MiniAppLog.add("host241 stale own shell -- restarting it once pkg=$pkg")
                        try { ShellService.stop(context) } catch (_: Exception) { }
                        try { ShellService.startOrResume(context) { MiniAppLog.add("host241 shell restart: $it") } }
                        catch (e: Exception) { MiniAppLog.add("host241 shell restart FAILED ${e.javaClass.simpleName}: ${e.message}") }
                        val deadline239 = System.currentTimeMillis() + 30_000
                        var fresh239: IShizukuAudioService? = null
                        while (!closed && System.currentTimeMillis() < deadline239) {
                            val cand = ShellService.service
                            if (cand != null && cand.asBinder() !== svc239.asBinder()) {
                                val ci = try { cand.serviceInfo239() } catch (_: Exception) { null }
                                if (ci != null && ci.startsWith("247 ")) { fresh239 = cand; break }
                            }
                            Thread.sleep(500)
                        }
                        if (fresh239 == null) {
                            if (!closed) deliver238(-1, "${label238()} could not open (code -18) stale shell did not restart — tap Start / Resume shell on Wi-Fi, then try again", gen238)
                            return@Thread
                        }
                        svc239 = fresh239; service = fresh239
                        MiniAppLog.add("host241 fresh shell ready pkg=$pkg")
                    }
                    ShellHandshake239.Decision.PROCEED_STALE_LOG ->
                        MiniAppLog.add("host241 stale Shizuku service info=$info239 -- proceeding, create reply is the proof")
                    ShellHandshake239.Decision.PROCEED -> Unit
                }
                fun createOnce239(s: IShizukuAudioService): String? = try {
                    val size235 = DisplaySizePrefs235.forMode(context, dex234)
                    s.createMiniAppDisplay(surface, width, height, size235.dpi, pkg, keepAlive, dex234)
                } catch (error: Exception) { "-13|${error.javaClass.simpleName}: ${error.message}" }
                var raw = createOnce239(svc239)
                if (raw.isNullOrBlank() && !closed) {
                    // 239: empty reply even from a 239 shell: probe
                    // stage/lastError, retry once, log everything.
                    val probe239 = try { "info=${svc239.serviceInfo239()} lastError=${svc239.lastError()}" }
                        catch (e: Exception) { "probe FAILED ${e.javaClass.simpleName}: ${e.message}" }
                    MiniAppLog.add("host241 empty reply, $probe239 -- retrying once pkg=$pkg")
                    Thread.sleep(500)
                    raw = createOnce239(svc239)
                    MiniAppLog.add("host241 retry raw=${raw?.take(240)} pkg=$pkg")
                }
                val elapsed = System.currentTimeMillis() - t0
                // 238: always log raw reply+elapsed. __27 Standard
                // failures showed code -13 with EMPTY reason and no
                // raw in diagnostics, so the stage was unprovable.
                MiniAppLog.add("host238 create end pkg=$pkg elapsedMs=$elapsed raw=${raw?.take(240)}")
                if (closed || timedOut238 || gen238 != createGen238) {
                    // Build 108: closed while creating (e.g. car
                    // disconnected) — release display + keep-alive
                    // instead of leaking them until process death.
                    // 238: same for watchdog-timed-out late success.
                    try { svc239.releaseMiniAppDisplay() } catch (_: Exception) { }
                    return@Thread
                }
                if (raw.isNullOrBlank()) {
                    deliver238(-1, "${label238()} could not open (code -14) empty reply from shell service — restart shell, then screenshot this for Muse", gen238)
                    return@Thread
                }
                val displayId = raw.substringBefore('|').toIntOrNull() ?: -13
                val reason = raw.substringAfter('|', "").takeIf { it.isNotBlank() }
                if (displayId >= 0 && reason != null) MiniAppLog.add("launch $pkg display=$displayId $reason")
                if (displayId >= 0) deliver238(displayId, null, gen238)
                else deliver238(-1, "${label238()} could not open (code $displayId) ${reason ?: "no reason from shell"} — screenshot this for Muse", gen238)
            }.start()
            // 238 watchdog: never sit on "Opening..." forever (__27
            // DeX Preview stuck 22s+ with no error/timeout). 25s is
            // above normal create, below owner patience; late reply
            // is logged above and its display released.
            Thread {
                Thread.sleep(45_000) // 239: stale-shell restart wait is 30s; watchdog must outlast it
                if (!closed && gen238 == createGen238 && !resultDelivered238) {
                    timedOut238 = true
                    MiniAppLog.add("host238 create TIMEOUT pkg=$pkg after 45s (shell busy/blocked)")
                    deliver238(-1, "${label238()} could not open (code -15) timed out — shell busy, try again; screenshot this for Muse", gen238)
                }
            }.apply { isDaemon = true; this.name = "mini-host-watchdog238"; start() } // this.name: onServiceConnected(name) param shadows Thread.name
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            if (!closed) deliver238(-1, "Shell stopped — mini-app closed")
        }
    }

    // 213: ONE ordered touch queue. Thread-per-event let binder
    // calls race: MOVE/UP could overtake DOWN, scroll jumped and
    // Maps sometimes ignored the gesture until re-show refocused.
    // Consecutive queued MOVEs coalesce to the latest (scroll
    // stays current, queue never backlogs behind a slow inject).
    // 232: urgent-display priority; swipe MOVEs must not queue behind
    // background work (owner video: page follows finger late).
    private val touchThread = android.os.HandlerThread("AionLink-mini-touch",
        android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY).apply { start() }
    private val touchQueue = Handler(touchThread.looper)
    @Volatile private var dexMoves243 = 0 // 243 DeX drag MOVE count, logged on UP
    private val MOVE_TOKEN = Any()

    /** Build 87: forward a touch event to the service for injection. */
    fun touch(displayId: Int, action: Int, pointers: List<Triple<Int, Float, Float>>, downTime: Long) {
        val svc = service
        if (svc == null) { MiniAppLog.add("touch no-service display=$displayId"); return }
        val isDown = action and android.view.MotionEvent.ACTION_MASK ==
            android.view.MotionEvent.ACTION_DOWN
        val isMove = action and android.view.MotionEvent.ACTION_MASK ==
            android.view.MotionEvent.ACTION_MOVE
        // 243: DeX window drag/snap needs the full MOVE path.
        // 213 coalescing (keep latest only) is right for Standard
        // scroll, but a titlebar drag to the edge lost its path/
        // dwell and never snapped side-by-side. Pure DeX posts
        // every MOVE in order; Standard unchanged.
        if (isMove && !dex234) touchQueue.removeCallbacksAndMessages(MOVE_TOKEN)
        if (isDown) dexMoves243 = 0
        if (isMove && dex234) dexMoves243++
        val task = Runnable {
            try {
                val r = svc.injectTouchResult(displayId, action,
                    pointers.map { it.first }.toIntArray(),
                    pointers.map { it.second }.toFloatArray(),
                    pointers.map { it.third }.toFloatArray(), downTime)
                // 224 log DOWN/UP/CANCEL: MOVE-only silence hid drops.
                val maskedA = action and android.view.MotionEvent.ACTION_MASK
                if (isDown || maskedA == android.view.MotionEvent.ACTION_UP ||
                    maskedA == android.view.MotionEvent.ACTION_CANCEL)
                    MiniAppLog.add("touch result action=$maskedA $r" +
                        if (dex234 && maskedA == android.view.MotionEvent.ACTION_UP)
                            " dexMoves243=$dexMoves243" else "")
            } catch (e: Exception) {
                if (isDown) MiniAppLog.add("touch error ${e.javaClass.simpleName}: ${e.message}")
            }
        }
        if (isMove && !dex234) touchQueue.postAtTime(task, MOVE_TOKEN, android.os.SystemClock.uptimeMillis())
        else touchQueue.post(task)
    }

    /** Build 146: re-show after leave/return. The service holds ONE
     * mini display, so opening another app released this one; the
     * old displayId was dead and touch went nowhere (stuck app).
     * Re-ask the service: reuse+refocus if still ours, recreate
     * if taken. */
    /** 226: toolbar/wheel BACK into the mini-app. */
    fun injectKey(displayId: Int, keyCode: Int) {
        val svc = service ?: run { MiniAppLog.add("key226 no-service"); return }
        touchQueue.post {
            try { MiniAppLog.add(svc.injectKey(displayId, keyCode)) }
            catch (e: Exception) { MiniAppLog.add("key226 error ${e.javaClass.simpleName}: ${e.message}") }
        }
    }
    /** 226: re-assert LOCAL IME policy + Gboard, refocus the app so
     *  tapping its text field raises the keyboard ON THE CAR. Shell
     *  cannot fabricate the app's IME client, so the field tap is
     *  still what shows it -- this guarantees it shows locally. */
    fun prepareKeyboard(displayId: Int) {
        val svc = service ?: run { MiniAppLog.add("keyboard226 no-service"); return }
        touchQueue.post {
            try { MiniAppLog.add(svc.prepareKeyboard226(displayId)) }
            catch (e: Exception) { MiniAppLog.add("keyboard226 error ${e.javaClass.simpleName}: ${e.message}") }
        }
    }

    fun reshow(newSurface: Surface) {
        surface = newSurface
        val svc = service
        if (svc == null) { start(); return }
        ownShell239 = ShellService.service?.asBinder() === svc.asBinder()
        connection.onServiceConnected(null, svc.asBinder())
    }

    fun start() {
        // Own tag/process (build 106): closing sound can no longer
        // kill the mini-app display, and vice versa.
        val own = ShellService.service
        if (own != null) { ownShell239 = true; connection.onServiceConnected(null, own.asBinder()); return }
        if (Shizuku.pingBinder()) {
            Shizuku.bindUserService(
                ShizukuAudio.userServiceArgs(context, ShizukuAudio.TAG_MINIAPP, "miniapp"),
                connection)
            return
        }
        // 238: __27 first DeX Preview opened while own shell was
        // still starting; old code fell through to Shizuku bind,
        // which silently never connects when Shizuku is not
        // running, and nothing retried when own shell arrived 2s
        // later -- stuck on "Opening Samsung DeX...". Wait for the
        // own shell (Preview ensureReady is starting it), then
        // fail visibly instead of hanging.
        MiniAppLog.add("host238 waiting own shell pkg=$pkg")
        Thread {
            val deadline = System.currentTimeMillis() + 20_000
            while (!closed && System.currentTimeMillis() < deadline) {
                val svc = ShellService.service
                if (svc != null) {
                    ownShell239 = true
                    MiniAppLog.add("host238 own shell arrived pkg=$pkg")
                    connection.onServiceConnected(null, svc.asBinder())
                    return@Thread
                }
                Thread.sleep(250)
            }
            if (!closed) {
                MiniAppLog.add("host238 own shell timeout pkg=$pkg")
                deliver238(-1, "${label238()} could not open (code -16) shell not ready — start shell on Wi-Fi, then try again")
            }
        }.apply { isDaemon = true; name = "mini-host-wait-shell238"; start() }
    }

    override fun close() {
        if (closed) return
        closed = true
        touchQueue.removeCallbacksAndMessages(null); touchThread.quitSafely() // 213
        if (PerfMonitor.miniAppPkg == pkg) PerfMonitor.miniAppPkg = null // 238 no stale perf pkg
        // 238: release is a binder call that can queue behind a
        // blocked create; never run it on the caller (main) thread
        // (__27 surfaceDestroyed -> close on UI thread).
        val svc = service; service = null
        if (svc != null) Thread {
            try { svc.releaseMiniAppDisplay() } catch (_: Exception) { }
        }.apply { isDaemon = true; name = "mini-host-release238"; start() }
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
    // 221: wall-clock stamp per line. 219/220 logs had no times, so
    // "destroyed right after ready" vs "destroyed when the owner
    // exited Preview a minute later" were indistinguishable.
    @Synchronized fun add(line: String) {
        val now = java.time.LocalTime.now()
        val stamp = "%02d:%02d:%02d".format(now.hour, now.minute, now.second)
        // 247: 40 lines let touch results evict create/decors/
        // caption proof before export (__4 had none of them).
        lines.addLast("$stamp $line"); while (lines.size > 160) lines.removeFirst()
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
    /** 215: true while hidden-but-kept-alive (hideKeepAlive/close set
     *  GONE, which destroys the surface; the host must survive that
     *  and re-show on the next surface instead of dying). */
    private var keepHost = false
    private var placeholderText = "Opening app…"
    private var pkg = MiniApp.GOOGLE_MAPS

    /** 215: touch-ready only with a real host display (see
     *  [miniSurfaceReady]). Until then: not clickable, touch returns
     *  false, opaque placeholder in the rect — never a transparent
     *  touch-swallowing layer over the dashboard. */
    val isReady: Boolean get() = miniSurfaceReady(displayId, wanted)
    /** 226 toolbar callbacks, set by the hosting container. */
    var onToolbarHome: (() -> Unit)? = null
    var onToolbarClose: (() -> Unit)? = null
    fun toolbarBack() { if (isReady) host?.injectKey(displayId, android.view.KeyEvent.KEYCODE_BACK) }
    fun toolbarKeyboard() { if (isReady) host?.prepareKeyboard(displayId) }
    val auditState: String
        get() = "mini pkg=$pkg wanted=$wanted display=$displayId ready=$isReady " +
            "host=${host != null} keepHost=$keepHost " +
            "vis=$visibility clickable=$isClickable " +
            "enabled=$isEnabled alpha=$alpha rect=$left,$top ${width}x$height " +
            "layout=${layoutParams?.width}x${layoutParams?.height}" +
            "@${(layoutParams as? android.widget.FrameLayout.LayoutParams)?.leftMargin}," +
            "${(layoutParams as? android.widget.FrameLayout.LayoutParams)?.topMargin} " +
            "trans=$translationX,$translationY surfaceValid=${holder.surface?.isValid} " +
            "zIndex=" + zIndex() + " elev=" + elevation + " transZ=" + translationZ +
            " mediaOverlay=true surfGen=" + surfaceGen + " boundGen=" + boundGen
    /** 218: last non-parked layout, so open() can restore the exact
     *  rect itself instead of trusting that StageOverlay.show() ran
     *  (and did not early-return) before it. */
    private var lastShownLayout: android.widget.FrameLayout.LayoutParams? = null
    private fun isParked(lp: android.view.ViewGroup.LayoutParams?): Boolean {
        val f = lp as? android.widget.FrameLayout.LayoutParams ?: return lp == null
        return f.width <= 1 || f.height <= 1 || f.leftMargin <= -10000 || f.topMargin <= -10000
    }
    private fun captureShownLayout() {
        val lp = layoutParams as? android.widget.FrameLayout.LayoutParams ?: return
        if (!isParked(lp)) lastShownLayout =
            android.widget.FrameLayout.LayoutParams(lp.width, lp.height).apply {
                leftMargin = lp.leftMargin; topMargin = lp.topMargin
            }
    }
    // 219: surface generation vs the generation the host was bound
    // to. A recreated surface (destroy/create cycle) must rebind
    // exactly once; re-binding the SAME surface on every fit()
    // re-open churned displays (544->545->546) and left black.
    private var surfaceGen = 0
    private var boundGen = -1
    // 221: bounded self-heal for a surface destroyed while wanted+
    // VISIBLE (see surfaceDestroyed). Reset on every open().
    private var healCount = 0
    private fun zIndex(): String {
        val p = parent as? android.view.ViewGroup ?: return "noparent"
        return p.indexOfChild(this).toString() + "/" + p.childCount
    }
    private var aaBuffer: MutableList<android.view.MotionEvent>? = null
    private var aaDownX = 0f; private var aaDownY = 0f

    init {
        visibility = GONE
        isClickable = false
        // 215 opaque loading placeholder (drawn in onDraw until ready).
        setWillNotDraw(false)
        setBackgroundColor(0xFF101418.toInt())
        // 219: a default SurfaceView layer sits BEHIND the window;
        // the hardware-accelerated dashboard WebView composited over
        // it, so 218 showed a black rect (vis=0 alpha=1 ready=true
        // surfaceValid=true, host alive, nothing visible).
        // Media-overlay puts the surface above the window content
        // (WebView) while native pills (elevation 12) stay above it.
        setZOrderMediaOverlay(true)
        elevation = 4f
        holder.addCallback(object : android.view.SurfaceHolder.Callback {
            override fun surfaceCreated(holder: android.view.SurfaceHolder) {
                surfaceGen++
                MiniAppLog.add("surface created $auditState")
                // 215: after a GONE hide the surface is recreated; an
                // existing host must re-show on it, not be skipped.
                if (wanted) {
                    boundGen = surfaceGen
                    val h = host
                    if (h == null) startHost(holder.surface) else h.reshow(holder.surface)
                }
            }
            override fun surfaceChanged(holder: android.view.SurfaceHolder, format: Int, width: Int, height: Int) {
                MiniAppLog.add("surface changed " + width + "x" + height + " " + auditState)
                // 219: if the surface was recreated under a live host
                // and created-callback rebind was missed (wanted was
                // false then), bind now -- once per generation.
                if (wanted && host != null && boundGen != surfaceGen) {
                    boundGen = surfaceGen
                    host?.reshow(holder.surface)
                }
            }
            override fun surfaceDestroyed(holder: android.view.SurfaceHolder) {
                // 215: keep-alive hide (GONE) destroys the surface but
                // must not kill the host/display; destroy() clears
                // keepHost first, so a real teardown still stops it.
                if (!keepHost) { stopHost(); return }
                MiniAppLog.add("surface destroyed, host kept for return $auditState")
                // 221: destroyed while still wanted+VISIBLE is NOT a
                // hide (close()/hideKeepAlive set wanted=false and
                // INVISIBLE first -- the 572 log shows vis=4 there;
                // 573 shows vis=0 wanted=true). Nothing recreates a
                // SurfaceView surface while it stays VISIBLE, so the
                // rect stayed black until navigate-away/back. Heal:
                // one INVISIBLE->VISIBLE cycle recreates the surface
                // and surfaceCreated re-shows the kept host on it.
                // Guards: never fight a finishing/destroyed host
                // activity (window teardown also lands here, vis=0),
                // never while detached, bounded retries per open().
                if (!wanted || visibility != VISIBLE || !isAttachedToWindow) return
                val act = context as? android.app.Activity
                if (act != null && (act.isFinishing || act.isDestroyed)) return
                if (healCount >= 3) {
                    MiniAppLog.add("surface heal exhausted (221) $auditState"); return
                }
                healCount++
                isClickable = false
                placeholderText = "Opening app\u2026"
                setBackgroundColor(0xFF101418.toInt())
                MiniAppLog.add("surface heal $healCount/3 scheduled (221) $auditState")
                postDelayed({
                    val a2 = context as? android.app.Activity
                    if (!wanted || !keepHost || !isAttachedToWindow) return@postDelayed
                    if (a2 != null && (a2.isFinishing || a2.isDestroyed)) return@postDelayed
                    if (holder.surface?.isValid == true) return@postDelayed
                    visibility = INVISIBLE
                    post {
                        if (wanted && keepHost) {
                            visibility = VISIBLE
                            MiniAppLog.add("surface heal $healCount/3 re-show (221) $auditState")
                        }
                    }
                }, 350)
            }
        })
        setOnTouchListener { view, event ->
            // 215: not ready = not ours. Return false so the dashboard
            // page (rail, pills, chrome) keeps receiving the gesture;
            // the old `return true` swallowed every touch in the rect
            // while Maps/shell was still starting.
            if (!isReady) return@setOnTouchListener false
            val id = displayId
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

    /** 215: opaque placeholder inside the rect until the host display
     *  is ready, so the not-ready state is visible instead of a
     *  transparent layer over the dashboard. Best-effort on a
     *  SurfaceView (the surface hole may still show through on some
     *  devices); the hard fix is touch gating above. */
    override fun onDraw(canvas: android.graphics.Canvas) {
        super.onDraw(canvas)
        if (!wanted || isReady) return
        val paint = android.text.TextPaint().apply { color = 0xFF101418.toInt() } // 239fix: StaticLayout.Builder.obtain needs TextPaint, not Paint
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.color = 0xFFB8C4CE.toInt()
        // 239: wrap the placeholder/error text inside the rect.
        // __28 screenshot: one 42px drawText line, long error
        // clipped off both edges, unreadable. StaticLayout wraps
        // at rect width minus padding, centred vertically.
        paint.textSize = minOf(42f, width / 22f).coerceAtLeast(20f)
        val textWidth239 = (width - 96).coerceAtLeast(100)
        val layout239 = android.text.StaticLayout.Builder
            .obtain(placeholderText, 0, placeholderText.length, paint, textWidth239)
            .setAlignment(android.text.Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(0f, 1.15f)
            .build()
        canvas.save()
        canvas.translate(48f, (height - layout239.height) / 2f)
        layout239.draw(canvas)
        canvas.restore()
    }

    /** 220: raise without touching SurfaceView z-order (see open).
     *  Internal so the emulator test exercises the exact ready path. */
    internal fun raiseAboveDashboard() {
        // 220fix: opaque placeholder background must not cover the
        // live surface once ready (emulator pixel was exactly the
        // 0xFF101418 background). Transparent when raised/ready;
        // open() restores the dark placeholder while loading.
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        elevation = 4f
        // 221: NO bringToFront(). The media-overlay surface (init)
        // already composites above the dashboard WebView; child
        // order only decides pills-vs-mini, and hosts insert the
        // mini BELOW the pills on purpose (215). bringToFront put
        // the mini above every pill, then the Full-map pill's own
        // bringToFront (re-reported ~1x/s by the page media render)
        // put it back -- 573 log zIndex 12/13 -> 11/13 -> 12/13 ->
        // 11/13, each reorder requestLayout()ing the parent of a
        // live media-overlay SurfaceView, and the surface was
        // destroyed (vis=0, wanted=true) right after the ready
        // raise. 572 (no pill reporting) stayed z=14/15 and lived.
        invalidate()
        (parent as? android.view.ViewGroup)?.invalidate()
    }

    /** Show [pkg] at [w]x[h] design px; starts the host when ready. */
    fun open(pkg: String, w: Int, h: Int) {
        MiniAppLog.add("open $pkg ${w}x$h before: $auditState")
        // 239: rotation-transient portrait rect (__28: 1760x896 ->
        // 1760x774 -> 1760x3677 in one second, three hosts raced,
        // async release of an old host can kill the new display).
        // Mini rect is landscape by design; keep the live host and
        // wait for the landscape rect to come back.
        if (host != null && h > w && hostW >= hostH) {
            MiniAppLog.add("open239 portrait transient ${w}x$h ignored, host kept: $auditState")
            return
        }
        // Build 103: size change must recreate display (crush/black box).
        // 219: 1-2px fit() jitter (3677 vs 3676) must not kill and
        // recreate the host display on every re-open.
        if (host != null && (pkg != this.pkg ||
            kotlin.math.abs(w - hostW) > 2 || kotlin.math.abs(h - hostH) > 2)) stopHost()
        this.pkg = pkg
        displayW = w.coerceAtLeast(50); displayH = h.coerceAtLeast(50)
        holder.setFixedSize(displayW, displayH)
        wanted = true
        keepHost = true
        healCount = 0 // 221
        placeholderText = "Opening app…"
        setBackgroundColor(0xFF101418.toInt())
        // 218: force-restore the shown state HERE, not only in
        // StageOverlay.show(). 217 open() set VISIBLE/alpha but left
        // a parked 1x1 @-20000 layoutParams in place whenever show()
        // had early-returned (same placement) or close() had parked
        // the view directly -- host/display alive, surface
        // invisible/destroyed, nothing on screen. Capture the rect
        // show() just applied; if still parked, restore the last
        // shown rect (fallback: design size at origin; the next
        // overlay show() re-validates and corrects it exactly).
        captureShownLayout()
        if (isParked(layoutParams)) {
            layoutParams = lastShownLayout?.let {
                android.widget.FrameLayout.LayoutParams(it.width, it.height).apply {
                    leftMargin = it.leftMargin; topMargin = it.topMargin
                }
            } ?: android.widget.FrameLayout.LayoutParams(displayW, displayH)
        }
        visibility = VISIBLE
        alpha = 1f
        translationX = 0f
        translationY = 0f
        // 215/218: clickable only once ready (host result re-arms
        // it). A re-open after close() is NOT ready (wanted was
        // false) until the reshow result returns -- no stale-ready.
        isClickable = isReady
        isEnabled = true
        invalidate()
        // 220: NEVER setZOrderMediaOverlay after init: changing
        // SurfaceView z-order after surface creation destroys the
        // surface (219 log: host ready raised, then surface
        // destroyed wanted=true vis=0, black). Init-only.
        raiseAboveDashboard()
        MiniAppLog.add("open $pkg restored: $auditState")
        MiniApp.blockedReason(context)?.let {
            wanted = false
            visibility = INVISIBLE; alpha = 0f; isClickable = false; isEnabled = false
            MiniAppLog.add("blocked: $it state: $auditState"); onStatus(it); return
        }
        holder.surface?.takeIf { it.isValid }?.let {
            // 213: cap mini-app rendering at car rate (Maps rendered
            // 40fps+ into a 30fps encoder: GPU/CPU/battery waste).
            try { it.setFrameRate(30f, android.view.Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE) }
            catch (_: Exception) { }
            // 219: rebind only a NEW surface generation; same-surface
            // re-open just re-raises the layer (below).
            if (host == null) { boundGen = surfaceGen; startHost(it) }
            else if (boundGen != surfaceGen) { boundGen = surfaceGen; host?.reshow(it) }
            else MiniAppLog.add("open same-surface, no rebind: $auditState")
        }
    }

    /** Hide but keep the app alive for instant return (build 90).
     *  217: parking only, NO GONE. 215 GONE destroyed the surface,
     *  host/display churned (510->521, code -12) and Preview broke.
     *  INVISIBLE + 1x1 off-screen + non-clickable keeps host alive;
     *  overlay gating/placeholder/handshake unchanged. */
    fun close() {
        // 218: repeated hide sends are a no-op (no log flood).
        if (!wanted && visibility == INVISIBLE && isParked(layoutParams)) return
        // 218: remember the real rect before parking so open() can
        // restore it exactly; log the parked state for diagnostics.
        captureShownLayout()
        wanted = false
        keepHost = true
        boundGen = -1
        visibility = INVISIBLE
        alpha = 0f
        translationX = -20000f
        translationY = 0f
        layoutParams = android.widget.FrameLayout.LayoutParams(1, 1).apply {
            leftMargin = -20000; topMargin = -20000
        }
        isClickable = false
        isEnabled = false
        MiniAppLog.add("close parked: $auditState")
    }

    fun destroy() {
        wanted = false
        keepHost = false
        visibility = GONE
        alpha = 0f
        isClickable = false
        isEnabled = false
        MiniAppLog.add("destroy: $auditState")
        stopHost()
        // 215: dead SurfaceViews must not accumulate in the parent
        // (z-order/audit noise, stale rect risk on relayout).
        (parent as? android.view.ViewGroup)?.removeView(this)
    }

    private fun startHost(surface: android.view.Surface) {
        if (host != null) return
        onStatus("Opening app…")
        hostW = displayW; hostH = displayH
        val h = MiniAppHost(context, surface, pkg, displayW, displayH, keepAlive) { id, error ->
            MiniAppLog.add("host result id=$id error=$error state: $auditState")
            if (error != null || id <= 0) {
                // 215: stay non-clickable with the opaque placeholder
                // (error text inside the rect), never transparent-dead.
                if (id >= 0) displayId = id
                isClickable = false
                placeholderText = error ?: "App could not open"
                invalidate()
                onStatus(error ?: "App could not open")
            } else {
                displayId = id
                // 218: clickable only when actually ready (wanted and
                // a real host display), never on wanted alone.
                isClickable = isReady
                raiseAboveDashboard()
                MiniAppLog.add("host ready raised: $auditState")
                onStatus("")
            }
        }
        host = h
        h.start()
    }

    private fun stopHost() {
        host?.close(); host = null
        displayId = -1
    }
}
