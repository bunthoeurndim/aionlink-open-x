package org.aionlink.open

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import rikka.shizuku.Shizuku
import java.io.FileInputStream

/**
 * Build 80: app-side Shizuku sound. Status checks for the settings
 * toggle, the one-time permission request, and the capture itself:
 * bind the user service, hand it a pipe, encode AAC from the PCM it
 * writes (same AacPump the share-screen capture feeds).
 */
enum class ShizukuStatus { NOT_INSTALLED, NOT_RUNNING, NO_PERMISSION, READY }

object ShizukuAudio {
    const val PACKAGE = "moe.shizuku.privileged.api"
    const val PERMISSION_REQUEST_CODE = 80

    /**
     * Build 106: one version literal for every bind (bump with
     * versionCode), and a distinct tag per role. Shizuku identifies a
     * user service by tag (default: class name), so before this the
     * sound capture, mini-app and Bank-mode binds all shared ONE
     * service process and any close() with remove=true killed the
     * others. With distinct tags each role owns its process and
     * remove=true only destroys its own.
     */
    const val SERVICE_VERSION = 244

    /**
     * Build 231 A/V sync: owner reports mini-app sound 0.5-1 s late
     * vs picture. Build 108's -150 ms only covered sink+pipe age;
     * the receiver's own audio buffer (wfd_audio_latency=476 seen
     * in the 107-era RTSP log, never compensated) dominates. Total
     * -650 ms = 150 capture age + ~476 receiver + margin.
     * Build 241 (__30, car pure DeX, avOffsetMs=-650 in log,
     * wfd_audio_latency=476, AAC frames flowing): owner still
     * hears sound ~1 s late vs picture, so total -1650 ms
     * (-650 proven-in-log baseline + ~1000 residual). If now
     * early, back toward -1150 ms; if unchanged, receiver is
     * ignoring audio PTS and next lever is delaying video.
     */
    const val AUDIO_PTS_OFFSET_US = -1_650_000L
    const val TAG_AUDIO = "aionlink-audio"
    const val TAG_MINIAPP = "aionlink-miniapp"
    const val TAG_BANK = "aionlink-bank"

    /**
     * Build 107: last Shizuku sound outcome (start failure, pipe EOF
     * with the service's lastError(), or "none" after a clean start),
     * so the diagnostics export identifies the failure by itself.
     */
    @Volatile var lastSoundError: String = "none recorded"

    fun userServiceArgs(context: Context, tag: String, suffix: String): Shizuku.UserServiceArgs =
        Shizuku.UserServiceArgs(ComponentName(context, ShizukuAudioService::class.java))
            .daemon(false).tag(tag).processNameSuffix(suffix)
            .debuggable(false).version(SERVICE_VERSION)

    fun managerPackage(context: Context): String? {
        try { context.packageManager.getPackageInfo(PACKAGE, 0); return PACKAGE }
        catch (_: PackageManager.NameNotFoundException) { }
        // Stealth fork renames to moe.shizuku.privileged.api.<random>
        return try {
            context.packageManager.getInstalledPackages(0)
                .firstOrNull { it.packageName.startsWith("$PACKAGE.") }?.packageName
        } catch (_: Exception) { null }
    }

    /**
     * Build 112: ask Shizuku to start itself via its automation
     * broadcast (<manager>.START -> ManualStartReceiver, exported
     * for Tasker/MacroDroid). Start-on-boot does not restart
     * Shizuku when wireless debugging toggles back on
     * (owner-verified), so Bank OFF / car connect send this.
     * Returns false when no manager package is found.
     */
    fun requestStart(context: Context): Boolean {
        val pkg = managerPackage(context) ?: return false
        if (Shizuku.pingBinder()) return true
        // Build 115: Bank OFF has just re-enabled wireless
        // debugging; adbd/Shizuku's wireless start may not be
        // ready for the first broadcast, which then fails
        // silently and the owner had to tap Start. Retry the
        // START broadcast until the binder answers.
        val app = context.applicationContext
        Thread {
            for (delayMs in longArrayOf(0, 2000, 2000, 3000, 4000, 5000)) {
                if (delayMs > 0) Thread.sleep(delayMs)
                if (Shizuku.pingBinder()) break
                try {
                    app.sendBroadcast(
                        android.content.Intent("$pkg.START")
                            .setComponent(ComponentName(pkg, "moe.shizuku.manager.receiver.ManualStartReceiver"))
                            .addFlags(android.content.Intent.FLAG_INCLUDE_STOPPED_PACKAGES))
                } catch (_: Exception) { }
            }
        }.apply { isDaemon = true; name = "shizuku-start-retry" }.start()
        return true
    }

    fun status(context: Context): ShizukuStatus {
        if (ShellService.isRunning()) return ShizukuStatus.READY
        // Binder first: renamed (stealth) manager still delivers binder.
        if (Shizuku.pingBinder()) {
            return if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED)
                ShizukuStatus.READY else ShizukuStatus.NO_PERMISSION
        }
        if (managerPackage(context) == null) return ShizukuStatus.NOT_INSTALLED
        return ShizukuStatus.NOT_RUNNING
    }

    fun ready(context: Context): Boolean = status(context) == ShizukuStatus.READY

    /** Build 101: one-time grant for Bank mode via the user service. */
    fun prepareBankMode(context: Context, onResult: (String) -> Unit) {
        // Build 106: fire once, and unbind afterwards. The bank role
        // has its own tag/process now, so remove=true cannot kill a
        // live sound or mini-app session (build 105 deleted the unbind
        // entirely, leaking a connection on every Bank-mode tap).
        var done = false
        fun finish(result: String) { if (!done) { done = true; onResult(result) } }
        val args = userServiceArgs(context, TAG_BANK, "bank")
        lateinit var conn: ServiceConnection
        conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val result = try {
                    IShizukuAudioService.Stub.asInterface(binder).prepareBankMode(context.packageName)
                } catch (e: Exception) { "${e.javaClass.simpleName}: ${e.message}" }
                try { Shizuku.unbindUserService(args, conn, true) } catch (_: Exception) { }
                finish(result)
            }
            override fun onServiceDisconnected(name: ComponentName?) { }
        }
        try { Shizuku.bindUserService(args, conn) }
        catch (e: Exception) { finish("${e.javaClass.simpleName}: ${e.message}") }
    }

    /** Ask Shizuku for the one-time grant; [onResult] runs on the main thread. */
    fun requestPermission(onResult: (Boolean) -> Unit) {
        if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) { onResult(true); return }
        val listener = object : Shizuku.OnRequestPermissionResultListener {
            override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
                if (requestCode != PERMISSION_REQUEST_CODE) return
                Shizuku.removeRequestPermissionResultListener(this)
                onResult(grantResult == PackageManager.PERMISSION_GRANTED)
            }
        }
        Shizuku.addRequestPermissionResultListener(listener)
        Shizuku.requestPermission(PERMISSION_REQUEST_CODE)
    }
}

/**
 * One Shizuku capture session. [uids] empty = all media sound.
 * [onStarted] reports success/failure once the service answers;
 * failure means the caller should fall back to share-screen capture.
 */
class ShizukuAudioCapture(
    private val context: Context,
    private val uids: IntArray,
    private val onFrame: (ByteArray, Long) -> Unit,
    private val onError: (String) -> Unit,
    private val onLevel: (Int) -> Unit = {},
    private val reduceClipping: () -> Boolean = { false },
    private val onStarted: (Boolean) -> Unit,
) : AutoCloseable {

    @Volatile private var closed = false
    private var service: IShizukuAudioService? = null

    /**
     * Build 107: report an error once, enriched with the service's
     * lastError() (sink read code/state/bytes) when there is one, and
     * never after close(). Before, closing the capture stopped the
     * service first; the resulting pipe EOF raced pump.close() and
     * could surface as a spurious AUDIO_IN_FIN failure -- including
     * at the sound test's normal 5 s close.
     */
    private fun reportError(error: String) {
        if (closed) return
        val detail = try { service?.lastError().orEmpty() } catch (_: Exception) { "" }
        val message = if (detail.isEmpty() || error.contains(detail)) error
            else "$error $detail"
        ShizukuAudio.lastSoundError = message
        onError(message)
    }
    private var pump: AacPump? = null
    private var readEnd: ParcelFileDescriptor? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (closed) return
            val svc = IShizukuAudioService.Stub.asInterface(binder)
            service = svc
            try {
                val pipe = ParcelFileDescriptor.createPipe()
                readEnd = pipe[0]
                val result = svc.start(uids, pipe[1])
                pipe[1].close()
                if (result != 0) { reportError("SHIZUKU_START_$result"); onStarted(false); close(); return }
                val input = FileInputStream(pipe[0].fileDescriptor)
                pump = AacPump({ chunk, size ->
                    try {
                        var total = 0
                        while (total < size) {
                            val count = input.read(chunk, total, size - total)
                            if (count < 0) return@AacPump if (total > 0) total else -1
                            total += count
                            if (total >= 1024) break
                        }
                        total
                    } catch (_: Exception) { -1 }
                }, onFrame, { err -> reportError(err) }, onLevel, reduceClipping,
                    // Build 231: see AUDIO_PTS_OFFSET_US.
                    ptsOffsetUs = ShizukuAudio.AUDIO_PTS_OFFSET_US).also { it.start() }
                ShizukuAudio.lastSoundError =
                    "none (started) avOffsetMs=${ShizukuAudio.AUDIO_PTS_OFFSET_US / 1000}"
                onStarted(true)
            } catch (error: Exception) {
                reportError("SHIZUKU_${error.javaClass.simpleName}")
                onStarted(false)
                close()
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            if (!closed) reportError("SHIZUKU_DISCONNECTED")
        }
    }

    fun start() {
        val own = ShellService.service
        if (own != null) connection.onServiceConnected(null, own.asBinder())
        else Shizuku.bindUserService(
            ShizukuAudio.userServiceArgs(context, ShizukuAudio.TAG_AUDIO, "audio"),
            connection)
    }

    override fun close() {
        if (closed) return
        closed = true
        // Build 107: stop the pump before the service/pipe, so the
        // EOF caused by our own stop is never reported as an error.
        pump?.close(); pump = null
        try { service?.stop() } catch (_: Exception) { }
        service = null
        try { readEnd?.close() } catch (_: Exception) { }
        readEnd = null
        // remove=true destroys only the audio-tagged process (build 106).
        try { Shizuku.unbindUserService(
            ShizukuAudio.userServiceArgs(context, ShizukuAudio.TAG_AUDIO, "audio"),
            connection, true) } catch (_: Exception) { }
    }
}
