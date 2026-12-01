package org.aionlink.open

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager

/**
 * Keeps the process, CPU and car sockets alive while car mode streams with the phone screen off. Type connectedDevice,
 * as validated by the 10-minute screen-off probe. The partial wake lock is bounded so a forgotten session cannot drain
 * the battery indefinitely; Stop or the car's disconnect ends it earlier.
 *
 * Build 71, issue 4 — the service ALSO declares the location type when the location permission is granted, so the
 * dashboard's GPS feed keeps flowing while the phone activity is backgrounded (the car display is active, the phone
 * screen is off). Before this the service was connectedDevice-only: on Android 10+ a backgrounded app's location
 * updates are throttled, and the dashboard's map dot froze and the speed meter read 0 while driving. The location
 * type is added only when ACCESS_FINE_LOCATION is actually granted — starting a location-type foreground service
 * without it throws, and the service must never die for that.
 */
class CarModeService : Service() {
    companion object {
        private const val CHANNEL = "aionlink-car-mode"
        private const val MAX_WAKE_MS = 4 * 60 * 60_000L
        @Volatile var running = false; private set

        fun start(context: Context) { context.startForegroundService(Intent(context, CarModeService::class.java)) }
        fun stop(context: Context) {
            if (!running) return
            val intent = Intent(context, CarModeService::class.java)
            context.stopService(intent)
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Car mode", NotificationManager.IMPORTANCE_LOW))
        val notification = Notification.Builder(this, CHANNEL).setContentTitle("AionLink: car mode")
            .setContentText("Sending the AionLink panel to the car; you can turn off the screen").setSmallIcon(android.R.drawable.ic_menu_upload)
            .setOngoing(true).build()
        try {
            // Build 71: location type only with the permission — without
            // it startForeground(LOCATION) throws SecurityException.
            val hasLocation = checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            val type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
                if (hasLocation) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
            startForeground(3, notification, type)
        } catch (_: RuntimeException) { stopSelf(); return START_NOT_STICKY }
        if (wakeLock == null) wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AionLink:car-mode").also { it.acquire(MAX_WAKE_MS) }
        running = true
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        wakeLock?.let { if (it.isHeld) it.release() }; wakeLock = null
        running = false
        super.onDestroy()
    }
}
