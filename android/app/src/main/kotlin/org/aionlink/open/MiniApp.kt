package org.aionlink.open

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Surface
import rikka.shizuku.Shizuku

/**
 * Build 82: mini-apps — a real installed app (Google Maps first) on a
 * trusted virtual display the Shizuku service creates on our surface:
 * the car encoder surface in the car, the preview's SurfaceView on the
 * phone. Build 81 tried without Shizuku and Android refused: a normal
 * app may not launch another app on a display it created.
 */
object MiniApp {
    const val GOOGLE_MAPS = "com.google.android.apps.maps"
    const val WIDTH = 1920
    const val HEIGHT = 960

    /** Plain-words reason mini-apps cannot open right now, or null when ready. */
    fun blockedReason(context: Context): String? = when (ShizukuAudio.status(context)) {
        ShizukuStatus.READY -> null
        ShizukuStatus.NOT_INSTALLED -> "Mini-app needs Shizuku — install it from the Play Store, start it, then try again"
        ShizukuStatus.NOT_RUNNING -> "Mini-app needs Shizuku running — open Shizuku and start it, then try again"
        ShizukuStatus.NO_PERMISSION -> "Mini-app needs Shizuku permission — turn on the Shizuku sound toggle in AionLink settings once to grant it"
    }
}

/**
 * One mini-app session: bind the Shizuku service, ask it to create the
 * trusted display on [surface] and launch [pkg]. [onResult] runs on the
 * main thread with the display id, or -1 plus a plain-words error.
 */
class MiniAppHost(
    private val context: Context,
    private val surface: Surface,
    private val pkg: String,
    private val onResult: (Int, String?) -> Unit,
) : AutoCloseable {

    @Volatile private var closed = false
    private var service: IShizukuAudioService? = null
    private val main = Handler(Looper.getMainLooper())

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (closed) return
            val svc = IShizukuAudioService.Stub.asInterface(binder)
            service = svc
            Thread {
                val raw = try {
                    svc.createMiniAppDisplay(surface, MiniApp.WIDTH, MiniApp.HEIGHT, CarModeDisplay.DENSITY, pkg)
                } catch (error: Exception) { "-13|${error.javaClass.simpleName}: ${error.message}" }
                if (closed) return@Thread
                val displayId = raw?.substringBefore('|')?.toIntOrNull() ?: -13
                val reason = raw?.substringAfter('|', "")?.takeIf { it.isNotBlank() }
                main.post {
                    if (displayId >= 0) onResult(displayId, null)
                    else onResult(-1, "Maps could not open (code $displayId) ${reason ?: ""} — screenshot this for Muse")
                }
            }.start()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            if (!closed) main.post { onResult(-1, "Shizuku stopped — mini-app closed") }
        }
    }

    fun start() {
        val args = Shizuku.UserServiceArgs(ComponentName(context, ShizukuAudioService::class.java))
            .daemon(false)
            .processNameSuffix("audio")
            .debuggable(false)
            .version(1)
        Shizuku.bindUserService(args, connection)
    }

    override fun close() {
        if (closed) return
        closed = true
        try { service?.releaseMiniAppDisplay() } catch (_: Exception) { }
        service = null
        try {
            Shizuku.unbindUserService(
                Shizuku.UserServiceArgs(ComponentName(context, ShizukuAudioService::class.java))
                    .daemon(false).processNameSuffix("audio").debuggable(false).version(1),
                connection, true)
        } catch (_: Exception) { }
    }
}
