package org.aionlink.open

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.net.Uri
import android.content.ContentProvider
import android.database.Cursor

/** Phase 2: AionLink's own shell-uid service (no Shizuku). */
object ShellService {
    const val ACTION_BINDER = "org.aionlink.open.SHELL_BINDER"
    @Volatile var service: IShizukuAudioService? = null
    @Volatile var status: String = "Shell service: not started"


    @Volatile private var starting = false
    // 209 root: launch sent, binder not yet received. ADB stream
    // is held open ~15s (sleep in launch command) so the adbd
    // session cannot close under the just-launched shell child;
    // reset/disconnect is forbidden in this window.
    @Volatile var launchSent = false
    @Volatile var launchedPid = 0
    // 210: continuous hold + perf counters. 209 log proved shell
    // dies when the 15s hold stream ends; hold never expires now.
    @Volatile var holdActive = false
    @Volatile var holdHeartbeatAt = 0L
    @Volatile var shellAliveSince = 0L
    @Volatile var totalRestarts = 0
    @Volatile var duplicateBinderCount = 0
    fun shellAliveSec(): Long = if (shellAliveSince > 0 && isRunning()) (System.currentTimeMillis() - shellAliveSince) / 1000 else 0
    fun holdHeartbeatAgeSec(): Long = if (holdHeartbeatAt > 0) (System.currentTimeMillis() - holdHeartbeatAt) / 1000 else -1
    @Volatile var flowGen = 0 // 206 cancel token
    // 209: ONE Start/Resume flow state. Every surface (Before
    // connecting, dashboard, Phone status, Bank button) reads this;
    // single-flight, clear Stop, hard 90s deadline incl. background
    // proof/fallback/retry, cancel settles before Resume re-enables.
    @Volatile var flowBusy = false
    @Volatile var flowCancelling = false
    @Volatile var flowStartedAt = 0L
    @Volatile var flowDeadline = 0L
    @Volatile var flowLabel = ""
    fun flowElapsedSec(): Long = if (flowBusy) (System.currentTimeMillis() - flowStartedAt) / 1000 else 0
    fun flowAlive(gen: Int): Boolean = gen == flowGen && System.currentTimeMillis() < flowDeadline
    @Synchronized fun beginFlow(label: String): Int? {
        if (flowBusy) { log("Shell flow busy (209): $label refused, $flowLabel running ${flowElapsedSec()}s cancelling=$flowCancelling"); return null }
        val gen = ++flowGen; flowBusy = true; flowCancelling = false; flowLabel = label
        flowStartedAt = System.currentTimeMillis(); flowDeadline = flowStartedAt + 90_000
        suppressAutoRestart = false; log("Shell flow begin (209): $label gen=$gen deadline=90s")
        Thread { Thread.sleep(90_000); if (flowBusy && gen == flowGen) cancelFlow("90s hard limit (209)") }
            .apply { isDaemon = true }.start()
        return gen
    }
    @Synchronized fun finishFlow(gen: Int) {
        if (gen == flowGen && flowBusy) { flowBusy = false; flowCancelling = false; log("Shell flow finish (209): $flowLabel elapsed=${flowElapsedSec()}s") }
    }
    fun cancelFlow(reason: String) {
        launchSent = false // explicit Stop/Bank may reset ADB after
        if (!isRunning()) ShellSpike.stopHold("cancelFlow $reason (210)")
        val cancelGen = ++flowGen
        if (flowBusy) flowCancelling = true
        log("Shell Start/Resume cancelled ($reason, 209) gen=$flowGen busy=$flowBusy starting=$starting")
        if (flowBusy) Thread {
            // 209 fix: idle flow settles at once (emulator busy=true);
            // only a launching/exec flow waits for its threads to land.
            val end = System.currentTimeMillis() + 60_000
            while ((starting || ShellSpike.isExecRunning()) && System.currentTimeMillis() < end) Thread.sleep(200)
            synchronized(this) { if (flowGen == cancelGen) { flowBusy = false; flowCancelling = false } }
            log("Shell flow cancel settled (209): starting=$starting gen=$cancelGen flowGen=$flowGen")
        }.apply { isDaemon = true }.start()
    }
    /** 209 Stop button: cancel flow only, wireless unchanged. */
    fun stopFlow() { suppressAutoRestart = true; cancelFlow("Stop button (209)") }
    private val pending = mutableListOf<(String) -> Unit>()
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
    @Volatile var hotspotDetail: String = "hotspot: never started by AionLink (build 166)"
    private val logLines = mutableListOf<String>()
    fun log(msg: String) { val ts=java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")); synchronized(logLines) { logLines.add("$ts $msg"); while (logLines.size > 120) logLines.removeAt(0) } } // 206 timestamp+cap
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
    /** 197: identity of the binder we accepted. Death/duplicate
     * broadcasts from other shell processes must never clear or
     * replace a healthy binder (audit: stale death killed healthy). */
    @Volatile var currentBinder: IBinder? = null
    @Volatile private var autoRestartAttempts = 0
    fun autoRestartDelayMs(attempt: Int): Long = when (attempt) { 1 -> 5000L; 2 -> 15000L; else -> 30000L }
    fun shouldAutoRestart(attemptsSoFar: Int): Boolean = attemptsSoFar < 3
    fun autoRestartAttemptsPublic(): Int = autoRestartAttempts
    fun nextAutoRestartAttempt(): Int = ++autoRestartAttempts
    fun resetAutoRestartAttempts() { autoRestartAttempts = 0 }
    @Volatile var restartingWireless: Boolean = false
    @Volatile var carP2pInterface: String? = null
    @Volatile var lastConnectedWifi: Boolean = false
    fun suppressAutoRestartFlag(): Boolean = suppressAutoRestart
    fun isRunning(): Boolean = service != null && service!!.asBinder().pingBinder()
    fun isStarting(): Boolean = starting
    /** 204: one-line shell dashboard status for Advanced. */
    fun dashboardStatus(context: Context): String {
        val shell = when { isRunning() -> "RUNNING"; starting -> "STARTING"; else -> "STOPPED" }
        val wireless = if (BankMode.isOn(context)) "OFF" else "ON"
        val wifi = if (wifiState(context) == WifiState.CONNECTED) "connected" else "none"
        val bank = if (BankMode.bankIntent(context)) "ON" else "OFF"
        val flow = if (flowBusy) " \u00b7 ${if (flowCancelling) "Stopping" else flowLabel} ${flowElapsedSec()}s/90s" else ""
        return "Shell: $shell \u00b7 Wireless: $wireless \u00b7 Wi-Fi: $wifi \u00b7 Bank: $bank$flow"
    }
    /** 204: wait (poll) for real Wi-Fi instead of failing fast.
     * Resume/Start ask owner to connect home/car Wi-Fi, then the
     * flow continues automatically. Callbacks on main thread. */
    fun waitForWifi(context: Context, onStep: (String) -> Unit, timeoutMs: Long = 180_000, gen: Int = flowGen, onDone: (Boolean) -> Unit) {
        val first = wifiState(context)
        log("Shell waitForWifi branch (207): state=$first gen=$gen $wifiDetail")
        if (first == WifiState.CONNECTED) { log("Shell waitForWifi branch (207): already CONNECTED, no wait"); onDone(true); return }
        onStep("Waiting for Wi-Fi: connect home/car Wi-Fi now \u2014 shell will start automatically when connected. Bank Stop cancels the wait (207)")
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        Thread {
            val remain = if (flowBusy) (flowDeadline - System.currentTimeMillis()).coerceAtLeast(0) else timeoutMs
            val end = System.currentTimeMillis() + minOf(timeoutMs, remain); var ok = false; var cancelled = false
            while (System.currentTimeMillis() < end) {
                Thread.sleep(1000)
                if (gen != flowGen) { cancelled = true; break }
                if (wifiState(context) == WifiState.CONNECTED) { ok = true; break }
            }
            log("Shell waitForWifi branch (207): connected=$ok cancelled=$cancelled gen=$gen flowGen=$flowGen $wifiDetail")
            main.post { onDone(ok) }
        }.apply { isDaemon = true }.start()
    }
    /** 204: one-click Start/Resume. Alive -> nothing. Bank intent
     * -> verified Resume (Wi-Fi wait). Dead -> Wi-Fi wait, wireless
     * ON via ensureReady, verify RUNNING, whole-cycle retry 3x. */
    fun startOrResume(context: Context, onStep: (String) -> Unit = {}, onResult: (String) -> Unit) {
        if (isRunning() && !flowBusy) { onResult("Shell service: already RUNNING \u2014 nothing to do (204)"); return }
        val gen = beginFlow("Start/Resume") ?: run {
            onResult("Start/Resume already working ${flowElapsedSec()}s/90s (209) \u2014 tap Stop to cancel it first."); return }
        val t0 = flowStartedAt
        fun result(msg: String) { finishFlow(gen); onResult(msg) }
        fun alive() = flowAlive(gen)
        if (BankMode.bankIntent(context)) { resumeFromBankInner(context, gen, t0, onStep, ::result); return }
        if (!BankMode.wirelessOn(context) && BankMode.canWrite(context)) {
            onStep("Start: turning wireless debugging ON first\u2026 (209)")
            BankMode.set(context, false, shellRunning = false)
            log("Shell start branch (209): wireless-first ok=${BankMode.wirelessOn(context)} ${BankMode.lastSetDetail}")
        }
        waitForWifi(context, onStep, gen = gen) { ok ->
            if (!alive()) { result("Start stopped (cancelled while waiting for Wi-Fi, 207). Bank Stop = ABA-safe."); return@waitForWifi }
            if (!ok) { result("Start shell: no Wi-Fi connected after waiting \u2014 connect home/car Wi-Fi, then tap Start / Resume shell again. Upload diagnostics if it repeats."); return@waitForWifi }
            fun attempt(n: Int) {
                if (!alive()) { result("Start stopped (cancelled or 90s limit, 206). Tap Start / Resume to retry, or Upload diagnostics."); return }
                onStep("Start $n/3: wireless ON, probing + starting shell\u2026 (up to ~90s total, Bank Stop cancels, 206)")
                ShellSpike.resetManager("Start attempt $n (206)")
                ensureReady(context, "dashboard204") { msg ->
                    if (!alive() && !isRunning()) result("Start stopped (cancelled or 90s limit, 206). Upload diagnostics if it repeats.")
                    else if (isRunning()) result("Shell RUNNING, wireless ON \u2014 drive away, Wi-Fi disconnect keeps shell alive (204)")
                    else if (n < 3) { onStep("Start $n/3 failed, retrying\u2026"); attempt(n + 1) }
                    else result("Start shell failed after 3 tries, wireless left ON: $msg Upload diagnostics.")
                }
            }
            attempt(1)
        }
    }
    enum class WorkflowPath { SHELL_ON, WIFI_START, ROAD_DEGRADED }
    /** Build170 owner workflow matrix: shell-on always wins; pinned
     * loopback next; real Wi-Fi start next; else connect degraded.
     * Entry (preview/car/auto/manual), wireless and Bank never hold. */
    fun workflowPath(shellOn:Boolean, wifiConnected:Boolean): WorkflowPath = when {
        shellOn -> WorkflowPath.SHELL_ON
        wifiConnected -> WorkflowPath.WIFI_START
        else -> WorkflowPath.ROAD_DEGRADED
    }

    /** Build 194: tcpip pin-arm REMOVED entirely. Owner log proved
     * arming restarted adbd and killed the just-received binder
     * (binder received -> pin arming -> binder died -> 50s timeout),
     * so shell never stayed up. Detached shell process stays alive
     * wireless/Wi-Fi off; restart only after reboot/death needs
     * real Wi-Fi once. Stale saved pin cleared, never used. */
    @Volatile var pinDetail: String = "tcpip pin: removed (build 194)"
    fun pinnedPort(context: Context): Int {
        val p = context.getSharedPreferences("shellpin", Context.MODE_PRIVATE)
        if (p.getInt("port", 0) != 0) { p.edit().clear().apply(); log("Shell tcpip pin: stale pin cleared, pin-arm removed (194)") }
        return 0
    }
    fun clearPin(context: Context, why: String) {
        context.getSharedPreferences("shellpin", Context.MODE_PRIVATE).edit().clear().apply()
        pinDetail = "tcpip pin: removed (build 194)"; log("Shell $pinDetail ($why)")
    }

    /** Fast exact blocker when no infrastructure Wi-Fi can carry adbd:
     * Android blocks wireless debugging over local-only hotspot
     * (proven 156-159) and does not advertise mDNS over car P2P
     * alone (proven 164), so OFF / ON_NO_CONNECTION / P2P_ACTIVE
     * must not burn a 50 s wait. CONNECTED / HOTSPOT may proceed. */
    fun noNetworkBlocker(state: WifiState): Boolean =
        state == WifiState.OFF || state == WifiState.ON_NO_CONNECTION || state == WifiState.P2P_ACTIVE

    fun classifyWifi(wifiEnabled: Boolean, connectedWifi: Boolean, p2pWithIp: Boolean, apUp: Boolean): WifiState = when {
        // 207: wlan CONNECTED wins over car P2P/hotspot presence.
        // Owner manual 206 check: wlan (car hotspot) + P2P both up
        // classified P2P_ACTIVE, so Resume waited for Wi-Fi it
        // already had. ADB needs the wlan STA; P2P is separate.
        connectedWifi -> WifiState.CONNECTED
        apUp -> WifiState.HOTSPOT_ACTIVE
        p2pWithIp -> WifiState.P2P_ACTIVE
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
        val apUp = apNetwork || try {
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
            alreadyRunning = isRunning() || starting,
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

    /** Build 166: local hotspot start REMOVED (proven useless for
     * adbd, triggers Android turn-off-hotspot warning before car
     * P2P). Manual hotspot AP / connected Wi-Fi may still carry a
     * shell start; no network = fast blocker in start(). */
    fun ensureWifi(context: Context, onReady: () -> Unit) {
        if (isRunning() || starting) { log("Shell wifi skipped: shell running/starting, protected"); onReady(); return }
        val state = wifiState(context)
        log("Shell wifi check: $wifiDetail")
        hotspotDetail = "hotspot: never started by AionLink (build 166)"
        if (shouldRestartWireless(state)) {
            restartWirelessDebugging(context, "manual hotspot AP already active") { onReady() }
            return
        }
        onReady()
    }
    /** No AionLink hotspot exists to release; kept as explicit
     * pre-P2P guard so car connect never fights a hotspot. */
    fun releaseHotspot() { log("Shell hotspot: none started, nothing to release before car P2P") }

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
        // 210 stale-blocker clear: live binder = READY, busy flow =
        // STARTING; after cancel settles neither sticks (209 log:
        // BINDER_TIMEOUT while RUNNING, STARTING after cancel).
        if (isRunning()) return Blocker.READY
        if (starting || flowBusy) return Blocker.STARTING
        val r = context.contentResolver
        return classifyBlocker(
            android.provider.Settings.Global.getInt(r, "development_settings_enabled", 0) != 0,
            android.provider.Settings.Global.getInt(r, "adb_wifi_enabled", 0) != 0,
            ShellSpike.keyState(context) == "present",
            ShellSpike.authFailed, ShellSpike.adbConnected,
            service != null && service!!.asBinder().pingBinder())
    }

    /** 209 thermal/battery counters (owner: phone hot minutes
     * into car mini-app). Read-only, no quality change. */
    fun thermalDetail(context: Context): String {
        val pm = context.getSystemService(android.os.PowerManager::class.java)
        val thermal = try { pm?.currentThermalStatus ?: -1 } catch (_: Exception) { -1 }
        val batt = try { context.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED)) } catch (_: Exception) { null }
        val level = batt?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val temp10 = batt?.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        return "thermalStatus=$thermal battery=$level% battTemp=${if (temp10 > 0) temp10 / 10.0 else -1}C flowBusy=$flowBusy flowElapsed=${flowElapsedSec()}s"
    }
    fun diagnoseDetail(context: Context): String {
        val r = context.contentResolver
        return "devOptions=${android.provider.Settings.Global.getInt(r, "development_settings_enabled", 0)}" +
            " adb_wifi_enabled=${android.provider.Settings.Global.getInt(r, "adb_wifi_enabled", 0)}" +
            " pairingKey=${ShellSpike.keyState(context)} authFailed=${ShellSpike.authFailed}" +
            " ${ShellSpike.lastExecDetail} blocker=${blocker(context)} $pinDetail pinnedPort=${pinnedPort(context)} ${thermalDetail(context)}"
    }

    fun blockerText(b: Blocker): String = when (b) {
        Blocker.READY -> "Shell ready."
        Blocker.DEV_OPTIONS_OFF -> "Blocker: Developer options are OFF. Turn them ON, then Wireless debugging ON."
        Blocker.WIRELESS_OFF -> "Blocker: Wireless debugging is OFF (adb_wifi_enabled=0). Open Developer options and turn Wireless debugging ON — if Bank mode is ON, turn Bank OFF instead."
        Blocker.UNPAIRED -> "Blocker: shell is NOT PAIRED (pairing key missing or adbd rejected it). Pairing flow opened: in Wireless debugging tap 'Pair device with pairing code', then come back to AionLink and enter the 6-digit code in the Pair dialog (notification optional)."
        Blocker.PORT_NOT_FOUND -> "Blocker: ADB connection not found or closed (205). Wi-Fi may already be connected — keep Wireless debugging ON and tap Start / Resume again; fresh rediscovery runs automatically. If no Wi-Fi is connected, connect home/car Wi-Fi first (car Wi-Fi Direct/hotspot alone cannot start shell). If it repeats, Upload diagnostics."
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
        if (flowBusy && source != "resume" && source != "dashboard204") {
            onResult("Shell ${flowLabel} already working ${flowElapsedSec()}s/90s (209) — tap Stop in Advanced to cancel ($source)"); return }
        // Build 151 (owner rule): WAIT until everything is ready before
        // car connect / Preview. Bank ON turns OFF first, then wireless
        // debugging, then shell binder (pairing) — only then proceed.
        if (BankMode.bankIntent(context) && source != "resume") {
            log("Shell ensureReady ($source): bank intent ON (203), wireless stays OFF, degraded")
            onResult("Bank mode ON — wireless OFF, shell stopped, ABA-safe. Tap Resume (wireless ON + restart shell) on home Wi-Fi when done banking. ($source)"); return }
        if (isRunning()) {
            log("Shell ensureReady ($source): shell running, wireless kept ON (200: wireless OFF kills shell, survival unproven)")
            log("Shell ensureReady ($source): already running, protected (no restart)"); onStep("Ready: shell running"); onResult("Shell service: already running ($source)"); return }
        if (BankMode.isOn(context)) {
            // Shell dead here (running returned above): wireless ON to start it.
            onStep("Waiting: turning Bank mode OFF (wireless debugging on to start shell)…")
            if (!BankMode.onCarConnected(context, shellRunning = false)) {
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
            if (isRunning()) onStep("Ready: shell + sound route")
            if (!isRunning()) {
                val b = blocker(context)
                log("Shell diagnose after start ($source): ${diagnoseDetail(context)}")
                // Auto re-pair flow when pairing is the blocker — phone
                // screens only, never pop Settings during car connect.
                if (b == Blocker.UNPAIRED && source != "connect") ShellPairing.start(context, openSettings = false)
                onResult(msg + "\n\n" + blockerText(b) + " ($source)")
            }
            else onResult("$msg ($source)")
        }
    }

    /** 203: verified Resume from Bank mode. Prechecks keep bank
     * intent on failure (wireless stays OFF, ABA-safe); explicit
     * Resume clears intent only when wireless is turned ON.
     * Whole-cycle retry 3x; visible steps; verify RUNNING. */
    fun resumeFromBank(context: Context, onStep: (String) -> Unit = {}, onResult: (String) -> Unit) {
        if (isRunning() && !flowBusy) { BankMode.setBankIntent(context, false)
            onResult("Shell service: already RUNNING — bank intent cleared"); return }
        val gen = beginFlow("Resume") ?: run {
            onResult("Resume already working ${flowElapsedSec()}s/90s (209) \u2014 tap Stop to cancel it first."); return }
        resumeFromBankInner(context, gen, flowStartedAt, onStep) { msg -> finishFlow(gen); onResult(msg) }
    }
    private fun resumeFromBankInner(context: Context, gen: Int, t0: Long, onStep: (String) -> Unit, onResult: (String) -> Unit) {
        if (!BankMode.canWrite(context)) {
            onResult("Resume needs the settings grant first: start shell once on home Wi-Fi (it grants it), or Settings > Developer options > Wireless debugging ON, then Start shell. Bank mode stays ON."); return }
        fun alive() = flowAlive(gen)
        // 207 wireless ON FIRST + verify, before any Wi-Fi wait.
        // 206 manual result: Resume sat in the Wi-Fi wait with
        // wireless still OFF (wlan+P2P misclassified, see
        // classifyWifi); turning wireless ON manually first was
        // the workaround. Explicit Resume = owner wants wireless
        // ON, so do it first, verify adb_wifi_enabled=1, log the
        // branch, only then wait for Wi-Fi (cancellable).
        onStep("Resume: turning wireless debugging ON first\u2026 (207)")
        ShellSpike.resetManager("Resume wireless-first (207: no stale pre-Bank ADB)")
        val wirelessOk = BankMode.set(context, false, shellRunning = false) && BankMode.wirelessOn(context)
        log("Shell resume branch (207): wireless-first ok=$wirelessOk detail=${BankMode.lastSetDetail} state=${wifiState(context)} $wifiDetail")
        if (!wirelessOk) {
            onResult("Resume failed: could not turn wireless ON (${BankMode.lastSetDetail}). Bank mode stays ON, wireless OFF. Upload diagnostics."); return }
        BankMode.setBankIntent(context, false)
        if (wifiState(context) != WifiState.CONNECTED) {
            log("Shell resume branch (207): wireless ON verified, waiting for Wi-Fi (Bank Stop cancels)")
            waitForWifi(context, onStep, gen = gen) { ok ->
                if (gen != flowGen) onResult("Resume stopped (cancelled while waiting for Wi-Fi, 207). Bank Stop = ABA-safe.")
                else if (ok) { log("Shell resume branch (207): Wi-Fi connected after wait, continuing Resume"); resumeAttempts(context, gen, t0, onStep, onResult) } // 209: same 90s deadline, no reset after Wi-Fi wait
                else onResult("Resume: wireless ON but no Wi-Fi connected after waiting \u2014 connect home/car Wi-Fi, then tap Resume again. Bank Stop for ABA-safe.")
            }; return }
        log("Shell resume branch (207): wireless ON verified + Wi-Fi CONNECTED, no wait")
        resumeAttempts(context, gen, t0, onStep, onResult)
    }

    /** 207: Resume attempts after wireless-first verify. */
    private fun resumeAttempts(context: Context, gen: Int, t0: Long, onStep: (String) -> Unit, onResult: (String) -> Unit) {
        fun alive() = gen == flowGen && System.currentTimeMillis() - t0 < 90_000
        fun attempt(n: Int) {
            if (!alive()) { onResult("Resume stopped (cancelled or 90s limit, 207). Bank Stop = ABA-safe; tap Resume on Wi-Fi to retry."); return }
            onStep("Resume $n/3: wireless ON verified, probing + starting shell\u2026 (up to ~90s total, Bank Stop cancels, 207)")
            ShellSpike.resetManager("Resume attempt $n (207: no stale pre-Bank ADB)")
            if (!BankMode.wirelessOn(context) && !BankMode.set(context, false, shellRunning = false)) {
                onResult("Resume failed: wireless turned OFF again (${BankMode.lastSetDetail}). Upload diagnostics."); return }
            onStep("Resume $n/3: probing shell (id)…")
            ShellSpike.connectAndProbe(context) { probe ->
                log("Shell resume probe $n/3: $probe")
                if (!alive()) { onResult("Resume stopped (cancelled or 90s limit, 207)."); return@connectAndProbe }
                onStep("Resume $n/3: starting shell…")
                ensureReady(context, "resume") { msg ->
                    if (!alive() && !isRunning()) onResult("Resume stopped (cancelled or 90s limit, 207). Upload diagnostics if it repeats.")
                    else if (isRunning()) onResult("Resume OK: shell RUNNING, wireless ON ($msg)")
                    else if (n < 3) { onStep("Resume $n/3 failed, retrying…"); attempt(n + 1) }
                    else onResult("Resume failed after 3 tries, wireless left ON: $msg Upload diagnostics.")
                }
            }
        }
        attempt(1)
    }

    /** Build 177: ensure shell AND auto-verify with connect+id
     * internally (owner had to click Shell spike manually in Preview).
     * If ensure fails but a route exists, probe id then retry once. */
    fun ensureReadyAndVerify(context: Context, source: String, onResult: (String) -> Unit) {
        ensureReady(context, source) { msg ->
            if (isRunning()) {
                // 197: never probe ADB after wireless OFF (ABA-safe):
                // probe/disconnect can kill the plain-launched shell.
                // Live binder ping in ensureReady is the verify.
                log("Shell auto-verify ($source): skipped, shell running (no ADB probe after wireless off, 197)")
                onResult("$msg; auto-verify binder OK ($source)")
            } else if (wifiState(context) == WifiState.CONNECTED) {
                log("Shell auto-verify ($source): ensure failed, probing id then retry")
                ShellSpike.connectAndProbe(context) { probe ->
                    log("Shell auto-verify probe ($source): $probe")
                    ensureReady(context, "$source-retry") { retry -> onResult("$retry ($source)") }
                }
            } else onResult(msg)
        }
    }

    /** Build 195: plain launch FIRST. 189 diagnostics proved plain
     * `CLASSPATH=... app_process ... &` started ShellServiceMain and
     * sent binder, while nohup/setsid wrapper echoed detached and
     * died silently on Samsung (stderr to /dev/null). Plain launch,
     * stderr/stdout to launch log, echo pid. Class name built from
     * parts so no literal target string sits in the shell cmdline. */
    const val SHELL_LOG = "/data/local/tmp/aionlink-shell.log"
    /** 196: timeout evidence — process alive? launch log tail? */
    fun dumpCommand(): String =
        "echo ---ps---; ps -A | grep -iE 'shellservice|app_process'; echo ---exit---; cat /data/local/tmp/aionlink-shell.exit 2>/dev/null; echo; echo ---log---; tail -40 $SHELL_LOG"
    /** 199: fresh launch log per launch (truncate+timestamp) so
     * stale lines can never masquerade as fresh evidence again
     * (197/198 dumps were byte-identical old log). */
    fun launchLogResetCommand(): String =
        "echo \"=== launch \$(date) ===\" > $SHELL_LOG; rm -f /data/local/tmp/aionlink-shell.exit"
    /** 199 fallback variant if plain launch shows no start line
     * in fresh log within ~4s: sh -c exec form. */
    fun fallbackShellCommand(sourceDir: String, pkg: String): String =
        "C=org.aionlink.open.ShellService; C=\${C}Main; " +
        "sh -c \"CLASSPATH=$sourceDir app_process /system/bin \$C $pkg; echo exit:\$? >/data/local/tmp/aionlink-shell.exit\" " +
        ">>$SHELL_LOG 2>&1 < /dev/null & echo fallback:\$!; echo holding-stream-continuous; while true; do echo hold-heartbeat; sleep 10; done"
    fun proofCommand(): String = "tail -40 $SHELL_LOG; echo ---ps---; ps -A | grep -iE 'shellservice|app_process'; echo ---exit---; cat /data/local/tmp/aionlink-shell.exit 2>/dev/null"
    fun plainShellCommand(sourceDir: String, pkg: String): String =
        "C=org.aionlink.open.ShellService; C=\${C}Main; " +
        "(CLASSPATH=$sourceDir app_process /system/bin \"\$C\" $pkg daemonize; echo exit:\$? >/data/local/tmp/aionlink-shell.exit) " +
        ">>$SHELL_LOG 2>&1 < /dev/null & echo plain:\$!"
    /** 197: truly detached launch. Plain `&` child stayed in the
     * adbd session: wireless OFF killed it (196 diag RUNNING ->
     * binder died). setsid = new session, survives adbd stop;
     * if the applet is missing on Samsung toybox, fall back plain
     * in the same command and log stderr (195 wrapper died silent
     * because stderr went to /dev/null and no fallback existed). */
    fun detachedShellCommand(sourceDir: String, pkg: String): String =
        "C=org.aionlink.open.ShellService; C=\${C}Main; " +
        "if command -v setsid >/dev/null 2>&1; then " +
        "setsid sh -c \"CLASSPATH=$sourceDir exec app_process /system/bin \$C $pkg\" " +
        ">>$SHELL_LOG 2>&1 < /dev/null & echo setsid:\$!; else " +
        "CLASSPATH=$sourceDir app_process /system/bin \"\$C\" $pkg " +
        ">>$SHELL_LOG 2>&1 < /dev/null & echo plain:\$!; fi"
    /** 197: NO pkill on fresh start. Audit: pkill killed a healthy
     * or still-launching shell when ping was transiently false.
     * A stale process only broadcasts in its first 10s; binder
     * dedupe keeps the first healthy binder, so no kill needed. */
    /** 199: plain launch primary again. Deep check vs official
     * docs: 197/198 setsid launches added ZERO lines to launch
     * log — process never reached main; setsid wrapper dies
     * silently on this Samsung (known since 195, reintroduced
     * 197). Wireless-off survival solved separately AFTER
     * binder works. Provider direct-pull (198) kept. */
    fun freshShellCommand(sourceDir: String, pkg: String): String =
        // 210: hold the ADB stream open CONTINUOUSLY (heartbeat
        // loop in the launch session, renewed every 10s, never
        // expires while wireless ON). 209 log: shell died every
        // ~20s exactly when sleep-15 ended and stream closed.
        plainShellCommand(sourceDir, pkg) + "; echo detach211-stream-closes; sleep 2; echo detach211-stream-closed"
    @Volatile private var dynamicReceiver: ShellBinderReceiver? = null
    /** Re-register binder callback dynamically: manifest receiver can
     * be missed after app update / stopped-package state. */
    fun registerBinderReceiver(context: Context) {
        if (dynamicReceiver != null) return
        try { val r = ShellBinderReceiver(); dynamicReceiver = r
            val f = android.content.IntentFilter(ACTION_BINDER)
            if (android.os.Build.VERSION.SDK_INT >= 33)
                context.applicationContext.registerReceiver(r, f, Context.RECEIVER_EXPORTED)
            else context.applicationContext.registerReceiver(r, f)
            log("Shell binder receiver re-registered (dynamic, exported)")
        } catch (e: Exception) { dynamicReceiver = null
            log("Shell binder receiver register FAILED ${e.javaClass.simpleName}: ${e.message}") }
    }
    /** 197: receiver is PERMANENT for app lifetime. Unregistering
     * after start/timeout/soundTest meant a late binder relied on
     * the manifest receiver only and could be missed. */
    fun unregisterBinderReceiver(context: Context) {
        log("Shell binder receiver kept registered (permanent, 197)")
        registerBinderReceiver(context)
    }
    fun start(context: Context, onResult: (String) -> Unit) = start(context, false, onResult)
    fun start(context: Context, autoRestart: Boolean, onResult: (String) -> Unit) {
        if (!autoRestart) { suppressAutoRestart = false; autoRestartAttempts = 0 }
        if (isRunning()) { log("Shell start: already running, protected (no restart)"); onResult("Shell service: already running"); return }
        pinnedPort(context) // clears stale pin, never arms (194)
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
        if (flowCancelling) { onResult("Shell service: stopping (209) — wait a moment, then tap Start / Resume"); return }
        synchronized(pending) {
            if (starting) { pending.add(onResult); return }
            starting = true
        }
        ensureWifi(context) { startInner(context) { msg ->
            val cbs = synchronized(pending) { starting = false; pending.toList().also { pending.clear() } }
            onResult(msg); cbs.forEach { it(msg) }
        } }
    }
    private fun startInner(context: Context, onResult: (String) -> Unit) {
        if (service != null && service!!.asBinder().pingBinder()) { releaseHotspot(); onResult("Shell service: already running"); return }; service = null; currentBinder = null
        status = "Shell service: starting via embedded shell..."
        registerBinderReceiver(context)
        val cmd = freshShellCommand(context.applicationInfo.sourceDir, context.packageName)
        pinnedPort(context)
        log("Shell start plain launch (199 plain primary, fresh log, proof check, no setsid, no pin-arm, no pkill) cmd=$cmd")
        // 199: pid echo is NOT proof (setsid echoed pid, process
        // never ran). Proof = fresh start line in truncated log
        // or binder. No proof in ~4s -> one fallback variant.
        val pidEchoed = java.util.concurrent.atomic.AtomicBoolean(false)
        val proof = java.util.concurrent.atomic.AtomicBoolean(false)
        val fellBack = java.util.concurrent.atomic.AtomicBoolean(false)
        fun launch(c: String, tag: String) {
            if (flowCancelling || (flowBusy && System.currentTimeMillis() > flowDeadline)) {
                log("Shell launch $tag skipped (209: cancelled/deadline)"); return }
            launchSent = true
            // 210: streaming hold — pid/heartbeat lines arrive live,
            // ADB lock released after open so proof/stop can run.
            ShellSpike.execHold(context, c) { line ->
                val pid = Regex("(?:plain|fallback):(\\d+)").find(line)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                if (pid > 0) { pidEchoed.set(true); launchedPid = pid
                    log("Shell launch exec tag=$tag pid=$pid holding-stream-continuous (210)") }
            }
        }
        ShellSpike.exec(context, launchLogResetCommand()) { ok, _ ->
            log("Shell launch log reset ok=$ok (199 fresh log)")
            launch(cmd, "plain")
        }
        Thread {
            for (i in 1..50) { // 209: 1s cancel checks, 50s binder wait
                if (service != null) { proof.set(true); break }
                if (flowCancelling || (flowBusy && System.currentTimeMillis() > flowDeadline)) {
                    log("Shell startInner stop (209: cancelled/90s deadline) i=$i"); break }
                Thread.sleep(1000)
                if (service == null && (i == 4 || i == 17) && !proof.get()) {
                    val tail = ShellSpike.execSyncNoQueue(context, proofCommand(), 6_000) // 209 bounded proof
                    if (tail != null && tail.contains("ShellServiceMain start")) {
                        proof.set(true); log("Shell launch proof: fresh start line in log (199)")
                    } else if (tail == null) {
                        log("Shell launch proof exec null (209: no fallback without evidence)")
                    } else if (i < 17) {
                        // Stream still held; proof exec may be skipped.
                        log("Shell launch proof pending hold-stream i=$i (209: one launch only)")
                    } else if (tail.contains("exit:") || (launchedPid > 0 && !tail.contains(launchedPid.toString()))) {
                        // 209: fallback ONLY on pid-dead proof.
                        log("Shell launch pid $launchedPid dead proof (209) tail=${tail.takeLast(300)} — fallback once")
                        ShellSpike.stopHold("pid-dead fallback (210)"); launchSent = false
                        if (fellBack.compareAndSet(false, true))
                            launch(fallbackShellCommand(context.applicationInfo.sourceDir, context.packageName), "fallback")
                    } else {
                        log("Shell launch pid $launchedPid alive, no binder yet (209: no duplicate launch) tail=${tail.takeLast(300)}")
                    }
                }
                // 209: no plain-retry duplicates; one plain + one
                // fallback only, clean retry is next Start tap.
            }
            if (!isRunning() && !flowCancelling) {
                val dump = ShellSpike.execSyncNoQueue(context, dumpCommand(), 6_000)
                log("Shell launch dump: ${dump?.takeLast(3000) ?: "execSync null"}")
            }
            val msg = if (isRunning()) "Shell service: RUNNING (own shell, no Shizuku)"
                      else "Shell service: binder not received in 50s — ${diagnoseDetail(context)}"
            launchSent = false
            if (!isRunning()) ShellSpike.stopHold("start failed, no binder (210)")
            status = msg; log("Shell start result: $msg"); releaseHotspot(); onResult(msg)
        }.start()
    }


    /** 200 survival variants. 199: plain shell RUNNING, wireless
     * OFF killed binder. Test each launch form honestly: fresh log,
     * binder, wireless OFF, wait 10s, ping, PASS/FAIL, wireless ON. */
    fun survivalCommand(variant: String, sourceDir: String, pkg: String): String {
        val base = "C=org.aionlink.open.ShellService; C=${'$'}{C}Main; "
        return when (variant) {
            "daemonize211" -> plainShellCommand(sourceDir, pkg) + "; sleep 2"
            "double-fork" -> base + "((CLASSPATH=$sourceDir app_process /system/bin \"${'$'}C\" $pkg daemonize >>$SHELL_LOG 2>&1 < /dev/null &) &); echo doublefork; sleep 2"
            "setsid-redirect" -> base + "setsid sh -c \"CLASSPATH=$sourceDir exec app_process /system/bin ${'$'}C $pkg daemonize\" >>$SHELL_LOG 2>&1 < /dev/null & echo setsid:\$!; sleep 2"
            "plain-hold" -> plainShellCommand(sourceDir, pkg) + "; echo holding-stream-continuous; sleep 20"
            "setsid-sleep" -> base + "CLASSPATH=$sourceDir setsid app_process /system/bin \"${'$'}C\" $pkg </dev/null >>$SHELL_LOG 2>&1 & echo setsid:${'$'}!; sleep 2"
            "nohup-sleep" -> base + "CLASSPATH=$sourceDir nohup app_process /system/bin \"${'$'}C\" $pkg </dev/null >>$SHELL_LOG 2>&1 & echo nohup:${'$'}!; sleep 2"
            "setsid-protect" -> base + "CLASSPATH=$sourceDir setsid app_process /system/bin \"${'$'}C\" $pkg protect </dev/null >>$SHELL_LOG 2>&1 & echo protect:${'$'}!; sleep 2"
            else -> plainShellCommand(sourceDir, pkg)
        }
    }
    val survivalVariants = listOf("daemonize211", "double-fork", "setsid-redirect", "plain-hold")
    @Volatile var survivalRunning = false
    /** 201: survival results persisted. 200 diag lost PASS/FAIL:
     * in-memory log capped 30 lines, duplicate binder lines evicted
     * them, and Wi-Fi loss mid-test left no record. Save each
     * variant result immediately (commit), diagnostics + Advanced
     * show last saved result even after app restart/incomplete. */
    fun survivalSummary(results: List<String>): String =
        "Shell survival results (202): " + if (results.isEmpty()) "none yet" else results.joinToString(" ")
    fun saveSurvival(context: Context, detail: String) {
        context.getSharedPreferences("shellsurvival", Context.MODE_PRIVATE).edit()
            .putString("detail", detail).putLong("at", System.currentTimeMillis()).commit()
    }
    fun survivalPersisted(context: Context): String {
        val p = context.getSharedPreferences("shellsurvival", Context.MODE_PRIVATE)
        val d = p.getString("detail", null) ?: return "Shell survival results (202): not run yet"
        val at = p.getLong("at", 0)
        return d + if (at > 0) " [saved " + java.time.Instant.ofEpochMilli(at) + "]" else ""
    }
    fun survivalTest(context: Context, onResult: (String) -> Unit) {
        if (survivalRunning) { onResult("Shell survival test already running"); return }
        if (!BankMode.canWrite(context)) { onResult("Shell survival test: start shell once first (needs settings write grant)"); return }
        setupProblem(context)?.let { onResult("Shell survival test: $it"); return }
        survivalRunning = true
        Thread {
            val results = mutableListOf<String>()
            try {
                suppressAutoRestart = true
                log("Shell survival test START (200) variants=$survivalVariants")
                saveSurvival(context, survivalSummary(listOf("STARTED")) + " variants=$survivalVariants")
                for (variant in survivalVariants) {
                    // 202: save progress BEFORE each step so a hang
                    // shows exactly where; execSync now bounded.
                    saveSurvival(context, survivalSummary(results) + " running=$variant")
                    // Stop any previous shell, wireless ON for launch.
                    BankMode.set(context, false, shellRunning = false)
                    Thread.sleep(2500)
                    ShellSpike.execSync(context, "pkill -f '[S]hellServiceMain'; echo killed", 12_000)
                    service = null; currentBinder = null
                    Thread.sleep(1000)
                    registerBinderReceiver(context)
                    ShellSpike.execSync(context, launchLogResetCommand(), 12_000)
                    val cmd = survivalCommand(variant, context.applicationInfo.sourceDir, context.packageName)
                    log("Shell survival [$variant] launch cmd=$cmd")
                    val out = ShellSpike.execSync(context, cmd, 15_000)
                    log("Shell survival [$variant] exec out=${out?.take(120)}")
                    var binder = false
                    for (i in 1..30) { if (isRunning()) { binder = true; break }; Thread.sleep(500) }
                    if (!binder) {
                        val tail = ShellSpike.execSync(context, proofCommand(), 12_000)
                        log("Shell survival [$variant] FAIL no binder freshLog=${tail?.takeLast(400)}")
                        results += "$variant=FAIL(no-binder)"
                        saveSurvival(context, survivalSummary(results) + " (incomplete, last=$variant no binder)")
                        continue
                    }
                    log("Shell survival [$variant] binder OK, wifi OFF via shell exec (211)")
                    saveSurvival(context, survivalSummary(results) + " running=$variant binder-ok wifi-off")
                    try{ service?.execShell("svc wifi disable") }catch(e:Exception){ log("wifi disable exec FAILED $e") }
                    Thread.sleep(15000)
                    val alive = isRunning()
                    log("Shell survival [$variant] ${if (alive) "PASS" else "FAIL"} binderAliveAfterWifiOff15s=$alive")
                    results += "$variant=${if (alive) "PASS" else "FAIL(died)"}"
                    saveSurvival(context, survivalSummary(results) + " (incomplete)")
                    try{ service?.execShell("svc wifi enable") }catch(e:Exception){ log("wifi enable exec FAILED $e") }; Thread.sleep(4000); BankMode.set(context, false, shellRunning = alive)
                    Thread.sleep(3000)
                }
            } catch (e: Exception) {
                log("Shell survival test FAILED ${e.javaClass.simpleName}: ${e.message}")
                results += "error=${e.javaClass.simpleName}"
            } finally {
                BankMode.set(context, false, shellRunning = isRunning())
                suppressAutoRestart = false
                survivalRunning = false
                val msg = "Shell survival test done (202): ${results.joinToString(" ")} — wireless left ON, Upload diagnostics"
                saveSurvival(context, survivalSummary(results) + " done")
                log(msg); status = msg; onResult(msg)
                if (!isRunning()) start(context) { log("Shell survival test restore start: $it") }
            }
        }.apply { isDaemon = true }.start()
    }

    fun stop(context: Context) {
        suppressAutoRestart = true
        log("Shell stop: explicit stop only — Bank mode never stops the shell (build 166)")
        try { service?.stop() } catch (_: Exception) { }
        ShellSpike.stopHold("explicit shell stop (210)")
        ShellSpike.exec(context, "pkill -f '[S]hellServiceMain'")
        service = null; currentBinder = null; shellAliveSince = 0; status = "Shell service: stopped"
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

    /** 198: single binder intake for broadcast AND provider
     * direct-pull. Broadcast sent x5 but receiver silent on
     * Samsung (197 diag); provider call is binder IPC direct
     * to app process, no broadcast delivery involved. */
    fun onBinderReceived(context: Context, binder: IBinder?, source: String) {
        if (binder == null) return
        // 210 binder spam stop: duplicates counted, logged once.
        // 209 log: intake/duplicate every 1-2s flooded 120-line log.
        val cur = ShellService.currentBinder
        if (cur != null && cur.pingBinder()) {
            if (++duplicateBinderCount == 1)
                log("Shell binder duplicate ignored (healthy binder kept, 197; further duplicates counted only, 210)")
            return
        }
        launchSent = false; duplicateBinderCount = 0
        log("Shell binder intake source=$source pkg=${context.packageName} binder=true (198)")
        ShellService.currentBinder = binder
        ShellService.service = IShizukuAudioService.Stub.asInterface(binder)
        val app = context.applicationContext
        try { binder.linkToDeath({
            // 197: only the CURRENT binder's death counts. A stale
            // process dying must not clear the healthy binder.
            if (ShellService.currentBinder !== binder) {
                ShellService.log("Shell stale binder died, healthy binder kept (197)"); return@linkToDeath
            }
            val aliveSec = ShellService.shellAliveSec()
            ShellService.service = null; ShellService.currentBinder = null; ShellService.shellAliveSince = 0
            // 210 restart cap: attempts reset ONLY after 120s alive.
            // 209 reset on every binder -> infinite 20s restart loop.
            if (aliveSec > 120) ShellService.resetAutoRestartAttempts()
            ShellService.status = "Shell service: died, restart needed"
            if (BankMode.bankIntent(app)) {
                ShellService.log("Shell binder died, bank intent ON (203): no auto-restart, wireless stays OFF until Resume")
            } else if (ShellService.suppressAutoRestartFlag()) {
                ShellService.log("Shell binder died after explicit stop, no auto-restart")
            } else if (!ShellService.shouldAutoRestart(ShellService.autoRestartAttemptsPublic())) {
                ShellService.log("Shell binder died, auto-restart cap reached (197) — Start shell manually on Wi-Fi")
            } else {
                val attempt = ShellService.nextAutoRestartAttempt()
                val delay = ShellService.autoRestartDelayMs(attempt)
                ShellService.totalRestarts++; ShellService.log("Shell binder died after ${aliveSec}s, auto-restart $attempt/3 in ${delay}ms (210 cap/backoff, total=${ShellService.totalRestarts})")
                Thread {
                    Thread.sleep(delay)
                    if (ShellService.isRunning() || BankMode.bankIntent(app)) return@Thread
                    // Wireless recovery: turn wireless back ON to
                    // restart (only when real Wi-Fi can carry adbd).
                    if (ShellService.wifiState(app) == ShellService.WifiState.CONNECTED)
                        BankMode.onCarConnected(app, shellRunning = false)
                    ShellService.start(app, autoRestart = true) { ShellService.log("Shell auto-restart result: $it") }
                }.apply { isDaemon = true }.start()
            }
        }, 0) } catch (_: Exception) {}
        ShellService.status = "Shell service: binder received"
        Thread { try { val r=ShellService.service?.prepareBankMode(app.packageName); ShellService.log("Shell grant WRITE_SECURE_SETTINGS via shell: $r canWrite=${BankMode.canWrite(app)}") } catch(e:Exception){ ShellService.log("Shell grant failed ${e.javaClass.simpleName}: ${e.message}") } }.apply{isDaemon=true}.start()
        ShellService.shellAliveSince = System.currentTimeMillis()
        ShellService.status = "Shell service: RUNNING (own shell, no Shizuku)"
        ShellService.log("Shell binder received: running shell protected")
        ShellService.log("Shell binder healthy check: running=${ShellService.isRunning()} (no pin-arm, 194)")
        Thread { Thread.sleep(20_000); ShellService.log("Shell detach211 proof +20s stream-closed binderAlive=${ShellService.isRunning()} aliveSec=${ShellService.shellAliveSec()} wifi=${ShellService.wifiState(app)}") }.apply{isDaemon=true}.start()
    
    }
}

class ShellBinderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!ShellService.isRunning()) ShellService.log("Shell binder broadcast received action=${intent.action} pkg=${context.packageName} (198)")
        ShellService.onBinderReceived(context, intent.getBundleExtra("bundle")?.getBinder("binder"), "broadcast")
    }
}

/** 198 direct-pull fallback: shell process calls this provider
 * with binder in extras; exported so shell uid can reach it. */
class ShellBinderProvider : ContentProvider() {
    override fun onCreate(): Boolean = true
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context ?: return null
        if (!ShellService.isRunning()) ShellService.log("Shell binder provider call method=$method arg=$arg (198)")
        if (method == "binder") {
            ShellService.onBinderReceived(ctx, extras?.getBundle("bundle")?.getBinder("binder") ?: extras?.getBinder("binder"), "provider")
            return Bundle().apply { putBoolean("ok", ShellService.isRunning()) }
        }
        return null
    }
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, v: android.content.ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(uri: Uri, v: android.content.ContentValues?, s: String?, a: Array<out String>?): Int = 0
}

/** Entry point run by app_process as shell uid. */
object ShellServiceMain {
    /** 200 setsid-protect variant: ignore hangup/term/pipe and try
     * moving own pid out of adbd cgroup (Shizuku starter moves,
     * Java-only). Every attempt logged; Samsung may refuse. */
    private fun protectSelf() {
        for (sig in listOf("HUP", "TERM", "PIPE")) {
            try {
                val cls = Class.forName("sun.misc.Signal")
                val handler = Class.forName("sun.misc.SignalHandler")
                val ign = handler.getField("SIG_IGN").get(null)
                cls.getMethod("handle", cls, handler).invoke(null, cls.getConstructor(String::class.java).newInstance(sig), ign)
                println("ShellServiceMain protect signal SIG$sig ignored"); System.out.flush()
            } catch (e: Exception) { println("ShellServiceMain protect signal SIG$sig FAILED: $e"); System.out.flush() }
        }
        val pid = android.os.Process.myPid()
        for (root in listOf("/acct", "/dev/cg2_bpf", "/sys/fs/cgroup", "/dev/memcg/apps")) {
            try {
                java.io.File("$root/cgroup.procs").appendText("$pid\n")
                println("ShellServiceMain protect cgroup $root OK pid=$pid"); System.out.flush()
            } catch (e: Exception) { println("ShellServiceMain protect cgroup $root FAILED: $e"); System.out.flush() }
        }
    }


    /** 211 self-daemonize: plain launch reaches main (proven),
     * then fork+setsid+fork escapes adbd session/process-group so
     * Wi-Fi disconnect / stream close cannot kill shell. Parent
     * exits, daemon orphaned to init, stdio to launch log. */
    private fun dlog(m:String){ try{java.io.File(ShellService.SHELL_LOG).appendText("daemonize211 $m pid=${android.os.Process.myPid()}\n")}catch(_:Throwable){} }
    private fun daemonize211(){
        try{
            val os=Class.forName("android.system.Os")
            fun fork():Int=os.getMethod("fork").invoke(null) as Int
            var pid=fork(); dlog("fork1 pid=$pid")
            if(pid>0){ dlog("parent exit child=$pid"); try{os.getMethod("_exit",Int::class.javaPrimitiveType).invoke(null,0)}catch(_:Throwable){}; System.exit(0) }
            try{ val sid=os.getMethod("setsid").invoke(null); dlog("setsid ok sid=$sid") }catch(t:Throwable){ dlog("setsid FAILED $t") }
            pid=fork(); dlog("fork2 pid=$pid")
            if(pid>0){ dlog("parent2 exit child=$pid"); try{os.getMethod("_exit",Int::class.javaPrimitiveType).invoke(null,0)}catch(_:Throwable){}; System.exit(0) }
            try{ os.getMethod("chdir",String::class.java).invoke(null,"/") }catch(_:Throwable){}
            try{ val fdCls=Class.forName("java.io.FileDescriptor")
                val open=os.methods.first{it.name=="open"&&it.parameterCount==3}
                val flags=Class.forName("android.system.OsConstants")
                fun c(n:String)=flags.getField(n).getInt(null)
                val logFd=open.invoke(null,ShellService.SHELL_LOG,c("O_WRONLY") or c("O_CREAT") or c("O_APPEND"),420)
                val nullFd=open.invoke(null,"/dev/null",c("O_RDONLY"),0)
                val dup2=os.methods.first{it.name=="dup2"}
                dup2.invoke(null,nullFd,0); dup2.invoke(null,logFd,1); dup2.invoke(null,logFd,2)
            }catch(t:Throwable){ dlog("stdio redirect FAILED $t") }
            dlog("daemon alive ppid-check setsid done")
            try{java.io.File("/data/local/tmp/aionlink-shell.pid").writeText("${android.os.Process.myPid()}")}catch(_:Throwable){}
            protectSelf()
        }catch(t:Throwable){ dlog("FAILED $t — continuing non-daemon") }
    }

    @JvmStatic fun main(args: Array<String>) {
        // 209: log BEFORE Looper, catch Throwable — a death here
        // used to leave zero evidence (pid echoed, ps empty).
        val pkg = args.firstOrNull() ?: "?"
        if (args.contains("daemonize")) daemonize211()
        println("ShellServiceMain start pid=${android.os.Process.myPid()} args=$pkg protect=${args.contains("protect")}"); System.out.flush()
        try { mainInner(args, pkg) } catch (t: Throwable) {
            System.err.println("ShellServiceMain FATAL pid=${android.os.Process.myPid()}: $t"); t.printStackTrace(); System.err.flush()
            try { java.io.File("/data/local/tmp/aionlink-shell.exit").writeText("exit:fatal $t\n") } catch (_: Throwable) {}
        }
    }
    private fun mainInner(args: Array<String>, pkg: String) {
        Looper.prepareMainLooper()
        if (args.contains("protect")) protectSelf()
        try {
            val at = Class.forName("android.app.ActivityThread")
            val systemContext = at.getMethod("systemMain").invoke(null)
                .let { at.getMethod("getSystemContext").invoke(it) } as Context
            val binder: IBinder = ShizukuAudioService(systemContext)
            val bundle = Bundle().apply { putBinder("binder", binder) }
            val intent = Intent(ShellService.ACTION_BINDER)
                .setPackage(pkg) // 196: explicit component bypassed dynamic receiver; package broadcast reaches both
                .putExtra("bundle", bundle)
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
            println("ShellServiceMain binder created, sending broadcast to $pkg"); System.out.flush()
            // Repeat: receiver may register a moment after launch.
            // 210: stop repeating once provider confirms binder
            // received (209: 5x broadcast+provider = spam/heat).
            for (delay in longArrayOf(0, 1500, 3000, 6000, 10000)) {
                if (delay > 0) Thread.sleep(1500)
                var delivered = false
                try {
                    val uri = Uri.parse("content://$pkg.shellbinder")
                    val res = systemContext.contentResolver.call(uri, "binder", pkg, Bundle().apply { putBundle("bundle", bundle) })
                    delivered = res?.getBoolean("ok") == true
                    println("ShellServiceMain provider call delay=$delay ok=$delivered"); System.out.flush()
                } catch (e: Exception) { println("ShellServiceMain provider call FAILED delay=$delay: $e"); System.out.flush() }
                if (delivered) break
                systemContext.sendBroadcast(intent)
                println("ShellServiceMain broadcast sent delay=$delay"); System.out.flush()
            }
        } catch (t: Throwable) { System.err.println("binder send failed: $t"); t.printStackTrace(); System.err.flush() }
        println("ShellServiceMain entering Looper pid=${android.os.Process.myPid()}"); System.out.flush()
        Looper.loop()
    }
}
