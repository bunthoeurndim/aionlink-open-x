package org.aionlink.open

import android.annotation.SuppressLint
import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.app.ActivityOptions
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.app.KeyguardManager
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.Surface

/**
 * Build 80: runs inside the Shizuku user-service process (shell uid).
 * Registers an audio-policy LOOPBACK mix through the hidden
 * AudioPolicy/AudioMix APIs (reflection: the classes live in
 * android.media.audiopolicy on newer Android, android.media before;
 * neither is public SDK). Matching playback is rerouted into the
 * loopback sink instead of the speaker — the same mechanism scrcpy's
 * audio forwarding uses — and the PCM is written to the app's pipe.
 *
 * Rules: empty uid list matches USAGE_MEDIA/GAME/UNKNOWN (all sound
 * the share-screen capture used to take); a uid list matches exactly
 * those apps, whatever usage they play with.
 *
 * Error codes returned to the app: -1 no context, -2 policy class
 * missing, -3 register refused, -4 sink not initialised, -5 other,
 * -6 shell-identity/sink creation failed (build 106; lastError()
 * carries uid/attribution/shell-context/grant diagnostics),
 * -7 sink created but startRecording() did not enter
 * RECORDSTATE_RECORDING (build 107). After a successful start, a
 * writer-thread sink.read() failure also lands in lastError().
 * The app falls back to share-screen capture on any of them.
 */
class ShizukuAudioService(private val context: Context?) : IShizukuAudioService.Stub() {

    @Volatile private var running = false
    @Volatile private var miniDisplay: VirtualDisplay? = null
    @Volatile private var miniPkg: String? = null
    // 238: create/release/reuse mutate miniDisplay+dexSaved233 from
    // binder threads; owner log __27 left DeX Preview while create
    // had not returned, then Standard creates raced it. Serialize.
    private val miniLock238 = Any()
    // 239: last create stage, read back via serviceInfo239 so a
    // failed create names where it stopped instead of raw=null.
    @Volatile private var createStage239 = "none"
    private var miniW = -1
    private var miniH = -1
    private var miniFlags230 = 0 // 233 recreate if flag set changed (desktop/DeX)
    private var miniDpi235 = -1 // 235 recreate if display size changed
    private var miniWakeLock: PowerManager.WakeLock? = null // CPU only, never screen
    private val dexSaved233 = mutableMapOf<String, String?>() // 233 restore on release
    @Volatile private var miniDex237 = false // 237 pure DeX: mouse injection + density force
    // 237: saved DeX settings persist across shell restarts (236 log:
    // in-memory map lost -> dex_on_external_display stayed 1 ->
    // DeX taskbar inside Standard mini-app, owner screenshot).
    // 240 ROOT-CAUSE FIX (__29): 237 persisted via
    // SharedPreferences API, but this service's context is
    // the SYSTEM context (package "android", no data directory) --
    // that API throws RuntimeException "No data
    // directory found for package android". restoreDex233() runs
    // inside releaseMiniAppDisplay(), which every fresh create
    // calls first, so EVERY mini/DeX create threw in 1-4ms before
    // any display existed (237/238: exception escaped the binder
    // call = empty reply -14; 239 catch named it -17). Working
    // 236 returned early on an empty in-memory map and never
    // touched prefs. Persist to a shell-owned file instead
    // (/data/local/tmp is shell-writable); every access is
    // try/catch Throwable and can never fail a create/release.
    private val dexSavedFile240 = java.io.File("/data/local/tmp/aionlink-dex-saved240.txt")
    private fun dexSavedLoad240(): Map<String, String?> = try {
        if (!dexSavedFile240.exists()) emptyMap() else
            dexSavedFile240.readLines().mapNotNull { line ->
                val tab = line.indexOf('\t'); if (tab <= 0) null
                else line.substring(0, tab) to line.substring(tab + 1).takeIf { it.isNotEmpty() }
            }.toMap()
    } catch (t: Throwable) {
        lastErr = "KEEP dex240 saved-load failed ${t.javaClass.simpleName}: ${t.message}"; emptyMap()
    }
    private fun dexSavedStore240() {
        try {
            if (dexSaved233.isEmpty()) dexSavedFile240.delete()
            else dexSavedFile240.writeText(dexSaved233.entries.joinToString("\n") {
                "${it.key}\t${it.value ?: ""}" })
        } catch (t: Throwable) {
            lastErr = "KEEP dex240 saved-store failed ${t.javaClass.simpleName}: ${t.message}"
        }
    }
    @Volatile private var keepDisplayId = -1 // 224 loop follows current display
    @Volatile private var lastScreenOffRecoveryAt = 0L // 224 preflight throttle
    @Volatile private var lastMiniUserActivityAt = 0L // 226 pre-doze poke
    // 246 (owner: screen off, wait a while, car image gone too):
    // 243 removed the routine panel-off userActivity poke along
    // with the 241 dim lock that kept the panel on (__32), so
    // nothing reset the public DeX display-group inactivity
    // timer and the group dozed after a while; the panel-woke
    // latch then also blocked userActivity recovery. Restore
    // the display-scoped poke panel-off ONLY (never panel-on,
    // no dim/bright lock), with its OWN panel-wake latch: if
    // the panel turns interactive within 1.5s of a poke, pokes
    // stop for the session and it is logged -- never fight the
    // owner's screen (171/232/241 rule).
    @Volatile private var userActivityWakesPanel246 = false
    @Volatile private var pokeLatched247At = 0L // 247 latch expiry/retry
    @Volatile private var lastPoke246At = 0L
    // 247 (__4): keep/screen proof was invisible -- lastErr is a
    // single slot overwritten by caption245 every 4s and by audio
    // start, and diagnostics never exported it. Ring of the last
    // keep events, exported via serviceInfo239 + host247 probe.
    private val keepRing247 = ArrayDeque<String>()
    @Synchronized private fun noteKeep247(line: String) {
        keepLog = line; lastErr = "KEEP $line"
        keepRing247.addLast(line.take(220))
        while (keepRing247.size > 16) keepRing247.removeFirst()
    }
    @Synchronized private fun keepRing247Snapshot(): String =
        keepRing247.joinToString(" | ")
    @Volatile private var screenOffSince246 = 0L
    @Volatile private var lastKeepLog246At = 0L
    @Volatile private var keepAwake = false
    @Volatile private var keepGen = 0
    @Volatile var keepLog = ""
    private var screenOffReceiver230: BroadcastReceiver? = null // 230 instant lock reaction
    // 241 (__30): public DeX display dozed (virtualState=4) at
    // panel off despite 5s userActivity pokes + preflight; touch
    // inject=true was dropped and image off. Hold ONLY the mini
    // display group with a display-scoped dim wake lock acquired
    // AFTER panel off (233 bright lock was held always and kept
    // panel on), released on panel on/unlock/release; if panel
    // wakes after acquire, release + disable for the session.
    @Volatile private var lastDexDecorReassert241 = 0L
    private var policy: Any? = null
    private var record: AudioRecord? = null
    private var writer: Thread? = null
    @Volatile private var lastErr = ""
    /** Diagnostics of the latest start(), reused by the writer thread. */
    @Volatile private var lastDiag = ""
    override fun lastError(): String = lastErr
    override fun serviceInfo239(): String =
        "247 pid=${Process.myPid()} stage=$createStage239 mini=${miniDisplay?.display?.displayId ?: -1}" +
            " keep246 panelOff=${screenOffSince246 != 0L} virtualState=${miniDisplay?.display?.state ?: -1}" +
            " dex=$miniDex237 pokeLatched=$userActivityWakesPanel246 powerLatched=$virtualPowerWakesPanel" +
            " keep247=[${keepRing247Snapshot()}]"
    // 238: bounded exec. Before: stdout read to EOF, then stderr,
    // waitFor() with no timeout -- one hung settings/wm/dumpsys (or
    // a full stderr pipe) blocked the binder thread forever, which
    // is the owner __27 "Opening Samsung DeX..." stuck screen: the
    // create call simply never returned. Merged stream (no pipe
    // deadlock), reader thread with 64KB cap, 4s timeout + kill.
    // Output format unchanged for existing parsers.
    override fun execShell(cmd: String?): String = execShell238(cmd, 4_000L)
    private fun execShell238(cmd: String?, timeoutMs: Long): String = try {
        val proc = ProcessBuilder("sh", "-c", cmd ?: "")
            .redirectErrorStream(true).start()
        val buf = StringBuilder()
        val reader = Thread {
            try {
                val r = proc.inputStream.bufferedReader()
                val chunk = CharArray(4096)
                while (true) {
                    val n = r.read(chunk); if (n < 0) break
                    synchronized(buf) { if (buf.length < 65_536) buf.append(chunk, 0, minOf(n, 65_536 - buf.length)) }
                }
            } catch (_: Exception) { }
        }.apply { isDaemon = true; name = "execShell238-reader"; start() }
        if (!proc.waitFor(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)) {
            proc.destroyForcibly(); reader.join(500)
            "exit=timeout out=${synchronized(buf) { buf.toString() }} err=execShell238 timeout after ${timeoutMs}ms cmd=${(cmd ?: "").take(80)}"
        } else {
            reader.join(500)
            "exit=${proc.exitValue()} out=${synchronized(buf) { buf.toString() }} err="
        }
    } catch (e: Exception) { "FAILED ${e.javaClass.simpleName}: ${e.message}" }
    /** 226: inject BACK (or any key) on the mini display, same
     *  hidden injectInputEvent path as touch. DOWN+UP, displayId set
     *  and verified -- never display 0 (phone panel). */
    override fun injectKey(displayId: Int, keyCode: Int): String {
        val ctx = context ?: return "no-context"
        if (displayId <= 0) return "bad-display"
        return try {
            val im = ctx.getSystemService(android.hardware.input.InputManager::class.java)
            val inject = im.javaClass.getMethod("injectInputEvent",
                android.view.InputEvent::class.java, Int::class.javaPrimitiveType)
            val now = SystemClock.uptimeMillis()
            var ok = true
            for (action in intArrayOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP)) {
                // 237: explicit keyboard source; DeX nav/Recents ignore
                // source-less key events on some One UI builds.
                val ev = android.view.KeyEvent(now, SystemClock.uptimeMillis(), action, keyCode, 0, 0, -1, 0, 0,
                    android.view.InputDevice.SOURCE_KEYBOARD)
                try {
                    android.view.KeyEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType)
                        .invoke(ev, displayId)
                } catch (_: Exception) { }
                val got = try { android.view.KeyEvent::class.java.getMethod("getDisplayId").invoke(ev) as? Int }
                    catch (_: Exception) { null }
                if (got != null && got != displayId) return "display-mismatch got=$got want=$displayId"
                if (inject.invoke(im, ev, 1) != true) ok = false
            }
            "injectKey226 key=$keyCode display=$displayId ok=$ok"
        } catch (e: Exception) {
            val c = (e as? java.lang.reflect.InvocationTargetException)?.cause ?: e
            "injectKey226 FAILED ${c.javaClass.simpleName}: ${c.message}"
        }
    }

    /** 226: native keyboard on the car/mini display, never the phone.
     *  AOSP: IME shows locally only on a TRUSTED display whose IME
     *  policy is DISPLAY_IME_POLICY_LOCAL(0); default for non-default
     *  displays is FALLBACK(1) = keyboard on the phone (owner: unsafe
     *  while driving). Policy is @hide WindowManager, settable from
     *  this shell process (CTS does it under shell identity), applied
     *  after creation and read back -- Samsung may ignore it, the
     *  readback in diagnostics is the proof. Gboard preferred (owner):
     *  if installed, enable+set it as default IME via `ime` (global,
     *  logged with previous default; never a silent settings put). */
    override fun prepareKeyboard226(displayId: Int): String =
        prepareKeyboard238(displayId, diagnostic = true)
    // 238: create path uses diagnostic=false -- dumpsys input_method
    // on every mini/DeX open was heavy shell work before first frame
    // (__27 create never returned); toolbar Keyboard keeps full dump.
    private fun prepareKeyboard238(displayId: Int, diagnostic: Boolean): String {
        val ctx = context ?: return "no-context"
        val sb = StringBuilder("keyboard226 display=$displayId")
        try {
            val wm = ctx.getSystemService(android.view.WindowManager::class.java)
            val set = wm.javaClass.getMethod("setDisplayImePolicy",
                Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            val get = wm.javaClass.getMethod("getDisplayImePolicy", Int::class.javaPrimitiveType)
            sb.append(" policyBefore=").append(get.invoke(wm, displayId))
            set.invoke(wm, displayId, 0 /* DISPLAY_IME_POLICY_LOCAL */)
            sb.append(" policyAfter=").append(get.invoke(wm, displayId))
        } catch (e: Exception) {
            val c = (e as? java.lang.reflect.InvocationTargetException)?.cause ?: e
            sb.append(" policy FAILED ").append(c.javaClass.simpleName).append(": ").append(c.message)
        }
        try {
            val prev = execShell("settings get secure default_input_method").substringAfter("out=").trim()
            val list = execShell("ime list -s")
            val gboard = "com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME"
            sb.append(" imeBefore=").append(prev.take(90))
            if (list.contains("com.google.android.inputmethod.latin")) {
                if (!prev.contains("com.google.android.inputmethod.latin")) {
                    execShell("ime enable $gboard"); execShell("ime set $gboard")
                    sb.append(" gboard=set")
                } else sb.append(" gboard=already-default")
            } else sb.append(" gboard=not-installed")
        } catch (e: Exception) { sb.append(" ime FAILED ${e.javaClass.simpleName}") }
        // 230: policyAfter=0 alone did NOT show Gboard (owner log
        // 229): display also needs system decorations (flag at
        // creation, below) and the mini app must hold input focus.
        // Re-assert decors via WindowManager when available, refocus
        // the mini app, and log IMMS state for proof.
        // 237: Standard mini-app = pre-DeX look. Decors at create
        // invited the DeX taskbar when DeX globals leaked (236
        // screenshot). Only pure DeX re-asserts decors here.
        sb.append(" " + setSystemDecors233(displayId, miniDex237)) // 244 Standard explicitly decors OFF
        val pkg230 = miniPkg
        if (pkg230 != null && pkg230 != SamsungDex233.DEX_HOME_PKG && displayId == miniDisplay?.display?.displayId) {
            sb.append(" refocus=").append(launchMiniApp(ctx, pkg230, displayId) ?: "refused")
        }
        if (diagnostic) try {
            val dump = execShell("dumpsys input_method | grep -E 'mShowRequested|mInputShown|mCurTokenDisplayId|mCurFocusedWindow' | head -6")
                .substringAfter("out=").replace("\n", " ").trim()
            sb.append(" imms=").append(dump.take(220))
        } catch (_: Exception) { }
        return sb.toString()
    }


    /** 233: system decorations = status/nav/taskbar/launcher/IME.
     *  Exact (int,boolean) signature + readbacks; Samsung DeX
     *  SecondaryLauncher/taskbar only persist while this is true. */
    // 245 (__2, Build 244): decors243=no-api STILL on both DeX
    // creates (displays 211/212) despite 244 robust lookup, while
    // screenshot taskbar was visible from creation flag 512 alone.
    // So decors were never set; caption absence cannot be blamed
    // only on task mode. Search every route + log the exact stage:
    // ServiceManager declared, WindowManagerGlobal, WindowManager
    // object hierarchy/interfaces. Hidden-API filtering differs
    // per class, so one route may expose what another hides.
    private fun findMethod245(target: Any, name: String, args: Int): java.lang.reflect.Method? {
        val seen = mutableSetOf<Class<*>>(); val queue = ArrayDeque<Class<*>>()
        queue.add(target.javaClass)
        while (queue.isNotEmpty()) {
            val c = queue.removeFirst(); if (!seen.add(c)) continue
            (c.declaredMethods.asList() + c.methods.asList()).firstOrNull {
                it.name == name && it.parameterTypes.size == args }?.let { return it }
            c.superclass?.let { queue.add(it) }; queue.addAll(c.interfaces)
        }
        return null
    }
    private fun transactDecors245(binder: android.os.IBinder, displayId: Int, show: Boolean): String? {
        fun code245(name: String): Int? = try {
            val stub = Class.forName("android.view.IWindowManager\$Stub")
            (stub.declaredFields.asList() + stub.fields.asList())
                .firstOrNull { it.name == "TRANSACTION_$name" }
                ?.also { it.isAccessible = true }?.getInt(null)
        } catch (_: Exception) { null }
        fun tx245(name: String, writeBool: Boolean): Boolean? {
            val code = code245(name) ?: return null
            val data = android.os.Parcel.obtain(); val reply = android.os.Parcel.obtain()
            return try {
                data.writeInterfaceToken("android.view.IWindowManager")
                data.writeInt(displayId)
                if (writeBool) data.writeBoolean(show)
                if (!binder.transact(code, data, reply, 0)) null
                else { reply.readException(); if (writeBool) true else reply.readBoolean() }
            } catch (_: Exception) { null }
            finally { data.recycle(); reply.recycle() }
        }
        tx245("setShouldShowSystemDecors", true) ?: return null
        tx245("setShouldShowWithInsecureKeyguard", true) ?: return null
        val should = tx245("shouldShowSystemDecors", false)
        val kg = tx245("shouldShowWithInsecureKeyguard", false)
        if (should != show || kg != show) return null
        return if (show) "decors243=iwm-set shouldShow=$should hasNavBar=? insecureKeyguard244=$kg decors245=route-binder-transact"
               else "decors244=iwm-off shouldShow=$should hasNavBar=? insecureKeyguard244=$kg decors245=route-binder-transact"
    }
    private fun setSystemDecors233(displayId: Int, show: Boolean = true): String {
        val stage245 = StringBuilder()
        fun apply245(iwm: Any, route: String): String? {
            val set = findMethod245(iwm, "setShouldShowSystemDecors", 2)
                ?: run { stage245.append(" $route:no-set"); return null }
            set.isAccessible = true; set.invoke(iwm, displayId, show)
            fun call245(n: String, a: Int, vararg v: Any?) = try {
                findMethod245(iwm, n, a)?.also { it.isAccessible = true }?.invoke(iwm, *v)
            } catch (_: Exception) { "err" }
            val should = call245("shouldShowSystemDecors", 1, displayId)
            val nav = call245("hasNavigationBar", 1, displayId)
            val kgSet = findMethod245(iwm, "setShouldShowWithInsecureKeyguard", 2)
            val kg = if (kgSet != null) { kgSet.isAccessible = true
                kgSet.invoke(iwm, displayId, show)
                call245("shouldShowWithInsecureKeyguard", 1, displayId) } else "no-api"
            // 245 locked taskbar: a route is only success when BOTH
            // readbacks match. WindowManager interface default methods
            // are no-ops; accepting the first route that merely exists
            // would log iwm-set while OneUI still gates the taskbar
            // centre/status behind keyguard (owner car photos: nav
            // cluster only locked, full taskbar unlocked).
            if (should != show || kg != show) {
                stage245.append(" $route:readback should=$should kg=$kg want=$show")
                return null
            }
            return if (show) "decors243=iwm-set shouldShow=$should hasNavBar=$nav insecureKeyguard244=$kg decors245=route-$route"
                   else "decors244=iwm-off shouldShow=$should hasNavBar=$nav insecureKeyguard244=$kg decors245=route-$route"
        }
        try {
            val sm = Class.forName("android.os.ServiceManager")
            val binder = listOf("getService", "checkService").firstNotNullOfOrNull { m ->
                try { (sm.declaredMethods.asList() + sm.methods.asList()).firstOrNull {
                    it.name == m && it.parameterTypes.size == 1 }
                    ?.also { it.isAccessible = true }?.invoke(null, "window") }
                catch (e: Exception) { stage245.append(" sm-$m:${e.javaClass.simpleName}"); null } }
            stage245.append(" binder=${binder != null}")
            if (binder != null) {
                val stub = Class.forName("android.view.IWindowManager\$Stub")
                val iwm = (stub.declaredMethods.asList() + stub.methods.asList()).firstOrNull {
                    it.name == "asInterface" && it.parameterTypes.size == 1 }
                    ?.also { it.isAccessible = true }?.invoke(null, binder)
                if (iwm != null) apply245(iwm, "servicemanager")?.let { return it }
                else stage245.append(" stub:null")
                // 245: direct binder transaction fallback. Hidden-API
                // filtering can hide Stub/asInterface or the interface
                // methods while the window binder itself is reachable
                // from shell; TRANSACTION_* field names are AIDL-stable.
                transactDecors245(binder as android.os.IBinder, displayId, show)
                    ?.let { return it }
            }
        } catch (e: Exception) { stage245.append(" sm:${e.javaClass.simpleName}") }
        try {
            val wmg = Class.forName("android.view.WindowManagerGlobal")
            val iwm = (wmg.declaredMethods.asList() + wmg.methods.asList()).firstOrNull {
                it.name == "getWindowManagerService" && it.parameterTypes.isEmpty() }
                ?.also { it.isAccessible = true }?.invoke(null)
            if (iwm != null) apply245(iwm, "wmglobal")?.let { return it }
            else stage245.append(" wmglobal:null")
        } catch (e: Exception) { stage245.append(" wmglobal:${e.javaClass.simpleName}") }
        val ctx = context ?: return "decors243=no-context decors245=stage$stage245"
        return try {
            val wm = ctx.getSystemService(android.view.WindowManager::class.java)
            apply245(wm, "wm-object") ?: (if (show) "decors243=no-api" else "decors244=no-api") +
                " decors245=stage$stage245 wmClass=${wm.javaClass.name}"
        } catch (e: Exception) {
            val c = (e as? java.lang.reflect.InvocationTargetException)?.cause ?: e
            "decors243 FAILED ${c.javaClass.simpleName}: ${c.message} decors245=stage$stage245"
        }
    }

    /** 233: enable Samsung DeX / Android desktop mode on the mini
     *  display (Dashboard car session only, keepAlive=true).
     *  230 decors flag alone made DeX appear, then our fullscreen
     *  windowing + private/steal-focus display let One UI tear the
     *  SecondaryLauncher/taskbar down. Desktop needs: decors on,
     *  freeform windowing (wm mode 5), desktop/freeform globals and
     *  Samsung's dex_on_external_display system flag (wallpaper +
     *  full taskbar). Previous values saved, restored on release --
     *  never a silent permanent settings change. Preview
     *  (keepAlive=false) gets per-display decors/freeform only. */
    private fun enableDex233(displayId: Int, applySettings: Boolean): String {
        // 238 defense-in-depth: callers already gate on enabled(),
        // but the shell service itself never writes DeX/desktop
        // settings or windowing on non-Samsung.
        if (!SamsungDex233.dexSettingsAllowed238())
            return "dex238 skipped non-samsung display=$displayId"
        val sb = StringBuilder("dex233 display=$displayId")
        if (applySettings) {
            val settings233 = listOf(
                Triple("global", "enable_freeform_support", "1"),
                Triple("global", "force_desktop_mode_on_external_displays", "1"),
                Triple("global", "enable_non_resizable_multi_window", "1"),
                // 244 caption/title bar: desktop-windowing override
                // (move/minimize/maximize bar is desktop decor; AOSP
                // caption requires freeform+resizeable+desktop active)
                Triple("global", "override_desktop_mode_features", "1"),
                Triple("global", "taskbar_recent_apps_enabled", "1"),
                Triple("global", "taskbar_max_recent_count", "8"),
                Triple("system", "dex_on_external_display", "1"))
            for ((ns, key, value) in settings233) {
                val id = "$ns/$key"
                if (!dexSaved233.containsKey(id)) {
                    val saved240 = dexSavedLoad240()
                    if (saved240.containsKey(id)) {
                        dexSaved233[id] = saved240[id]
                    } else {
                        val prev = execShell("settings get $ns $key")
                            .substringAfter("out=").substringBefore(" err=").trim()
                        dexSaved233[id] = prev.takeIf { it.isNotBlank() && it != "null" }
                        dexSavedStore240()
                    }
                }
                execShell("settings put $ns $key $value")
            }
            sb.append(" settings=on saved=").append(dexSaved233.size)
        }
        val wm233 = execShell("wm set-display-windowing-mode -d $displayId 5")
        sb.append(" windowing5=").append(
            if (wm233.contains("exit=0")) "ok" else wm233.take(90))
        sb.append(" ").append(setSystemDecors233(displayId))
        // 243 split/side-by-side proof: read back what One UI
        // actually holds (put != applied on Samsung). windowing
        // 5=freeform desktop; split entry is taskbar/titlebar
        // drag, so decors+freeform+non-resizable must all read 1.
        fun rb243(cmd: String) = execShell(cmd).substringAfter("out=")
            .substringBefore(" err=").trim().replace("\n", " ").take(40)
        sb.append(" split243 windowing=")
            .append(rb243("wm get-display-windowing-mode -d $displayId"))
            .append(" freeform=").append(rb243("settings get global enable_freeform_support"))
            .append(" desktop=").append(rb243("settings get global force_desktop_mode_on_external_displays"))
            .append(" nonResizable=").append(rb243("settings get global enable_non_resizable_multi_window"))
            .append(" caption244 override=").append(rb243("settings get global override_desktop_mode_features"))
            .append(" dexOn=").append(rb243("settings get system dex_on_external_display"))
            // 245 locked taskbar proof: auto-hide/force-hide keys in
            // every namespace (read-only; namespace is ROM-owned).
            .append(" taskbarHide245=g:").append(rb243("settings get global desktop_windowing_force_hide_taskbar"))
            .append("/s:").append(rb243("settings get secure desktop_windowing_force_hide_taskbar"))
            .append("/hold-g:").append(rb243("settings get global taskbar_show_hide_on_hold_enabled"))
            .append("/hold-s:").append(rb243("settings get secure taskbar_show_hide_on_hold_enabled"))
        return sb.toString()
    }

    private fun restoreDex233() {
        // 240: settings cleanup must NEVER throw into create/release
        // (__29: it did, via SharedPreferences on the system
        // context, and killed every mini/DeX open). Any failure is
        // logged and the display path proceeds -- worst case the
        // 237 forced-off below is skipped for one session.
        try { restoreDex240() } catch (t: Throwable) {
            lastErr = "KEEP dex240 restore failed ${t.javaClass.simpleName}: ${t.message}"
        }
    }
    private fun restoreDex240() {
        // 238: cleanup is Samsung-only. On non-Samsung nothing was
        // ever enabled by us, and deleting keys would clobber a
        // user's own desktop-mode setting. Also covers release path.
        if (!SamsungDex233.dexSettingsAllowed238()) return
        // 237: merge persisted saves (shell may have restarted since
        // enable). If nothing was ever saved, our own DeX keys are
        // still forced off -- 236 Standard mini-app showed the DeX
        // taskbar because dex_on_external_display stayed 1.
        // 240: persistence is the shell-owned file above, never
        // SharedPreferences on the system context.
        for ((id, v) in dexSavedLoad240()) {
            if (!dexSaved233.containsKey(id)) dexSaved233[id] = v
        }
        // 244 complete separation: Standard deletes EVERY DeX/desktop
        // global enableDex233 writes, saved or not. Before, only
        // dex_on/force_desktop were forced off; enable_freeform_support,
        // enable_non_resizable_multi_window and taskbar_* were restored
        // to a saved "1" (saved after a leak) and stayed on in Standard.
        for ((ns, key) in listOf(
            "system" to "dex_on_external_display",
            "global" to "force_desktop_mode_on_external_displays",
            "global" to "enable_freeform_support",
            "global" to "enable_non_resizable_multi_window",
            "global" to "taskbar_recent_apps_enabled",
            "global" to "taskbar_max_recent_count",
            "global" to "override_desktop_mode_features"))
            execShell("settings delete $ns $key")
        dexSaved233.clear(); dexSavedStore240()
        lastErr = "KEEP dex244 standard all-dex-globals-off"
    }

    /** 237: force density on the display itself. DeX/One UI can
     *  ignore the virtual-display dpi (owner: DeX size did nothing
     *  in Preview); wm density -d is the override it honours.
     *  Readback logged for proof. */
    private fun forceDensity237(displayId: Int, dpi: Int): String {
        val set = execShell("wm density $dpi -d $displayId")
        val get = execShell("wm density -d $displayId")
            .substringAfter("out=").substringBefore(" err=").trim().replace("\n", " ")
        return "density237 dpi=$dpi set=${if (set.contains("exit=0")) "ok" else set.take(60)} readback=$get"
    }

    /** 237: Standard = pre-DeX: fullscreen windowing (mode 1),
     *  DeX globals restored/forced off. */
    private fun standard237(displayId: Int): String {
        // 244: Standard decors explicitly OFF before launch (243
        // IWindowManager route, show=false) on every device; Samsung
        // also deletes all DeX globals + fullscreen windowing.
        // 238: non-Samsung = no settings delete, no windowing write.
        val decors = setSystemDecors233(displayId, false)
        if (!SamsungDex233.dexSettingsAllowed238())
            return "presentation244=standard non-samsung dex-cleanup-skipped $decors"
        restoreDex233()
        val wm = execShell("wm set-display-windowing-mode -d $displayId 1")
        fun rb244(cmd: String) = execShell(cmd).substringAfter("out=")
            .substringBefore(" err=").trim().replace("\n", " ").take(24)
        return "presentation244=standard windowing1=" +
            (if (wm.contains("exit=0")) "ok" else wm.take(60)) + " $decors" +
            " dexOn=" + rb244("settings get system dex_on_external_display") +
            " desktop=" + rb244("settings get global force_desktop_mode_on_external_displays") +
            " freeform=" + rb244("settings get global enable_freeform_support") +
            " taskbar=" + rb244("settings get global taskbar_recent_apps_enabled")
    }

    override fun prepareBankMode(pkg: String?): String {
        // Build 106: only ever grant our own package, and report the
        // grant exit codes instead of an unconditional "ok".
        if (pkg != "org.aionlink.open" && pkg != "org.aionlink.open.lab") return "bad pkg"
        val codes = listOf(
            arrayOf("pm", "grant", pkg, "android.permission.WRITE_SECURE_SETTINGS"),
            arrayOf("cmd", "appops", "set", pkg, "RECORD_AUDIO", "allow"),
            arrayOf("cmd", "appops", "set", SHELL_PACKAGE, "RECORD_AUDIO", "allow"))
            .map { runCommand(it) }
        return if (codes.all { it == 0 }) "ok g=${codes.joinToString(",")}"
        else "grants failed g=${codes.joinToString(",")}"
    }

    /** Exit code of [cmd], or -1 if it could not be run at all. */
    private fun runCommand(cmd: Array<String>): Int =
        try { Runtime.getRuntime().exec(cmd).waitFor() } catch (_: Exception) { -1 }

    private fun closeQuietly(fd: ParcelFileDescriptor?) {
        try { fd?.close() } catch (_: Exception) { }
    }

    /**
     * Build 106: the identity the sink AudioRecord must present.
     *
     * Build 105 tried to swap ActivityThread.mBoundApplication.appInfo,
     * but that is a silent no-op here: a Shizuku user-service process
     * is started via app_process and never calls bindApplication(), so
     * mBoundApplication is null (and AppBindData.appInfo is
     * package-private, so getField() would have thrown anyway). Even
     * populated, it would not change the attribution AudioRecord
     * reads: the context-free AudioRecord constructor used by
     * AudioPolicy.createAudioRecordSink() presents
     * AttributionSource.myAttributionSource(), i.e. the Application's
     * cached attribution -- shell uid + app package, which Android 16
     * rejects at native init ("Failed to build AudioRecord").
     *
     * So build the sink ourselves (same attributes/format/buffer
     * AudioPolicy.createAudioRecordSink() would use) and pass this
     * context to AudioRecord.Builder.setContext(): AOSP documents
     * that the builder pulls the AttributionSource from that context,
     * and scrcpy's FakeContext presents exactly this pair
     * (Process.SHELL_UID / "com.android.shell"; its brief Android 16
     * change to the literal "shell" was reverted because it broke
     * 16 beta 4+, so the real package name is correct here).
     */
    // AttributionSource / Builder.setContext are API 31+; createSink()
    // only instantiates this on API 31+ (legacy path below that).
    @SuppressLint("NewApi")
    private class ShellContext(base: Context) : ContextWrapper(base) {
        override fun getPackageName(): String = SHELL_PACKAGE
        override fun getOpPackageName(): String = SHELL_PACKAGE
        override fun getApplicationContext(): Context = this
        override fun getAttributionSource(): AttributionSource =
            AttributionSource.Builder(Process.myUid())
                .setPackageName(SHELL_PACKAGE)
                .build()
    }

    private fun invokeHidden(target: Any, name: String, types: Array<Class<*>>, vararg args: Any?) {
        target.javaClass.getMethod(name, *types).invoke(target, *args)
    }

    /**
     * Create the loopback sink for [mix]. Returns the record plus a
     * short attribution diagnostic. Throws on any failure -- there is
     * deliberately no silent fallback to the identity that failed in
     * build 105.
     */
    @SuppressLint("NewApi") // guarded by the SDK_INT check inside
    private fun createSink(
        policy: Any, mix: Any, format: AudioFormat, shellBase: Context,
    ): Pair<AudioRecord, String> {
        if (Build.VERSION.SDK_INT < 31) {
            // AudioRecord.Builder.setContext / AttributionSource are
            // API 31+; older Android does not apply the Android 16
            // attribution check, so the framework sink is kept there.
            val token = android.os.Binder.clearCallingIdentity()
            val sink = try {
                policy.javaClass.getMethod("createAudioRecordSink", mix.javaClass)
                    .invoke(policy, mix) as? AudioRecord
            } finally { android.os.Binder.restoreCallingIdentity(token) }
                ?: throw IllegalStateException("sink null (legacy path)")
            return sink to "attr=legacy"
        }
        val shell = ShellContext(shellBase)
        val attr = shell.attributionSource
        if (attr.uid != Process.myUid() || attr.packageName != SHELL_PACKAGE)
            throw IllegalStateException(
                "identity not installed: attr=${attr.uid}/${attr.packageName}")
        val registration = mix.javaClass.getMethod("getRegistration").invoke(mix) as? String
        if (registration.isNullOrBlank())
            throw IllegalStateException("mix registration missing")
        // Exactly what AudioPolicy.createAudioRecordSink() builds:
        // REMOTE_SUBMIX internal preset, "addr=<registration>" tag,
        // SUBMIX_FIXED_VOLUME ("fixedVolume") tag. setInternalCapture-
        // Preset/addTag/setAudioAttributes are hidden/SystemApi, hence
        // reflection (same as the AudioPolicy classes above).
        val attrsBuilder = AudioAttributes.Builder()
        invokeHidden(attrsBuilder, "setInternalCapturePreset",
            arrayOf(Int::class.javaPrimitiveType!!), REMOTE_SUBMIX)
        invokeHidden(attrsBuilder, "addTag", arrayOf(String::class.java), "addr=$registration")
        invokeHidden(attrsBuilder, "addTag", arrayOf(String::class.java), "fixedVolume")
        val minBuffer = AudioRecord.getMinBufferSize(
            AacPump.SAMPLE_RATE, AudioFormat.CHANNEL_IN_STEREO,
            AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) throw IllegalStateException("min buffer $minBuffer")
        // Build 108: back to max(min, 8192) — build 107's doubled
        // buffer (>=16 KB, ~85 ms of audio) aged samples and hurt
        // A/V sync; the writer keeps up at this size (car-tested).
        val buffer = maxOf(minBuffer, 8192)
        val builder = AudioRecord.Builder()
            .setAudioFormat(format)
            .setBufferSizeInBytes(buffer)
            .setContext(shell)
        invokeHidden(builder, "setAudioAttributes",
            arrayOf(AudioAttributes::class.java), attrsBuilder.build())
        // AudioPolicy checks MODIFY_AUDIO_ROUTING against the binder
        // caller; clear it so the check sees this shell process.
        val token = android.os.Binder.clearCallingIdentity()
        val sink = try { builder.build() }
            finally { android.os.Binder.restoreCallingIdentity(token) }
        return sink to "attr=${attr.uid}/${attr.packageName}"
    }

    @Synchronized
    override fun start(uids: IntArray?, writeEnd: ParcelFileDescriptor?): Int {
        stop()
        lastErr = ""
        var diag = "uid=${Process.myUid()} sdk=${Build.VERSION.SDK_INT}"
        // Every failure path closes writeEnd exactly once; on success
        // the writer thread owns it (AutoCloseOutputStream).
        fun fail(code: Int, message: String): Int {
            lastErr = "$message | $diag"
            stop()
            closeQuietly(writeEnd)
            return code
        }
        val ctx = context ?: return fail(-1, "no context")
        if (writeEnd == null) return fail(-5, "no pipe")
        return try {
            // Build 103 root cause: sink AudioRecord init needs RECORD_AUDIO
            // appop for shell+app attribution (centuryplay setup step).
            // Build 106: exit codes go into the diagnostic (g=...).
            val grants = listOf(
                arrayOf("cmd", "appops", "set", SHELL_PACKAGE, "RECORD_AUDIO", "allow"),
                arrayOf("cmd", "appops", "set", ctx.packageName, "RECORD_AUDIO", "allow"),
                arrayOf("pm", "grant", ctx.packageName, "android.permission.RECORD_AUDIO"))
                .map { runCommand(it) }
            diag += " g=${grants.joinToString(",")}"
            val ruleBuilderClass = hiddenClass("AudioMixingRule\$Builder")
                ?: return fail(-2, "AudioMixingRule class missing")
            val mixBuilderClass = hiddenClass("AudioMix\$Builder")
                ?: return fail(-2, "AudioMix class missing")
            val policyBuilderClass = hiddenClass("AudioPolicy\$Builder")
                ?: return fail(-2, "AudioPolicy class missing")
            // 213: build+register as a unit so voice-communication
            // capture can be attempted and cleanly fallen back:
            // guidance/sonification always (Maps voice to car),
            // voice usages only if the platform allows shell.
            var shellCtxOk = true
            val shellBase = try { ctx.createPackageContext(SHELL_PACKAGE, 0) }
                catch (_: Exception) { shellCtxOk = false; ctx }
            diag += " shellCtx=${if (shellCtxOk) "ok" else "fail"}"
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(AacPump.SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                .build()
            fun buildAndRegister(attemptPlan: AudioAttempt): Triple<Int, Any?, Any?> { val includeVoice = attemptPlan.includeVoice
                val ruleBuilder = ruleBuilderClass.getDeclaredConstructor().newInstance()
                try {
                    val role = hiddenClass("AudioMixingRule")?.getField("MIX_ROLE_PLAYERS")?.getInt(null) ?: 1
                    ruleBuilderClass.getMethod("setTargetMixRole", Int::class.javaPrimitiveType)
                        .invoke(ruleBuilder, role)
                } catch (_: Exception) { }
                // 222: privileged capture caps at 16 kHz mono and
                // AudioMix.build() threw for 48 kHz stereo (213-221,
                // AAC frames=0, Bluetooth fallback). Keep it OFF.
                diag += " privCapture=off"
                val addMixRule = ruleBuilderClass.getMethod("addMixRule", Int::class.javaPrimitiveType, Any::class.java)
                if (uids == null || uids.isEmpty()) {
                    for (usage in shellAudioUsages222(attemptPlan)) {
                        val attrs = AudioAttributes.Builder().setUsage(usage).build()
                        addMixRule.invoke(ruleBuilder, RULE_MATCH_ATTRIBUTE_USAGE, attrs)
                    }
                } else {
                    for (uid in uids) addMixRule.invoke(ruleBuilder, RULE_MATCH_UID, Integer.valueOf(uid))
                }
                if (includeVoice) {
                    var voiceOk = false
                    try {
                        val m = try { ruleBuilderClass.getMethod("voiceCommunicationCaptureAllowed",
                            Boolean::class.javaPrimitiveType) }
                        catch (_: Exception) { ruleBuilderClass.getDeclaredMethod(
                            "voiceCommunicationCaptureAllowed", Boolean::class.javaPrimitiveType)
                            .apply { isAccessible = true } }
                        m.invoke(ruleBuilder, true); voiceOk = true
                    } catch (_: Exception) { }
                    diag += " voiceCaptureSetter=${if (voiceOk) "ok" else "missing"}"
                }
                val rule = ruleBuilderClass.getMethod("build").invoke(ruleBuilder)
                val mixBuilder = mixBuilderClass.getDeclaredConstructor(rule.javaClass).newInstance(rule)
                mixBuilderClass.getMethod("setFormat", AudioFormat::class.java).invoke(mixBuilder, format)
                mixBuilderClass.getMethod("setRouteFlags", Int::class.javaPrimitiveType)
                    .invoke(mixBuilder, ROUTE_FLAG_LOOP_BACK)

                val mix = mixBuilderClass.getMethod("build").invoke(mixBuilder)
                val policyBuilder = policyBuilderClass.getDeclaredConstructor(Context::class.java).newInstance(shellBase)
                policyBuilderClass.getMethod("addMix", mix.javaClass).invoke(policyBuilder, mix)
                val built = policyBuilderClass.getMethod("build").invoke(policyBuilder)
                val result = try {
                    val m = AudioManager::class.java.getDeclaredMethod("registerAudioPolicyStatic", built.javaClass)
                    m.isAccessible = true; m.invoke(null, built) as Int
                } catch (_: Exception) {
                    val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    AudioManager::class.java.getMethod("registerAudioPolicy", built.javaClass)
                        .invoke(audioManager, built) as Int
                }
                return Triple(result, built, mix)
            }
            val allMode = uids == null || uids.isEmpty()
            var attempt: Triple<Int, Any?, Any?> = Triple(-999, null, null)
            var chosen: AudioAttempt? = null
            for (plan in audioAttemptPlan(allMode)) {
                try {
                    val a = buildAndRegister(plan)
                    if (a.first == 0) { attempt = a; chosen = plan; break }
                    diag += " attemptDenied=${a.first} voice=${plan.includeVoice} guidance=${plan.guidance}"
                    // unregister partially registered policy
                    a.second?.let { built -> try {
                        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                        AudioManager::class.java.getMethod("unregisterAudioPolicy", built.javaClass).invoke(am, built)
                    } catch (_: Exception) { } }
                    attempt = a
                } catch (e: Exception) {
                    val cause = (e as? java.lang.reflect.InvocationTargetException)?.cause ?: e
                    diag += " attemptThrew=${cause.javaClass.simpleName}:${cause.message} voice=${plan.includeVoice} guidance=${plan.guidance}"
                }
            }
            val voiceIncluded = chosen?.includeVoice ?: false
            diag += " voiceIncluded=$voiceIncluded usages=${(chosen?.let { shellAudioUsages222(it) } ?: intArrayOf()).joinToString(",")}"
            val result = attempt.first
            if (result != 0) return fail(-3, "registerAudioPolicy=$result")
            val built = attempt.second!!
            val mix = attempt.third!!
            policy = built
            // Build 106: sink with shell attribution (see ShellContext).
            // Any failure here is -6 with diagnostics, never a silent
            // retry wearing the app package that Android 16 rejects.
            val (sink, attrDiag) = try {
                createSink(built, mix, format, shellBase)
            } catch (e: Exception) {
                val cause = (e as? java.lang.reflect.InvocationTargetException)?.cause ?: e
                return fail(-6, "sink ${cause.javaClass.simpleName}: ${cause.message}")
            }
            diag += " $attrDiag"
            if (sink.state != AudioRecord.STATE_INITIALIZED) {
                sink.release()
                return fail(-4, "sink uninitialized")
            }
            record = sink
            // Build 107: startRecording() is void and can fail
            // silently (appop/foreground denial leaves the record in
            // RECORDSTATE_STOPPED; the first read() then returns
            // ERROR_INVALID_OPERATION and build 106 reported that as
            // a bare AUDIO_IN_FIN). Verify, retrying briefly like
            // scrcpy does, and fail loud with diagnostics instead.
            var recordingState = AudioRecord.RECORDSTATE_STOPPED
            for (attempt in 0 until 5) {
                sink.startRecording()
                recordingState = sink.recordingState
                if (recordingState == AudioRecord.RECORDSTATE_RECORDING) break
                if (attempt < 4) Thread.sleep(100)
            }
            diag += " rec=$recordingState"
            lastDiag = diag
            if (recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                return fail(-7, "startRecording state=$recordingState")
            }
            running = true
            val startedAt = SystemClock.elapsedRealtime()
            val out = ParcelFileDescriptor.AutoCloseOutputStream(writeEnd)
            writer = Thread({
                val chunk = ByteArray(4096)
                var bytes = 0L
                var chunks = 0L
                try {
                    while (running) {
                        val count = sink.read(chunk, 0, chunk.size)
                        if (count > 0) {
                            bytes += count; chunks++
                            out.write(chunk, 0, count); out.flush()
                        } else if (count < 0) {
                            // Build 107: never die silently. -3 is
                            // ERROR_INVALID_OPERATION (not recording),
                            // -6 ERROR_DEAD_OBJECT, -2 ERROR_BAD_VALUE.
                            if (running) lastErr =
                                "sink read=$count state=${sink.state} " +
                                "rec=${sink.recordingState} bytes=$bytes " +
                                "chunks=$chunks " +
                                "afterMs=${SystemClock.elapsedRealtime() - startedAt} | $lastDiag"
                            break
                        } else Thread.sleep(5)
                    }
                } catch (e: Exception) {
                    if (running) lastErr =
                        "sink ${e.javaClass.simpleName}: ${e.message} " +
                        "bytes=$bytes chunks=$chunks " +
                        "afterMs=${SystemClock.elapsedRealtime() - startedAt} | $lastDiag"
                } finally {
                    // Single owner: closing the stream closes writeEnd.
                    try { out.close() } catch (_: Exception) { }
                }
            }, "AionLink-shizuku-audio").apply { isDaemon = true; start() }
            0
        } catch (e: Exception) {
            val cause = (e as? java.lang.reflect.InvocationTargetException)?.cause ?: e
            fail(-5, "${cause.javaClass.simpleName}: ${cause.message}")
        }
    }

    /**
     * Build 82: mini-app display. Flags include the hidden TRUSTED bit
     * (1<<10) — the shell uid may set it, a normal app may not, and
     * without it Android refuses to launch another app on the display
     * (that refusal is what build 81 hit). Same flag set scrcpy's
     * new-display mode uses. Returns display id, or code|reason.
     */
    /** 233 flag set: scrcpy/Android-17 desktop-mode set, because
     *  owner wants Samsung DeX in Dashboard. 230 private display
     *  (NEVER_BLANK) + STEAL_TOP_FOCUS_DISABLED made DeX appear
     *  then disappear: private displays restrict SystemUI/launcher
     *  windows, steal-focus-disabled stops the mini display taking
     *  top focus after lock (touch inject=true, dropped), and no
     *  desktop eligibility. API 37: ALLOWS_CONTENT_MODE_SWITCH
     *  (1<<17) replaces OWN_CONTENT_ONLY+DECORS -- system manages
     *  decors/launcher itself (scrcpy vd-desktop-mode). Older:
     *  OWN_CONTENT_ONLY + SHOULD_SHOW_SYSTEM_DECORATIONS.
     *  PUBLIC+PRESENTATION+ROTATES are the proven scrcpy DeX set;
     *  245 DeX drops DEVICE_DISPLAY_GROUP (locked taskbar, below). Trade-off: public loses NEVER_BLANK,
     *  so screen-off survival now relies on own display group +
     *  ALWAYS_UNLOCKED + panel-off-only userActivity (below),
     *  NOT on bright wake locks / always-on pokes (owner: panel
     *  stayed on). */
    private fun miniDisplayFlags230(dex233: Boolean): Int =
        miniDisplayFlags233(android.os.Build.VERSION.SDK_INT, dex233)

    override fun createMiniAppDisplay(surface: Surface?, width: Int, height: Int, dpi: Int, pkg: String?, keepAlive: Boolean, dexPresentation233: Boolean): String =
        synchronized(miniLock238) {
            // 239: never let a Throwable escape the binder call --
            // an Error here left the host with an empty reply and
            // no reason (__28 raw=null). Always return code|reason.
            try {
                createStage239 = "entry pkg=$pkg dex=$dexPresentation233 ${width}x$height"
                createMiniAppDisplay238(surface, width, height, dpi, pkg, keepAlive, dexPresentation233)
                    .also { createStage239 = "done ${it.take(60)}" }
            } catch (t: Throwable) {
                // 240: keep the stage reached before the throw --
                // 239 overwrote it, hiding where create stopped.
                createStage239 = "throwable ${t.javaClass.simpleName} prev=$createStage239"
                "-17|${t.javaClass.simpleName}: ${t.message} stage=$createStage239"
            }
        }
    private fun createMiniAppDisplay238(surface: Surface?, width: Int, height: Int, dpi: Int, pkg: String?, keepAlive: Boolean, dexPresentation233: Boolean): String {
        // 238: even if a caller passes dex=true, non-Samsung gets
        // Standard flags/touch/decors -- never DeX.
        val dex238 = dexPresentation233 && SamsungDex233.dexSettingsAllowed238()
        val ctx = context ?: return "-1|no context"
        if (surface == null || pkg.isNullOrBlank()) return "-13|bad input"
        // Build 145: same app at same size reuses its display
        // (diagnostics showed ids 155-179 churn from recreating).
        // Move it to the new surface and bring the app forward.
        val existing = miniDisplay
        if (existing != null && miniPkg == pkg && miniW == width && miniH == height && miniFlags230 == miniDisplayFlags230(dex238) && miniDpi235 == dpi) { // 235 dpi in reuse identity
            try {
                existing.setSurface(surface)
                if (keepAlive) startKeepAwake(existing.display.displayId)
                val id = existing.display.displayId
                miniDex237 = dex238
                val dex233 = (if (dex238) enableDex233(id, true) else standard237(id)) + " " + forceDensity237(id, dpi)
                if (dex238) startCaptionWatchdog245(id) // 245 caption for launcher-launched apps
                // 234: pure DeX reuse = surface+settings only, NO
                // relaunch (relaunch covered Recents/multitask).
                if (pkg == SamsungDex233.DEX_HOME_PKG)
                    return "$id|path=reuse+dex234-no-relaunch displaySize235 dpi=$dpi $dex233"
                val path = launchMiniApp(ctx, pkg, id)
                if (path != null) { launchMiniApp(ctx, pkg, id); return "$id|path=reuse+$path+focus displaySize235 dpi=$dpi $dex233" }
            } catch (_: Exception) { }
            // Reuse failed: fall through to a fresh display.
        }
        releaseMiniAppDisplay()
        // 233: public desktop/DeX display (see flags above).
        val flags = miniDisplayFlags230(dex238)
        val display = try {
            // Build 84: create as shell too — Android 17 refuses when
            // the context package (the app) does not match the owner
            // uid (shell): "packageName must match the owner uid".
            val shell = ctx.createPackageContext("com.android.shell", 0)
            shell.getSystemService(DisplayManager::class.java)
                .createVirtualDisplay("AionLink-miniapp", width, height, dpi, surface, flags)
                ?: return "-11|display refused"
        } catch (error: Exception) {
            return "-11|${error.javaClass.simpleName}: ${error.message}"
        }
        createStage239 = "display-created"
        miniDisplay = display; miniPkg = pkg; miniW = width; miniH = height; miniFlags230 = flags; miniDpi235 = dpi
        val displayId = display.display.displayId
        // 226: keyboard local to this trusted display from the start.
        miniDex237 = dex238 // 237 before keyboard/decors decision
        val kb226 = prepareKeyboard238(displayId, diagnostic = false)
        // Build 108: keep-alive only for car-connected mini-apps.
        // Disconnect closes the car display -> host -> releaseMiniAppDisplay,
        // which releases the wake lock; previews never acquire it.
        if (keepAlive) startKeepAwake(displayId)
        miniDex237 = dex238
        val dex233 = (if (dex238) enableDex233(displayId, true) else standard237(displayId)) + " " + forceDensity237(displayId, dpi)
        if (dex238) startCaptionWatchdog245(displayId) // 245 caption for launcher-launched apps
        if (pkg == SamsungDex233.DEX_HOME_PKG) {
            val home234 = launchDexHome234(ctx, displayId)
            return "$displayId|path=$home234+pure-dex234 displaySize235 dpi=$dpi $kb226 $dex233"
        }
        val path = launchMiniApp(ctx, pkg, displayId)
        // Build 146: second launch brings the activity to front /
        // gives the display input focus; first launch alone left
        // touch dead on the owner's phone (path=atm, no -12).
        if (path != null) { launchMiniApp(ctx, pkg, displayId); return "$displayId|path=$path+focus displaySize235 dpi=$dpi $kb226 $dex233" }
        releaseMiniAppDisplay()
        return "-12|all launch paths refused (see log)"
    }


    /**
     * Build 145: launch [pkg] on [displayId], returning the path
     * that worked or null. Diagnostics (build 144) showed the
     * plain shell-package context intermittently presenting
     * package=android for uid 2000, refused with -12, while the
     * same app succeeded moments later. So: try plain shell
     * context, retry once through ShellContext (explicit shell
     * package/op/attribution identity), then the activity-task
     * manager with callingPackage=com.android.shell.
     */
    /** 234: bring DeX home forward on the pure display ONCE.
     *  HOME intent on the display (Samsung launcher/DeX home
     *  resolves it); failure is NOT fatal -- system decorations/
     *  taskbar may still own the display, and releasing the
     *  display (233 behaviour on launch refusal) is what left
     *  multitask stuck/black. Never relaunch on reuse/watchdog:
     *  that yanked apps over Recents (owner: multitask stuck). */
    private fun launchDexHome234(ctx: Context, displayId: Int): String {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val options = ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle()
        return try {
            ctx.createPackageContext(SHELL_PACKAGE, 0).startActivity(intent, options)
            "dex-home234"
        } catch (e: Exception) {
            lastErr = "dex234 home ${e.javaClass.simpleName}: ${e.message}"
            "dex-home234-refused(${e.javaClass.simpleName})"
        }
    }

    private fun launchMiniApp(ctx: Context, pkg: String, displayId: Int): String? {
        val intent = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return null
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val ao244 = ActivityOptions.makeBasic().setLaunchDisplayId(displayId)
        // 244 caption: DeX mini-app tasks must launch freeform
        // (windowing mode 5) or One UI gives a fullscreen task with
        // no title/caption bar to move/minimize/maximize. Standard
        // launch unchanged; pure-DeX apps launched from the DeX
        // launcher/taskbar get desktop windowing from decors above.
        if (miniDex237) try {
            ao244.javaClass.getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                .invoke(ao244, 5 /* WINDOWING_MODE_FREEFORM */)
            // 245: inset launch bounds so the task is a window, not
            // maximized/fullscreen (caption decor needs a window).
            val w245 = miniW; val h245 = miniH
            if (w245 > 0 && h245 > 0) ao244.setLaunchBounds(
                android.graphics.Rect(w245 / 12, h245 / 12, w245 * 11 / 12, h245 * 11 / 12))
        } catch (_: Exception) { }
        val options = ao244.toBundle()
        try {
            ctx.createPackageContext(SHELL_PACKAGE, 0).startActivity(intent, options)
            return "shellctx"
        } catch (error: Exception) {
            lastErr = "mini launch shellctx ${error.javaClass.simpleName}: ${error.message}"
        }
        try {
            val base = ctx.createPackageContext(SHELL_PACKAGE, 0)
            ShellContext(base).startActivity(intent, options)
            return "shellctx-retry"
        } catch (error: Exception) {
            lastErr = "mini launch shellctx-retry ${error.javaClass.simpleName}: ${error.message}"
        }
        return try {
            val atmClass = Class.forName("android.app.ActivityTaskManager")
            val service = atmClass.getMethod("getService").invoke(null)
            val start = service.javaClass.methods.firstOrNull {
                it.name == "startActivity" && it.parameterTypes.any { t -> t == Intent::class.java }
            } ?: throw NoSuchMethodException("startActivity")
            // Build 85: fill slots BY TYPE (see git history).
            val args = arrayOfNulls<Any>(start.parameterTypes.size)
            var stringSeen = 0
            var intSeen = 0
            start.parameterTypes.forEachIndexed { i, type ->
                when {
                    type == Intent::class.java -> args[i] = intent
                    type == android.os.Bundle::class.java -> args[i] = options
                    type == String::class.java -> { if (stringSeen == 0) args[i] = SHELL_PACKAGE; stringSeen++ }
                    type == Int::class.javaPrimitiveType -> { args[i] = if (intSeen == 0) -1 else 0; intSeen++ }
                }
            }
            val result = start.invoke(service, *args) as? Int ?: -999
            if (result >= 0) "atm" else { lastErr = "mini launch atm result $result"; null }
        } catch (error: Exception) {
            val cause = (error as? java.lang.reflect.InvocationTargetException)?.cause ?: error
            lastErr = "mini launch atm ${cause.javaClass.simpleName}: ${cause.message}"
            null
        }
    }

    /**
     * Build 87: real input injection on the mini-app display (shell
     * may inject; accessibility gestures were slow and single-finger
     * in practice). MotionEvent.setDisplayId + InputManager
     * .injectInputEvent are hidden APIs, reached by reflection.
     */
    override fun injectTouch(displayId: Int, action: Int, ids: IntArray?, xs: FloatArray?, ys: FloatArray?, downTime: Long) {
        injectTouchResult(displayId, action, ids, xs, ys, downTime)
    }

    // 213: if a virtual-power request ever wakes the physical
    // panel, disable it for the session (shared with keepAwake).
    @Volatile private var virtualPowerWakesPanel = false

    // 232: cache hidden-API reflection; getMethod() per MOVE was
    // pure overhead on the swipe hot path.
    private val setDisplayId232 by lazy {
        MotionEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType) }
    private val getDisplayId232 by lazy {
        MotionEvent::class.java.getMethod("getDisplayId") }
    private val inject232 by lazy {
        android.hardware.input.InputManager::class.java.getMethod("injectInputEvent",
            android.view.InputEvent::class.java, Int::class.javaPrimitiveType) }

    // 245 DeX Home button: owner car DeX Home (taskbar nav circle)
    // does nothing while other taskbar taps work. Native mouse
    // click is not trusted for Home: intercept a tap in the nav
    // Home zone and bring the launcher task forward ourselves.
    @Volatile private var dexHomePending245 = false
    private fun dexHome245(displayId: Int): String {
        val ctx = context ?: return "dexHome245=no-context"
        // 1) Move existing launcher/home task on this display front.
        try {
            val atmClass = Class.forName("android.app.ActivityTaskManager")
            val atm = atmClass.getMethod("getService").invoke(null)
            val getTasks = (atm.javaClass.declaredMethods.asList() + atm.javaClass.methods.asList())
                .firstOrNull { it.name == "getTasks" && it.parameterTypes.size >= 3 }
                ?.also { it.isAccessible = true }
            if (getTasks != null) {
                val args = arrayOfNulls<Any>(getTasks.parameterTypes.size)
                var intSeen = 0
                getTasks.parameterTypes.forEachIndexed { i, type ->
                    when {
                        type == Int::class.javaPrimitiveType -> {
                            args[i] = when (intSeen) { 0 -> 20; 1 -> displayId; else -> 0 }; intSeen++ }
                        type == Boolean::class.javaPrimitiveType -> args[i] = false
                    }
                }
                val tasks = getTasks.invoke(atm, *args) as? List<*>
                for (task in tasks.orEmpty()) {
                    if (task == null) continue
                    fun field245(name: String): Any? = try {
                        task.javaClass.getField(name).get(task) } catch (_: Exception) { null }
                    if ((field245("displayId") as? Int) != displayId) continue
                    val who = listOf("topActivity", "baseActivity", "realActivity")
                        .joinToString(" ") { field245(it)?.toString() ?: "" }
                    if (!who.contains("launcher", true)) continue
                    val taskId = (field245("taskId") as? Int) ?: continue
                    val move3 = findMethod245(atm, "moveTaskToFront", 3)
                    val move1 = findMethod245(atm, "moveTaskToFront", 1)
                    try {
                        when {
                            move3 != null -> { move3.isAccessible = true
                                move3.invoke(atm, *arrayOf<Any?>(taskId, 0, null)) }
                            move1 != null -> { move1.isAccessible = true
                                move1.invoke(atm, taskId) }
                            else -> continue
                        }
                        return "dexHome245=moveTaskToFront task=$taskId who=${who.take(80)}"
                    } catch (e: Exception) {
                        val c = (e as? java.lang.reflect.InvocationTargetException)?.cause ?: e
                        return "dexHome245=move-FAILED-${c.javaClass.simpleName} task=$taskId"
                    }
                }
            }
        } catch (_: Exception) { }
        // 2) Explicit resolved HOME component on this display.
        try {
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolved = ctx.packageManager.resolveActivity(homeIntent, 0)
            val comp = resolved?.activityInfo?.let {
                android.content.ComponentName(it.packageName, it.name) }
            if (comp != null) {
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    .setComponent(comp)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP)
                val options = ActivityOptions.makeBasic()
                    .setLaunchDisplayId(displayId).toBundle()
                ctx.createPackageContext(SHELL_PACKAGE, 0).startActivity(intent, options)
                return "dexHome245=explicit-home $comp"
            }
        } catch (e: Exception) {
            return "dexHome245=explicit-FAILED-${e.javaClass.simpleName} " +
                launchDexHome234(ctx, displayId)
        }
        // 3) Generic HOME intent (234 path).
        return "dexHome245=generic " + launchDexHome234(ctx, displayId)
    }

    override fun injectTouchResult(displayId: Int, action: Int, ids: IntArray?, xs: FloatArray?, ys: FloatArray?, downTime: Long): String {
        val ctx = context ?: return "no-context"
        if (ids == null || xs == null || ys == null || ids.isEmpty()) return "bad-input"
        fun attempt(): Boolean {
            // 237: DeX taskbar Back/Recents/drawer are mouse UI --
            // finger-touch injection opened apps but nav buttons
            // ignored it (owner 236). Pure DeX injects as mouse
            // with primary button; Standard stays finger touch.
            val mouse237 = miniDex237
            val props = Array(ids!!.size) { i ->
                MotionEvent.PointerProperties().apply {
                    id = ids!![i]
                    toolType = if (mouse237) MotionEvent.TOOL_TYPE_MOUSE
                        else MotionEvent.TOOL_TYPE_FINGER
                }
            }
            val coords = Array(ids!!.size) { i ->
                MotionEvent.PointerCoords().apply { x = xs!![i]; y = ys!![i]; pressure = 1f; size = 1f }
            }
            val masked237 = action and MotionEvent.ACTION_MASK
            val event = MotionEvent.obtain(
                downTime, SystemClock.uptimeMillis(), action, ids!!.size,
                props, coords, 0,
                if (mouse237 && masked237 != MotionEvent.ACTION_UP &&
                    masked237 != MotionEvent.ACTION_CANCEL)
                    MotionEvent.BUTTON_PRIMARY else 0,
                1f, 1f, 0, 0,
                if (mouse237) InputDevice.SOURCE_MOUSE
                else InputDevice.SOURCE_TOUCHSCREEN, 0)
            try {
                setDisplayId232.invoke(event, displayId)
                // 224: never silently inject into display 0 (panel).
                val got = try { getDisplayId232.invoke(event) as? Int } catch (_: Exception) { null }
                if (got != null && got != displayId) { event.recycle(); return false }
            } catch (_: Exception) { event.recycle(); return false }
            val inputManager = ctx.getSystemService(android.hardware.input.InputManager::class.java)
            // 232: MOVE injects ASYNC (0): WAIT_FOR_RESULT (1) blocked
            // the single touch queue until the dispatcher finished each
            // MOVE, so coalescing dropped most swipe samples and the
            // page followed late / flung weakly (owner video). DOWN/UP
            // keep WAIT so refusal/recovery (213/224) still works.
            val mode232 = if ((action and MotionEvent.ACTION_MASK) ==
                MotionEvent.ACTION_MOVE) 0 else 1
            // 243: real mouse sequence for DeX window drag/snap.
            // 237 sent only DOWN/MOVE/UP as SOURCE_MOUSE; desktop
            // windowing drag (titlebar move, edge snap/split)
            // keys on BUTTON_PRESS..BUTTON_RELEASE, so windows
            // opened/tapped but would not drag side-by-side.
            fun mouseBtn243(btnAction: Int, btnState: Int) {
                if (!mouse237) return
                val be = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(),
                    btnAction, ids!!.size, props, coords, 0, btnState,
                    1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
                try {
                    setDisplayId232.invoke(be, displayId)
                    inject232.invoke(inputManager, be, 1)
                } catch (_: Exception) { }
                be.recycle()
            }
            // 245: real mouse order is DOWN -> BUTTON_PRESS ->
            // MOVE -> BUTTON_RELEASE -> UP. 243 sent PRESS before
            // DOWN and RELEASE after UP; nav/Home/drag handlers
            // that key on button state can ignore that sequence.
            if (masked237 == MotionEvent.ACTION_UP ||
                masked237 == MotionEvent.ACTION_CANCEL)
                mouseBtn243(MotionEvent.ACTION_BUTTON_RELEASE, 0)
            val ok = inject232.invoke(inputManager, event, mode232)
            event.recycle()
            if (masked237 == MotionEvent.ACTION_DOWN)
                mouseBtn243(MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.BUTTON_PRIMARY)
            return ok == true
        }
        return try {
            val masked = action and MotionEvent.ACTION_MASK
            // 245 DeX Home zone tap intercept (see dexHome245).
            if (miniDex237 && ids.size == 1) {
                val inHome245 = dexHomeZone245(xs[0], ys[0], miniW, miniH, miniDpi235)
                when (masked) {
                    MotionEvent.ACTION_DOWN -> if (inHome245) {
                        dexHomePending245 = true
                        return "inject=true display=$displayId dexHome245=pending " +
                            "x=${xs[0].toInt()} y=${ys[0].toInt()} ${miniW}x$miniH dpi=$miniDpi235"
                    }
                    MotionEvent.ACTION_MOVE -> if (dexHomePending245) {
                        if (!inHome245) dexHomePending245 = false
                        return "inject=true display=$displayId dexHome245=move-suppressed"
                    }
                    MotionEvent.ACTION_UP -> if (dexHomePending245) {
                        dexHomePending245 = false
                        return "inject=true display=$displayId " +
                            if (inHome245) dexHome245(displayId)
                            else "dexHome245=cancelled-outside-zone"
                    }
                    MotionEvent.ACTION_CANCEL -> if (dexHomePending245) {
                        dexHomePending245 = false
                        return "inject=true display=$displayId dexHome245=cancelled"
                    }
                }
            }
            val interactiveBefore = isPanelInteractive()
            val virtualBefore = miniDisplay?.display?.state ?: -1
            var note = " firstVirtualState=$virtualBefore"
            var attempts = 0
            // 224 preflight: panel off + (virtual not ON, or focus may
            // have been lost since last recovery >20s ago) -> wake the
            // mini group + refocus BEFORE the DOWN, because inject can
            // return true yet be dropped by a non-interactive group.
            if (masked == MotionEvent.ACTION_DOWN && screenOffPreflight224(
                    interactiveBefore, virtualBefore,
                    SystemClock.elapsedRealtime() - lastScreenOffRecoveryAt)) {
                note += " preflight224=" + wakeMiniGroup(displayId)
                lastScreenOffRecoveryAt = SystemClock.elapsedRealtime()
            }
            var ok = attempt(); attempts++
            val firstOk = ok
            if (!ok && masked == MotionEvent.ACTION_DOWN) {
                // 224 recovery order: power/userActivity first, poll,
                // launch twice (create path does), retry up to 3x.
                note += " recovery224=" + wakeMiniGroup(displayId)
                repeat(3) {
                    if (!ok) { Thread.sleep(150); ok = attempt(); attempts++ }
                }
                note += " retry213=true"
            }
            note += " firstOk=$firstOk attempts=$attempts"
            val vState = try { miniDisplay?.display?.state ?: -1 } catch (_: Exception) { -1 }
            val interactive = try {
                ctx.getSystemService(PowerManager::class.java)?.isInteractive ?: true
            } catch (_: Exception) { true }
            "inject=$ok display=$displayId virtualState=$vState physicalInteractive=$interactive dex237=$miniDex237 keyguard241=${keyguardState241()}$note"
        } catch (e: Exception) {
            val cause = (e as? java.lang.reflect.InvocationTargetException)?.cause ?: e
            "inject-error ${cause.javaClass.simpleName}: ${cause.message}"
        }
    }

    /**
     * Build 171: mini-app screen-off root fix. Build 162 injected
     * KEYCODE_WAKEUP and called wakeUpWithDisplayId/userActivity
     * every second while the phone was off; on Samsung those wake
     * the PHYSICAL panel even when targeted at the virtual display
     * (owner 170: screen keeps waking to use mini-app). The virtual
     * display has OWN_DISPLAY_GROUP+ALWAYS_UNLOCKED+OWN_FOCUS, so
     * it renders independently; only CPU needs holding. So: partial
     * wake lock only, NO wake key/power poke. If the virtual
     * display itself reports not-ON while phone is off, request
     * power for that display id only via IDisplayManager
     * .requestDisplayPower (API 35+), and if the physical panel
     * turns interactive right after, disable that request for the
     * session and log it — never fight the owner's screen.
     */
    private fun keepAwakeActionSvc(interactive: Boolean, virtualState: Int, powerRequestDisabled: Boolean): String = when {
        interactive -> "observe-on"
        virtualState == android.view.Display.STATE_ON -> "observe-off-virtual-on"
        // 233: even latched, wakeMiniGroup refocuses (power gated inside)
        else -> "request-virtual-power-only"
    }

    private fun isPanelInteractive(): Boolean = try {
        context?.getSystemService(PowerManager::class.java)?.isInteractive ?: true
    } catch (_: Exception) { true }

    // 224: wake ONLY the mini display group, panel stays off.
    // Exact signatures only: the old fill-by-type passed boolean
    // false (= power OFF on the (int,boolean) overload) and
    // STATE_ON (out of contract on the (int,int) overload, which
    // accepts STATE_OFF / STATE_UNKNOWN reset only).
    private fun requestVirtualDisplayPower(displayId: Int): String {
        if (displayId <= 0) return "bad-display"
        return try {
            val sm = Class.forName("android.os.ServiceManager")
            val binder = sm.getMethod("getService", String::class.java).invoke(null, "display")
                ?: return "no-display-service"
            val stub = Class.forName("android.hardware.display.IDisplayManager\$Stub")
            val dm = stub.getMethod("asInterface", android.os.IBinder::class.java).invoke(null, binder)
            val boolOverload = dm.javaClass.declaredMethods.firstOrNull {
                it.name == "requestDisplayPower" && it.parameterTypes.size == 2 &&
                    it.parameterTypes[1] == Boolean::class.javaPrimitiveType }
            if (boolOverload != null) { boolOverload.isAccessible = true
                return "requestDisplayPower(int,boolean=true)=${boolOverload.invoke(dm, displayId, true)}" }
            val intOverload = dm.javaClass.declaredMethods.firstOrNull {
                it.name == "requestDisplayPower" && it.parameterTypes.size == 2 &&
                    it.parameterTypes[1] == Int::class.javaPrimitiveType }
                ?: return "no-requestDisplayPower"
            intOverload.isAccessible = true
            "requestDisplayPower(int,STATE_UNKNOWN)=${intOverload.invoke(dm, displayId, android.view.Display.STATE_UNKNOWN)}"
        } catch (e: Exception) {
            val c = (e as? java.lang.reflect.InvocationTargetException)?.cause ?: e
            "requestDisplayPower-error ${c.javaClass.simpleName}: ${c.message}"
        }
    }

    // 224: display-scoped user activity (shell DEVICE_POWER).
    // No KEYCODE_WAKEUP / wakeUpWithDisplayId (171: panel wakes).
    private fun userActivityMini(displayId: Int): String {
        if (displayId <= 0) return "bad-display"
        return try {
            val sm = Class.forName("android.os.ServiceManager")
            val binder = sm.getMethod("getService", String::class.java).invoke(null, "power")
                ?: return "no-power-service"
            val stub = Class.forName("android.os.IPowerManager\$Stub")
            val pm = stub.getMethod("asInterface", android.os.IBinder::class.java).invoke(null, binder)
            val m = pm.javaClass.methods.firstOrNull {
                it.name == "userActivity" && it.parameterTypes.size == 4 &&
                    it.parameterTypes[0] == Int::class.javaPrimitiveType }
                ?: return "no-userActivity(displayId)"
            m.invoke(pm, displayId, SystemClock.uptimeMillis(), 2 /* USER_ACTIVITY_EVENT_TOUCH */, 0)
            "userActivity(displayId)=ok"
        } catch (e: Exception) {
            val c = (e as? java.lang.reflect.InvocationTargetException)?.cause ?: e
            "userActivity-error ${c.javaClass.simpleName}: ${c.message}"
        }
    }



    // 241: keyguard proof for __30 taskbar-hidden-until-unlock.
    private fun keyguardState241(): String = try {
        val km = context?.getSystemService(KeyguardManager::class.java)
        "locked=${km?.isKeyguardLocked} deviceLocked=${km?.isDeviceLocked}"
    } catch (e: Exception) { "keyguard-error-${e.javaClass.simpleName}" }

    // 241 (__30): DeX footer/taskbar+menus hidden after panel
    // wake until unlock. Decors were only asserted at create;
    // One UI/keyguard can tear taskbar down at screen off/on.
    // Re-assert decors+windowing (not a relaunch: Recents/app
    // must not be yanked) on screen off/on/user-present and
    // throttled while panel off. Log keyguard + readbacks.

    // 245 (owner Preview screenshot, Build 244): DeX taskbar
    // visible (flag 512; __2 decors243=no-api, IWM route still dead) but YouTube window has NO
    // caption/title bar and cannot be moved. That app was launched
    // from the DeX launcher/taskbar, so 244's launchMiniApp
    // freeform ActivityOptions never applied to it. AOSP caption
    // decor (CaptionWindowDecorViewModel.shouldShowWindowDecor)
    // requires task windowingMode=FREEFORM (5) or display
    // windowing FREEFORM + standard activity; Samsung evidently
    // gives launcher tasks fullscreen/pop-up mode on this virtual
    // display. Fix: caption watchdog while a DeX display lives
    // (Preview keepAlive=false has no keep loop, so own thread):
    // enumerate tasks on the display via IActivityTaskManager,
    // force non-home tasks to freeform, log mode/bounds per task.
    // Only mode!=5 tasks are touched -- a user-maximized freeform
    // window (mode 5, full bounds) is left alone.
    @Volatile private var captionGen245 = 0
    private fun startCaptionWatchdog245(displayId: Int) {
        val gen = ++captionGen245
        Thread({
            var delay245 = 1200L
            while (gen == captionGen245 && miniDex237 &&
                miniDisplay?.display?.displayId == displayId) {
                Thread.sleep(delay245); delay245 = 4000L
                if (gen != captionGen245 || !miniDex237 ||
                    miniDisplay?.display?.displayId != displayId) break
                try {
                    val line245 = captionForceFreeform245(displayId)
                    // 247: only note when it acted/failed -- noting
                    // every 4s poll evicted keep/screen-off proof.
                    if (line245.contains("forced5") || line245.contains("FAILED") ||
                        line245.contains("no-getTasks")) noteKeep247(line245)
                } catch (t: Throwable) {
                    lastErr = "KEEP caption245 FAILED ${t.javaClass.simpleName}: ${t.message}"
                }
            }
        }, "AionLink-caption245").apply { isDaemon = true; start() }
    }
    private fun captionForceFreeform245(displayId: Int): String {
        val atmClass = Class.forName("android.app.ActivityTaskManager")
        val atm = atmClass.getMethod("getService").invoke(null)
        val getTasks = (atm.javaClass.declaredMethods.asList() + atm.javaClass.methods.asList()).firstOrNull {
            it.name == "getTasks" && it.parameterTypes.size >= 3 }?.also { it.isAccessible = true } ?: return "caption245 no-getTasks"
        val args = arrayOfNulls<Any>(getTasks.parameterTypes.size)
        var intSeen245 = 0
        getTasks.parameterTypes.forEachIndexed { i, type ->
            when {
                type == Int::class.javaPrimitiveType -> {
                    args[i] = when (intSeen245) { 0 -> 20; 1 -> displayId; else -> 0 }; intSeen245++ }
                type == Boolean::class.javaPrimitiveType -> args[i] = false
            }
        }
        val tasks = getTasks.invoke(atm, *args) as? List<*> ?: return "caption245 tasks=null"
        val setMode = findMethod245(atm, "setTaskWindowingMode", 3)?.also { it.isAccessible = true }
        val sb = StringBuilder("caption245 display=$displayId")
        var seen245 = 0
        for (task in tasks) {
            if (task == null) continue
            fun field245(name: String): Any? = try {
                task.javaClass.getField(name).get(task) } catch (_: Exception) { null }
            val taskDisplay = (field245("displayId") as? Int) ?: continue
            if (taskDisplay != displayId) continue
            val taskId = (field245("taskId") as? Int) ?: continue
            val top = field245("topActivity")?.toString() ?: "?"
            val pkg245 = top.substringBefore("/")
            if (pkg245.contains("launcher", true) || pkg245 == "com.android.systemui") continue
            val config = field245("configuration")
            val wc = try { config?.javaClass?.getField("windowConfiguration")?.get(config) }
                catch (_: Exception) { null }
            val mode = try { wc?.javaClass?.getMethod("getWindowingMode")?.invoke(wc) as? Int }
                catch (_: Exception) { null }
            val bounds = try { wc?.javaClass?.getMethod("getBounds")?.invoke(wc)?.toString() }
                catch (_: Exception) { null }
            seen245++
            sb.append(" task=$taskId pkg=$pkg245 mode=$mode bounds=$bounds")
            if (mode != 5 && setMode != null) {
                val ok245 = try { setMode.invoke(atm, taskId, 5, false); "forced5" }
                    catch (e: Exception) {
                        val c = (e as? java.lang.reflect.InvocationTargetException)?.cause ?: e
                        "force-FAILED-${c.javaClass.simpleName}" }
                sb.append(" $ok245")
            }
        }
        return if (seen245 == 0) "" else sb.toString()
    }

    private fun reassertDexDecors241(reason: String, force: Boolean = false): String {
        if (!miniDex237) return "dexDecors241=standard-skip"
        val id = miniDisplay?.display?.displayId ?: return "dexDecors241=no-display"
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastDexDecorReassert241 < 10_000)
            return "dexDecors241=throttled reason=$reason"
        lastDexDecorReassert241 = now
        val wm = execShell("wm set-display-windowing-mode -d $id 5")
        // 244: log display flags/group -- ALWAYS_UNLOCKED (4096)
        // is only valid outside default display group; if One UI
        // puts DeX in device group (32768) keyguard may gate the
        // taskbar despite shouldShow=true. Proof for next lever.
        val disp244 = miniDisplay?.display
        val grp244 = try { disp244?.javaClass?.getMethod("getDisplayGroupId")?.invoke(disp244) }
            catch (_: Exception) { "?" }
        return "dexDecors241 reason=$reason windowing5=" +
            (if (wm.contains("exit=0")) "ok" else wm.take(60)) +
            " " + setSystemDecors233(id) + " keyguard241=${keyguardState241()}" +
            " flags244=${disp244?.flags} group244=$grp244"
    }

    // 233: wake/refocus ONLY the mini group, never the panel.
    // Removed group wake-up call + bright display lock:
    // on Samsung both kept/woke the physical panel (owner 232:
    // screen always on for the image), then the panel-woke latch
    // disabled ALL recovery and screen-off touch died. Now:
    // display-scoped userActivity (panel-off only, caller-gated),
    // requestDisplayPower only if virtual not ON and not latched,
    // refocus launch x2 ALWAYS (latch gates power request only,
    // never refocus). No wake key, no bright lock.
    private fun wakeMiniGroup(displayId: Int, forcePoke247: Boolean = false,
        retryPoke247: Boolean = false): String {
        val panelWasOff = !isPanelInteractive()
        val stateBefore = miniDisplay?.display?.state ?: -1
        // 243 (__32): 241 dim lock woke/kept panel on (latch
        // disabled-session(panel-woke), physicalInteractive=true
        // locked) and routine userActivity resets panel timer.
        // No dim lock; userActivity only to recover a dozed
        // (state!=ON) group and only while unlatched.
        // 246: userActivity recovery is gated by its OWN latch,
        // not the requestDisplayPower latch -- before, one panel
        // wake disabled both and a dozed group never recovered
        // (image stayed gone until unlock/touch).
        var note = "displayWakeLock243=none " + when {
            // 247: SCREEN_OFF instant forced poke resets the group
            // timer at lock (243 decors-only let it doze at once;
            // owner __4: image off with screen, wake-locked no help,
            // unlock helps). Poke latch still gates it.
            forcePoke247 && userActivityWakesPanel246 && !retryPoke247 ->
                "userActivity247=skipped-poke-latched"
            forcePoke247 -> { lastPoke246At = SystemClock.elapsedRealtime()
                "userActivity247=screen-off-force " + userActivityMini(displayId) }
            stateBefore == android.view.Display.STATE_ON -> "userActivity246=skipped-virtual-on"
            userActivityWakesPanel246 && !retryPoke247 -> "userActivity246=skipped-poke-latched"
            else -> { lastPoke246At = SystemClock.elapsedRealtime()
                "userActivity246=" + userActivityMini(displayId) +
                if (retryPoke247) " retry247=latch-expired" else "" }
        }
        var powerRan247 = false
        if (stateBefore != android.view.Display.STATE_ON && !virtualPowerWakesPanel) {
            powerRan247 = true
            note += " " + requestVirtualDisplayPower(displayId)
            var waited = 0
            while (waited < 1500 && (miniDisplay?.display?.state ?: -1) != android.view.Display.STATE_ON) {
                Thread.sleep(100); waited += 100
            }
            note += " pollMs=$waited"
        }
        note += " virtualState=${miniDisplay?.display?.state ?: -1} " + reassertDexDecors241("wakeMiniGroup", force = true)
        val pkg = miniPkg
        if (pkg == SamsungDex233.DEX_HOME_PKG) {
            // 234 pure DeX: sentinel is not a real package --
            // launchMiniApp(refocus) always refused, and launching
            // DeX HOME on every screen-off DOWN would yank the
            // user out of their app/Recents. OWN_FOCUS flag gives
            // this display its own input focus; userActivity +
            // virtual power above are the screen-off recovery,
            // same preflight/inject path as Standard.
            note += " refocus=dex234-skip-relaunch(own-focus)"
            Thread.sleep(150)
        } else if (pkg != null && displayId == miniDisplay?.display?.displayId && context != null) {
            val path = launchMiniApp(context!!, pkg, displayId)
            if (path != null) launchMiniApp(context!!, pkg, displayId)
            note += " refocus=$path"
            Thread.sleep(150) // 233 let activity resume before DOWN inject
        }
        if (panelWasOff && isPanelInteractive() && powerRan247) {
            // 247: only latch power if the power request ran --
            // before, owner waking the panel during decors/refocus
            // false-latched recovery for the whole session.
            virtualPowerWakesPanel = true
            // 241: never fight the owner's panel -- if our hold
            // woke it, drop the hold and disable it this session.
            note += " panelWoke243=power+userActivity-disabled-session(refocusStillOn)"
        }
        return note
    }

    // 230: react the instant the panel turns off instead of
    // waiting for the keep loop poll: wake mini group + poke.
    private fun registerScreenOffReceiver230() {
        if (screenOffReceiver230 != null) return
        val ctx = context ?: return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                val action241 = intent?.action ?: return
                if (action241 != Intent.ACTION_SCREEN_OFF &&
                    action241 != Intent.ACTION_SCREEN_ON &&
                    action241 != Intent.ACTION_USER_PRESENT) return
                Thread({
                    val id = keepDisplayId
                    if (id > 0 && miniDisplay != null) {
                        lastMiniUserActivityAt = SystemClock.elapsedRealtime()
                        // 241: OFF = hold mini group + decors before
                        // doze; ON (still locked) / USER_PRESENT
                        // (unlocked) = release hold + re-assert
                        // DeX taskbar decors, which __30 showed
                        // hidden until unlock. No relaunch.
                        keepLog = when (action241) {
                            Intent.ACTION_SCREEN_OFF ->
                                // 247: forced display-scoped poke at
                                // lock instant + decors (no dim lock,
                                // no wake key; poke latch gates it).
                                "screenOff247 " + wakeMiniGroup(id, forcePoke247 = true)
                            Intent.ACTION_SCREEN_ON ->
                                "screenOn243 " +
                                    reassertDexDecors241("screen-on", force = true)
                            else ->
                                "userPresent243 " +
                                    reassertDexDecors241("user-present", force = true)
                        }
                        noteKeep247(keepLog)
                        // 244: immediate re-assert can race keyguard/
                        // SystemUI teardown at lock/wake; repeat at
                        // +0.8s/+2.5s (decors only, no relaunch, no
                        // panel wake) so taskbar returns locked too,
                        // not only after USER_PRESENT unlock.
                        for (delay244 in listOf(800L, 2500L)) {
                            Thread.sleep(delay244)
                            if (miniDisplay == null || keepDisplayId != id) break
                            noteKeep247("decors244-delayed${delay244}ms " +
                                reassertDexDecors241("delayed-$action241", force = true))
                        }
                    }
                }, "AionLink-screenoff230").apply { isDaemon = true; start() }
            }
        }
        try {
            ctx.registerReceiver(receiver, IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            })
            screenOffReceiver230 = receiver
        } catch (e: Exception) { lastErr = "KEEP screenOff230 register ${e.javaClass.simpleName}: ${e.message}" }
    }

    /** 231 Maps-AI watchdog: asking Gemini/Assistant for a route
     *  can leave the mini display with no resumed activity (Maps
     *  task moved/finished behind the assistant) -> black mini
     *  rect on Home and GNav. Every 5s check this display's
     *  topResumedActivity; relaunch+refocus miniPkg only when
     *  the display has NONE (never interrupt an assistant/other
     *  top activity -- that case is logged for diagnostics). */
    @Volatile private var lastWatchdog231At = 0L
    @Volatile private var lastRelaunch231At = 0L
    private fun miniWatchdog231(displayId: Int) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastWatchdog231At < 5_000) return
        lastWatchdog231At = now
        val pkg = miniPkg ?: return
        if (pkg == SamsungDex233.DEX_HOME_PKG) return // 234 DeX owns its tasks/Recents
        val ctx = context ?: return
        val dump = execShell("dumpsys activity activities | grep -A3 'Display #$displayId'")
        val top = Regex("topResumedActivity=ActivityRecord\\{[^}]* ([a-zA-Z0-9_.]+)/")
            .find(dump)?.groupValues?.getOrNull(1)
        when {
            top == pkg -> Unit // healthy
            top != null -> { keepLog = "watchdog231 display=$displayId top=$top want=$pkg (left alone)"; lastErr = "KEEP $keepLog" }
            now - lastRelaunch231At > 10_000 -> {
                lastRelaunch231At = now
                val path = launchMiniApp(ctx, pkg, displayId)
                if (path != null) launchMiniApp(ctx, pkg, displayId)
                keepLog = "watchdog231 display=$displayId top=none want=$pkg relaunch=$path"
                lastErr = "KEEP $keepLog"
            }
        }
    }

    private fun startKeepAwake(displayId: Int) {
        keepDisplayId = displayId // 224 loop follows current display
        try {
            // 209: re-acquire if 4h timeout expired while display
            // lives (reuse path never re-acquired before).
            if (miniWakeLock == null || miniWakeLock?.isHeld != true) {
                miniWakeLock = context?.getSystemService(PowerManager::class.java)
                    ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AionLink:miniapp")
                    ?.also { it.setReferenceCounted(false); it.acquire(4 * 60 * 60 * 1000L) }
            }
        } catch (e: Exception) { lastErr = "KEEP ${e.javaClass.simpleName}: ${e.message}" }
        keepLog = "keep233 cpuLockOnly display=$displayId" // 233 no bright lock
        registerScreenOffReceiver230() // 230 instant reaction at lock
        if (keepAwake) return
        keepAwake = true
        val gen = ++keepGen
        Thread({
            var lastAction = ""
            // 224 shared latch: virtualPowerWakesPanel
            var requestedAt = 0L
            while (keepAwake && gen == keepGen && miniDisplay != null) {
                if (miniWakeLock?.isHeld != true) try {
                    miniWakeLock = context?.getSystemService(PowerManager::class.java)
                        ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AionLink:miniapp")
                        ?.also { it.setReferenceCounted(false); it.acquire(4 * 60 * 60 * 1000L) }
                } catch (_: Exception) {} // 209 expiry re-acquire in loop
                val interactive = try {
                    context?.getSystemService(PowerManager::class.java)?.isInteractive ?: true
                } catch (_: Exception) { true }
                val state = try { miniDisplay?.display?.state ?: -1 } catch (_: Exception) { -1 }
                // If physical panel came on within 3s of our virtual
                // power request, that request wakes Samsung's panel:
                // disable it for this session, log, never retry.
                if (interactive && requestedAt != 0L &&
                    SystemClock.elapsedRealtime() - requestedAt < 1000 && !virtualPowerWakesPanel) {
                    virtualPowerWakesPanel = true
                    keepLog = "screen=on-after-virtual-request display=$displayId virtualState=$state powerRequest=disabled-session"
                    lastErr = "KEEP $keepLog"
                }
                // 246: panel-wake detection for the restored poke.
                if (!interactive) {
                    if (screenOffSince246 == 0L) screenOffSince246 = SystemClock.elapsedRealtime()
                } else {
                    if (screenOffSince246 != 0L && lastPoke246At != 0L &&
                        SystemClock.elapsedRealtime() - lastPoke246At < 1500 &&
                        !userActivityWakesPanel246) {
                        userActivityWakesPanel246 = true
                        pokeLatched247At = SystemClock.elapsedRealtime()
                        noteKeep247("keep246 poke-woke-panel display=$keepDisplayId virtualState=$state poke=disabled-session-retry60s")
                    }
                    screenOffSince246 = 0L
                }
                // 233: poke ONLY while panel off. 230 poked every
                // 10s always + bright lock: Samsung kept the panel
                // on (owner 232). Panel-on car touch / phone use
                // resets timers; SCREEN_OFF receiver pokes at lock,
                // then this loop sustains the mini group panel-off.
                // 234: public DeX display has no private
                // NEVER_BLANK, so poke its group every 5s panel-off
                // (Standard private: 10s) to keep image+touch alive
                // at first lock and after, panel stays off.
                val pokeMs234 = if (miniPkg == SamsungDex233.DEX_HOME_PKG) 5_000 else 10_000
                if (screenOffPoke246(interactive, state,
                        SystemClock.elapsedRealtime() - lastMiniUserActivityAt,
                        miniDex237, userActivityWakesPanel246)) {
                    lastMiniUserActivityAt = SystemClock.elapsedRealtime()
                    lastPoke246At = lastMiniUserActivityAt
                    // 246: display-scoped userActivity panel-off only
                    // (5s DeX / 10s Standard), no dim/bright lock.
                    // 243 removed it with the dim lock; the group
                    // then dozed after a while and the car image
                    // went. Panel-wake latch above stops pokes if
                    // Samsung wakes the panel for them.
                    noteKeep247("keep246 screen=off virtualState=$state dex=$miniDex237 " +
                        "userActivity246=" + userActivityMini(keepDisplayId) + " " +
                        reassertDexDecors241("keep-loop-panel-off", force = true))
                }
                // 246: periodic proof while panel off (diagnostics
                // __3 had no keep lines at all -- lastError was
                // overwritten by audio start). Every 15s name the
                // stage: virtualState/doze, latches, off duration.
                if (!interactive &&
                    SystemClock.elapsedRealtime() - lastKeepLog246At > 15_000) {
                    lastKeepLog246At = SystemClock.elapsedRealtime()
                    noteKeep247("keep246 panel=off display=$keepDisplayId virtualState=$state dex=$miniDex237" +
                        " offForSec=${(SystemClock.elapsedRealtime() - screenOffSince246) / 1000}" +
                        " pokeLatched=$userActivityWakesPanel246 powerLatched=$virtualPowerWakesPanel" +
                        " keyguard241=${keyguardState241()}")
                }
                miniWatchdog231(keepDisplayId) // 231 Maps-AI black rect
                val action = keepAwakeActionSvc(interactive, state, virtualPowerWakesPanel)
                // 247: poke latch expires after 60s panel-off --
                // a false latch (owner woke panel within 1.5s of a
                // poke) must not kill recovery for the session;
                // retry is userActivity-only, power stays latched.
                val retry247 = screenOffRecover247(interactive, state,
                    SystemClock.elapsedRealtime() - lastScreenOffRecoveryAt,
                    userActivityWakesPanel246,
                    SystemClock.elapsedRealtime() - pokeLatched247At)
                if (action == "request-virtual-power-only" && retry247) {
                    // 233 wakeMiniGroup refocuses even if power latched
                    lastScreenOffRecoveryAt = SystemClock.elapsedRealtime() // 224 throttle refocus
                    requestedAt = SystemClock.elapsedRealtime() // 230 stamp BEFORE wake
                    val result = wakeMiniGroup(keepDisplayId, retryPoke247 = userActivityWakesPanel246)
                    Thread.sleep(300)
                    val afterInteractive = try {
                        context?.getSystemService(PowerManager::class.java)?.isInteractive ?: true
                    } catch (_: Exception) { true }
                    val afterState = try { miniDisplay?.display?.state ?: -1 } catch (_: Exception) { -1 }
                    // 247: power latch only if power request ran
                    if (afterInteractive && result.contains("requestDisplayPower(")) virtualPowerWakesPanel = true
                    if (afterState == android.view.Display.STATE_ON && !afterInteractive &&
                        userActivityWakesPanel246) {
                        userActivityWakesPanel246 = false; pokeLatched247At = 0L
                    }
                    noteKeep247("screen=off display=$displayId virtualState=$state->$afterState action=$action $result physicalInteractiveAfter=$afterInteractive powerRequestDisabled=$virtualPowerWakesPanel pokeLatched=$userActivityWakesPanel246")
                } else if (action != lastAction) {
                    noteKeep247("screen=${if (interactive) "on" else "off"} display=$displayId virtualState=$state action=$action noWakeKey=true keyguard241=${keyguardState241()}")
                }
                lastAction = action
                Thread.sleep(if (interactive) 1000 else 500) // 230 faster lock detection
            }
        }, "AionLink-keepawake").apply { isDaemon = true; start() }
    }

    override fun releaseMiniAppDisplay() {
        // 238: same lock as create (reentrant for create-internal
        // calls); a release while create is blocked now queues
        // behind bounded exec instead of corrupting display state.
        synchronized(miniLock238) { releaseMiniAppDisplay238() }
    }
    private fun releaseMiniAppDisplay238() {
        keepAwake = false; keepGen++; captionGen245++ // 245 stop caption watchdog
        screenOffReceiver230?.let { try { context?.unregisterReceiver(it) } catch (_: Exception) {} }
        screenOffReceiver230 = null // 230
        miniWakeLock?.let { if (it.isHeld) it.release() }; miniWakeLock = null
        restoreDex233() // 233 settings back to stock
        virtualPowerWakesPanel = false // 224 latch is per display session
        userActivityWakesPanel246 = false; pokeLatched247At = 0L; screenOffSince246 = 0L; lastPoke246At = 0L // 246/247
        lastScreenOffRecoveryAt = 0L; keepDisplayId = -1
        try { miniDisplay?.release() } catch (_: Exception) { }
        miniDisplay = null; miniPkg = null; miniW = -1; miniH = -1; miniDpi235 = -1
    }

    @Synchronized
    override fun stop() {
        running = false
        record?.let { try { it.stop() } catch (_: Exception) { }; it.release() }
        record = null
        policy?.let { built ->
            try {
                val audioManager = context?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                if (audioManager != null) {
                    AudioManager::class.java.getMethod("unregisterAudioPolicy", built.javaClass)
                        .invoke(audioManager, built)
                }
            } catch (_: Exception) { }
        }
        policy = null
        writer = null
    }

    /** Shizuku calls this (transaction 16777115) when the service must die. */
    fun destroy() {
        releaseMiniAppDisplay()
        stop()
        System.exit(0)
    }

    private fun hiddenClass(suffix: String): Class<*>? =
        try { Class.forName("android.media.audiopolicy.$suffix") }
        catch (_: ClassNotFoundException) {
            try { Class.forName("android.media.$suffix") } catch (_: ClassNotFoundException) { null }
        }

    private companion object {
        const val SHELL_PACKAGE = "com.android.shell"
        // MediaRecorder.AudioSource.REMOTE_SUBMIX (literal: the constant
        // is not present in every SDK stub this compiles against).
        const val REMOTE_SUBMIX = 8
        // AudioMixingRule constants (hidden API, verified in AOSP source).
        const val RULE_MATCH_ATTRIBUTE_USAGE = 0x1
        const val RULE_MATCH_UID = 0x1 shl 2
        // AudioMix.ROUTE_FLAG_LOOP_BACK: loop back instead of rendering.
        const val ROUTE_FLAG_LOOP_BACK = 0x1 shl 1
    }
}

internal fun keepAwakeAction171(interactive: Boolean, virtualState: Int, powerRequestDisabled: Boolean): String = when {
    interactive -> "observe-on"
    virtualState == 2 -> "observe-off-virtual-on"
    powerRequestDisabled -> "observe-off-virtual-off-no-poke"
    else -> "request-virtual-power-only"
}

// 224 pure decision: preflight wake/refocus before a screen-off DOWN
// when the virtual display is not ON, or focus may have been lost
// since the last recovery. Panel on = never preflight.
// 246 pure decision: routine display-scoped userActivity poke
// ONLY while panel off and virtual display ON (pre-doze timer
// reset; dozed recovery is wakeMiniGroup), 5s DeX / 10s
// Standard, never once the poke-woke-panel latch is set.
internal fun screenOffPoke246(interactive: Boolean, virtualState: Int,
    msSincePoke: Long, dex: Boolean, pokeLatched: Boolean): Boolean =
    !interactive && virtualState == 2 && !pokeLatched &&
        msSincePoke > if (dex) 5_000 else 10_000

// 247 pure decision: dozed-group recovery attempt panel-off.
// Unlatched: every 2s. Poke-latched: one userActivity-only retry
// per 60s (false-latch recovery; power request stays latched).
internal fun screenOffRecover247(interactive: Boolean, virtualState: Int,
    msSinceAttempt: Long, pokeLatched: Boolean, msSinceLatch: Long): Boolean =
    !interactive && virtualState != 2 &&
        msSinceAttempt > 2_000 &&
        (!pokeLatched || msSinceLatch > 60_000)

internal fun screenOffPreflight224(interactive: Boolean, virtualState: Int, msSinceRecovery: Long): Boolean =
    !interactive && (virtualState != 2 /* STATE_ON */ || msSinceRecovery > 2_000)

// 233 pure flag sets (unit/emulator asserted). Standard (default):
// private never-blank + decors for Gboard, no desktop switch.
// DeX (Samsung opt-in): public desktop, no steal-focus-disabled.
/** 245 DeX taskbar Home nav zone: second nav button from left
 *  (Recents, Home, Back), bottom taskbar strip. Density-scaled;
 *  Preview Small 180dpi and car Zoomed both land inside. */
internal fun dexHomeZone245(x: Float, y: Float, w: Int, h: Int, dpi: Int): Boolean {
    if (w <= 0 || h <= 0) return false
    val dp = (if (dpi > 0) dpi else 240) / 160f
    return x >= 52f * dp && x <= 104f * dp && y >= h - 64f * dp
}

internal fun miniDisplayFlags233(sdkInt: Int, dex233: Boolean = false): Int {
    var f = android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or
        64 /* SUPPORTS_TOUCH */ or 128 /* ROTATES_WITH_CONTENT */
    f = if (dex233) {
        f or android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
            (if (sdkInt >= 37) 131072 /* ALLOWS_CONTENT_MODE_SWITCH: desktop/DeX */
            else android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                512 /* SHOULD_SHOW_SYSTEM_DECORATIONS pre-37 only */)
        // 245 restore proven 241 caption: 243 added 512 alongside
        // 131072 on API37 and caption/move/min/max disappeared
        // (241 car photo caption bar present, 243/244 absent).
        // Content-mode-switch is ignored with decors flag; decors
        // are asserted at runtime via decors245 route instead.
    } else {
        // 244 Standard completely separated from DeX: NO decors flag.
        // 230 added 512 for Gboard; One UI spawns status/taskbar at
        // display creation (owner photo: full DeX taskbar inside
        // Standard Maps, presentation=standard), and deleting DeX
        // globals after creation cannot unspawn it. Pre-230 Standard
        // had no 512. Private/NEVER_BLANK retained; DeX branch above
        // unchanged (512+131072). Trade-off: Standard Gboard may not
        // show (never proven working, mInputShown=false); DeX keeps it.
        f or android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
    }
    if (sdkInt >= 33) f = f or 1024 /* TRUSTED */ or 2048 /* OWN_DISPLAY_GROUP */ or
        4096 /* ALWAYS_UNLOCKED */ or 8192 /* TOUCH_FEEDBACK_DISABLED */
    if (sdkInt >= 34) {
        f = f or 16384 /* OWN_FOCUS */
        // 245 locked taskbar: DeX drops DEVICE_DISPLAY_GROUP.
        // ALWAYS_UNLOCKED is only valid outside the default/device
        // group; with both OWN+DEVICE set OneUI treated DeX as
        // device-group/keyguard-gated (owner photos: locked =
        // nav cluster only, unlocked = full taskbar). Standard
        // keeps the proven 241 flag set unchanged. 241 caption
        // flags (131072, no 512) are untouched above.
        if (!dex233) f = f or 32768 /* DEVICE_DISPLAY_GROUP */
    }
    return f
}
