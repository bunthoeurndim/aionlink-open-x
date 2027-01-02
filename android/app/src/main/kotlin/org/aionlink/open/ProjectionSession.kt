package org.aionlink.open

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.ComponentName
import android.media.AudioManager
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.WindowManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.aionlink.iccoa.ExperimentalAuthCrypto
import org.aionlink.iccoa.UCarFrameWriter
import org.aionlink.projection.TsRtpStreamer
import org.aionlink.projection.UibcEvent
import org.aionlink.projection.UibcMapper
import org.aionlink.projection.UibcMediaKeys
import org.aionlink.projection.UibcServer
import org.aionlink.projection.WfdFormats
import org.aionlink.projection.WfdPlay
import org.aionlink.projection.WfdSource
import org.aionlink.projection.WfdStatus
import org.aionlink.wifi.CarFrame
import org.aionlink.wifi.ControlChannelStatus
import org.aionlink.wifi.SessionControlServer
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetSocketAddress

data class StreamStatus(val stage: String = "IDLE", val detail: String = "", val accessUnits: Long = 0,
                        val datagrams: Long = 0, val audioFrames: Long = 0, val audio: String = "IDLE",
                        val fps: Long = 0, val slowWrites: Int = 0)
data class TouchStatus(val stage: String = "IDLE", val events: Int = 0, val injected: Int = 0, val outside: Int = 0,
                        val frameWidth: Int = 0, val frameHeight: Int = 0, val keys: Int = 0, val customKeys: Int = 0,
                        val rawBytes: Long = 0, val decryptFailures: Int = 0)

/**
 * Post-AUTH session observed in Samsung: phone-side CONTROL listener (57219), passive MEDIA (57229) and
 * SENSOR (57239) listeners, UIBC touch input (4321) and a Wi-Fi Display source (RTSP 7236, RTP server port
 * 15550). Video/audio come from the owner-approved MediaProjection. Status values are exported without
 * addresses, keys, coordinates or payloads.
 */
class ProjectionSession(private val context: Context, private val savings: PhoneSavings, private val event: (String) -> Unit,
    private val onSessionClosedByCar: () -> Unit = {}) {
    private companion object {
        const val MAX_LOGGED_FRAMES = 40
        /** The car asked to end the session (drive over, CarLink closed). */
        const val CAR_REQUESTED_DISCONNECT = "COCHE_PIDIO_DESCONEXION"
        /** One frame at 30 fps is 33 ms; a TCP write this slow means the link or the car is holding the stream back. */
        const val SLOW_WRITE_MS = 50L
    }
    private val mutableControl = MutableStateFlow(ControlChannelStatus())
    val control = mutableControl.asStateFlow()
    private val mutableAux = MutableStateFlow("MEDIA IDLE • SENSOR IDLE")
    val auxiliary = mutableAux.asStateFlow()
    private val mutableRtsp = MutableStateFlow(WfdStatus())
    val rtsp = mutableRtsp.asStateFlow()
    private val mutableStream = MutableStateFlow(StreamStatus())

    /** Build 73: true while this session has the phone media volume muted
     * (the home screen shows it, so the state is visible, not silent). */
    private val mutablePhoneMuted = MutableStateFlow(false)
    val phoneMuted = mutablePhoneMuted.asStateFlow()
    val stream = mutableStream.asStateFlow()
    private val mutableTouch = MutableStateFlow(TouchStatus())
    val touch = mutableTouch.asStateFlow()
    private val main = Handler(Looper.getMainLooper())
    val quality = VideoQuality(context)
    @Volatile private var controlServer: SessionControlServer? = null
    @Volatile private var mediaServer: SessionControlServer? = null
    @Volatile private var sensorServer: SessionControlServer? = null
    @Volatile private var uibcServer: UibcServer? = null
    @Volatile private var source: WfdSource? = null
    @Volatile private var encoder: ScreenEncoder? = null
    @Volatile private var carDisplay: CarModeDisplay? = null
    @Volatile private var headunitBridge: HeadunitSurfaceBridge? = null
    @Volatile private var audioCapture: AudioCapture? = null
    @Volatile private var shizukuCapture: ShizukuAudioCapture? = null
    @Volatile private var bridgeAudio: BridgeAudio? = null
    @Volatile private var videoDelay246: VideoDelay246? = null
    /** Build 66: the stream a late capture grant must feed audio into (see
     * [onCaptureGranted]). Set when PLAY starts a dashboard stream without a
     * grant; cleared when the audio starts or the stream stops. */
    @Volatile private var pendingAudioStreamer: TsRtpStreamer? = null
    @Volatile private var datagrams: DatagramSocket? = null
    @Volatile private var localAddress: Inet4Address? = null
    @Volatile private var videoWidth = 0
    @Volatile private var videoHeight = 0
    @Volatile private var savedVolumes: Map<Int, Int>? = null
    @Volatile private var uibcKey: ByteArray? = null
    @Volatile private var mediaStage = "IDLE"
    @Volatile private var sensorStage = "IDLE"
    @Volatile private var slowWrites = 0
    private var touchWarned = false
    private var launcherOpened = false
    // Build 215 overlay handshake state (see OverlayHandshake): retries
    // are driven by invoke_app/foreground, RESUMED only, PAUSED only
    // as last resort. Timestamps are elapsedRealtime for the
    // overlay-state transition summary in diagnostics.
    @Volatile private var sessionStartElapsed = 0L
    @Volatile private var sessionStartEpochMs = 0L
    @Volatile private var handshakeGeneration = 0
    @Volatile private var handshakeTriggerAt = 0L
    @Volatile private var handshakeTriggerReason = "none"
    @Volatile private var uibcAtTrigger = 0
    @Volatile private var firstUibcAt = 0L
    @Volatile private var invokeAt = 0L
    @Volatile private var foregroundAt = 0L
    @Volatile private var auditDoneForInvoke = 0
    val active get() = controlServer != null || source != null

    /** Called on the AUTH thread before AuthConfirm, so all listeners exist when the receiver connects. */
    fun onAuthenticated(local: Inet4Address, sessionKey: ByteArray) {
        MediaStop224.cancelPending() // 224: reconnect cancels pending media-stop pass
        stop(null)
        sessionStartElapsed = SystemClock.elapsedRealtime()
        sessionStartEpochMs = System.currentTimeMillis()
        firstUibcAt = 0L; invokeAt = 0L; foregroundAt = 0L; auditDoneForInvoke = 0
        // Build 166: shell running -> wireless stays OFF (ABA-safe);
        // shell dead -> wireless ON to start it.
        if (ShellService.restartingWireless) {
            event("Bank mode change skipped: wireless debugging restart already in progress")
        } else if (ShellService.isRunning()) {
            BankMode.onCarConnected(context, shellRunning = true)
            event("Shell running (car connected): wireless debugging kept ON (200 survival unproven)")
        } else if (BankMode.onCarConnected(context, shellRunning = false)) {
            event("Bank mode OFF (car connected): wireless debugging on to start shell")
            ShellService.start(context) { event(it) }
        }
        else if (BankMode.bankIntent(context)) event("Bank mode ON (203): car connects degraded, wireless stays OFF until Resume")
        else if (BankMode.canWrite(context)) event("Bank mode: could not turn off for car session")
        localAddress = local
        uibcKey = sessionKey.copyOf()
        touchWarned = false
        launcherOpened = false
        WheelKeyDedupe.reset() // 216: fresh session, no stale dedupe
        event("wheel242 listening CONTROL12+UIBC dex=${SamsungDex233.enabled(context)} (no wheel-key line after a press = car did not forward it)")
        val logged = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>()
        fun logFrame(label: String, frame: CarFrame) {
            // 222: per-method cap, ACK/heartbeat excluded so a wheel
            // method 17/unknown cannot be hidden by cap consumption.
            if (frame.category == 7 || frame.method == SessionControlServer.METHOD_HEARTBEAT) {
                if (frame.category != 7) return
                // ACKs: log first 5 only
                if (logged.getOrPut(label + ":ack") { java.util.concurrent.atomic.AtomicInteger() }.incrementAndGet() > 5) return
            } else if (logged.getOrPut(label + ":" + frame.category + ":" + frame.method) { java.util.concurrent.atomic.AtomicInteger() }.incrementAndGet() > 10) {
                if (logged.getOrPut(label + ":caphit:" + frame.method) { java.util.concurrent.atomic.AtomicInteger() }.incrementAndGet() == 1)
                    event("Channel $label log cap hit method=${frame.method} (222 per-method)")
                return
            }
            event("Channel $label received: category=${frame.category}; method=${frame.method} " +
                "(${SessionControlServer.methodName(frame.method)}); type=${frame.messageType}")
        }
        fun passive(port: Int, label: String, assign: (SessionControlServer) -> Unit) = try {
            SessionControlServer(local, sessionKey.copyOf(), port, active = false, onFrame = { logFrame(label, it) }) { status ->
                if (label == "MEDIA") mediaStage = status.stage else sensorStage = status.stage
                val text = "MEDIA $mediaStage • SENSOR $sensorStage"
                if (mutableAux.value != text) { mutableAux.value = text; event("Channel $label: ${status.stage}") }
            }.also { it.start(); assign(it) }
        } catch (_: Exception) { event("Channel $label: BIND_FAILED") }
        passive(SessionControlServer.MEDIA_PORT, "MEDIA") { mediaServer = it }
        passive(SessionControlServer.SENSOR_PORT, "SENSOR") { sensorServer = it }
        try {
            SessionControlServer(local, sessionKey, onFrame = { frame ->
                if (frame.category == UCarFrameWriter.CATEGORY_ACK ||
                    frame.category == UCarFrameWriter.CATEGORY_CONTROL && frame.method != SessionControlServer.METHOD_HEARTBEAT) logFrame("CONTROL", frame)
                if (frame.category == UCarFrameWriter.CATEGORY_CONTROL) when (frame.method) {
                    // Samsung lb/g.G: disconnect → notifyDisplayError(23); foreground → resumeDisplay.
                    SessionControlServer.METHOD_DISCONNECT -> main.post { try { source?.triggerPause() } catch (_: Exception) { }; stop(CAR_REQUESTED_DISCONNECT) }
                    SessionControlServer.METHOD_CAR_TO_FOREGROUND -> { encoder?.requestKeyframe(); carDisplay?.requestKeyframe()
                        // 215: dark-blue overlay = car foreground but touch
                        // layer inactive. State-driven RESUMED retries
                        // (bounded backoff, stop on first UIBC), never
                        // PAUSED-first: the old cycle could pause a layer
                        // that was already active.
                        foregroundAt = SystemClock.elapsedRealtime()
                        event("Touch handshake: foreground uibc=${mutableTouch.value.stage} events=${mutableTouch.value.events} frame=${mutableTouch.value.frameWidth}x${mutableTouch.value.frameHeight}")
                        main.post { startHandshake("foreground"); openLauncherOnce() } }
                    SessionControlServer.METHOD_INVOKE_APP -> {
                        invokeAt = SystemClock.elapsedRealtime()
                        // The invoke reply itself is sent by
                        // SessionControlServer before this callback;
                        // retries here cover a reply the car ignored.
                        main.post { startHandshake("invoke_app") } }
                    // The car sends its own keys (steering wheel next/previous is the suspect) as CONTROL
                    // custom_key_event, not as UIBC keys; the payload is logged in SessionControlServer.
                    SessionControlServer.METHOD_CUSTOM_KEY_EVENT -> mutableTouch.value = mutableTouch.value.copy(customKeys = mutableTouch.value.customKeys + 1)
                }
            }, onSent = { event("CONTROL channel sent: $it") }, onEvent = { event(it) },
            onKeyEvent = { key -> main.post { handleWheelKey(key.action, key.keyCode, key.metaState, "CONTROL12") } },
            onStatus = { status ->
                if (mutableControl.value.stage != status.stage) event("CONTROL channel: ${status.stage}")
                if (mutableControl.value.carConfig != status.carConfig) event("Car configuration: ${status.carConfig}")
                mutableControl.value = status
            }).also { it.start(); controlServer = it }
        } catch (_: Exception) { sessionKey.fill(0); mutableControl.value = ControlChannelStatus("BIND_FAILED") }
        try {
            UibcServer(local, onEvent = ::onUibc, onStatus = { stage ->
                if (mutableTouch.value.stage != stage) event("UIBC touch: $stage")
                mutableTouch.value = mutableTouch.value.copy(stage = stage)
            }, decrypt = { data -> uibcKey?.let { key -> try { ExperimentalAuthCrypto.sessionOpen(key, data) } catch (_: Exception) { null } } },
                onRaw = { bytes, fails -> mutableTouch.value = mutableTouch.value.copy(rawBytes = bytes, decryptFailures = fails) })
                .also { it.start(); uibcServer = it }
        } catch (_: Exception) { mutableTouch.value = TouchStatus("BIND_FAILED") }
        try {
            WfdSource(local, onStatus = { status ->
                if (mutableRtsp.value.stage != status.stage) event("RTSP WFD: ${status.stage} ${status.detail}".trim())
                mutableRtsp.value = status
            }, onPlay = ::play, onIdrRequest = { encoder?.requestKeyframe(); carDisplay?.requestKeyframe() }, onStop = { reason -> stopStream("RTSP_$reason") }, onLog = event)
                .also { it.start(); source = it }
        } catch (_: Exception) { mutableRtsp.value = WfdStatus("BIND_FAILED") }
    }

    /** The car opened AionLink: show the owner's apps once, then leave the phone wherever the owner takes it.
     * Build 76: no AionLink back/home pill anywhere — the car's own ADiGO
     * pill does back/close, and the owner asked for ours removed. */
    private fun openLauncherOnce() {
        if (carDisplay != null || launcherOpened || !savings.launcher.value) return
        launcherOpened = true
        val service = TouchInjectionService.instance
        if (service == null) { event("Launcher not opened: the accessibility service is not active"); return }
        service.openCarLauncher()
        event("Launcher opened on the phone")
    }

    private fun onUibc(input: UibcEvent) {
        if (firstUibcAt == 0L) {
            firstUibcAt = SystemClock.elapsedRealtime()
            // First touch proves the car touch layer is alive: stop
            // any RESUMED retries and record the transition summary.
            main.post {
                handshakeGeneration++
                event("overlay-state first-UIBC ${overlaySummary()}")
                overlayAudit("first-touch")
            }
        }
        // 232: MOVE events skip Compose state updates (was 2-3
        // StateFlow copies per MOVE on the main thread, competing
        // with touch dispatch + encoder). Counters flush on
        // DOWN/UP/keys; diagnostics counts are gesture-level now.
        val isMove232 = input is UibcEvent.Touch &&
            (input.action and 0xFF) == android.view.MotionEvent.ACTION_MOVE
        if (!isMove232) {
            val counted = if (input is UibcEvent.Touch && input.width > 0)
                mutableTouch.value.copy(events = mutableTouch.value.events + 1, frameWidth = input.width, frameHeight = input.height)
                else mutableTouch.value.copy(events = mutableTouch.value.events + 1)
            mutableTouch.value = counted
        }
        main.post {
            if (input is UibcEvent.Key) {
                // The car's steering wheel sends transport controls as UIBC keys. Until now every
                // key died here: the dashboard ignores them and the Lite bridge had no key path,
                // so next/previous did nothing in Android Auto. Log every key: the next car test
                // must show which key codes the wheel actually sends.
                mutableTouch.value = mutableTouch.value.copy(keys = mutableTouch.value.keys + 1)
                event("wheel-key UIBC type2 action=${input.action} keyCode=${input.keyCode} meta=${input.metaState}")
                if (UibcMediaKeys.isMedia(input.keyCode)) {
                    handleWheelKey(input.action, input.keyCode, input.metaState, "UIBC")
                    return@post
                }
            }
            // Car mode: the encoded frame is AionLink's own display, so touches go straight to its views.
            carDisplay?.let { car ->
                when (input) {
                    is UibcEvent.Key -> car.key(input.keyCode)
                    is UibcEvent.Touch -> if (input.pointers.isNotEmpty()) {
                        // The car declares the frame its touch coordinates are in; record it for the
                        // diagnostics export and hand it to the Lite bridge, which rescales from that
                        // frame to the Android Auto display size. Fall back to the encoded frame when
                        // the car declares none. Passing the encoded frame unconditionally used to
                        // mis-scale taps whenever the car negotiated a smaller video mode (e.g. 1280x720).
                        val frameWidth = input.width.takeIf { it > 0 } ?: videoWidth
                        val frameHeight = input.height.takeIf { it > 0 } ?: videoHeight
                        if (!isMove232) mutableTouch.value = mutableTouch.value.copy(frameWidth = input.width, frameHeight = input.height)
                        if (!car.isExternalContent()) {
                            // Build 76: all fingers, so pinch reaches the maps.
                            car.touch(input.action, input.pointers, frameWidth, frameHeight) // 213 dynamic frame->display
                            if (!isMove232) mutableTouch.value = mutableTouch.value.copy(injected = mutableTouch.value.injected + 1)
                        } else {
                            val sent = headunitBridge?.touch(input.action, input.pointers.map { it.id }.toIntArray(),
                                input.pointers.map { it.x }.toIntArray(), input.pointers.map { it.y }.toIntArray(), frameWidth, frameHeight)
                            mutableTouch.value = if (sent == true) mutableTouch.value.copy(injected = mutableTouch.value.injected + 1)
                                else mutableTouch.value.copy(stage = "TACTIL_PUENTE_SIN_CONEXION")
                        }
                    }
                }
                return@post
            }
            val service = TouchInjectionService.instance
            if (service == null) {
                mutableTouch.value = mutableTouch.value.copy(stage = "SIN_ACCESIBILIDAD")
                if (!touchWarned) { touchWarned = true; event("Touch: the car sends touches, but the accessibility service is not active") }
                return@post
            }
            when (input) {
                is UibcEvent.Key -> service.key(input)
                is UibcEvent.Touch -> {
                    if (input.pointers.isEmpty()) return@post
                    // The car reports coordinates in the negotiated video frame; fall back to its stated size.
                    val width = videoWidth.takeIf { it > 0 } ?: input.width
                    val height = videoHeight.takeIf { it > 0 } ?: input.height
                    val metrics = android.util.DisplayMetrics()
                    @Suppress("DEPRECATION")
                    context.getSystemService(WindowManager::class.java).defaultDisplay.getRealMetrics(metrics)
                    // Build 76: map every finger (pinch in mirror too); a
                    // finger outside the image is dropped, not fatal.
                    val mapped = input.pointers.mapNotNull { p ->
                        UibcMapper.map(p.x, p.y, width, height, metrics.widthPixels, metrics.heightPixels)
                            ?.let { Triple(p.id, it.first, it.second) }
                    }
                    if (mapped.isEmpty()) { mutableTouch.value = mutableTouch.value.copy(outside = mutableTouch.value.outside + 1); return@post }
                    service.touchMulti(input.action, mapped)
                    mutableTouch.value = mutableTouch.value.copy(injected = mutableTouch.value.injected + 1)
                }
            }
        }
    }

    /**
     * Steering-wheel transport control. Lite mode: over the bridge to Android Auto, which is
     * what a real head unit does (Lite's sendKey applies its own routing and debounce). Any
     * other mode: straight to the phone's active media session, which is the music app in
     * mirror mode and the dashboard's media card in car mode.
     */
    /** Build 216: one entry for wheel keys from CONTROL12 and UIBC.
     * Media codes dispatch to Lite bridge / active media session
     * (mini-app music included); non-media codes are logged only
     * until their meaning is proven in-car. Deduped across paths. */
    private fun handleWheelKey(action: Int, keyCode: Int, metaState: Int, source: String) {
        if (!UibcMediaKeys.isMedia(keyCode)) {
            event("wheel-key $source non-media keyCode=$keyCode action=$action: logged, not dispatched"); return }
        if (!WheelKeyDedupe.accept(action, keyCode, SystemClock.uptimeMillis())) {
            event("wheel-key $source duplicate DOWN keyCode=$keyCode deduped"); return }
        val ok = deliverMediaKey(UibcEvent.Key(action, keyCode, metaState))
        event("wheel-key $source dispatched keyCode=$keyCode action=$action ok=$ok route=mediaSession")
        if (ok) mutableTouch.value = mutableTouch.value.copy(injected = mutableTouch.value.injected + 1)
    }

    private fun deliverMediaKey(key: UibcEvent.Key): Boolean {
        if (key.action != KeyEvent.ACTION_DOWN && key.action != KeyEvent.ACTION_UP) return false
        val display = carDisplay
        if (display != null && display.isExternalContent()) {
            val sent = headunitBridge?.key(key.action, key.keyCode) == true
            if (!sent) event("UIBC key ${key.keyCode}: bridge not connected")
            return sent
        }
        return dispatchMediaKey(key)
    }

    private var lastMediaDownTime = 0L
    private var lastMediaKeyCode = -1

    private fun dispatchMediaKey(key: UibcEvent.Key): Boolean {
        val now = SystemClock.uptimeMillis()
        val downTime = when {
            key.action == KeyEvent.ACTION_DOWN -> { lastMediaDownTime = now; lastMediaKeyCode = key.keyCode; now }
            key.keyCode == lastMediaKeyCode && lastMediaDownTime != 0L -> lastMediaDownTime
            else -> now
        }
        val event242 = KeyEvent(downTime, now, key.action, key.keyCode, 0, key.metaState)
        // 242: __31 (Build 240, pure DeX x3 sessions) contained NO
        // wheel frame at all -- keys=0, car keys=0, no CONTROL
        // method 12, no UIBC type2 -- so dispatch never ran; the
        // 229-proven handle/dedupe/dispatch code is byte-identical
        // 234->241. When a frame DOES arrive, do not rely only on
        // AudioManager routing to the "active" session (a DeX-app
        // session may not be the system-active one): dispatch to
        // the playing MediaSession directly (224 listener pattern),
        // log pkg/state, DeX-display key injection only when no
        // session exists (never both -- that would skip twice).
        try {
            val mgr = context.getSystemService(MediaSessionManager::class.java)
            val sessions = mgr?.getActiveSessions(
                ComponentName(context, CarInfoListener::class.java)).orEmpty()
            val target = sessions.firstOrNull {
                val s = it.playbackState?.state
                s == PlaybackState.STATE_PLAYING || s == PlaybackState.STATE_BUFFERING
            } ?: sessions.firstOrNull()
            if (target != null) {
                val ok = target.dispatchMediaButtonEvent(event242)
                event("wheel242 session pkg=${target.packageName} state=${target.playbackState?.state} sessions=${sessions.size} ok=$ok dex=${carDisplay?.dexPure234}")
                if (ok) return true
            } else {
                event("wheel242 no active media session dex=${carDisplay?.dexPure234}")
            }
        } catch (e: Exception) {
            event("wheel242 sessions unavailable ${e.javaClass.simpleName}: ${e.message}")
        }
        // No session took it: in pure DeX the focused DeX app is
        // the player -- inject the media key into that display.
        val display = carDisplay
        if (display != null && display.dexPure234 && display.mediaKey242(key.keyCode, key.action)) {
            event("wheel242 dex-display inject keyCode=${key.keyCode} action=${key.action}")
            return true
        }
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        audio.dispatchMediaKeyEvent(event242)
        event("wheel242 audio-manager fallback keyCode=${key.keyCode} action=${key.action}")
        return true
    }

    /** Manual fallback when the automatic start was blocked (for example, AionLink was not on screen). */
    fun showHeadunitOnCarDisplay(activity: Context): String {
        return if (headunitBridge != null) "The surface bridge was already requested; check the events"
        else "Select OpenHeadunit Lite before connecting and wait for video to start"
    }

    /**
     * Session-scoped complete mute (build 76). Mirror and Lite play on
     * the car, so the phone itself goes silent: media, notification,
     * ring and system streams to zero, restored when the session ends.
     * Before, only the media stream was muted and notification/ring
     * sounds still came out of the phone ("not muted completely").
     * Alarm and voice-call streams are never touched — alarms must
     * still ring and calls route to the car. The dashboard never calls
     * this (Bluetooth sound follows the phone volume). Saved levels are
     * taken once per session, so a second PLAY cannot overwrite them
     * with 0, and persisted synchronously so a death right after the
     * mute still restores on the next start (PhoneSavings).
     */
    private val mutedStreams = listOf(
        AudioManager.STREAM_MUSIC, AudioManager.STREAM_NOTIFICATION,
        AudioManager.STREAM_RING, AudioManager.STREAM_SYSTEM,
    )

    private fun mutePhoneForSession() {
        if (savedVolumes != null) return
        if (!quality.mutePhoneWhenConnected.value) return
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val saved = mutedStreams.associateWith { audio.getStreamVolume(it) }
        savedVolumes = saved
        savings.saveMutedVolumes(saved)
        mutablePhoneMuted.value = true
        mutedStreams.forEach { try { audio.setStreamVolume(it, 0, 0) } catch (e: SecurityException) { event("Phone mute skipped stream=$it: ${e.message}") } }
        event("Phone muted completely for the car session (media/notification/ring/system; restored when it ends)")
    }

    private fun restorePhoneVolume() {
        val saved = savedVolumes ?: return
        savedVolumes = null
        savings.clearSavedMutedVolumes()
        mutablePhoneMuted.value = false
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        saved.forEach { (stream, level) -> try { audio.setStreamVolume(stream, level, 0) } catch (e: SecurityException) { event("Phone volume restore skipped stream=$stream: ${e.message}") } }
        event("Phone volumes restored")
    }

    private fun play(play: WfdPlay) {
        val carMode = quality.carMode.value
        val externalHeadunit = carMode && quality.externalHeadunit.value
        // Car mode only needs a projection for optional audio capture; mirroring needs it for the image.
        val granted = ProjectionService.takeProjection()
        if (granted == null && !carMode) {
            mutableStream.value = StreamStatus("SIN_CAPTURA", "Tap 'Prepare screen capture' before connecting")
            event("Video not started: capture not prepared for this connection")
            return
        }
        try {
            val local = localAddress ?: return
            val audioPermitted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            // Open Headunit hands its decoded sound to AionLink through the bridge: no capture or permission needed,
            // and the phone speaker stays silent. Other sources use playback capture when it was prepared.
            val audioFromBridge = externalHeadunit && play.audioCodec == WfdFormats.AAC_48K_STEREO
            // Build 79: capture sound runs in Dashboard too, not only
            // Mirror. Build 77 restored the dashboard share ask and the
            // grant, but this line still restricted capture to mirror, so
            // a granted dashboard session played through Bluetooth and
            // never muted the phone. The grant is asked fresh on every
            // connection (build 77), so a held grant here is never stale.
            // Build 80: Shizuku sound route — loopback reroutes matching
            // playback to the car, no share grant, no phone mute. Only
            // when the toggle is on AND Shizuku is ready right now;
            // otherwise this connection uses share-screen as before.
            // 234 pure DeX: audio thru car same as Standard.
            // DeX apps are arbitrary (drawer), so APPS-mode chosen
            // list / sound toggle OFF would leave them on phone.
            // Pure DeX already requires shell; force shell ALL
            // (media/game/unknown/guidance/sonification/voice
            // usages, 222) whenever shell is ready. Standard
            // route choice unchanged when toggle OFF.
            val dexPure234 = SamsungDex233.pureDex234(
                SamsungDex233.enabled(context), externalHeadunit) && carMode
            val route = if (dexPure234 && ShizukuAudio.ready(context)) SoundRoute.SHIZUKU_ALL
                else effectiveSoundRoute(quality.shizukuSound.value, quality.shizukuSoundMode.value, ShizukuAudio.ready(context))
            if (dexPure234) event("dex234 audio route=$route (forced shell ALL when ready, same usages as Standard)")
            val shizukuAudio = route != SoundRoute.SHARE_SCREEN && !audioFromBridge &&
                play.audioCodec == WfdFormats.AAC_48K_STEREO
            val withAudio = play.audioCodec == WfdFormats.AAC_48K_STEREO &&
                (audioFromBridge || shizukuAudio || (audioPermitted && granted != null))
            // Build 66: the phone is muted only when AionLink capture audio will
            // actually flow. The old code muted whenever the stream started, so
            // a grant-less dashboard session muted the phone while the car fell
            // back to Bluetooth — and Bluetooth follows the phone's media
            // volume, so the car was silent too. That, not just the missing
            // capture, was the "connected but no sound" on reconnect. Mirror
            // keeps muting whenever its stream starts, as before.
            // Build 80: the loopback already keeps matching sound off
            // the speaker, so the Shizuku route never volume-mutes.
            if (routeMutesPhone(route) && shouldMutePhone(quality.mode(), withAudio && !audioFromBridge)) mutePhoneForSession()
            val send: (ByteArray) -> Unit = play.rtpTcp?.let { tcpSender(it) } ?: run {
                val socket = DatagramSocket(null).apply { reuseAddress = true }
                try { socket.bind(InetSocketAddress(local, WfdSource.RTP_SERVER_PORT)) }
                catch (_: java.net.SocketException) { socket.bind(InetSocketAddress(local, 0)) }
                datagrams = socket
                val target = InetSocketAddress(play.sink, play.rtpPort)
                val udp: (ByteArray) -> Unit = { bytes ->
                    try { socket.send(DatagramPacket(bytes, bytes.size, target)) } catch (_: Exception) { } // guard main-thread network (174)
                }
                udp
            }
            // Build 68: the streamer is audio-capable from PLAY whenever the
            // car asked for AAC and capture audio could flow — even when the
            // grant has not landed yet. Build 67 used `audio = withAudio`,
            // which is false until the grant exists, so a late grant started
            // capture into a streamer that drops every audio frame and never
            // advertises AAC (see streamerAudioRequested): the phone was
            // muted and the car heard nothing.
            val streamer = TsRtpStreamer(send, audio = streamerAudioRequested(
                play.audioCodec == WfdFormats.AAC_48K_STEREO, audioPermitted || shizukuAudio || quality.shizukuSound.value, audioFromBridge))
            val audioState = when {
                audioFromBridge -> "AAC_PUENTE_OPEN_HEADUNIT"
                shizukuAudio -> if (route == SoundRoute.SHIZUKU_APPS) "AAC_SHIZUKU_APPS" else "AAC_SHIZUKU_ALL"
                withAudio -> "AAC"
                play.audioCodec == null -> "RECEPTOR_SIN_AUDIO"
                !audioPermitted -> "SIN_PERMISO_AUDIO"
                granted == null -> "POR_BLUETOOTH_DEL_COCHE"
                else -> "LPCM_NO_IMPLEMENTADO"
            }
            // 246 A/V sync: owner still hears audio ~1 s late at
            // avOffsetMs=-1650 (diagnostics __3, Build 244 car,
            // AAC_SHIZUKU_ALL, wfd_audio_latency=476). Audio PTS
            // 1.65 s in the past is evidently clamped/ignored by
            // the receiver (plays on arrival + its buffer), so
            // more negative offset cannot help. Delay the VIDEO
            // sender-side instead: hold each access unit 900 ms
            // before the streamer, audio flows immediately.
            // Car Dashboard/DeX with AAC only -- Lite (external
            // headunit, own sync/touch) and Mirror untouched.
            val delay246 = if (carMode && !externalHeadunit &&
                audioState.startsWith("AAC")) VideoDelay246(900L) { unit, ptsUs, key ->
                streamer.onAccessUnit(unit, ptsUs + 900_000L, key)
            }.also { it.start() } else null
            videoDelay246 = delay246
            if (delay246 != null) event("avSync246 videoDelayMs=900 audioOffsetMs=-1650 car=true dex=$dexPure234")
            var last = 0L
            val startedAt = System.currentTimeMillis()
            slowWrites = 0
            val requested = WfdFormats.encodeTarget(play.mode, play.carDisplay, quality.high.value)
            val target = if (requested.source == "CEA" || ScreenEncoder.supports(requested.width, requested.height, requested.fps)) requested
                else WfdFormats.encodeTarget(play.mode, null, false).copy(source = "CEA_BY_ENCODER")
            // Car mode content is mostly static interface; it does not need the mirror's bitrate (see relayBitrate).
            // Exception: Android Auto through OpenHeadunit Lite carries a live UI with maps and text, so it
            // gets the full video bitrate instead of the relay bitrate (1920x960p30: 11 Mbps, not 3.9 Mbps).
            val carBitrate = if (externalHeadunit) target.bitrate else WfdFormats.relayBitrate(target.width, target.height, target.fps)
            val label = "${target.width}x${target.height}p${target.fps}; ${(if (carMode) carBitrate else target.bitrate) / 1000} kbps; source=${target.source}; " +
                if (externalHeadunit) "source=OPEN_HEADUNIT_EXPERIMENTAL" else if (carMode) "source=CAR_MODE" else "source=MIRROR"
            // Touch coordinates arrive in the frame the car displays, which is the encoded frame.
            videoWidth = target.width; videoHeight = target.height
            fun report() {
                val now = System.currentTimeMillis()
                if (now - last > 1000) {
                    last = now
                    mutableStream.value = StreamStatus("STREAMING", label,
                        streamer.accessUnits, streamer.datagramsSent, streamer.audioFrames, mutableStream.value.audio,
                        streamer.accessUnits * 1000 / (now - startedAt).coerceAtLeast(1), slowWrites)
                }
            }
            if (carMode) {
                CarModeService.start(context)
                main.post {
                    try {
                        CarModeDisplay(context, target.width, target.height, target.fps, carBitrate, onAccessUnit = { unit, ptsUs, key ->
                            if (delay246 != null) delay246.offer(unit, ptsUs, key)
                            else streamer.onAccessUnit(unit, ptsUs, key)
                            report()
                        }, onError = { error -> main.post { stopStream(error) } }, externalContent = externalHeadunit,
                            keepFullFpsWhenHot = quality.keepFullFpsWhenHot.value,
                            onNote = { note -> event(note) },
                            audioRoute = { if (audioState.startsWith("AAC")) "Via AionLink" else "Car speakers via Bluetooth" }).also { car ->
                            carDisplay = car; car.start()
                            car.externalInputSurface()?.let { surface ->
                                val sound = if (audioFromBridge) startBridgeAudio(streamer) else null
                                HeadunitSurfaceBridge(context, surface, sound) { result -> event("OpenHeadunit Lite: $result") }
                                    .also { bridge -> headunitBridge = bridge; bridge.start() }
                            }
                        }
                    } catch (error: Exception) { stopStream("CAR_START_${error.javaClass.simpleName}") }
                }
            } else ScreenEncoder(granted!!, target.width, target.height, target.fps, target.bitrate, onAccessUnit = { unit, ptsUs, key ->
                streamer.onAccessUnit(unit, ptsUs, key); report()
            }, onError = { error -> stopStream(error) }).also { encoder = it; it.start(context.resources.displayMetrics.densityDpi) }
            mutableStream.value = StreamStatus("STARTING", label, audio = audioState)
            if (shizukuAudio) {
                // Resolve chosen apps to uids; APPS with none resolved
                // must never silently become ALL.
                val uids = if (route == SoundRoute.SHIZUKU_APPS) quality.shizukuSoundApps.value.mapNotNull { pkg ->
                    try { context.packageManager.getApplicationInfo(pkg, 0).uid } catch (_: Exception) { null }
                }.toIntArray() else intArrayOf()
                if (route == SoundRoute.SHIZUKU_APPS && uids.isEmpty()) {
                    event("Shizuku sound: no chosen app found; falling back")
                    startShareCaptureOrBluetooth(streamer, granted)
                } else try {
                    ShizukuAudioCapture(context, uids, { frame, ptsUs -> streamer.onAudioFrame(frame, ptsUs) }, { error ->
                        mutableStream.value = mutableStream.value.copy(audio = error); event("Shizuku audio stopped: $error")
                    }, onLevel = { level -> logAudioLevel(level) },
                        reduceClipping = { quality.reduceClipping.value },
                        onStarted = { ok ->
                            if (ok) event("Shizuku sound started (${route.name}); no share ask, phone not muted")
                            else {
                                event("Shizuku sound failed to start; falling back")
                                shizukuCapture = null
                                startShareCaptureOrBluetooth(streamer, granted)
                            }
                        }).also { shizukuCapture = it; it.start() }
                } catch (error: Exception) {
                    mutableStream.value = mutableStream.value.copy(audio = "SHIZUKU_${error.javaClass.simpleName}")
                    startShareCaptureOrBluetooth(streamer, granted)
                }
            } else if (withAudio && !audioFromBridge) try {
                AudioCapture(granted!!, { frame, ptsUs -> streamer.onAudioFrame(frame, ptsUs) }, { error ->
                    mutableStream.value = mutableStream.value.copy(audio = error); event("Audio stopped: $error")
                }, onLevel = { level -> logAudioLevel(level) }, reduceClipping = { quality.reduceClipping.value }).also { audioCapture = it; it.start() }
            } catch (error: Exception) { mutableStream.value = mutableStream.value.copy(audio = "START_${error.javaClass.simpleName}") }
            // Build 66/77: the grant can land after PLAY (the owner
            // answers the one-tap request while the stream is already
            // running, or the app was in the background when the car
            // connected). Remember the streamer so onCaptureGranted()
            // can start capture audio into it; the video is already
            // flowing, the sound joins when the grant arrives. Only
            // when the stream could use capture audio at all.
            if (carMode && granted == null && !shizukuAudio && play.audioCodec == WfdFormats.AAC_48K_STEREO && audioPermitted && !audioFromBridge)
                pendingAudioStreamer = streamer
            // Build 151 safety: gate should make shell ready before video,
            // but if shell becomes ready after video start (e.g. wireless
            // debugging connects late), switch sound to shell/car instead
            // of staying on Bluetooth/phone for the whole session.
            if (!shizukuAudio && !audioFromBridge && (quality.shizukuSound.value || dexPure234) &&
                play.audioCodec == WfdFormats.AAC_48K_STEREO) {
                event("Audio route: shell not ready at video start ($audioState); watching for shell to switch sound to car")
                Thread {
                    // Build 159: P2P/road shell start can take >60s.
                    for (i in 1..60) {
                        Thread.sleep(2000)
                        if (!active || shizukuCapture != null || audioCapture != null) break
                        if (ShizukuAudio.ready(context)) {
                            val lateRoute = if (dexPure234) SoundRoute.SHIZUKU_ALL
                                else effectiveSoundRoute(true, quality.shizukuSoundMode.value, true)
                            val uids = if (lateRoute == SoundRoute.SHIZUKU_APPS) quality.shizukuSoundApps.value.mapNotNull { pkg ->
                                try { context.packageManager.getApplicationInfo(pkg, 0).uid } catch (_: Exception) { null }
                            }.toIntArray() else intArrayOf()
                            if (lateRoute == SoundRoute.SHIZUKU_APPS && uids.isEmpty()) {
                                event("Audio route: shell ready late but no chosen app found; staying $audioState"); break
                            }
                            try {
                                ShizukuAudioCapture(context, uids, { frame, ptsUs -> streamer.onAudioFrame(frame, ptsUs) }, { error ->
                                    mutableStream.value = mutableStream.value.copy(audio = error); event("Shizuku audio stopped: $error")
                                }, onLevel = { level -> logAudioLevel(level) },
                                    reduceClipping = { quality.reduceClipping.value },
                                    onStarted = { ok ->
                                        if (ok) {
                                            pendingAudioStreamer = null
                                            mutableStream.value = mutableStream.value.copy(audio =
                                                if (lateRoute == SoundRoute.SHIZUKU_APPS) "AAC_SHIZUKU_APPS" else "AAC_SHIZUKU_ALL")
                                            event("Audio route: switched $audioState -> shell/car (shell ready late)")
                                        } else { shizukuCapture = null; event("Audio route: late shell sound failed to start; staying $audioState") }
                                    }).also { shizukuCapture = it; it.start() }
                            } catch (error: Exception) {
                                event("Audio route: late shell sound error ${error.javaClass.simpleName}; staying $audioState")
                            }
                            break
                        }
                    }
                }.apply { isDaemon = true; name = "late-shell-audio" }.start()
            }
            event("Video started to the receiver: $label; M4=${play.mode.width}x${play.mode.height}p${play.mode.fps}; " +
                "car screen=${play.carDisplay?.let { "${it.width}x${it.height}@${it.fps}" } ?: "not reported"}; audio=$audioState; touch=${play.uibc}")
            if (!carMode) savings.onStreamStarted { streamer.accessUnits }
            // 215: no video-clock PAUSED-first cycles (they wasted
            // themselves before invoke_app arrived and could pause an
            // already-active layer). Handshake retries start on
            // invoke_app/foreground; if invoke already happened before
            // video, restart them now that both are present.
            overlayAudit("connect-video-start")
            val invokes = controlServer?.invokeCount ?: 0
            if (invokes > 0 && firstUibcAt == 0L) main.post { startHandshake("video-start-after-invoke") }
            else event("Touch handshake: waiting for invoke_app/foreground (invokes=$invokes events=${mutableTouch.value.events})")
        } catch (error: Exception) { stopStream("START_${error.javaClass.simpleName}") }
    }

    /**
     * Build 215: state-driven RESUMED handshake. Immediate RESUMED on
     * the trigger, then bounded retries (1s/2s/4s/8s) only while no
     * UIBC event has arrived since the trigger; PAUSED->RESUMED once
     * as last resort only if retries exhaust AND no UIBC ever arrived
     * this session. Main thread only. Decision logic is pure
     * ([OverlayHandshake]) and unit-tested.
     */
    private fun startHandshake(reason: String) {
        if (!active) return
        val server = controlServer
        if (server == null || server.invokeCount == 0) {
            // RESUMED cannot be sent before invoke (no app id); the
            // invoke trigger will start the retries when it lands.
            event("Touch handshake: $reason before invoke_app; waiting for invoke (events=${mutableTouch.value.events})")
            return
        }
        val generation = ++handshakeGeneration
        handshakeTriggerAt = SystemClock.elapsedRealtime()
        handshakeTriggerReason = reason
        uibcAtTrigger = mutableTouch.value.events
        fun attempt(n: Int) {
            if (!active || generation != handshakeGeneration) return
            val events = mutableTouch.value.events
            when (OverlayHandshake.action(n, events > uibcAtTrigger, firstUibcAt != 0L)) {
                OverlayHandshake.Action.STOP_UIBC_SEEN ->
                    event("Touch handshake: OK ($reason attempt=$n events=$events) ${overlaySummary()}")
                OverlayHandshake.Action.SEND_RESUMED -> {
                    val queued = server.resendResumed("$reason-$n")
                    encoder?.requestKeyframe(); carDisplay?.requestKeyframe()
                    event("Touch handshake: RESUMED queued=$queued ($reason attempt=$n invokes=${server.invokeCount} events=$events; sent/ACK lines follow)")
                    main.postDelayed({ attempt(n + 1) }, OverlayHandshake.delayBeforeAttemptMs(n + 1))
                }
                OverlayHandshake.Action.LAST_RESORT_PAUSED_THEN_RESUMED -> {
                    // Only here, after every RESUMED retry and with no
                    // UIBC ever: simulate the manual exit/enter once.
                    val paused = server.sendPaused("$reason-last-resort")
                    event("Touch handshake: last resort PAUSED queued=$paused ($reason; RESUMED retries exhausted, no UIBC ever) ${overlaySummary()}")
                    main.postDelayed({
                        if (!active || generation != handshakeGeneration) return@postDelayed
                        val resent = server.resendResumed("$reason-last-resort")
                        encoder?.requestKeyframe(); carDisplay?.requestKeyframe()
                        event("Touch handshake: last resort RESUMED queued=$resent ($reason events=${mutableTouch.value.events})")
                        overlayAudit("last-resort")
                    }, 700)
                }
                OverlayHandshake.Action.GIVE_UP -> {
                    event("Touch handshake: RESUMED retries exhausted ($reason events=$events; UIBC worked before, PAUSED not sent) ${overlaySummary()}")
                    overlayAudit("retries-exhausted")
                }
            }
        }
        attempt(0)
        // Overlay-suspect audit: no UIBC 10s after invoke.
        if (reason == "invoke_app" && auditDoneForInvoke != server.invokeCount) {
            auditDoneForInvoke = server.invokeCount
            main.postDelayed({
                if (active && mutableTouch.value.events <= uibcAtTrigger)
                    overlayAudit("no-UIBC-10s-after-invoke")
            }, OverlayHandshake.AUDIT_AFTER_INVOKE_MS)
        }
    }

    /** 215 overlay-state transition timestamps, relative to auth. */
    private fun overlaySummary(): String {
        fun rel(at: Long) = if (at == 0L) "never" else "+${at - sessionStartElapsed}ms"
        val server = controlServer
        fun relEpoch(atMs: Long) =
            if (atMs == 0L) "never" else "+${atMs - sessionStartEpochMs}ms"
        return "invoke=${rel(invokeAt)} foreground=${rel(foregroundAt)} " +
            "trigger=$handshakeTriggerReason@${rel(handshakeTriggerAt)} " +
            "appStateSent=${server?.lastAppStateSentLabel}@${relEpoch(server?.lastAppStateSentAtMs ?: 0L)} " +
            "appStateAck=${server?.lastAppStateAckLabel}@${relEpoch(server?.lastAppStateAckAtMs ?: 0L)} " +
            "firstUIBC=${rel(firstUibcAt)} events=${mutableTouch.value.events} " +
            "uibc=${mutableTouch.value.stage} rawBytes=${mutableTouch.value.rawBytes} " +
            "decryptFailures=${mutableTouch.value.decryptFailures}"
    }

    /**
     * Build 215 overlay-audit: one dump that distinguishes the car-side
     * ICCOA layer (all modes, UIBC events=0) from the Dashboard
     * mini-surface (map rect only, UIBC incrementing). Called on
     * connect, first touch, and no-UIBC-10s-after-invoke.
     */
    private fun overlayAudit(reason: String) {
        main.post {
            val mode = when {
                carDisplay == null -> "Mirror/no-dashboard"
                carDisplay?.isExternalContent() == true -> "Lite"
                else -> "Dashboard"
            }
            event("overlay-audit ($reason) mode=$mode ${overlaySummary()}")
            val dump = carDisplay?.overlayAudit()
            if (dump == null) event("overlay-audit ($reason): no AionLink dashboard view tree in this mode; any overlay is car-side")
            else dump.lineSequence().forEach { event("overlay-audit ($reason) $it") }
        }
    }

    /** The socket belongs to WfdSource; after the first write failure the stream stops and later packets are dropped. */
    private fun tcpSender(socket: java.net.Socket): (ByteArray) -> Unit {
        val output = socket.getOutputStream()
        var failed = false
        return { bytes ->
            if (!failed) try {
                val started = System.nanoTime()
                output.write(TsRtpStreamer.tcpFrame(bytes))
                if ((System.nanoTime() - started) / 1_000_000 >= SLOW_WRITE_MS) slowWrites++
            } catch (_: Exception) { // incl. NetworkOnMainThreadException (174)
                failed = true
                main.post { stopStream("RTP_TCP_IO") }
            }
        }
    }

    private fun startBridgeAudio(streamer: TsRtpStreamer): BridgeAudio? = try {
        BridgeAudio({ frame, ptsUs -> streamer.onAudioFrame(frame, ptsUs) }, { error ->
            mutableStream.value = mutableStream.value.copy(audio = error); event("Bridge audio stopped: $error")
        }, onLevel = { level -> logAudioLevel(level) }, reduceClipping = { quality.reduceClipping.value }).also { bridgeAudio = it; it.start() }
    } catch (error: Exception) {
        mutableStream.value = mutableStream.value.copy(audio = "PUENTE_${error.javaClass.simpleName}"); null
    }

    /**
     * Build 66: a capture grant arrived after PLAY started the stream without
     * audio (the owner answered the one-tap request late, or the app was in
     * the background when the car connected). Take the grant and start
     * playback capture into the running stream; the phone is muted now that
     * AionLink audio is flowing. No-op when nothing is pending, when audio
     * is already running, or when the grant is gone. Called on the main
     * thread from the ViewModel's ProjectionService.observation collector.
     * Mirror video is NOT restarted here: mirror PLAY without a grant never
     * started a stream, and the car re-sends PLAY when it wants video.
     */
    /**
     * Build 80 fallback when the Shizuku route cannot start: share-screen
     * capture if a grant happens to be held (mirror), else Bluetooth —
     * with the build-66 mute rule (dashboard unmuted so Bluetooth is
     * audible, mirror muted as before).
     */
    private fun startShareCaptureOrBluetooth(streamer: TsRtpStreamer, granted: android.media.projection.MediaProjection?) {
        val audioPermitted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted != null && audioPermitted) {
            mutePhoneForSession()
            try {
                AudioCapture(granted, { frame, ptsUs -> streamer.onAudioFrame(frame, ptsUs) }, { error ->
                    mutableStream.value = mutableStream.value.copy(audio = error); event("Audio stopped: $error")
                }, onLevel = { level -> logAudioLevel(level) }, reduceClipping = { quality.reduceClipping.value })
                    .also { audioCapture = it; it.start() }
                mutableStream.value = mutableStream.value.copy(audio = "AAC")
            } catch (error: Exception) {
                mutableStream.value = mutableStream.value.copy(audio = "START_${error.javaClass.simpleName}")
            }
        } else {
            if (quality.mode() == ProjectionMode.MIRROR) mutePhoneForSession()
            mutableStream.value = mutableStream.value.copy(audio = "POR_BLUETOOTH_DEL_COCHE")
            event("Sound falls back to Bluetooth for this session")
        }
    }

    fun onCaptureGranted() {
        val streamer = pendingAudioStreamer ?: return
        if (audioCapture != null || bridgeAudio != null || shizukuCapture != null) { pendingAudioStreamer = null; return }
        val granted = ProjectionService.takeProjection() ?: return
        pendingAudioStreamer = null
        mutePhoneForSession()
        try {
            AudioCapture(granted, { frame, ptsUs -> streamer.onAudioFrame(frame, ptsUs) }, { error ->
                mutableStream.value = mutableStream.value.copy(audio = error); event("Audio stopped: $error")
            }, onLevel = { level -> logAudioLevel(level) }, reduceClipping = { quality.reduceClipping.value }).also { audioCapture = it; it.start() }
            mutableStream.value = mutableStream.value.copy(audio = "AAC")
            event("Capture granted late: AionLink audio started mid-stream")
        } catch (error: Exception) { mutableStream.value = mutableStream.value.copy(audio = "START_${error.javaClass.simpleName}") }
    }

    private var audioLevelsLogged = 0
    private var silentReports = 0

    /** Logs the first reports and any change between silence and sound, so a long session stays readable. */
    private fun logAudioLevel(level: Int) {
        val silent = level == 0
        val changed = silent != (silentReports > 0)
        silentReports = if (silent) silentReports + 1 else 0
        if (audioLevelsLogged < 6 || changed) {
            audioLevelsLogged++
            event(if (silent) "Captured audio: silence (nothing capturable playing)" else "Captured audio: peak=$level%")
        }
    }

    private fun stopStream(reason: String) {
        // Every exit path runs through here (stop, drop, error, mode switch), so the muted
        // phone volume always comes back — including when the next PLAY re-mutes it.
        restorePhoneVolume()
        savings.onStreamStopped()
        audioCapture?.close(); audioCapture = null
        shizukuCapture?.close(); shizukuCapture = null
        bridgeAudio?.close(); bridgeAudio = null
        videoDelay246?.close(); videoDelay246 = null // 246: drop held frames, never send after stop
        pendingAudioStreamer = null
        audioLevelsLogged = 0; silentReports = 0
        encoder?.close(); encoder = null
        carDisplay?.let { car ->
            carDisplay = null
            // A session left open makes Android Auto's developer server fail the next one with "Already connected".
            val bridge = headunitBridge; headunitBridge = null
            main.post { bridge?.close(); car.close() }
        }
        CarModeService.stop(context)
        datagrams?.close(); datagrams = null
        if (mutableStream.value.stage != "IDLE") {
            mutableStream.value = mutableStream.value.copy(stage = "STOPPED", detail = reason)
            event("Video stopped: $reason")
        }
    }

    /** Stop only the video stream (encoder / car display / bridge), keeping the CONTROL, RTSP and UIBC
     * listeners and the session alive. Used when the owner switches projection mode mid-session: the new
     * mode is read fresh when the car next sends PLAY. Does not need a new PIN. */
    fun restartStreamForModeSwitch() {
        stopStream("MODE_SWITCH")
        event("Projection mode changed; the picture restarts when the car asks for video again")
    }

    fun stop(reason: String?) {
        handshakeGeneration++ // 215: cancel pending handshake retries
        // Build 113: only a real car session ending may flip Bank
        // mode back ON. stop() is also called with no session at
        // all (app switch/background, user Stop while idle, failed
        // scan) — flipping Bank ON there turned wireless debugging
        // off and killed Shizuku whenever the owner opened or
        // left AionLink (owner screen recording 2026-12-21).
        val hadSession = active
        // Build 224: real session end pauses ALL media BEFORE
        // stopStream restores phone volume, so nothing blasts from
        // the phone speaker after disconnect. Mode switch uses
        // stopStream directly and never pauses; idle stop() with no
        // session (hadSession=false) leaves owner's music alone.
        if (reason != null && hadSession) MediaStop224.pauseAllOnDisconnect(context, reason) { event(it) }
        stopStream(reason ?: "NUEVA_SESION")
        controlServer?.close(); controlServer = null
        mediaServer?.close(); mediaServer = null
        sensorServer?.close(); sensorServer = null
        uibcServer?.close(); uibcServer = null
        source?.close(); source = null
        uibcKey?.fill(0); uibcKey = null
        // Build 68: the share stops only when the session really ends
        // (reason != null). onAuthenticated() calls stop(null) to reset the
        // session state — and build 66 stopped the share unconditionally
        // here, which destroyed a screen share the owner had started BEFORE
        // connecting: the next connection then found a stale, non-null
        // projection and never asked for a fresh grant, so no audio ever
        // started. A pre-started share now survives auth and PLAY takes it;
        // every real session end (user Stop, car disconnect, expiry) still
        // passes a reason and still stops the share. NOT in stopStream(): a
        // mode switch stops the stream but the session lives, and the next
        // PLAY still needs the grant.
        if (reason != null) ProjectionService.stop(context)
        // Build 109: session really ended and sharing is stopped ->
        // Bank mode back ON automatically. Shizuku keeps running;
        // only debugging/developer options are hidden again.
        if (reason != null && hadSession && BankMode.onCarDisconnected(context))
            event("Car disconnected: wireless debugging kept ON so shell stays alive (200); ABA may block until survival proven")
        if (reason != null && mutableRtsp.value.stage != "IDLE") event("Projection session closed: $reason")
        // The car ended the session (drive over, CarLink closed): the app is not involved, so
        // this is the only place that can bring the watch back for the next drive.
        if (reason == CAR_REQUESTED_DISCONNECT) onSessionClosedByCar()
    }
}

/**
 * Build 246: sender-side video delay for A/V sync (see play()).
 * Holds encoded access units [delayMs] in a bounded FIFO on its
 * own daemon thread; audio is never delayed. PTS is shifted by
 * the caller so released frames carry arrival-time PTS/PCR.
 * Bounded: if queued bytes exceed 16 MB (encoder burst / stalled
 * sink) the queue flushes immediately to catch up instead of
 * growing memory or dropping P-frames (which would corrupt the
 * picture until the next keyframe). close() drops held frames.
 */
class VideoDelay246(
    private val delayMs: Long,
    private val sink: (ByteArray, Long, Boolean) -> Unit,
) : AutoCloseable {
    private data class Held(val unit: ByteArray, val ptsUs: Long, val key: Boolean, val releaseAtMs: Long)
    private val queue = ArrayDeque<Held>()
    private var queuedBytes = 0L
    @Volatile private var running = false
    @Volatile var flushed246 = 0L; private set

    fun start() {
        running = true
        Thread({
            while (running) {
                val next = synchronized(queue) {
                    val head = queue.firstOrNull()
                    when {
                        head == null -> null
                        queuedBytes > 16_000_000L -> { flushed246++; queue.removeFirst() }
                        SystemClock.elapsedRealtime() >= head.releaseAtMs -> queue.removeFirst()
                        else -> null
                    }?.also { queuedBytes -= it.unit.size }
                }
                if (next != null) sink(next.unit, next.ptsUs, next.key)
                else Thread.sleep(5)
            }
        }, "AionLink-video-delay246").apply { isDaemon = true; start() }
    }

    fun offer(unit: ByteArray, ptsUs: Long, key: Boolean) {
        if (!running) { sink(unit, ptsUs, key); return }
        synchronized(queue) {
            queue.addLast(Held(unit, ptsUs, key,
                SystemClock.elapsedRealtime() + delayMs))
            queuedBytes += unit.size
        }
    }

    override fun close() {
        running = false
        synchronized(queue) { queue.clear(); queuedBytes = 0 }
    }
}
