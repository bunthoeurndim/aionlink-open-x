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
    /** Build 156: Wi-Fi state from ConnectivityManager, not interface
     * presence. Build 155 counted any p2p interface in allNetworks as a
     * live car session; on the owner's phone that interface exists with
     * Wi-Fi on and no connection, so hotspot never fired in Preview and
     * the binder timed out with zero hotspot log lines. Now: CONNECTED
     * needs a real Wi-Fi network (activeNetwork/allNetworks TRANSPORT_WIFI
     * on wlan), P2P_ACTIVE needs a p2p network WITH an IPv4 link address
     * (real car session), hotspot needs reservation/ap interface. */
    enum class WifiState { OFF, ON_NO_CONNECTION, CONNECTED, P2P_ACTIVE, HOTSPOT_ACTIVE }

    @Volatile var wifiDetail: String = "wifi: not checked yet"
    @Volatile var hotspotDetail: String = "hotspot: not requested yet"
    private val logLines = mutableListOf<String>()
    fun log(msg: String) { synchronized(logLines) { logLines.add(msg); while (logLines.size > 30) logLines.removeAt(0) } }
    fun logSnapshot(): String = synchronized(logLines) { logLines.joinToString("\n") }

    /** Build 160: road-port arm REMOVED. Owner log proved Samsung
     * blocks setprop service.adb.tcp.port and the arm attempt's
     * adbd restart killed the running shell (binder died). Never
     * touch adbd / a running shell again: shell started on real
     * Wi-Fi stays alive on Wi-Fi loss, Preview and car connect;
     * only Bank ON stops it (warning logged in stop()). Road
     * start with shell dead goes over car Wi-Fi Direct (P2P):
     * restart wireless debugging on the P2P network, discovery,
     * shell start, late-shell audio switch to car. */
    @Volatile private var suppressAutoRestart = false
    @Volatile var restartingWireless: Boolean = false
    @Volatile var carP2pInterface: String? = null
    @Volatile var lastConnectedWifi: Boolean = false
    fun suppressAutoRestartFlag(): Boolean = suppressAutoRestart
    fun isRunning(): Boolean = service != null && service!!.asBinder().pingBinder()

    /** Fast exact blocker when no infrastructure Wi-Fi can carry adbd:
     * Android blocks wireless debugging over local-only hotspot
     * (proven 156-159) and does not advertise mDNS over car P2P
     * alone (proven 164), so OFF / ON_NO_CONNECTION / P2P_ACTIVE
     * must not burn a 50 s wait. CONNECTED / HOTSPOT may proceed. */
    fun noNetworkBlocker(state: WifiState): Boolean =
        state == WifiState.OFF || state == WifiState.ON_NO_CONNECTION || state == WifiState.P2P_ACTIVE

    fun classifyWifi(wifiEnabled: Boolean, connectedWifi: Boolean, p2pWithIp: Boolean, apUp: Boolean): WifiState = when {
        apUp -> WifiState.HOTSPOT_ACTIVE
        p2pWithIp -> WifiState.P2P_ACTIVE
        connectedWifi -> WifiState.CONNECTED
        wifiEnabled -> WifiState.ON_NO_CONNECTION
        else -> WifiState.OFF
    }

    /** True only for an UP Wi-Fi Direct interface (or the verified car P2P interface) with a
     * non-loopback, non-link-local IPv4 address — avoids idle p2p0 false positives (Build 155)
     * while detecting live car P2P groups that Android omits from ConnectivityManager.allNetworks
     * (proven by route=P2P_SOURCE in Build 160 diagnostics). */
    fun isActiveP2pInterface(
        name: String,
        isUp: Boolean,
        ipv4Addresses: List<java.net.Inet4Address>,
        verifiedName: String? = null,
    ): Boolean = (name.startsWith("p2p") || (verifiedName != null && name == verifiedName)) &&
        isUp && ipv4Addresses.any { !it.isLoopbackAddress && !it.isLinkLocalAddress }

    private fun detectP2pViaNetworkInterfaces(verifiedName: String?): Pair<String, String>? = try {
        val candidates = mutableListOf<java.net.NetworkInterface>()
        if (verifiedName != null) {
            try { java.net.NetworkInterface.getByName(verifiedName)?.let { candidates.add(it) } } catch (_: Exception) {}
        }
        try {
            java.net.NetworkInterface.getNetworkInterfaces()?.toList()?.forEach { iface ->
                if (candidates.none { it.name == iface.name }) candidates.add(iface)
            }
        } catch (_: Exception) {}
        candidates.firstOrNull { iface ->
            val v4s = iface.inetAddresses.toList().filterIsInstance<java.net.Inet4Address>()
            isActiveP2pInterface(iface.name, iface.isUp, v4s, verifiedName)
        }?.let { iface ->
            iface.name to (if (verifiedName != null && iface.name == verifiedName) "verified" else "iface")
        }
    } catch (_: Exception) { null }

    fun wifiState(context: Context): WifiState {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
        val enabled = try {
            context.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)?.isWifiEnabled == true
        } catch (_: Exception) { false }
        var connectedWifi = false; var p2pWithIp = false; var ip: String? = null; var validated = false
        var apNetwork = false; var p2pIface: String? = null; var p2pSrc = "none"
        val active = cm?.activeNetwork
        val nets = (cm?.allNetworks?.toList() ?: emptyList()).let { if (active != null && active !in it) it + active else it }
        for (n in nets) {
            val caps = cm?.getNetworkCapabilities(n) ?: continue
            if (!caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) continue
            val lp = cm.getLinkProperties(n); val iface = lp?.interfaceName ?: continue
            val v4 = lp.linkAddresses.firstOrNull { it.address is java.net.Inet4Address }?.address?.hostAddress
            when {
                iface.startsWith("p2p") -> if (v4 != null) { p2pWithIp = true; p2pIface = iface; p2pSrc = "cm" }
                iface.startsWith("ap") || iface.startsWith("swlan") || iface.startsWith("softap") -> apNetwork = true
                // Build 157: manual hotspot AP shows as wlan TRANSPORT_WIFI
                // with an IP while the Wi-Fi switch is OFF — that is the
                // hotspot itself, NOT a connected Wi-Fi network.
                iface.startsWith("wlan") && !enabled -> apNetwork = true
                iface.startsWith("wlan") -> { connectedWifi = true; ip = v4
                    if (caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)) validated = true }
            }
        }
        if (!p2pWithIp) {
            detectP2pViaNetworkInterfaces(carP2pInterface)?.let { (iface, src) ->
                p2pWithIp = true; p2pIface = iface; p2pSrc = src
            }
        }
        val apUp = apNetwork || hotspotReservation != null || try {
            java.net.NetworkInterface.getNetworkInterfaces().toList().any {
                it.isUp && (it.name.startsWith("ap") || it.name.startsWith("swlan")) &&
                    it.inetAddresses.toList().any { a -> a is java.net.Inet4Address }
            }
        } catch (_: Exception) { false }
        lastConnectedWifi = connectedWifi
        val state = classifyWifi(enabled, connectedWifi, p2pWithIp, apUp)
        wifiDetail = "wifi switch=${if (enabled) "ON" else "OFF"} connected=$connectedWifi ip=${ip ?: "none"} internetValidated=$validated p2pCar=$p2pWithIp p2pIface=${p2pIface ?: "none"} p2pSrc=$p2pSrc hotspot=$apUp state=$state"
        return state
    }

    /** Build 158/165: adbd only advertises wireless debugging on the
     * network that existed when it started. Build 164 proved restarting
     * wireless debugging on car P2P (p2p-wlan0-0) still times out with
     * PORT_NOT_FOUND, so never toggle adb_wifi_enabled on P2P_ACTIVE
     * or CONNECTED. */
    fun shouldRestartWireless(state: WifiState): Boolean =
        state == WifiState.HOTSPOT_ACTIVE || state == WifiState.OFF || state == WifiState.ON_NO_CONNECTION

    fun toggleWirelessDebugging(
        alreadyRunning: Boolean,
        readEnabled: () -> Int,
        writeEnabled: (Int) -> Unit,
        sleepMs: (Long) -> Unit = { Thread.sleep(it) },
        spawn: (() -> Unit) -> Unit = { block -> Thread(block).apply { isDaemon = true }.start() },
        logMsg: (String) -> Unit = { log(it) },
        onRestartingChanged: (Boolean) -> Unit = { restartingWireless = it },
        why: String,
        onDone: () -> Unit = {},
    ) {
        if (alreadyRunning) { logMsg("Shell wireless restart skipped ($why): shell running, protected"); onDone(); return }
        try {
            val cur = readEnabled()
            if (cur == 0) { logMsg("Shell wireless restart skipped ($why): adb_wifi_enabled=0"); onDone(); return }
            onRestartingChanged(true)
            writeEnabled(0)
            logMsg("Shell wireless restart ($why): adb_wifi_enabled 1->0, waiting to turn back ON")
            spawn {
                try {
                    sleepMs(1500)
                    writeEnabled(1)
                    logMsg("Shell wireless restart ($why): adb_wifi_enabled=1, adbd should re-advertise on current network")
                } catch (e: Exception) {
                    logMsg("Shell wireless restart FAILED turning ON: ${e.javaClass.simpleName}: ${e.message}")
                } finally {
                    onRestartingChanged(false)
                    onDone()
                }
            }
        } catch (e: Exception) {
            onRestartingChanged(false)
            logMsg("Shell wireless restart FAILED ($why): ${e.javaClass.simpleName}: ${e.message}")
            onDone()
        }
    }

    fun restartWirelessDebugging(context: Context, why: String, onDone: () -> Unit = {}) {
        val r = context.contentResolver
        toggleWirelessDebugging(
            alreadyRunning = isRunning(),
            readEnabled = { android.provider.Settings.Global.getInt(r, "adb_wifi_enabled", 0) },
            writeEnabled = { v -> android.provider.Settings.Global.putInt(r, "adb_wifi_enabled", v) },
            logMsg = { msg ->
                val suffix = if (msg.startsWith("Shell wireless restart FAILED ($why)")) {
                    " (WRITE_SECURE_SETTINGS granted=${context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == android.content.pm.PackageManager.PERMISSION_GRANTED})"
                } else ""
                log(msg + suffix)
            },
            why = why,
            onDone = onDone,
        )
    }

    fun ensureWifiOrHotspot(context: Context, onReady: () -> Unit) {
        if (isRunning()) { log("Shell wifi/hotspot skipped: shell running, protected"); onReady(); return }
        // Never hotspot while car Wi-Fi Direct / connected Wi-Fi / hotspot
        // live. Wi-Fi off OR on-unconnected -> local hotspot fallback.
        val state = wifiState(context)
        log("Shell wifi check: $wifiDetail")
        when (state) {
            WifiState.CONNECTED, WifiState.P2P_ACTIVE, WifiState.HOTSPOT_ACTIVE -> {
                hotspotDetail = "hotspot: skipped, $state present"
                log("Shell hotspot: skipped ($state)")
                // Manual hotspot / car P2P already up: adbd may
                // predate that interface (build 159 P2P route:
                // restart wireless debugging so adbd advertises
                // on the car Wi-Fi Direct network, then discovery
                // + shell start; late-shell audio switch follows).
                // Never when shell already running — restarting
                // adbd could kill the live shell service.
                if (shouldRestartWireless(state) && !isRunning()) {
                    restartWirelessDebugging(context, if (state == WifiState.P2P_ACTIVE) "car P2P connected, shell not ready" else "hotspot already active") {
                        onReady()
                    }
                    return
                }
                else if (state == WifiState.P2P_ACTIVE)
                    log("Shell P2P route: shell already running, wireless debugging left alone")
                onReady(); return
            }
            WifiState.OFF, WifiState.ON_NO_CONNECTION -> Unit
        }
        status = "Shell service: no Wi-Fi connection, starting local hotspot for wireless debugging"
        log("Shell hotspot: requesting local-only hotspot (state=$state)")
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        var done = false
        var timeoutRunnable: Runnable? = null
        fun finish(msg: String) {
            timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            if (!done) { done = true; hotspotDetail = msg; log(msg); onReady() }
        }
        timeoutRunnable = Runnable { finish("hotspot: no callback in 10s, continuing without it") }
        try {
            val wm = context.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
            wm.startLocalOnlyHotspot(object : android.net.wifi.WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(res: android.net.wifi.WifiManager.LocalOnlyHotspotReservation) {
                    timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
                    hotspotReservation = res
                    restartWirelessDebugging(context, "local hotspot just started") {
                        finish("hotspot: started OK, wireless debugging restarted for adbd re-advertise")
                    }
                }
                override fun onFailed(reason: Int) { finish("hotspot: FAILED reason=$reason (1=no channel,2=generic,3=incompatible mode,4=tethering disallowed)") }
            }, mainHandler)
            mainHandler.postDelayed(timeoutRunnable!!, 10_000)
        } catch (e: Exception) { finish("hotspot: FAILED ${e.javaClass.simpleName}: ${e.message}") }
    }
    fun releaseHotspot() { try { hotspotReservation?.close() } catch (_: Exception) {}; hotspotReservation = null }

    /** Build 157: exact shell blocker, from logged evidence instead
     * of guessing. Hotspot started OK yet binder timed out and no
     * log said whether wireless debugging was on, pairing was
     * valid, or adbd was even discovered. */
    enum class Blocker { READY, DEV_OPTIONS_OFF, WIRELESS_OFF, UNPAIRED, PORT_NOT_FOUND, BINDER_TIMEOUT, STARTING }

    fun classifyBlocker(devOn: Boolean, wirelessOn: Boolean, keyPresent: Boolean,
                        authFailed: Boolean, adbConnected: Boolean?, binderReady: Boolean): Blocker = when {
        binderReady -> Blocker.READY
        !devOn -> Blocker.DEV_OPTIONS_OFF
        !wirelessOn -> Blocker.WIRELESS_OFF
        !keyPresent || authFailed -> Blocker.UNPAIRED
        adbConnected == false -> Blocker.PORT_NOT_FOUND
        adbConnected == true -> Blocker.BINDER_TIMEOUT
        else -> Blocker.STARTING
    }

    fun blocker(context: Context): Blocker {
        val r = context.contentResolver
        return classifyBlocker(
            android.provider.Settings.Global.getInt(r, "development_settings_enabled", 0) != 0,
            android.provider.Settings.Global.getInt(r, "adb_wifi_enabled", 0) != 0,
            ShellSpike.keyState(context) == "present",
            ShellSpike.authFailed, ShellSpike.adbConnected,
            service != null && service!!.asBinder().pingBinder())
    }

    fun diagnoseDetail(context: Context): String {
        val r = context.contentResolver
        return "devOptions=${android.provider.Settings.Global.getInt(r, "development_settings_enabled", 0)}" +
            " adb_wifi_enabled=${android.provider.Settings.Global.getInt(r, "adb_wifi_enabled", 0)}" +
            " pairingKey=${ShellSpike.keyState(context)} authFailed=${ShellSpike.authFailed}" +
            " ${ShellSpike.lastExecDetail} blocker=${blocker(context)}"
    }

    fun blockerText(b: Blocker): String = when (b) {
        Blocker.READY -> "Shell ready."
        Blocker.DEV_OPTIONS_OFF -> "Blocker: Developer options are OFF. Turn them ON, then Wireless debugging ON."
        Blocker.WIRELESS_OFF -> "Blocker: Wireless debugging is OFF (adb_wifi_enabled=0). Open Developer options and turn Wireless debugging ON — if Bank mode is ON, turn Bank OFF instead."
        Blocker.UNPAIRED -> "Blocker: shell is NOT PAIRED (pairing key missing or adbd rejected it). Pairing flow opened: in Wireless debugging tap 'Pair device with pairing code', then enter the 6-digit code in the AionLink notification."
        Blocker.PORT_NOT_FOUND -> "Blocker: adbd port not found — no real Wi-Fi connection (Android does not advertise wireless debugging over local hotspot or car Wi-Fi Direct alone, proven 156–164). Connect to a real Wi-Fi network or hotspot AP once to start the shell; it stays alive on the road unless Bank mode stops it."
        Blocker.BINDER_TIMEOUT -> "Blocker: adbd connected but shell binder never arrived. Tap Start shell again; if it repeats, Save diagnostics."
        Blocker.STARTING -> "Shell still starting — wait a few seconds, then Save diagnostics if it does not finish."
    }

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
        if (isRunning()) { log("Shell ensureReady ($source): already running, protected (no restart)"); onStep("Ready: shell running"); onResult("Shell service: already running ($source)"); return }
        if (BankMode.isOn(context)) {
            onStep("Waiting: turning Bank mode OFF (wireless debugging on)…")
            if (!BankMode.onCarConnected(context)) {
                onResult("Bank mode is ON and could not be turned off.\n\nTurn Bank mode OFF in AionLink first — it turns Wireless debugging back on and starts the shell. ($source)"); return
            }
        }
        // Build 160 fast exact blocker: no Wi-Fi connection = adbd
        // cannot advertise (hotspot proven blocked). Preview/phone
        // screens fail fast; car connect proceeds to P2P road route.
        val ws = wifiState(context)
        if (noNetworkBlocker(ws)) {
            log("Shell ensureReady ($source): fast blocker, $wifiDetail")
            onResult("Shell service: cannot start — $wifiDetail\n\n" + blockerText(Blocker.PORT_NOT_FOUND) + " ($source)")
            return
        }
        onStep("Waiting: checking wireless debugging…")
        log("Shell diagnose ($source): ${diagnoseDetail(context)}")
        setupProblem(context)?.let { onResult(it + "\n\n" + blockerText(blocker(context))); return }
        onStep("Waiting: shell starting (pairing / binder)…")
        start(context) { msg ->
            if (service != null) onStep("Ready: shell + sound route")
            if (service == null) {
                val b = blocker(context)
                log("Shell diagnose after start ($source): ${diagnoseDetail(context)}")
                // Auto re-pair flow when pairing is the blocker — phone
                // screens only, never pop Settings during car connect.
                if (b == Blocker.UNPAIRED && source != "connect") ShellPairing.start(context)
                onResult(msg + "\n\n" + blockerText(b) + " ($source)")
            }
            else onResult("$msg ($source)")
        }
    }

    fun start(context: Context, onResult: (String) -> Unit) {
        suppressAutoRestart = false
        if (isRunning()) { log("Shell start: already running, protected (no restart)"); onResult("Shell service: already running"); return }
        if (service == null) setupProblem(context)?.let {
            status = "Shell service: setup needed"; onResult(it); return
        }
        val ws = wifiState(context)
        if (noNetworkBlocker(ws) && !lastConnectedWifi) {
            val msg = "Shell service: cannot start ($ws) — Android wireless debugging requires a real Wi-Fi connection once; shell stays alive on the road"
            status = msg; log("Shell start skipped: $wifiDetail"); onResult(msg); return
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
            // Build 158: hotspot path needs hotspot start + wireless
            // restart + mDNS re-advertise + discovery retries; 20s
            // was too short. Wait up to ~50s, re-exec each round.
            for (i in 1..25) {
                if (service != null) break
                Thread.sleep(2000)
                if (service == null && i % 5 == 0) {
                    if (ShellSpike.isExecRunning()) {
                        log("Shell exec retry skipped: previous discovery still running")
                    } else {
                        ShellSpike.exec(context,
                            "CLASSPATH=" + context.applicationInfo.sourceDir +
                            " app_process /system/bin org.aionlink.open.ShellServiceMain " + context.packageName)
                    }
                }
            }
            val msg = if (service != null) "Shell service: RUNNING (own shell, no Shizuku)"
                      else "Shell service: binder not received in 50s — ${diagnoseDetail(context)}"
            status = msg; log("Shell start result: $msg"); releaseHotspot(); onResult(msg)
        }.start()
    }

    fun stop(context: Context) {
        suppressAutoRestart = true
        log("Shell stop: Bank ON stops the running shell (only stop path); road start then needs real Wi-Fi or car P2P")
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
            status = msg; log("Shell start result: $msg"); releaseHotspot(); onResult(msg)
        }.start()
    }
}

class ShellBinderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val binder = intent.getBundleExtra("bundle")?.getBinder("binder") ?: return
        ShellService.service = IShizukuAudioService.Stub.asInterface(binder)
        val app = context.applicationContext
        try { binder.linkToDeath({
            ShellService.service = null; ShellService.status = "Shell service: died, restart needed"
            // Spontaneous binder death: restart via current
            // network (real Wi-Fi / car P2P). Bank stop suppresses.
            if (!ShellService.suppressAutoRestartFlag()) {
                ShellService.log("Shell binder died, auto-restart via current network")
                ShellService.start(app) { ShellService.log("Shell auto-restart result: $it") }
            } else ShellService.log("Shell binder died after Bank stop, no auto-restart")
        }, 0) } catch (_: Exception) {}
        ShellService.status = "Shell service: binder received"
        ShellService.log("Shell binder received: running shell protected, no adbd restart")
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
