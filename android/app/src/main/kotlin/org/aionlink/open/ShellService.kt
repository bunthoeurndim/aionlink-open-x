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
    enum class WorkflowPath { SHELL_ON, LOOPBACK_RESTART, WIFI_START, ROAD_DEGRADED }
    /** Build170 owner workflow matrix: shell-on always wins; pinned
     * loopback next; real Wi-Fi start next; else connect degraded.
     * Entry (preview/car/auto/manual), wireless and Bank never hold. */
    fun workflowPath(shellOn:Boolean, wifiConnected:Boolean, pinned:Boolean): WorkflowPath = when {
        shellOn -> WorkflowPath.SHELL_ON
        pinned -> WorkflowPath.LOOPBACK_RESTART
        wifiConnected -> WorkflowPath.WIFI_START
        else -> WorkflowPath.ROAD_DEGRADED
    }

    /** Build 169 tcpip pin: binder dies on Wi-Fi disconnect AND
     * wireless-off (owner logs 168), so pin adbd TCP once per boot
     * while shell alive on real Wi-Fi; watchdog restarts shell via
     * 127.0.0.1:port with no Wi-Fi/mDNS. Security: unencrypted ADB
     * listener on all interfaces until reboot; authorized key still
     * required. Random high port, never 5555. */
    @Volatile var pinDetail: String = "tcpip pin: not armed this boot"
    fun pinPortValid(port: Int): Boolean = port in 20000..45000
    fun pinUsable(savedPort: Int, savedBoot: Int, boot: Int): Boolean =
        pinPortValid(savedPort) && savedBoot == boot && boot >= 0
    private fun bootCount(context: Context): Int = try {
        android.provider.Settings.Global.getInt(context.contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1)
    } catch (_: Exception) { -1 }
    fun pinnedPort(context: Context): Int {
        val p = context.getSharedPreferences("shellpin", Context.MODE_PRIVATE)
        val port = p.getInt("port", 0); val boot = p.getInt("boot", -2)
        if (pinUsable(port, boot, bootCount(context))) return port
        // Build175: stale pin (old boot / invalid) must not be trusted
        // or shown as pinnedPort while pinDetail says not armed.
        if (port != 0) { p.edit().clear().apply(); pinDetail = "tcpip pin: stale pin cleared (port=$port boot=$boot)"
            log("Shell $pinDetail") }
        return 0
    }
    fun clearPin(context: Context, why: String) {
        context.getSharedPreferences("shellpin", Context.MODE_PRIVATE).edit().clear().apply()
        pinDetail = "tcpip pin: cleared ($why)"; log("Shell $pinDetail")
    }
    @Volatile private var pinning = false
    fun isPinning(): Boolean = pinning
    /** Build190 permanent: pin BEFORE shell launch only. Pinning
     * after binder received restarts adbd and kills the shell
     * (diag30-32 regression). Never pin a running shell. */
    fun shouldPinBeforeShell(shellRunning: Boolean, pinned: Int, wifiConnected: Boolean): Boolean =
        !shellRunning && pinned == 0 && wifiConnected
    fun pinTcpipBeforeShell(context: Context): Int {
        if (!shouldPinBeforeShell(isRunning(), pinnedPort(context), wifiState(context) == WifiState.CONNECTED)) return pinnedPort(context)
        if (pinning) return 0
        pinning = true
        try {
            val port = 20000 + java.security.SecureRandom().nextInt(25001)
            log("Shell tcpip pin BEFORE shell: arming 127.0.0.1:$port (no binder to kill)")
            val reply = ShellSpike.tcpipPin(context, port)
            var listening = false
            for (i in 1..15) { Thread.sleep(1000)
                listening = try { java.net.Socket().use { it.connect(java.net.InetSocketAddress("127.0.0.1", port), 800); true } } catch (_: Exception) { false }
                if (listening) break }
            if (!listening) { pinDetail = "tcpip pin: FAILED before shell, normal start reply=$reply"; log("Shell $pinDetail"); return 0 }
            context.getSharedPreferences("shellpin", Context.MODE_PRIVATE).edit()
                .putInt("port", port).putInt("boot", bootCount(context)).apply()
            pinDetail = "tcpip pin: armed 127.0.0.1:$port this boot before shell (key required)"
            log("Shell $pinDetail reply=$reply"); return port
        } catch (e: Exception) { pinDetail = "tcpip pin: FAILED before shell ${e.javaClass.simpleName}: ${e.message}"; log("Shell $pinDetail"); return 0 }
        finally { pinning = false }
    }
    fun pinTcpip(context: Context) {
        if (isRunning()) { log("Shell tcpip pin skipped: shell running, protected (190)"); return }
        if (pinning || pinnedPort(context) != 0) { log("Shell tcpip pin skipped: $pinDetail"); return }
        pinning = true
        Thread {
            try {
                val port = 20000 + java.security.SecureRandom().nextInt(25001)
                log("Shell tcpip pin: arming 127.0.0.1:$port (adbd restart may drop binder; watchdog restarts via loopback)")
                val reply = ShellSpike.tcpipPin(context, port)
                var listening = false
                for (i in 1..15) { Thread.sleep(1000)
                    listening = try { java.net.Socket().use { it.connect(java.net.InetSocketAddress("127.0.0.1", port), 800); true } }
                                catch (_: Exception) { false }
                    if (listening) break }
                if (listening) {
                    context.getSharedPreferences("shellpin", Context.MODE_PRIVATE).edit()
                        .putInt("port", port).putInt("boot", bootCount(context)).apply()
                    pinDetail = "tcpip pin: armed 127.0.0.1:$port this boot (open ADB listener until reboot, key required)"
                    log("Shell $pinDetail reply=$reply")
                    if (!isRunning()) { // Build187: immediate loopback restart,
                        // NOT start() — that queued behind the 50s waiter
                        // single-flight and binder never returned (diag30).
                        registerBinderReceiver(context)
                        val ok = ShellSpike.execLoopback(context, port,
                            detachedShellCommand(context.applicationInfo.sourceDir, context.packageName))
                        log("Shell watchdog after pin: loopback restart ok=$ok, verifying binder")
                        for (i in 1..20) { if (isRunning()) break; Thread.sleep(500) }
                        log("Shell watchdog after pin: binder ${if (isRunning()) "RUNNING" else "not yet, waiter retries"}")
                    }
                } else { pinDetail = "tcpip pin: FAILED port $port not listening reply=$reply"; log("Shell $pinDetail") }
            } catch (e: Exception) { pinDetail = "tcpip pin: FAILED ${e.javaClass.simpleName}: ${e.message}"; log("Shell $pinDetail") }
            finally { pinning = false }
        }.apply { isDaemon = true; name = "shell-tcpip-pin" }.start()
    }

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

    /** Build 166: local hotspot start REMOVED (proven useless for
     * adbd, triggers Android turn-off-hotspot warning before car
     * P2P). Manual hotspot AP / connected Wi-Fi may still carry a
     * shell start; no network = fast blocker in start(). */
    fun ensureWifi(context: Context, onReady: () -> Unit) {
        if (isRunning()) { log("Shell wifi skipped: shell running, protected"); onReady(); return }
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
            " ${ShellSpike.lastExecDetail} blocker=${blocker(context)} $pinDetail pinnedPort=${pinnedPort(context)}"
    }

    fun blockerText(b: Blocker): String = when (b) {
        Blocker.READY -> "Shell ready."
        Blocker.DEV_OPTIONS_OFF -> "Blocker: Developer options are OFF. Turn them ON, then Wireless debugging ON."
        Blocker.WIRELESS_OFF -> "Blocker: Wireless debugging is OFF (adb_wifi_enabled=0). Open Developer options and turn Wireless debugging ON — if Bank mode is ON, turn Bank OFF instead."
        Blocker.UNPAIRED -> "Blocker: shell is NOT PAIRED (pairing key missing or adbd rejected it). Pairing flow opened: in Wireless debugging tap 'Pair device with pairing code', then come back to AionLink and enter the 6-digit code in the Pair dialog (notification optional)."
        Blocker.PORT_NOT_FOUND -> "Blocker: adbd port not found — no real Wi-Fi connection (Android does not advertise wireless debugging over local hotspot or car Wi-Fi Direct alone, proven 156–164). Connect to a real Wi-Fi network or hotspot AP once to start the shell; it stays alive on the road Bank mode keeps it alive."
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
        if (isRunning()) {
            if (!BankMode.isOn(context)) { BankMode.set(context, true, shellRunning = true); log("Shell ensureReady ($source): shell running, wireless debugging turned OFF (ABA-safe)") }
            log("Shell ensureReady ($source): already running, protected (no restart)"); onStep("Ready: shell running"); onResult("Shell service: already running ($source)"); return }
        if (pinnedPort(context) != 0) { onStep("Shell watchdog: restarting via pinned loopback port…")
            start(context) { onResult("$it ($source)") }; return }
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
            if (service != null) onStep("Ready: shell + sound route")
            if (service == null) {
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

    /** Build 177: ensure shell AND auto-verify with connect+id
     * internally (owner had to click Shell spike manually in Preview).
     * If ensure fails but a route exists, probe id then retry once. */
    fun ensureReadyAndVerify(context: Context, source: String, onResult: (String) -> Unit) {
        ensureReady(context, source) { msg ->
            if (isRunning()) {
                ShellSpike.connectAndProbe(context) { probe ->
                    log("Shell auto-verify ($source): $probe")
                    onResult("$msg; auto-verify ${if (probe.contains("uid=")) "id OK" else probe} ($source)")
                }
            } else if (pinnedPort(context) != 0 || wifiState(context) == WifiState.CONNECTED) {
                log("Shell auto-verify ($source): ensure failed, probing id then retry")
                ShellSpike.connectAndProbe(context) { probe ->
                    log("Shell auto-verify probe ($source): $probe")
                    ensureReady(context, "$source-retry") { retry -> onResult("$retry ($source)") }
                }
            } else onResult(msg)
        }
    }

    /** Build 170 owner workflow: shell must survive wireless+Wi-Fi
     * OFF. Root cause 169: app_process was child of adbd shell stream;
     * adbd death (wireless/Wi-Fi off) killed it. Detach with nohup+
     * setsid+redirect so shell process outlives adbd entirely. */
    /** Build189 diag32: spike id works, detached echo prints, binder
     * never arrives, stderr went to /dev/null so app_process death
     * was invisible. Redirect to a shell-writable log; markers in
     * ShellServiceMain + timeout ps/cat dump prove where it dies. */
    const val SHELL_LOG = "/data/local/tmp/aionlink-shell.log"
    fun detachedShellCommand(sourceDir: String, pkg: String): String =
        "nohup setsid sh -c 'CLASSPATH=$sourceDir app_process /system/bin " +
        "org.aionlink.open.ShellServiceMain $pkg' >>$SHELL_LOG 2>&1 < /dev/null & echo detached:\$!"
    /** Plain fallback if nohup/setsid applet missing/failing on
     * Samsung toybox (silent death before exec): direct app_process
     * background, same log. */
    fun plainShellCommand(sourceDir: String, pkg: String): String =
        "CLASSPATH=$sourceDir app_process /system/bin " +
        "org.aionlink.open.ShellServiceMain $pkg >>$SHELL_LOG 2>&1 < /dev/null & echo plain:\$!"
    /** Build175 fresh start: kill stale ShellServiceMain from older
     * APK (its binder broadcast goes nowhere / old code) before
     * launching ours. Bracket trick so pkill does not match itself. */
    fun freshShellCommand(sourceDir: String, pkg: String): String =
        "pkill -f '[S]hellServiceMain' 2>/dev/null; sleep 1; " + detachedShellCommand(sourceDir, pkg)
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
    fun unregisterBinderReceiver(context: Context) {
        dynamicReceiver?.let { try { context.applicationContext.unregisterReceiver(it) } catch (_: Exception) {} }
        dynamicReceiver = null
    }
    fun start(context: Context, onResult: (String) -> Unit) {
        suppressAutoRestart = false
        if (isRunning()) { log("Shell start: already running, protected (no restart)"); onResult("Shell service: already running"); return }
        val pinned = pinnedPort(context)
        if (pinned == 0 && service == null) setupProblem(context)?.let {
            status = "Shell service: setup needed"; onResult(it); return
        }
        val ws = wifiState(context)
        if (pinned == 0 && noNetworkBlocker(ws) && !lastConnectedWifi) {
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
        ensureWifi(context) { startInner(context) { msg ->
            val cbs = synchronized(pending) { starting = false; pending.toList().also { pending.clear() } }
            onResult(msg); cbs.forEach { it(msg) }
        } }
    }
    private fun startInner(context: Context, onResult: (String) -> Unit) {
        if (service != null && service!!.asBinder().pingBinder()) { releaseHotspot(); onResult("Shell service: already running"); return }; service = null
        status = "Shell service: starting via embedded shell..."
        registerBinderReceiver(context)
        val cmd = freshShellCommand(context.applicationInfo.sourceDir, context.packageName)
        Thread { val pinned = pinTcpipBeforeShell(context)
        log("Shell start detached (survives wireless/Wi-Fi off) pinned=$pinned")
        if (pinned != 0) { val ok = ShellSpike.execLoopback(context, pinned, cmd)
            log("Shell watchdog exec via loopback=$pinned ok=$ok")
            if (!ok) { // Build188: diag31 port still listening (connect=true
                // every attempt) but pin cleared, losing the only route.
                // Clear only when the pinned port is truly dead.
                val alive = try { java.net.Socket().use { it.connect(java.net.InetSocketAddress("127.0.0.1", pinned), 800); true } } catch (_: Exception) { false }
                if (alive) log("Shell tcpip pin kept: port $pinned still listening, exec retry via waiter")
                else clearPin(context, "loopback port dead")
                ShellSpike.exec(context, cmd) }
        } else ShellSpike.exec(context, cmd)
        }.apply { isDaemon = true; name = "shell-launch-190" }.start()
        Thread {
            // Build187: poll 500ms, retry every 4s via FRESH pin
            // (pin may arm mid-wait; captured pinned=0 sent retries
            // down dead normal exec). Max 25s, no 50s loop.
            var waited = 0
            while (service == null && waited < 25000) {
                Thread.sleep(500); waited += 500
                if (service == null && waited % 4000 == 0 && !pinning) {
                    // Build189: at 12s switch to plain launch (no
                    // nohup/setsid) in case that applet path dies.
                    val cmd = if (waited >= 12000) plainShellCommand(context.applicationInfo.sourceDir, context.packageName)
                              else detachedShellCommand(context.applicationInfo.sourceDir, context.packageName)
                    if (waited == 12000) log("Shell binder not yet 12s, plain launch fallback")
                    val freshPin = pinnedPort(context)
                    if (freshPin != 0) Thread { ShellSpike.execLoopback(context, freshPin, cmd) }.apply { isDaemon = true }.start()
                    else if (!ShellSpike.isExecRunning()) ShellSpike.exec(context, cmd)
                }
            }
            if (service == null) dumpShellLaunchLog(context)
            val msg = if (service != null) "Shell service: RUNNING (own shell, no Shizuku)"
                      else "Shell service: binder not received in 25s — ${diagnoseDetail(context)}"
            status = msg; log("Shell start result: $msg"); releaseHotspot(); onResult(msg)
        }.start()
    }

    /** Build189: on binder timeout, pull shell launch log + process
     * list into diagnostics so death point is visible, not guessed. */
    fun dumpShellLaunchLog(context: Context) {
        val cmd = "echo ---ps---; ps -A | grep -i shellservice; echo ---log---; tail -c 3000 $SHELL_LOG"
        try {
            val pinned = pinnedPort(context)
            val out = if (pinned != 0) {
                if (ShellSpike.execLoopback(context, pinned, cmd)) ShellSpike.lastLoopbackOutput else null
            } else ShellSpike.execSync(context, cmd)
            log("Shell launch dump: ${out?.take(3000) ?: "unavailable"}")
        } catch (e: Exception) { log("Shell launch dump FAILED ${e.javaClass.simpleName}: ${e.message}") }
    }

    fun stop(context: Context) {
        suppressAutoRestart = true
        log("Shell stop: explicit stop only — Bank mode never stops the shell (build 166)")
        try { service?.stop() } catch (_: Exception) { }
        ShellSpike.exec(context, "pkill -f ShellServiceMain")
        service = null; status = "Shell service: stopped"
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
        if (ShellService.service?.asBinder() === binder && ShellService.isRunning()) return
        ShellService.service = IShizukuAudioService.Stub.asInterface(binder)
        val app = context.applicationContext
        try { binder.linkToDeath({
            ShellService.service = null; ShellService.status = "Shell service: died, restart needed"
            // Spontaneous binder death: restart via current
            // network (real Wi-Fi / car P2P). Bank stop suppresses.
            if (ShellService.isPinning()) {
                ShellService.log("Shell binder died during pin-arm, pin thread restarts via loopback")
            } else if (!ShellService.suppressAutoRestartFlag()) {
                ShellService.log("Shell binder died, auto-restart via current network")
                ShellService.start(app) { ShellService.log("Shell auto-restart result: $it") }
            } else ShellService.log("Shell binder died after Bank stop, no auto-restart")
        }, 0) } catch (_: Exception) {}
        ShellService.status = "Shell service: binder received"
        Thread { try { val r=ShellService.service?.prepareBankMode(app.packageName); ShellService.log("Shell grant WRITE_SECURE_SETTINGS via shell: $r canWrite=${BankMode.canWrite(app)}") } catch(e:Exception){ ShellService.log("Shell grant failed ${e.javaClass.simpleName}: ${e.message}") } }.apply{isDaemon=true}.start()
        ShellService.log("Shell binder received: running shell protected")
        ShellService.log("Shell running protected: no pin-arm while binder alive (190)")
    }
}

/** Entry point run by app_process as shell uid. */
object ShellServiceMain {
    private fun mark(s: String) {
        try { java.io.File(ShellService.SHELL_LOG).appendText("main ${System.currentTimeMillis()} $s\n") } catch (_: Exception) {}
        System.err.println("ShellServiceMain $s")
    }
    @JvmStatic fun main(args: Array<String>) {
        mark("start args=${args.joinToString()}")
        Looper.prepareMainLooper()
        val pkg = args.firstOrNull() ?: run { mark("no pkg arg, exit"); return }
        try {
            val at = Class.forName("android.app.ActivityThread")
            val systemContext = at.getMethod("systemMain").invoke(null)
                .let { at.getMethod("getSystemContext").invoke(it) } as Context
            val binder: IBinder = ShizukuAudioService(systemContext)
            val bundle = Bundle().apply { putBinder("binder", binder) }
            val intent = Intent(ShellService.ACTION_BINDER)
                .setClassName(pkg, "org.aionlink.open.ShellBinderReceiver")
                .putExtra("bundle", bundle)
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
            mark("binder created, sending broadcast to $pkg")
            for (delay in listOf(0L, 1500L, 3000L, 6000L, 10000L)) {
                if (delay > 0) Thread.sleep(delay)
                systemContext.sendBroadcast(intent); mark("broadcast sent delay=$delay")
            }
            mark("broadcast sent x5, looping")
        } catch (e: Exception) { mark("FAILED ${e.javaClass.name}: ${e.message}\n${e.stackTraceToString().take(2000)}") }
        Looper.loop()
    }
}
