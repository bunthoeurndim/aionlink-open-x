package org.aionlink.open

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.app.ActivityOptions
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.Surface
import java.io.FileOutputStream

/**
 * Build 80: runs inside the Shizuku user-service process (shell uid).
 * Registers an audio-policy LOOPBACK mix through the hidden
 * AudioPolicy/AudioMix APIs (reflection: the classes live in
 * android.media.audiopolicy on newer Android, android.media before;
 * neither is public SDK). Matching playback is rerouted into the
 * loopback sink instead of the speaker — the same mechanism scrcpy's
 * audio forwarding uses — and the PCM is written to the app's pipe.
 *
 * Rules: empty uid list matches USAGE_MEDIA/GAME/UNKNOWN (all sound
 * the share-screen capture used to take); a uid list matches exactly
 * those apps, whatever usage they play with.
 *
 * Error codes returned to the app: -1 no context, -2 policy class
 * missing, -3 register refused, -4 sink not initialised, -5 other.
 * The app falls back to share-screen capture on any of them.
 */
class ShizukuAudioService(private val context: Context?) : IShizukuAudioService.Stub() {

    @Volatile private var running = false
    private var miniDisplay: VirtualDisplay? = null
    @Volatile private var keepAwake = false
    @Volatile private var keepGen = 0
    private var policy: Any? = null
    private var record: AudioRecord? = null
    private var writer: Thread? = null
    @Volatile private var lastErr = ""
    override fun lastError(): String = lastErr
    override fun prepareBankMode(pkg: String?): String {
        if (pkg.isNullOrBlank()) return "bad pkg"
        return try {
            for (cmd in listOf(
                arrayOf("pm", "grant", pkg, "android.permission.WRITE_SECURE_SETTINGS"),
                arrayOf("cmd", "appops", "set", pkg, "RECORD_AUDIO", "allow"),
                arrayOf("cmd", "appops", "set", "com.android.shell", "RECORD_AUDIO", "allow"))) {
                val p = Runtime.getRuntime().exec(cmd); p.waitFor()
            }
            "ok"
        } catch (e: Exception) { "${e.javaClass.simpleName}: ${e.message}" }
    }

    private fun installShellIdentity(): () -> Unit {
        return try {
            val atClass = Class.forName("android.app.ActivityThread")
            val at = atClass.getMethod("currentActivityThread").invoke(null) ?: return {}
            val boundField = atClass.getDeclaredField("mBoundApplication").apply { isAccessible = true }
            val bound = boundField.get(at) ?: return {}
            val appInfoField: java.lang.reflect.Field = bound.javaClass.getField("appInfo")
            val oldInfo = appInfoField.get(bound) as android.content.pm.ApplicationInfo
            val shellInfo = android.content.pm.ApplicationInfo(oldInfo).apply {
                packageName = "com.android.shell"; uid = android.os.Process.myUid()
            }
            appInfoField.set(bound, shellInfo)
            val restore: () -> Unit = { try { appInfoField.set(bound, oldInfo) } catch (_: Exception) { } }
            restore
        } catch (e: Exception) {
            lastErr = "identity ${e.javaClass.simpleName}: ${e.message}"
            val noop: () -> Unit = {}
            noop
        }
    }

    override fun start(uids: IntArray?, writeEnd: ParcelFileDescriptor?): Int {
        stop()
        val ctx = context ?: return -1
        if (writeEnd == null) return -5
        return try {
            // Build 103 root cause: sink AudioRecord init needs RECORD_AUDIO
            // appop for shell+app attribution (centuryplay setup step).
            for (cmd in listOf(
                arrayOf("cmd", "appops", "set", "com.android.shell", "RECORD_AUDIO", "allow"),
                arrayOf("cmd", "appops", "set", ctx.packageName, "RECORD_AUDIO", "allow"),
                arrayOf("pm", "grant", ctx.packageName, "android.permission.RECORD_AUDIO"))) {
                try { Runtime.getRuntime().exec(cmd).waitFor() } catch (_: Exception) { }
            }
            val ruleBuilderClass = hiddenClass("AudioMixingRule\$Builder") ?: return -2
            val mixBuilderClass = hiddenClass("AudioMix\$Builder") ?: return -2
            val policyBuilderClass = hiddenClass("AudioPolicy\$Builder") ?: return -2
            val ruleBuilder = ruleBuilderClass.getDeclaredConstructor().newInstance()
            // Build 100: addMixRule(int,Object) is the real API;
            // addRule(Object,int) never existed -> -5 every time.
            try {
                val role = hiddenClass("AudioMixingRule")?.getField("MIX_ROLE_PLAYERS")?.getInt(null) ?: 1
                ruleBuilderClass.getMethod("setTargetMixRole", Int::class.javaPrimitiveType)
                    .invoke(ruleBuilder, role)
            } catch (_: Exception) { }
            val addMixRule = ruleBuilderClass.getMethod("addMixRule", Int::class.javaPrimitiveType, Any::class.java)
            if (uids == null || uids.isEmpty()) {
                for (usage in intArrayOf(AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_GAME, AudioAttributes.USAGE_UNKNOWN)) {
                    val attrs = AudioAttributes.Builder().setUsage(usage).build()
                    addMixRule.invoke(ruleBuilder, RULE_MATCH_ATTRIBUTE_USAGE, attrs)
                }
            } else {
                for (uid in uids) addMixRule.invoke(ruleBuilder, RULE_MATCH_UID, Integer.valueOf(uid))
            }
            val rule = ruleBuilderClass.getMethod("build").invoke(ruleBuilder)
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(AacPump.SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                .build()
            val mixBuilder = mixBuilderClass.getDeclaredConstructor(rule.javaClass).newInstance(rule)
            mixBuilderClass.getMethod("setFormat", AudioFormat::class.java).invoke(mixBuilder, format)
            mixBuilderClass.getMethod("setRouteFlags", Int::class.javaPrimitiveType)
                .invoke(mixBuilder, ROUTE_FLAG_LOOP_BACK)
            val mix = mixBuilderClass.getMethod("build").invoke(mixBuilder)
            val shellCtx = try { ctx.createPackageContext("com.android.shell", 0) } catch (_: Exception) { ctx }
            val policyBuilder = policyBuilderClass.getDeclaredConstructor(Context::class.java).newInstance(shellCtx)
            policyBuilderClass.getMethod("addMix", mix.javaClass).invoke(policyBuilder, mix)
            val built = policyBuilderClass.getMethod("build").invoke(policyBuilder)
            val result = try {
                val m = AudioManager::class.java.getDeclaredMethod("registerAudioPolicyStatic", built.javaClass)
                m.isAccessible = true; m.invoke(null, built) as Int
            } catch (_: Exception) {
                val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                AudioManager::class.java.getMethod("registerAudioPolicy", built.javaClass)
                    .invoke(audioManager, built) as Int
            }
            if (result != 0) return -3
            policy = built
            // Build 105: sink attribution = process op-package; Android 16+
            // rejects shell uid + app package. Install shell identity.
            val restoreIdentity = installShellIdentity()
            val token = android.os.Binder.clearCallingIdentity()
            val sink = try {
                built.javaClass.getMethod("createAudioRecordSink", mix.javaClass)
                    .invoke(built, mix) as? AudioRecord
            } finally {
                android.os.Binder.restoreCallingIdentity(token)
                restoreIdentity()
            }
                ?: return -4.also { lastErr = "sink null"; stop() }
            if (sink.state != AudioRecord.STATE_INITIALIZED) { sink.release(); stop(); return -4 }
            record = sink
            sink.startRecording()
            running = true
            val out = FileOutputStream(writeEnd.fileDescriptor)
            writer = Thread({
                val chunk = ByteArray(4096)
                try {
                    while (running) {
                        val count = sink.read(chunk, 0, chunk.size)
                        if (count > 0) { out.write(chunk, 0, count); out.flush() }
                        else if (count < 0) break
                    }
                } catch (_: Exception) {
                    // Pipe closed by the app or sink stopped: session over.
                } finally {
                    try { out.close() } catch (_: Exception) { }
                    try { writeEnd.close() } catch (_: Exception) { }
                }
            }, "AionLink-shizuku-audio").apply { isDaemon = true; start() }
            0
        } catch (e: Exception) {
            val cause = (e as? java.lang.reflect.InvocationTargetException)?.cause ?: e
            lastErr = "${cause.javaClass.simpleName}: ${cause.message}"
            stop()
            -5
        }
    }

    /**
     * Build 82: mini-app display. Flags include the hidden TRUSTED bit
     * (1<<10) — the shell uid may set it, a normal app may not, and
     * without it Android refuses to launch another app on the display
     * (that refusal is what build 81 hit). Same flag set scrcpy's
     * new-display mode uses. Returns display id, or code|reason.
     */
    override fun createMiniAppDisplay(surface: Surface?, width: Int, height: Int, dpi: Int, pkg: String?): String {
        releaseMiniAppDisplay()
        val ctx = context ?: return "-1|no context"
        if (surface == null || pkg.isNullOrBlank()) return "-13|bad input"
        val display = try {
            val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                64 /* SUPPORTS_TOUCH */ or // no ROTATES_WITH_CONTENT: landscape locked (build 94)
                1024 /* TRUSTED */ or 2048 /* OWN_DISPLAY_GROUP */ or
                4096 /* ALWAYS_UNLOCKED */ or 16384 /* OWN_FOCUS */
            // Build 84: create as shell too — Android 17 refuses when
            // the context package (the app) does not match the owner
            // uid (shell): "packageName must match the owner uid".
            val shell = ctx.createPackageContext("com.android.shell", 0)
            shell.getSystemService(DisplayManager::class.java)
                .createVirtualDisplay("AionLink-miniapp", width, height, dpi, surface, flags)
                ?: return "-11|display refused"
        } catch (error: Exception) {
            return "-11|${error.javaClass.simpleName}: ${error.message}"
        }
        miniDisplay = display
        val displayId = display.display.displayId
        startKeepAwake(displayId)
        val intent = ctx.packageManager.getLaunchIntentForPackage(pkg)
            ?: run { releaseMiniAppDisplay(); return "-12|app not found" }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val options = ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle()

        // Build 83: launch AS SHELL. Build 82 launched wearing the app's
        // package name and Android refused (-12). scrcpy launches from a
        // shell-package context; try that first, then the hidden
        // activity-task manager with callingPackage=com.android.shell.
        val errors = StringBuilder()
        try {
            val shell = ctx.createPackageContext("com.android.shell", 0)
            shell.startActivity(intent, options)
            return displayId.toString()
        } catch (error: Exception) {
            errors.append("shellctx ${error.javaClass.simpleName}: ${error.message}; ")
        }
        try {
            val atmClass = Class.forName("android.app.ActivityTaskManager")
            val service = atmClass.getMethod("getService").invoke(null)
            val start = service.javaClass.methods.firstOrNull {
                it.name == "startActivity" && it.parameterTypes.any { t -> t == Intent::class.java }
            } ?: throw NoSuchMethodException("startActivity")
            // Build 85: fill slots BY TYPE. Android 17's signature has an
            // extra callingFeatureId String; build 84's fixed indexes put
            // the Intent in a String slot. First String = callingPackage
            // (shell), Intent = launch intent, Bundle = options, ints =
            // requestCode -1, flags 0, userId 0.
            val args = arrayOfNulls<Any>(start.parameterTypes.size)
            var stringSeen = 0
            var intSeen = 0
            start.parameterTypes.forEachIndexed { i, type ->
                when {
                    type == Intent::class.java -> args[i] = intent
                    type == android.os.Bundle::class.java -> args[i] = options
                    type == String::class.java -> { if (stringSeen == 0) args[i] = "com.android.shell"; stringSeen++ }
                    type == Int::class.javaPrimitiveType -> { args[i] = if (intSeen == 0) -1 else 0; intSeen++ }
                }
            }
            val result = start.invoke(service, *args) as? Int ?: -999
            if (result >= 0) return displayId.toString()
            errors.append("atm result $result; ")
        } catch (error: Exception) {
            val cause = (error as? java.lang.reflect.InvocationTargetException)?.cause ?: error
            errors.append("atm ${cause.javaClass.simpleName}: ${cause.message}; ")
        }
        releaseMiniAppDisplay()
        return "-12|$errors"
    }

    /**
     * Build 87: real input injection on the mini-app display (shell
     * may inject; accessibility gestures were slow and single-finger
     * in practice). MotionEvent.setDisplayId + InputManager
     * .injectInputEvent are hidden APIs, reached by reflection.
     */
    override fun injectTouch(displayId: Int, action: Int, ids: IntArray?, xs: FloatArray?, ys: FloatArray?, downTime: Long) {
        val ctx = context ?: return
        if (ids == null || xs == null || ys == null || ids.isEmpty()) return
        try {
            val props = Array(ids.size) { i ->
                MotionEvent.PointerProperties().apply {
                    id = ids[i]; toolType = MotionEvent.TOOL_TYPE_FINGER
                }
            }
            val coords = Array(ids.size) { i ->
                MotionEvent.PointerCoords().apply { x = xs[i]; y = ys[i]; pressure = 1f; size = 1f }
            }
            val event = MotionEvent.obtain(
                downTime, SystemClock.uptimeMillis(), action, ids.size,
                props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            try {
                MotionEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType)
                    .invoke(event, displayId)
            } catch (_: Exception) { }
            val inputManager = ctx.getSystemService(android.hardware.input.InputManager::class.java)
            inputManager.javaClass.getMethod("injectInputEvent",
                android.view.InputEvent::class.java, Int::class.javaPrimitiveType)
                .invoke(inputManager, event, 0)
            event.recycle()
        } catch (_: Exception) { }
    }

    /** Build 99: phone lock must not sleep the mini display.
     * IPowerManager.userActivity(displayId) every 4s from shell;
     * phone stays locked, screen off, no keyguard bypass. */
    private fun startKeepAwake(displayId: Int) {
        keepAwake = true
        val gen = ++keepGen
        Thread({
            try {
                val sm = Class.forName("android.os.ServiceManager")
                val binder = sm.getMethod("getService", String::class.java).invoke(null, "power")
                val stub = Class.forName("android.os.IPowerManager\$Stub")
                val pm = stub.getMethod("asInterface", android.os.IBinder::class.java).invoke(null, binder)
                val wake = pm.javaClass.methods.firstOrNull { it.name == "wakeUpWithDisplayId" }
                val act = pm.javaClass.methods.filter { it.name == "userActivity" }
                    .maxByOrNull { it.parameterTypes.size }
                var first = true
                while (keepAwake && gen == keepGen && miniDisplay != null) {
                    try {
                        val now = SystemClock.uptimeMillis()
                        // Build 102: wakeUpWithDisplayId(time, reason, details,
                        // opPackage, displayId) — build 99 swapped reason/display.
                        val state = try { miniDisplay?.display?.state ?: 1 } catch (_: Exception) { 1 }
                        if (wake != null && (first || state != android.view.Display.STATE_ON)) {
                            val a = arrayOfNulls<Any>(wake.parameterTypes.size); var ints=0; var strs=0
                            val intTotal = wake.parameterTypes.count { it==Int::class.javaPrimitiveType }
                            wake.parameterTypes.forEachIndexed { i,t -> when {
                                t==Int::class.javaPrimitiveType -> { a[i]=if(ints==intTotal-1) displayId else 2; ints++ }
                                t==Long::class.javaPrimitiveType -> a[i]=now
                                t==String::class.java -> { a[i]=if(strs==0) "AionLink" else "com.android.shell"; strs++ } } }
                            wake.invoke(pm, *a)
                        }
                        if (act != null) {
                            val a = arrayOfNulls<Any>(act.parameterTypes.size); var ints=0
                            act.parameterTypes.forEachIndexed { i,t -> when {
                                t==Int::class.javaPrimitiveType -> { a[i]=when(ints){0->displayId;1->2;else->0}; ints++ }
                                t==Long::class.javaPrimitiveType -> a[i]=now
                                t==Boolean::class.javaPrimitiveType -> a[i]=false } }
                            act.invoke(pm, *a)
                        }
                    } catch (e: Exception) { if (first) lastErr = "KEEP ${e.javaClass.simpleName}: ${e.message}" }
                    first = false
                    Thread.sleep(1000)
                }
            } catch (_: Exception) { }
        }, "AionLink-keepawake").apply { isDaemon = true; start() }
    }

    override fun releaseMiniAppDisplay() {
        keepAwake = false
        try { miniDisplay?.release() } catch (_: Exception) { }
        miniDisplay = null
    }

    override fun stop() {
        running = false
        record?.let { try { it.stop() } catch (_: Exception) { }; it.release() }
        record = null
        policy?.let { built ->
            try {
                val audioManager = context?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                if (audioManager != null) {
                    AudioManager::class.java.getMethod("unregisterAudioPolicy", built.javaClass)
                        .invoke(audioManager, built)
                }
            } catch (_: Exception) { }
        }
        policy = null
        writer = null
    }

    /** Shizuku calls this (transaction 16777115) when the service must die. */
    fun destroy() {
        stop()
        System.exit(0)
    }

    private fun hiddenClass(suffix: String): Class<*>? =
        try { Class.forName("android.media.audiopolicy.$suffix") }
        catch (_: ClassNotFoundException) {
            try { Class.forName("android.media.$suffix") } catch (_: ClassNotFoundException) { null }
        }

    private companion object {
        // AudioMixingRule constants (hidden API, verified in AOSP source).
        const val RULE_MATCH_ATTRIBUTE_USAGE = 0x1
        const val RULE_MATCH_UID = 0x1 shl 2
        // AudioMix.ROUTE_FLAG_LOOP_BACK: loop back instead of rendering.
        const val ROUTE_FLAG_LOOP_BACK = 0x1 shl 1
    }
}
