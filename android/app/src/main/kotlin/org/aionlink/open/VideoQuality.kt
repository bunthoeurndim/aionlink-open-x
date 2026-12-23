package org.aionlink.open

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Owner's image-quality choice. HIGH encodes at the car's own screen size (sharper, more bitrate); COMPATIBLE keeps
 * the 1280x720 mode that 0.25–0.28 used in the vehicle, as a fallback if a car rejects the larger stream.
 */
enum class ProjectionMode { MIRROR, DASHBOARD, LITE }

class VideoQuality(context: Context) {
    private val preferences = context.getSharedPreferences("aionlink_video", Context.MODE_PRIVATE)
    private val mutableHigh = MutableStateFlow(preferences.getBoolean("high", true))
    val high = mutableHigh.asStateFlow()

    fun setHigh(value: Boolean) {
        preferences.edit().putBoolean("high", value).apply()
        mutableHigh.value = value
    }

    /**
     * Car mode sends AionLink's own dashboard or Android Auto (works with the screen off); otherwise the phone screen
     * is mirrored. On by default, together with [externalHeadunit], so a new phone starts with Android Auto.
     */
    private val mutableCarMode = MutableStateFlow(preferences.getBoolean("car_mode", true))
    val carMode = mutableCarMode.asStateFlow()

    /** Opt-in source for the next car session; never switches an active virtual display. */
    private val mutableExternalHeadunit = MutableStateFlow(preferences.getBoolean("external_headunit", true))
    val externalHeadunit = mutableExternalHeadunit.asStateFlow()

    fun setExternalHeadunit(value: Boolean) {
        preferences.edit().putBoolean("external_headunit", value).apply()
        mutableExternalHeadunit.value = value
    }

    fun setCarMode(value: Boolean) {
        preferences.edit().putBoolean("car_mode", value).apply()
        mutableCarMode.value = value
    }

    /** The three projection modes as one choice: MIRROR is the phone screen, DASHBOARD is AionLink's own panel,
     * LITE is Android Auto through OpenHeadunit Lite. The choice is the default for the next connection; while a
     * session is up it also applies to the next PLAY the car sends. */
    fun mode(): ProjectionMode = when {
        !mutableCarMode.value -> ProjectionMode.MIRROR
        mutableExternalHeadunit.value -> ProjectionMode.LITE
        else -> ProjectionMode.DASHBOARD
    }

    fun setMode(mode: ProjectionMode) {
        when (mode) {
            ProjectionMode.MIRROR -> setCarMode(false)
            ProjectionMode.DASHBOARD -> { setCarMode(true); setExternalHeadunit(false) }
            ProjectionMode.LITE -> { setCarMode(true); setExternalHeadunit(true) }
        }
    }

    /**
     * Background car watch: while on, a foreground service listens for the car's ICCOA advertisement and notifies
     * when the car is found, so the owner only has to type the code. Off by default; the watch needs the
     * notification permission to be useful and costs some battery while scanning.
     */
    private val mutableAutoWatch = MutableStateFlow(preferences.getBoolean("auto_watch", false))
    val autoWatch = mutableAutoWatch.asStateFlow()

    fun setAutoWatch(value: Boolean) {
        preferences.edit().putBoolean("auto_watch", value).apply()
        mutableAutoWatch.value = value
    }

    /**
     * Keep 30 fps when the phone is hot. Off by default: at SEVERE thermal state the bitrate halves
     * and one frame in two is drawn (15 fps). On: the bitrate still halves, but every frame is drawn.
     * The phone runs hotter and Android itself may still throttle the encoder, so this is best-effort.
     */
    private val mutableKeepFullFpsWhenHot = MutableStateFlow(preferences.getBoolean("keep_full_fps_when_hot", false))
    val keepFullFpsWhenHot = mutableKeepFullFpsWhenHot.asStateFlow()

    fun setKeepFullFpsWhenHot(value: Boolean) {
        preferences.edit().putBoolean("keep_full_fps_when_hot", value).apply()
        mutableKeepFullFpsWhenHot.value = value
    }

    /**
     * Reduce bass clipping: −3 dB before AAC encoding (mirror + Android Auto paths). Off by default:
     * the captured signal runs hot (peaks 88–100%) and the car's CarLink DSP clips heavy bass.
     * The toggle itself is the test — flip it on during a bass-heavy song. The car volume
     * compensates the 3 dB.
     */
    private val mutableReduceClipping = MutableStateFlow(preferences.getBoolean("reduce_bass_clipping", false))
    val reduceClipping = mutableReduceClipping.asStateFlow()

    fun setReduceClipping(value: Boolean) {
        preferences.edit().putBoolean("reduce_bass_clipping", value).apply()
        mutableReduceClipping.value = value
    }

    /**
     * Mute the phone while connected (build 55): dashboard and mirror sessions play on the
     * car, so the phone speaker is silenced for the session and the media volume is restored
     * when it ends. On by default. Lite is excluded — the phone is already silent there.
     * While muted, phone apps play no sound either; that is the point, but worth knowing.
     * Mirror-mode car sound still needs a car test to confirm the audio capture does not
     * follow the speaker volume.
     */
    // Build 152: shared across instances — the dashboard bridge and the
    // projection session hold different VideoQuality objects, so an
    // instance flow made the dashboard Auto-mute toggle write the pref
    // while the live session kept the old value.
    val mutePhoneWhenConnected = sharedMutePhoneWhenConnected.asStateFlow()

    init {
        sharedMutePhoneWhenConnected.value =
            preferences.getBoolean("mute_phone_when_connected", true)
    }

    fun setMutePhoneWhenConnected(value: Boolean) {
        preferences.edit().putBoolean("mute_phone_when_connected", value).apply()
        sharedMutePhoneWhenConnected.value = value
    }

    /**
     * Build 80: sound via Shizuku instead of the share-screen ask.
     * [shizukuSound] is the owner's toggle (kept even while Shizuku is
     * not running, so it works again after re-activation);
     * [shizukuSoundMode] ALL = every media sound to the car, APPS =
     * only [shizukuSoundApps] to the car, the rest on the phone.
     * All saved; the effective route is effectiveSoundRoute().
     */
    private val mutableShizukuSound = MutableStateFlow(preferences.getBoolean("shizuku_sound", false))
    val shizukuSound = mutableShizukuSound.asStateFlow()

    fun setShizukuSound(value: Boolean) {
        preferences.edit().putBoolean("shizuku_sound", value).apply()
        mutableShizukuSound.value = value
    }

    private val mutableShizukuSoundMode = MutableStateFlow(
        if (preferences.getString("shizuku_sound_mode", "ALL") == "APPS") ShizukuSoundMode.APPS
        else ShizukuSoundMode.ALL)
    val shizukuSoundMode = mutableShizukuSoundMode.asStateFlow()

    fun setShizukuSoundMode(value: ShizukuSoundMode) {
        preferences.edit().putString("shizuku_sound_mode", value.name).apply()
        mutableShizukuSoundMode.value = value
    }

    private val mutableShizukuSoundApps = MutableStateFlow(
        decodeSoundApps(preferences.getString("shizuku_sound_apps", null)))
    val shizukuSoundApps = mutableShizukuSoundApps.asStateFlow()

    fun setShizukuSoundApps(packages: Set<String>) {
        preferences.edit().putString("shizuku_sound_apps", encodeSoundApps(packages)).apply()
        mutableShizukuSoundApps.value = decodeSoundApps(encodeSoundApps(packages))
    }

    /** Re-read the watch flag (the background service can turn it off from a notification action). */
    fun refreshAutoWatch() {
        mutableAutoWatch.value = preferences.getBoolean("auto_watch", false)
    }

    companion object {
        private val sharedMutePhoneWhenConnected = MutableStateFlow(true)
    }
}
