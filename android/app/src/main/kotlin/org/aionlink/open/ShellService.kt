package org.aionlink.open

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor

/** Phase 2: AionLink's own shell-uid service (no Shizuku). */
object ShellService {
    const val ACTION_BINDER = "org.aionlink.open.SHELL_BINDER"
    @Volatile var service: IShizukuAudioService? = null
    @Volatile var status: String = "Shell service: not started"


    @Volatile private var starting = false
    private val pending = mutableListOf<(String) -> Unit>()
    private var hotspotReservation: android.net.wifi.WifiManager.LocalOnlyHotspotReservation? = null
    /** Build 155: Wi-Fi states for shell start + checklist. Wi-Fi ON but
     * not connected used to count as "Wi-Fi present" (a p2p interface is
     * up whenever Wi-Fi is on), so no hotspot started and the shell
     * binder timed out in Preview. Only a real Wi-Fi network (wlan), a
     * real P2P network (car session) or a running hotspot counts. */
    enum class WifiState { OFF, ON_NO_CONNECTION, CONNECTED, P2P_ACTIVE, HOTSPOT_ACTIVE }

    fun classifyWifi(wifiEnabled: Boolean, wifiNetworkInterfaces: List<String>, apUp: Boolean): WifiState = when {
        wifiNetworkInterfaces.any { it.startsWith("p2p") } -> WifiState.P2P_ACTIVE
        wifiNetworkInterfaces.any { it.startsWith("wlan") } -> WifiState.CONNECTED
        apUp -> WifiState.HOTSPOT_ACTIVE
        wifiEnabled -> WifiState.ON_NO_CONNECTION
        else -> WifiState.OFF
    }

    fun wifiState(context: Context): WifiState {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
        val ifaces = cm?.allNetworks?.mapNotNull { n ->
            val caps = cm.getNetworkCapabilities(n) ?: return@mapNotNull null
            if (!caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) null
            else cm.getLinkProperties(n)?.interfaceName
        } ?: emptyList()
        val apUp = hotspotReservation != null || try {
            java.net.NetworkInterface.getNetworkInterfaces().toList().any {
                it.isUp && (it.name.startsWith("ap") || it.name.startsWith("swlan")) &&
                    it.inetAddresses.toList().any { a -> a is java.net.Inet4Address }
            }
        } catch (_: Exception) { false }
        val enabled = try {
            context.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)?.isWifiEnabled == true
        } catch (_: Exception) { false }
        return classifyWifi(enabled, ifaces, apUp)
    }

    fun ensureWifiOrHotspot(context: Context, onReady: () -> Unit) {
        // Build 150: never hotspot while car Wi-Fi Direct session is live
        // (Android "Turn off Wi-Fi Direct?" popup). Build 155: Wi-Fi on
        // but unconnected = no Wi-Fi -> hotspot fallback, like Wi-Fi off.
        when (wifiState(context)) {
            WifiState.CONNECTED, WifiState.P2P_ACTIVE, WifiState.HOTSPOT_ACTIVE -> {
                status = "Shell service: Wi-Fi present (${wifiState(context)}), no hotspot"; onReady(); return
            }
            WifiState.OFF, WifiState.ON_NO_CONNECTION -> Unit
        }
        status = "Shell service: no Wi-Fi connection, starting local hotspot for wireless debugging"
        try {
            val wm = context.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
            wm.startLocalOnlyHotspot(object : android.net.wifi.WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(res: android.net.wifi.WifiManager.LocalOnlyHotspotReservation) {
                    hotspotReservation = res; onReady()
                }
                override fun onFailed(reason: Int) { onReady() }
            }, android.os.Handler(android.os.Looper.getMainLooper()))
        } catch (_: Exception) { onReady() }
    }
    fun releaseHotspot() { try { hotspotReservation?.close() } catch (_: Exception) {}; hotspotReservation = null }

    /** Build 146: plain-words setup problem, or null when shell
     * can start. Checked before any start attempt (no retry loop
     * against a switched-off setting). */
    fun setupProblem(context: Context): String? {
        val r = context.contentResolver
        val dev = android.provider.Settings.Global.getInt(r, "development_settings_enabled", 0)
        val wifi = android.provider.Settings.Global.getInt(r, "adb_wifi_enabled", 0)
        return when {
            dev == 0 -> "Developer options are OFF.\n\n1. Tap Open Developer options below (or Settings > About phone > tap Build number 7 times first if you do not see it).\n2. Turn Developer options ON.\n3. Turn Wireless debugging ON.\n4. Come back and tap Start shell service."
            wifi == 0 -> "Wireless debugging is OFF.\n\n1. Tap Open Developer options below.\n2. Turn Wireless debugging ON.\n3. Come back and tap Start shell service.\n\n(If Bank mode is ON, turn Bank mode OFF in AionLink instead — it turns wireless debugging back on for you.)"
            else -> null
        }
    }

    /** Build 148: ONE shared pre-check for Connect, Preview and
     * Start shell button: Bank mode, Developer options, Wireless
     * debugging, hotspot/Wi-Fi sequence, binder wait, pairing hint. */
    fun ensureReady(context: Context, source: String, onStep: (String) -> Unit = {}, onResult: (String) -> Unit) {
        // Build 151 (owner rule): WAIT until everything is ready before
        // car connect / Preview. Bank ON turns OFF first, then wireless
        // debugging, then shell binder (pairing) — only then proceed.
        if (service != null && service!!.asBinder().pingBinder()) { onStep("Ready: shell running"); onResult("Shell service: already running ($source)"); return }
        if (BankMode.isOn(context)) {
            onStep("Waiting: turning Bank mode OFF (wireless debugging on)…")
            if (!BankMode.onCarConnected(context)) {
                onResult("Bank mode is ON and could not be turned off.\n\nTurn Bank mode OFF in AionLink first — it turns Wireless debugging back on and starts the shell. ($source)"); return
            }
        }
        onStep("Waiting: checking wireless debugging…")
        setupProblem(context)?.let { onResult(it); return }
        onStep("Waiting: shell starting (pairing / binder)…")
        start(context) { msg ->
            if (service != null) onStep("Ready: shell + sound route")
            if (service == null) onResult(msg + "\n\nCheck pairing: tap Pair AionLink shell once (Wi-Fi needed), keep Wireless debugging ON, then try again. ($source)")
            else onResult("$msg ($source)")
        }
    }

    fun start(context: Context, onResult: (String) -> Unit) {
        if (service == null) setupProblem(context)?.let {
            status = "Shell service: setup needed"; onResult(it); return
        }
        // Build 147: single-flight. Connect retries used to launch
        // 4 concurrent starts (binder timeout x4 in diagnostics),
        // each fighting the car Wi-Fi Direct with its hotspot.
        synchronized(pending) {
            if (starting) { pending.add(onResult); return }
            starting = true
        }
        ensureWifiOrHotspot(context) { startInner(context) { msg ->
            val cbs = synchronized(pending) { starting = false; pending.toList().also { pending.clear() } }
            onResult(msg); cbs.forEach { it(msg) }
        } }
    }
    private fun startInner(context: Context, onResult: (String) -> Unit) {
        if (service != null && service!!.asBinder().pingBinder()) { releaseHotspot(); onResult("Shell service: already running"); return }; service = null
        status = "Shell service: starting via embedded shell..."
        ShellSpike.exec(context,
            "CLASSPATH=" + context.applicationInfo.sourceDir +
            " app_process /system/bin org.aionlink.open.ShellServiceMain " + context.packageName)
        Thread {
            for (i in 1..10) {
                if (service != null) break
                Thread.sleep(2000)
                if (service == null) ShellSpike.exec(context,
                    "CLASSPATH=" + context.applicationInfo.sourceDir +
                    " app_process /system/bin org.aionlink.open.ShellServiceMain " + context.packageName)
            }
            val msg = if (service != null) "Shell service: RUNNING (own shell, no Shizuku)"
                      else "Shell service: binder not received in 20s (paired? Wi-Fi/wireless debugging on?)"
            status = msg; releaseHotspot(); onResult(msg)
        }.start()
    }

    fun stop(context: Context) {
        try { service?.stop() } catch (_: Exception) { }
        ShellSpike.exec(context, "pkill -f ShellServiceMain")
        service = null; status = "Shell service: stopped (Bank mode)"
    }

    fun soundTest(context: Context, onResult: (String) -> Unit) {
        val svc = service
        if (svc == null) { onResult("Shell service: start it first"); return }
        Thread {
            val msg = try {
                val pipe = ParcelFileDescriptor.createPipe()
                val code = svc.start(intArrayOf(), pipe[1])
                if (code != 0) "Shell sound FAILED code=$code ${svc.lastError()}"
                else {
                    val input = ParcelFileDescriptor.AutoCloseInputStream(pipe[0])
                    val buf = ByteArray(8192); var total = 0; val end = System.currentTimeMillis() + 3000
                    while (System.currentTimeMillis() < end) {
                        val n = input.read(buf); if (n <= 0) break; total += n
                    }
                    svc.stop()
                    "Shell sound OK: $total PCM bytes in 3s (own shell service)"
                }
            } catch (e: Exception) { "Shell sound FAILED: ${e.javaClass.simpleName}: ${e.message}" }
            status = msg; releaseHotspot(); onResult(msg)
        }.start()
    }
}

class ShellBinderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val binder = intent.getBundleExtra("bundle")?.getBinder("binder") ?: return
        ShellService.service = IShizukuAudioService.Stub.asInterface(binder)
            try { binder.linkToDeath({ ShellService.service = null; ShellService.status = "Shell service: died, restart needed" }, 0) } catch (_: Exception) {}
        ShellService.status = "Shell service: binder received"
    }
}

/** Entry point run by app_process as shell uid. */
object ShellServiceMain {
    @JvmStatic fun main(args: Array<String>) {
        Looper.prepareMainLooper()
        val pkg = args.firstOrNull() ?: return
        try {
            val at = Class.forName("android.app.ActivityThread")
            val systemContext = at.getMethod("systemMain").invoke(null)
                .let { at.getMethod("getSystemContext").invoke(it) } as Context
            val binder: IBinder = ShizukuAudioService(systemContext)
            val bundle = Bundle().apply { putBinder("binder", binder) }
            systemContext.sendBroadcast(Intent(ShellService.ACTION_BINDER)
                .setPackage(pkg).putExtra("bundle", bundle)
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES))
        } catch (e: Exception) { System.err.println("binder send failed: $e") }
        Looper.loop()
    }
}
