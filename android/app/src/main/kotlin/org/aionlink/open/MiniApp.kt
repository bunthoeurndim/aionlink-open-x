package org.aionlink.open

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Build

/**
 * Build 81: mini-apps — a real installed app launched onto AionLink's
 * virtual display (the car screen, or the preview's copy of it), like
 * a super-app page. The app is not copied or faked; Android moves its
 * window to our display. Some apps refuse a secondary display or show
 * black (banking, DRM video); Google Maps is the first test.
 */
object MiniApp {
    const val GOOGLE_MAPS = "com.google.android.apps.maps"

    /** Display flags that let other apps live on our virtual display. */
    fun displayFlags(): Int {
        var flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
        // VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH (API 33): without it the
        // display reports no touch and some apps treat it as a TV.
        if (Build.VERSION.SDK_INT >= 33) flags = flags or 64
        return flags
    }

    /** Launch [pkg]'s main activity on [displayId]. False = not installed or refused. */
    fun launch(context: Context, displayId: Int, pkg: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            val options = ActivityOptions.makeBasic().setLaunchDisplayId(displayId)
            context.startActivity(intent, options.toBundle())
            true
        } catch (_: Exception) {
            false
        }
    }
}
