package org.aionlink.open

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.os.ParcelFileDescriptor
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
    private var policy: Any? = null
    private var record: AudioRecord? = null
    private var writer: Thread? = null

    override fun start(uids: IntArray?, writeEnd: ParcelFileDescriptor?): Int {
        stop()
        val ctx = context ?: return -1
        if (writeEnd == null) return -5
        return try {
            val ruleBuilderClass = hiddenClass("AudioMixingRule\$Builder") ?: return -2
            val mixBuilderClass = hiddenClass("AudioMix\$Builder") ?: return -2
            val policyBuilderClass = hiddenClass("AudioPolicy\$Builder") ?: return -2
            val ruleBuilder = ruleBuilderClass.getDeclaredConstructor().newInstance()
            val addRule = ruleBuilderClass.getMethod("addRule", Any::class.java, Int::class.javaPrimitiveType)
            if (uids == null || uids.isEmpty()) {
                for (usage in intArrayOf(AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_GAME, AudioAttributes.USAGE_UNKNOWN)) {
                    val attrs = AudioAttributes.Builder().setUsage(usage).build()
                    addRule.invoke(ruleBuilder, attrs, RULE_MATCH_ATTRIBUTE_USAGE)
                }
            } else {
                for (uid in uids) addRule.invoke(ruleBuilder, Integer.valueOf(uid), RULE_MATCH_UID)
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
            val policyBuilder = policyBuilderClass.getDeclaredConstructor(Context::class.java).newInstance(ctx)
            policyBuilderClass.getMethod("addMix", mix.javaClass).invoke(policyBuilder, mix)
            val built = policyBuilderClass.getMethod("build").invoke(policyBuilder)
            val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val register = AudioManager::class.java.getMethod("registerAudioPolicy", built.javaClass)
            val result = register.invoke(audioManager, built) as Int
            if (result != 0) return -3
            policy = built
            val sink = built.javaClass.getMethod("createAudioRecordSink", mix.javaClass)
                .invoke(built, mix) as? AudioRecord ?: return -4.also { stop() }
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
        } catch (_: Exception) {
            stop()
            -5
        }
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
