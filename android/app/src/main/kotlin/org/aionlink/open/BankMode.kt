package org.aionlink.open

import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings

/**
 * Bank mode — debugging off so bank apps open, back on for Shizuku.
 *
 * Build 111 (owner-verified chain): ABA Mobile detects the
 * running Shizuku server itself as "screen sharing" — it blocks
 * with Shizuku running even when AionLink is force-stopped, and
 * works once Shizuku stops. So Bank ON turns wireless debugging
 * OFF, which stops Shizuku; car connect turns it back ON and
 * Shizuku auto-starts (owner has Start on boot ON in Shizuku).
 * Build 109 (owner's design):
 * Bank mode is ON by default. When the
 * car connects it turns OFF automatically (wireless debugging back
 * on for Shizuku; USB debugging stays off), and when the car
 * disconnects it turns back ON — after the session's sharing
 * surfaces are already closed, so nothing is being shared while
 * debugging is hidden. A manual tap is a dynamic override: it
 * applies immediately and holds until the next car connect or
 * disconnect, when automatic control resumes. That covers the
 * reboot case (Shizuku dead, debugging off): tap Bank mode OFF,
 * start Shizuku via wireless debugging, and the next car session
 * returns control to automatic.
 *
 * State is read back from the real settings, never from a saved
 * preference, and set() only reports success when the read-back
 * matches what was written.
 */
object BankMode {
    fun canWrite(context: Context): Boolean =
        context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    /** Bank ON: USB + wireless debugging + developer options off.
     *  Wireless off stops Shizuku, which ABA requires. */
    fun isOn(context: Context): Boolean {
        val r = context.contentResolver
        return try {
            Settings.Global.getInt(r, Settings.Global.ADB_ENABLED, 0) == 0 &&
                Settings.Global.getInt(r, "adb_wifi_enabled", 0) == 0
        } catch (_: Exception) { false }
    }

    fun set(context: Context, on: Boolean): Boolean {
        if (!canWrite(context)) return false
        val r = context.contentResolver
        return try {
            if (on) {
                // Build 159: road port listener dies with adbd;
                // property kept, re-arms on Bank OFF. Never silent.
                ShellService.onBankOn()
                Settings.Global.putInt(r, Settings.Global.ADB_ENABLED, 0)
                // Wireless off stops adbd and the Shizuku server;
                // ABA blocks while Shizuku runs, so this is required.
                Settings.Global.putInt(r, "adb_wifi_enabled", 0) // keep dev options on (ABA allows)
            } else {
                Settings.Global.putInt(r, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 1)
                Settings.Global.putInt(r, "adb_wifi_enabled", 1)
                Settings.Global.putInt(r, Settings.Global.ADB_ENABLED, 0)
                // USB debugging stays OFF (bank + fork wireless-only).
            }
            // Verified: success only when the real settings match.
            isOn(context) == on
        } catch (_: Exception) { false }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences("bankmode", Context.MODE_PRIVATE)

    /** The owner's manual override, or null when automatic control is in charge. */
    fun manualOverride(context: Context): Boolean? =
        when (prefs(context).getString("manual", null)) {
            "on" -> true
            "off" -> false
            else -> null
        }

    /** Manual adjustment: apply now, hold until the next car transition. */
    fun setManual(context: Context, on: Boolean): Boolean {
        if (!set(context, on)) return false
        prefs(context).edit().putString("manual", if (on) "on" else "off").apply()
        return true
    }

    /** Car connected: automatic control resumes, Bank mode OFF for Shizuku. */
    fun onCarConnected(context: Context): Boolean {
        prefs(context).edit().remove("manual").apply()
        return if (canWrite(context)) set(context, false) else false
    }

    /** Car disconnected (sharing already stopped): Bank mode back ON. */
    fun onCarDisconnected(context: Context): Boolean {
        prefs(context).edit().remove("manual").apply()
        return if (canWrite(context)) set(context, true) else false
    }
}
