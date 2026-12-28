package org.aionlink.open

import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings

/**
 * Bank mode — wireless debugging off so bank apps open.
 * Build 166 (owner test 2026-12-25): shell running + USB/wireless
 * both OFF = ABA works, shell stays; wireless ON = ABA blocks.
 * Bank ON = wireless OFF (USB stays OFF), never stops shell.
 * Wireless ON only to start a dead shell. Only reboot kills shell.
 */
object BankMode {
    @Volatile var lastSetDetail: String = "not tried"
    fun canWrite(context: Context): Boolean =
        context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    /** Bank ON = wireless debugging OFF (what ABA detects). */
    fun isOn(context: Context): Boolean = try {
        Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", 0) == 0
    } catch (_: Exception) { false }

    /** Wireless debugging is enabled only to start a dead shell. */
    fun shouldEnableWireless(on: Boolean, shellRunning: Boolean): Boolean = !on // 200 keep ON running or not

    fun set(context: Context, on: Boolean, shellRunning: Boolean = false): Boolean {
        if (!canWrite(context)) { lastSetDetail="WRITE_SECURE_SETTINGS not granted (fresh install; shell grants it on start)"; return false }
        val r = context.contentResolver
        return try {
            // 197: write only on change — rewriting settings on
            // every Bank/car transition can restart adbd and kill
            // the shell child tied to its session.
            fun putIfChanged(key: String, v: Int) {
                if (Settings.Global.getInt(r, key, -1) != v) Settings.Global.putInt(r, key, v)
            }
            putIfChanged(Settings.Global.ADB_ENABLED, 0) // USB stays OFF
            // 200: wireless OFF kills plain-launched shell (199 diag:
            // RUNNING -> wireless OFF -> binder died). Until survival
            // variant proven, only explicit manual Bank ON (on=true)
            // writes wireless OFF, with honest warning. Bank OFF /
            // car paths keep wireless ON, running or not.
            if (on) {
                putIfChanged("adb_wifi_enabled", 0)
            } else {
                putIfChanged(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 1)
                putIfChanged("adb_wifi_enabled", 1)
            }
            val ok=isOn(context) == on
            lastSetDetail=if(ok) "ok wireless=${if(isOn(context)) "OFF" else "ON"}" else "write reverted by Android (no Wi-Fi STA?) wireless=${if(isOn(context)) "OFF" else "ON"}"
            ok
        } catch (e: Exception) { lastSetDetail="${e.javaClass.simpleName}: ${e.message}"; false }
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
    fun setManual(context: Context, on: Boolean, shellRunning: Boolean = false): Boolean {
        if (!set(context, on, shellRunning)) return false
        prefs(context).edit().putString("manual", if (on) "on" else "off").apply()
        return true
    }

    /** Car connected: wireless ON only if shell dead; running shell stays ABA-safe. */
    fun onCarConnected(context: Context, shellRunning: Boolean = false): Boolean {
        prefs(context).edit().remove("manual").apply()
        return if (canWrite(context)) set(context, false, shellRunning) else false
    }

    /** 200: car disconnected must NOT turn wireless OFF — that
     * kills the shell (199). Keep wireless ON until survival proven. */
    fun onCarDisconnected(context: Context): Boolean {
        prefs(context).edit().remove("manual").apply()
        return if (canWrite(context)) set(context, false, shellRunning = true) else false
    }
}
