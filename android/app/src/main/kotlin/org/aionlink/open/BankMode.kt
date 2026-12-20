package org.aionlink.open

import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings

/** Build 101: Bank mode — debugging off so bank apps open, back on after. */
object BankMode {
    fun canWrite(context: Context): Boolean =
        context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    fun isOn(context: Context): Boolean =
        context.getSharedPreferences("bankmode", Context.MODE_PRIVATE).getBoolean("on", false)

    fun set(context: Context, on: Boolean): Boolean {
        if (!canWrite(context)) return false
        val r = context.contentResolver
        return try {
            if (on) {
                Settings.Global.putInt(r, Settings.Global.ADB_ENABLED, 0)
                Settings.Global.putInt(r, "adb_wifi_enabled", 0)
                Settings.Global.putInt(r, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0)
            } else {
                Settings.Global.putInt(r, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 1)
                Settings.Global.putInt(r, "adb_wifi_enabled", 1)
                // USB debugging stays OFF (bank + fork wireless-only).
            }
            context.getSharedPreferences("bankmode", Context.MODE_PRIVATE).edit().putBoolean("on", on).apply()
            true
        } catch (_: Exception) { false }
    }
}
