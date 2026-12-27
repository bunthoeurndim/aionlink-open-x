package org.aionlink.open

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.IBinder
import android.provider.Settings
import io.github.muntashirakon.adb.android.AdbMdns

/**
 * Shizuku-style pairing, pattern replicated from RikkaApps/Shizuku
 * AdbPairingService (GPL-3.0): a foreground service searches mDNS,
 * the discovered port is baked into the reply PendingIntent extra
 * (survives process death), code entry replies to the foreground
 * service, which pairs and reports by notification.
 */
object ShellPairing {
    @Volatile var status: String = "Shell pairing: idle"
    /** Build 167: discovered pairing port, read by the in-app PIN
     * dialog. Fresh installs may have notifications denied, so PIN
     * entry must not depend on the notification reply action. */
    @Volatile var port: Int = -1
    @Volatile var paired: Boolean = false
    @Volatile private var lastStartMs: Long = 0
    /** Build190 pair once: key present + no auth failure = already
     * paired, never show pairing notification again. Dedupe starts. */
    fun shouldStartPairing(keyPresent: Boolean, authFailed: Boolean, nowMs: Long, lastMs: Long): Boolean =
        (!keyPresent || authFailed) && nowMs - lastMs > 60000
    fun start(context: Context, openSettings: Boolean = true) {
        val now = System.currentTimeMillis()
        if (!shouldStartPairing(ShellSpike.keyState(context) == "present", ShellSpike.authFailed, now, lastStartMs)) {
            status = if (ShellSpike.keyState(context) == "present" && !ShellSpike.authFailed)
                "Shell pairing: already paired (pair once, reuse)" else "Shell pairing: already searching"
            ShellService.log(status); return
        }
        lastStartMs = now
        status = "Shell pairing: searching for pairing service..."
        port = -1; paired = false
        context.startForegroundService(Intent(context, ShellPairingService::class.java).setAction("start"))
        if (openSettings) try {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) { }
    }
    /** In-app PIN submit (build 167). Plain error if the pairing
     * dialog in Settings has not been opened/discovered yet. */
    fun submit(context: Context, code: String, onResult: (String) -> Unit) {
        val p = port
        if (code.length != 6 || !code.all { it.isDigit() }) {
            onResult("Enter the 6-digit code shown in Wireless debugging."); return
        }
        if (p <= 0) {
            onResult("Pairing dialog not found yet. In Developer options open Wireless debugging > Pair device with pairing code, wait for the code, then come back here."); return
        }
        status = "Shell pairing: pairing..."
        context.startForegroundService(Intent(context, ShellPairingService::class.java)
            .setAction("reply-code").putExtra("port", p).putExtra("code", code))
        onResult(status)
    }
    fun plainStatus(): String = when {
        paired -> "Paired. Starting shell..."
        port > 0 -> "Pairing code dialog found. Enter the 6-digit code below."
        else -> status
    }
}

class ShellPairingService : Service() {
    private var mdns: AdbMdns? = null
    private var started = false
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("shell-pairing", "Shell pairing", NotificationManager.IMPORTANCE_HIGH))
        try {
            (getSystemService(Context.WIFI_SERVICE) as WifiManager)
                .createMulticastLock("aionlink-pairing").apply { setReferenceCounted(false); acquire() }
        } catch (_: Exception) { }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = when (intent?.action) {
            "start" -> { startSearch(); searching() }
            "reply-code" -> {
                val code = intent.getStringExtra("code").orEmpty()
                val port = intent.getIntExtra("port", -1)
                if (port > 0 && code.isNotEmpty()) { onInput(code, port); working() }
                else { startSearch(); searching() }
            }
            "reply" -> {
                val code = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence("code")?.toString().orEmpty()
                val port = intent.getIntExtra("port", -1)
                if (port > 0 && code.isNotEmpty()) { onInput(code, port); working() }
                else { startSearch(); searching() }
            }
            "stop" -> { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); null }
            else -> return START_NOT_STICKY
        }
        if (notification != null) try { startForeground(4711, notification) } catch (_: Exception) {
            getSystemService(NotificationManager::class.java).notify(4711, notification)
        }
        return START_REDELIVER_INTENT
    }

    private fun startSearch() {
        if (started) return; started = true
        mdns = AdbMdns(this, AdbMdns.SERVICE_TYPE_TLS_PAIRING) { _, port ->
            if (port > 0 && port != ShellPairing.port) {
                ShellPairing.port = port
                ShellPairing.status = "Shell pairing: pairing code dialog detected (port $port)"
                getSystemService(NotificationManager::class.java).notify(4711, inputNotification(port))
            }
        }.also { it.start() }
    }

    private fun onInput(code: String, port: Int) {
        ShellSpike.pair(this, port, code) { result ->
            ShellPairing.status = result
            if (result.contains("paired OK")) {
                ShellPairing.paired = true
                ShellPairing.status = "Shell pairing: paired OK, starting shell..."
                ShellService.start(this) { msg ->
                    ShellPairing.status = msg; finish("AionLink shell", msg)
                }
            } else {
                ShellPairing.status = "Pairing failed: wrong or expired code. Open Pair device with pairing code again for a fresh code, then retry. ($result)"
                finish("Pairing failed", ShellPairing.status)
            }
        }
    }

    private fun finish(title: String, text: String) {
        stopForeground(STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java).notify(4711,
            Notification.Builder(this, "shell-pairing")
                .setSmallIcon(applicationInfo.icon)
        .setLargeIcon(android.graphics.BitmapFactory.decodeResource(resources, applicationInfo.icon))
                .setContentTitle(title).setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text)).build())
        mdns?.stop(); stopSelf()
    }

    private fun replyAction(port: Int): Notification.Action {
        val remote = RemoteInput.Builder("code").setLabel("6-digit pairing code").build()
        // Port baked into the intent extra, updated in place (Shizuku pattern).
        val pi = PendingIntent.getForegroundService(this, 1,
            Intent(this, ShellPairingService::class.java).setAction("reply").putExtra("port", port),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Action.Builder(null, "Enter pairing code", pi).addRemoteInput(remote).build()
    }

    private fun searching() = Notification.Builder(this, "shell-pairing")
        .setSmallIcon(applicationInfo.icon)
        .setLargeIcon(android.graphics.BitmapFactory.decodeResource(resources, applicationInfo.icon))
        .setContentTitle("Searching for pairing service")
        .setContentText("Open Wireless debugging > Pair device with pairing code")
        .build()

    private fun inputNotification(port: Int) = Notification.Builder(this, "shell-pairing")
        .setSmallIcon(applicationInfo.icon)
        .setLargeIcon(android.graphics.BitmapFactory.decodeResource(resources, applicationInfo.icon))
        .setContentTitle("Pairing code detected")
        .setContentText("Enter the 6-digit code shown in Wireless debugging.")
        .addAction(replyAction(port)).build()

    private fun working() = Notification.Builder(this, "shell-pairing")
        .setSmallIcon(applicationInfo.icon)
        .setLargeIcon(android.graphics.BitmapFactory.decodeResource(resources, applicationInfo.icon))
        .setContentTitle("Pairing...").build()

    override fun onDestroy() { mdns?.stop(); started = false; super.onDestroy() }
}
