package org.aionlink.open

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.provider.Settings
import android.net.wifi.WifiManager

/**
 * Shizuku-style pairing: notification with code entry, pairing port
 * auto-discovered via mDNS (_adb-tls-pairing._tcp), settings opened
 * for the user. No manual port typing.
 */
object ShellPairing {
    const val ACTION_CODE = "org.aionlink.open.SHELL_PAIR_CODE"
    private const val CHANNEL = "shell-pairing"
    private const val NOTIF_ID = 4711
    @Volatile var pairingPort: Int = 0
    @Volatile var status: String = "Shell pairing: idle"
    private var discovery: NsdManager.DiscoveryListener? = null

    fun start(context: Context) {
        val app = context.applicationContext
        status = "Shell pairing: waiting for code (open Wireless debugging > Pair device with pairing code)"
        discover(app)
        notify(app, "Pair AionLink shell",
            "Tap Pair device with pairing code in Wireless debugging, then enter the 6-digit code here.", true)
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            app.startActivity(intent)
        } catch (_: Exception) { }
    }

    private var multicastLock: WifiManager.MulticastLock? = null
    private fun discover(context: Context) {
        try {
            val wifi = context.getSystemService(Context.WIFI_SERVICE) as WifiManager
            multicastLock = wifi.createMulticastLock("aionlink-pairing").apply {
                setReferenceCounted(false); acquire()
            }
        } catch (_: Exception) { }
        val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
        discovery?.let { try { nsd.stopServiceDiscovery(it) } catch (_: Exception) { } }
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) { }
            override fun onDiscoveryStopped(t: String) { }
            override fun onStartDiscoveryFailed(t: String, e: Int) { status = "Shell pairing: mDNS start failed $e" }
            override fun onStopDiscoveryFailed(t: String, e: Int) { }
            override fun onServiceLost(s: NsdServiceInfo) { }
            override fun onServiceFound(s: NsdServiceInfo) {
                nsd.resolveService(s, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(si: NsdServiceInfo, e: Int) { }
                    override fun onServiceResolved(si: NsdServiceInfo) {
                        pairingPort = si.port
                        status = "Shell pairing: pairing code dialog detected (port $pairingPort), enter code in notification"
                        notify(context, "Pairing code detected", "Enter the 6-digit code shown in Wireless debugging.", true)
                    }
                })
            }
        }
        discovery = listener
        try { nsd.discoverServices("_adb-tls-pairing._tcp", NsdManager.PROTOCOL_DNS_SD, listener) }
        catch (e: Exception) { status = "Shell pairing: mDNS failed ${e.message}" }
    }

    fun notify(context: Context, title: String, text: String, withInput: Boolean) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Shell pairing", NotificationManager.IMPORTANCE_HIGH))
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(title).setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setOngoing(withInput).setAutoCancel(!withInput)
        if (withInput) {
            val remote = RemoteInput.Builder("code").setLabel("6-digit pairing code").build()
            val pi = PendingIntent.getBroadcast(context, 1,
                Intent(ACTION_CODE).setPackage(context.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            builder.addAction(Notification.Action.Builder(null, "Enter pairing code", pi)
                .addRemoteInput(remote).build())
        }
        nm.notify(NOTIF_ID, builder.build())
    }
}

class ShellPairingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val code = RemoteInput.getResultsFromIntent(intent)?.getCharSequence("code")?.toString()?.trim().orEmpty()
        if (code.isEmpty()) return
        ShellPairing.notify(context, "Pairing...", "Code received, finding pairing port...", false)
        Thread {
            var waited = 0
            while (ShellPairing.pairingPort == 0 && waited < 30) {
                Thread.sleep(1000); waited++
            }
            val port = ShellPairing.pairingPort
            if (port == 0) {
                ShellPairing.status = "Shell pairing: pairing port not found via mDNS after 30s — use manual port+code, or keep pairing dialog open and retry"
                ShellPairing.notify(context, "Pairing port not found", ShellPairing.status, true)
                return@Thread
            }
            pairNow(context, port, code)
        }.start()
        return
    }
    private fun pairNow(context: Context, port: Int, code: String) {
        ShellPairing.status = "Shell pairing: pairing on port $port..."
        ShellSpike.pair(context, port, code) { result ->
            ShellPairing.status = result
            if (result.contains("paired OK")) {
                ShellSpike.connectAndProbe(context) { probe ->
                    ShellPairing.status = probe
                    ShellPairing.notify(context, "AionLink shell", probe, false)
                }
            } else ShellPairing.notify(context, "Pairing failed", result, true)
        }
    }
}
