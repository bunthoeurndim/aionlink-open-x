package org.aionlink.open

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.aionlink.bluetooth.BluetoothDiscovery
import org.aionlink.bluetooth.GattInspector
import org.aionlink.bluetooth.BleNegotiator
import org.aionlink.iccoa.ClientInfo
import org.aionlink.iccoa.ExperimentalAuthWire
import org.aionlink.iccoa.ExperimentalQuickAuth
import org.aionlink.iccoa.ServerInfo
import org.aionlink.iccoa.AddressDisclosure
import org.aionlink.iccoa.NormalLinkReadiness
import org.aionlink.iccoa.normalLinkReadiness
import org.aionlink.wifi.LocalP2p
import org.aionlink.wifi.P2pConnector
import org.aionlink.wifi.NetworkStage
import org.aionlink.core.*
import org.aionlink.iccoa.ICCOAProtocolAdapter
import org.aionlink.iccoa.GattStage
import org.aionlink.vehicles.VehicleProfiles
import org.aionlink.usb.UsbAccessoryClient

/** Build 73: dashboard and mirror share the ENTIRE screen only. The plain
 * system dialog offers "single app" too, and a single app breaks the car's
 * audio (the sound follows the shared app, not the dashboard). Android 14+
 * lets the app ask for the whole display directly, so the picker never
 * appears; older Android keeps the plain dialog. */
private fun android.media.projection.MediaProjectionManager.entireScreenCaptureIntent(): android.content.Intent =
    if (Build.VERSION.SDK_INT >= 34) {
        createScreenCaptureIntent(android.media.projection.MediaProjectionConfig.createConfigForDefaultDisplay())
    } else {
        createScreenCaptureIntent()
    }

class DiagnosticsViewModel(application: Application) : AndroidViewModel(application) {
    val discovery = BluetoothDiscovery(application)
    val gatt = GattInspector(application)
    val bootstrap = BleNegotiator(application)
    val network = P2pConnector(application)
    val session = SessionCoordinator(ICCOAProtocolAdapter())
    private val mutableEvents = MutableStateFlow(listOf("Research client started. Compatibility unverified."))
    val events = mutableEvents.asStateFlow()
    val usb = UsbAccessoryClient(application, ::event)
    val savings = PhoneSavings(application, ::event)
    val projection = ProjectionSession(application, savings, ::event, onSessionClosedByCar = { onSessionClosedByCar() })
    private var displayProbe: OwnDisplayProbe? = null
    private val virtualProbeJournal = VirtualProbeJournal(application)
    private val probeEnd = Runnable { stopDisplayProbe() }
    private val probeHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val mutableProbeRunning = MutableStateFlow(false)
    val probeRunning = mutableProbeRunning.asStateFlow()
    /** Local test without the car: lets the owner lock the phone and read in the export whether frames continue. */
    fun startDisplayProbe() {
        if (displayProbe != null || VirtualProbeService.running.value) return
        if (projection.active || ProjectionService.captureReady) {
            event("Stop projection and capture before starting the local probe")
            return
        }
        // Long enough for several reports with the phone locked: a brief lock says little.
        try {
            displayProbe = OwnDisplayProbe(getApplication(), onReport = ::event)
            displayProbe?.start()
            mutableProbeRunning.value = true
            event("Local probe started for up to 11 minutes; turn off the screen and then export the diagnostics")
            probeHandler.postDelayed(probeEnd, 11 * 60_000L)
        } catch (error: RuntimeException) {
            displayProbe?.close(); displayProbe = null
            event("Own-display probe failed: ${error.javaClass.simpleName}")
        }
    }
    fun stopDisplayProbe() {
        stopOwnDisplayProbe()
        VirtualProbeService.stop(getApplication())
    }
    /** The activity-bound probe only; the foreground-service probe deliberately outlives the ViewModel. */
    private fun stopOwnDisplayProbe() {
        probeHandler.removeCallbacks(probeEnd)
        displayProbe?.let { event("Own-display probe finished; rendered=${it.framesRendered}; direct drawing=${it.framesDrawn}; frames to encoder=${it.framesSubmitted}; H264=${it.framesEncoded}; non-increasing H264 clock=${it.timestampRegressions}"); it.close() }
        displayProbe = null
        mutableProbeRunning.value = false
    }
    private var headunitDisplay: CarModeDisplay? = null
    private var headunitPreviewBridge: HeadunitSurfaceBridge? = null
    private var headunitPreviewAudio: BridgeAudio? = null
    private val mutableHeadunitPreview = MutableStateFlow(false)
    val headunitPreview = mutableHeadunitPreview.asStateFlow()

    // No probe of Android Auto's head-unit server (127.0.0.1:5277) here: the build with the probe
    // (ea2274d) was the first whose Lite handshake went silent, and the 11:32 build without it
    // still connects. A bare TCP connect looks like it wedges the server's single-client handler,
    // so the server is left alone; Lite itself warns when the server stops answering.

    /**
     * Without the car: Open Headunit on AionLink's 1920x960 virtual display, encoded into an in-memory TS/RTP sink.
     * Reports frames every 5 s so the owner (or ADB) can see whether Android Auto renders there, also with the screen off.
     */
    fun startHeadunitPreview(activity: android.content.Context) {
        if (headunitDisplay != null || projection.active) { event("Local Android Auto test not started: another session is active"); return }
        val units = java.util.concurrent.atomic.AtomicLong()
        val streamer = org.aionlink.projection.TsRtpStreamer({ }, audio = true)
        val peak = java.util.concurrent.atomic.AtomicInteger(-1)
        try {
            // Same bitrate as a car session in car mode, so the test measures what the car receives.
            val display = CarModeDisplay(getApplication(), 1920, 960, 30, org.aionlink.projection.WfdFormats.relayBitrate(1920, 960, 30),
                onAccessUnit = { unit, pts, key -> units.incrementAndGet(); synchronized(streamer) { streamer.onAccessUnit(unit, pts, key) } },
                onError = { error -> probeHandler.post { event("Android Auto test: error $error"); stopHeadunitPreview() } },
                externalContent = true, onNote = { note -> probeHandler.post { event("Android Auto test: $note") } })
            display.start()
            headunitDisplay = display
            mutableHeadunitPreview.value = true
            CarModeService.start(getApplication())
            val input = display.externalInputSurface() ?: error("Missing encoder surface")
            event("Local Android Auto test: surface bridge without virtual display")
            val sound = try {
                BridgeAudio({ frame, pts -> synchronized(streamer) { streamer.onAudioFrame(frame, pts) } },
                    { error -> probeHandler.post { event("Android Auto test: bridge audio stopped: $error") } },
                    onLevel = { peak.set(it) }, reduceClipping = { projection.quality.reduceClipping.value }).also { headunitPreviewAudio = it; it.start() }
            } catch (error: Exception) { event("Android Auto test: bridge audio not started: ${error.javaClass.simpleName}"); null }
            HeadunitSurfaceBridge(getApplication(), input, sound) { result -> event("Android Auto test: $result") }
                .also { headunitPreviewBridge = it; it.start() }
            var last = 0L
            val tick = object : Runnable {
                override fun run() {
                    if (headunitDisplay !== display) return
                    val now = units.get()
                    val power = getApplication<Application>().getSystemService(android.os.PowerManager::class.java)
                    event("Android Auto test: H264 in 5 s=${now - last}; total=$now; relay frames=${display.relayedFrames}; datagrams=${streamer.datagramsSent}; interactive screen=${power.isInteractive}; " +
                        "bridge audio=${(headunitPreviewAudio?.bytesReceived ?: 0) / 1024} KiB, AAC=${streamer.audioFrames}, peak=${peak.get()}%")
                    last = now
                    probeHandler.postDelayed(this, 5000)
                }
            }
            probeHandler.postDelayed(tick, 5000)
        } catch (error: Exception) {
            headunitPreviewAudio?.close(); headunitPreviewAudio = null
            headunitDisplay?.close(); headunitDisplay = null; mutableHeadunitPreview.value = false
            event("Local Android Auto test failed: ${error.javaClass.simpleName}")
        }
    }

    fun stopHeadunitPreview() {
        headunitPreviewBridge?.close(); headunitPreviewBridge = null
        headunitPreviewAudio?.close(); headunitPreviewAudio = null
        headunitDisplay?.close()
        headunitDisplay = null
        if (mutableHeadunitPreview.value) { CarModeService.stop(getApplication()); event("Local Android Auto test stopped") }
        mutableHeadunitPreview.value = false
    }

    /** The virtual-display probe lives in a foreground service so it keeps running with the screen off. */
    fun startVirtualDisplayProbe() {
        if (displayProbe != null || VirtualProbeService.running.value) return
        if (projection.active || ProjectionService.captureReady) {
            event("Stop projection and capture before starting the local probe")
            return
        }
        VirtualProbeService.onReport = { message -> probeHandler.post { event(message) } }
        VirtualProbeService.start(getApplication())
        event("Virtual display probe 1920x960 started in a foreground service; up to 12 minutes; not DeX and does not stream to the car")
    }
    fun captureGranted(resultCode: Int, data: android.content.Intent?) {
        captureRequestPending = false
        cancelCaptureNotification()
        if (resultCode != android.app.Activity.RESULT_OK || data == null) {
            event("Screen capture not authorized")
            // Build 71, issue 2: a decline finishes the share choice —
            // the gate releases and the connection proceeds without
            // capture, instead of waiting or re-asking.
            captureDeclinedThisAttempt = true
            releaseShareGate("Screen share declined — connecting without capture")
            return
        }
        ProjectionService.start(getApplication(), resultCode, data)
        event("Screen capture authorized for this session; will be used after the receiver sends PLAY")
        // Build 71, issue 2: a grant finishes the share choice — a
        // connection held for the gate starts now.
        releaseShareGate(null)
    }

    /**
     * Build 66: ask for a capture grant at authentication, for mirror video
     * AND for dashboard audio (dashboard video needs none, but its AionLink
     * audio is playback capture). Lite needs none — its sound comes from the
     * Open Headunit bridge. The system dialog still needs one tap per grant
     * (Android privacy gate); zero-tap auto-share is impossible, and a
     * stopped grant's token is dead, so the share is re-requested every
     * connection. Exactly once per connection: the pending flag + timestamp
     * emission, re-emitted from resumed() if the app was in the background,
     * cleared on grant/deny/session end. When the app is in the background
     * the dialog cannot launch, so a notification says so once instead of
     * waiting silently.
     */
    private fun requestCaptureIfNeeded() {
        val audioPermitted = getApplication<Application>().checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        // Build 68: a projection that exists but was already consumed by a
        // previous stream is NOT a grant — build 66 read `projection != null`
        // here, so after auth destroyed a pre-started share (or a previous
        // stream consumed it) the prompt was suppressed and no audio ever
        // started. captureReady is false for a consumed/stale projection,
        // so the system dialog is shown once for the fresh grant.
        if (!captureNeeded(projection.quality.mode(), ProjectionService.captureReady, audioPermitted,
                effectiveSoundRoute(projection.quality.shizukuSound.value, projection.quality.shizukuSoundMode.value, ShizukuAudio.ready(getApplication())))) {
            captureRequestPending = false
            cancelCaptureNotification()
            return
        }
        captureRequestPending = true
        mutableCaptureRequest.value = System.currentTimeMillis()
        event("Screen capture needed for the car session; opening the system dialog")
        if (!activityResumed) notifyCaptureNeeded()
    }

    /** One notification per capture request, opening the app so the system
     * dialog can launch (it cannot launch while the app is in the background).
     * Cancelled when the dialog is answered or the session ends. */
    private fun notifyCaptureNeeded() {
        if (captureNotified) return
        val app = getApplication<Application>()
        if (app.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) return
        captureNotified = true
        val manager = app.getSystemService(android.app.NotificationManager::class.java) ?: return
        manager.createNotificationChannel(android.app.NotificationChannel(captureChannel, "Car sound",
            android.app.NotificationManager.IMPORTANCE_HIGH))
        val open = android.content.Intent(app, MainActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = android.app.PendingIntent.getActivity(app, 0, open,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
        val notification = android.app.Notification.Builder(app, captureChannel)
            .setContentTitle("Car sound needs one tap")
            .setContentText("Tap to share the screen once — the whole screen, so the sound follows")
            .setSmallIcon(android.R.drawable.ic_menu_upload)
            .setContentIntent(pending).setAutoCancel(true).build()
        try { manager.notify(captureNotifyId, notification) } catch (_: SecurityException) { }
    }

    private fun cancelCaptureNotification() {
        captureNotified = false
        try { getApplication<Application>().getSystemService(android.app.NotificationManager::class.java)?.cancel(captureNotifyId) }
        catch (_: Exception) { }
    }

    /**
     * Build 73, issue 2: the Wi-Fi gate blocked a connection — ask, don't
     * just note it. Exactly once per blocked connection: the pending flag +
     * timestamp emission, re-emitted from resumed() if the app was in the
     * background, cleared when answered.
     */
    private fun requestWifiPromptIfNeeded() {
        wifiPromptPending = true
        mutableWifiPrompt.value = System.currentTimeMillis()
        event("Wi-Fi is off — asking to turn it on before connecting")
        if (!activityResumed) notifyWifiNeeded()
    }

    /** One notification per Wi-Fi prompt, opening the app so the dialog can
     * show (it cannot show while the app is in the background). Cancelled
     * when the prompt is answered. */
    private fun notifyWifiNeeded() {
        if (wifiNotified) return
        val app = getApplication<Application>()
        if (app.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) return
        wifiNotified = true
        val manager = app.getSystemService(android.app.NotificationManager::class.java) ?: return
        manager.createNotificationChannel(android.app.NotificationChannel(wifiChannel, "Wi-Fi",
            android.app.NotificationManager.IMPORTANCE_HIGH))
        val open = android.content.Intent(app, MainActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = android.app.PendingIntent.getActivity(app, 0, open,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
        val notification = android.app.Notification.Builder(app, wifiChannel)
            .setContentTitle("Wi-Fi is off — turn it on to connect")
            .setContentText("Tap to open AionLink and turn Wi-Fi on for the car")
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentIntent(pending).setAutoCancel(true).build()
        try { manager.notify(wifiNotifyId, notification) } catch (_: SecurityException) { }
    }

    private fun cancelWifiNotification() {
        wifiNotified = false
        try { getApplication<Application>().getSystemService(android.app.NotificationManager::class.java)?.cancel(wifiNotifyId) }
        catch (_: Exception) { }
    }

    /** The Wi-Fi prompt was answered (turned on or dismissed): stop asking
     * until the next blocked connection. */
    fun wifiPromptAnswered() {
        wifiPromptPending = false
        cancelWifiNotification()
    }
    fun event(message: String) {
        // Events are already anonymized for export; mirroring them to the local log lets ADB follow a test.
        android.util.Log.i("AionLink", message)
        val next = mutableEvents.value + "${java.time.Instant.now()} $message"
        droppedEvents += (next.size - 500).coerceAtLeast(0)
        mutableEvents.value = next.takeLast(500)
    }
    private val exportCapture = DiagnosticExport()
    private val mutablePinRequest = MutableStateFlow<String?>(null)
    val pinRequest = mutablePinRequest.asStateFlow()
    private val mutableCodeReadiness = MutableStateFlow(CodeReadiness.IDLE)
    val codeReadiness = mutableCodeReadiness.asStateFlow()
    private val runId = java.util.UUID.randomUUID().toString().take(8)
    private var droppedEvents = 0
    private val mutableConnectionNotice = MutableStateFlow("Check the requirements before entering a code")
    val connectionNotice = mutableConnectionNotice.asStateFlow()
    /** Semi-auto screen share (build 55): when a mirror-mode session authenticates without a
     * capture grant, the app asks for capture itself instead of waiting for the Prepare button.
     * The value is a timestamp so each request is a new emission; the UI launches the system
     * dialog only while the activity is resumed, and resumed() re-emits while it is pending. */
    private val mutableCaptureRequest = MutableStateFlow(0L)
    val captureRequest = mutableCaptureRequest.asStateFlow()
    private var captureRequestPending = false
    /** Build 73, issue 2 — Wi-Fi prompt, mirroring the capture request: a
     * timestamp emission the UI turns into a dialog while resumed, re-emitted
     * from resumed() if the app was in the background, plus one notification
     * in the meantime. */
    private val mutableWifiPrompt = MutableStateFlow(0L)
    val wifiPrompt = mutableWifiPrompt.asStateFlow()
    private var wifiPromptPending = false
    private var wifiNotified = false
    private val wifiChannel = "aionlink-wifi"
    private val wifiNotifyId = 6

    /**
     * Build 74: app updates silently switch the Car touch accessibility
     * service off — the first launch on a new version asks once, when
     * it is off. Exactly once per update: the recorded version moves
     * forward as soon as the check runs, so a dismissed prompt never
     * nags twice for the same build (the home screen's Car touch setup
     * row still shows the missing step). A fresh install records its
     * version without prompting — the setup list covers it.
     */
    private val carTouchPrefs = getApplication<Application>()
        .getSharedPreferences("aionlink_car_touch", Context.MODE_PRIVATE)
    private val mutableCarTouchPrompt = MutableStateFlow(0L)
    val carTouchPrompt = mutableCarTouchPrompt.asStateFlow()

    private fun requestCarTouchPromptIfNeeded() {
        val app = getApplication<Application>()
        val current: Long = try {
            @Suppress("DEPRECATION")
            app.packageManager.getPackageInfo(app.packageName, 0).versionCode.toLong()
        } catch (_: Exception) { return }
        val seen = carTouchPrefs.getLong("last_version", 0L)
        if (seen == current) return
        carTouchPrefs.edit().putLong("last_version", current).apply()
        if (seen != 0L && TouchInjectionService.instance == null) {
            mutableCarTouchPrompt.value = System.currentTimeMillis()
            event("Car touch is off after the update — asking to re-enable it")
        }
    }
    private var carTouchConnectPromptAt = 0L
    /** Build 164: also prompt on car connect if Car touch is off (updates
     * switch it off; owner log accessibility active=false). Throttled. */
    fun requestCarTouchPromptOnConnect() {
        if (TouchInjectionService.instance != null) return
        val now = System.currentTimeMillis()
        if (now - carTouchConnectPromptAt < 10 * 60_000L) return
        carTouchConnectPromptAt = now
        mutableCarTouchPrompt.value = now
        event("Car touch accessibility is OFF at connect — asking to re-enable it")
    }
    /** Build 71, issue 3 — Wi-Fi state for the connection screen's
     * Wi-Fi row (and the Wi-Fi gate in prepareConnection). Refreshed
     * when the activity resumes and whenever the gate trips, so the row
     * always shows the live state. */
    private val mutableWifiOn = MutableStateFlow(isWifiEnabled())
    val wifiOn = mutableWifiOn.asStateFlow()
    fun isWifiEnabled(): Boolean =
        getApplication<Application>().getSystemService(android.net.wifi.WifiManager::class.java)?.isWifiEnabled == true
    /** True while the activity is resumed; the capture dialog only launches then. */
    private var activityResumed = false
    /** The capture notification was already posted for this request; one per request, not one per reconnect attempt. */
    private var captureNotified = false
    private val captureChannel = "aionlink-capture"
    private val captureNotifyId = 5
    private class Prepared(val peerId: String, val local: LocalP2p)
    private var prepared: Prepared? = null
    private var attemptNumber = 0
    /** Set when the car-found alert opens the app: the next ICCOA candidate is prepared
     * automatically and the code dialog opens with automatic AUTH pre-checked. */
    var autoConnectPending = false
    var autoAuthDefault = false
    /**
     * Build 71, issue 2 — the share-then-connect gate. The app asks for
     * screen share FIRST and WAITS until the owner finishes the share
     * choice before starting the connection: [shareGatedPeerId] holds
     * the connection that is waiting, [shareGateReleased] is set when
     * the choice is finished (granted, declined, or the 120 s timeout),
     * [shareGateFiredThisAttempt] records that this attempt asked at
     * all (so the auth-time prompt never re-asks — one prompt per
     * connection), and [captureDeclinedThisAttempt] records a decline
     * (the connection proceeds without capture). All four reset at the
     * start of a new attempt (scan) and at any session end (stopAll).
     */
    private var shareGatedPeerId: String? = null
    private var shareGatedSkipQuick: Boolean = false
    private var shareGateReleased: Boolean = false
    private var shareGateFiredThisAttempt: Boolean = false
    private var captureDeclinedThisAttempt: Boolean = false
    /** 120 s: a share dialog the owner never answers must not brick
     * auto-connect — the gate releases and the connection proceeds
     * without capture (dashboard video needs none; audio falls back
     * to Bluetooth). */
    private val shareGateTimeout = Runnable { releaseShareGate("Share choice timed out — connecting without it") }

    /** Release the share gate and, when a connection was held for it, start it now. */
    private fun releaseShareGate(reason: String?) {
        prepareHandler.removeCallbacks(shareGateTimeout)
        shareGateReleased = true
        val peer = shareGatedPeerId
        shareGatedPeerId = null
        if (reason != null) event(reason)
        if (peer != null) prepareConnection(peer, skipQuick = shareGatedSkipQuick)
    }
    /** Auto-reconnect after a drop (build 47). When a live session ends unexpectedly the app
     * retries by itself with QUICK (no code): at most 3 attempts, waiting right away, then
     * 15 s, then 45 s. After that it falls back to the watch. Never on a user Stop. Each
     * attempt is an auto scan, so it reuses the watch's auto-connect path: car found →
     * prepareConnection, QUICK when a key is saved. */
    private var reconnecting = false
    private var reconnectAttempts = 0
    private var reconnectJob: Job? = null
    private val maxReconnectAttempts = 3
    private val reconnectDelaysMs = longArrayOf(0L, 15_000L, 45_000L)
    fun onAutoConnectIntent() {
        if (projection.active || quickPending || mutablePinRequest.value != null) return
        autoConnectPending = true
        autoAuthDefault = true
        if (discovery.hasPermissions()) scan()
        else {
            autoConnectPending = false
            autoAuthDefault = false
            event("Bluetooth permissions missing; find the car manually")
        }
    }

    /** One choice for the projection mode (build 76: locked while
     * connected — the other modes stay disabled until disconnect, by
     * the owner's rule; the UI disables them and this guard backs it). */
    fun switchProjectionMode(mode: ProjectionMode) {
        if (projection.quality.mode() == mode) return
        if (projection.active) {
            event("Mode is locked while connected (${projection.quality.mode().name}); disconnect to switch")
            return
        }
        projection.quality.setMode(mode)
        event("Projection mode set to ${mode.name}; applies to the next connection")
    }
    private val pendingAutoPin = PendingAuthCode()
    /** QUICK reconnect state for the current attempt only; the peer record itself lives in
     * QuickConnectStore and survives restarts. Cleared whenever the attempt is abandoned. */
    private val quickStore by lazy { QuickConnectStore(getApplication()) }
    private var quickServerId: String? = null
    private var quickPeerId: String? = null
    private var quickPending = false
    private var quickAttemptActive = false
    private var quickServerInfo: ServerInfo? = null
    private fun clearQuickState() {
        quickPending = false; quickAttemptActive = false
        quickServerId = null; quickPeerId = null; quickServerInfo = null
    }
    private val autoAuthExpiry = Runnable { clearAutoAuth("Automatic AUTH expired before connecting") }
    private fun clearAutoAuth(reason: String? = null) {
        prepareHandler.removeCallbacks(autoAuthExpiry)
        if (!pendingAutoPin.clear()) return
        if (reason != null) event(reason)
    }
    private val prepareHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val backgroundExpiry = Runnable { stopAll("Maximum background link time exhausted (50 s)") }
    private val prepareExpiry = Runnable { cancelPrepared("Preparation for entering the code expired") }
    private fun operationBusy() = bootstrap.state.value.busy || network.state.value.busy || usb.state.value.busy ||
        network.authProbe.value.busy || network.authExchange.value.busy ||
        gatt.state.value.stage in setOf(GattStage.CONNECTING, GattStage.LINK_CONNECTED, GattStage.DISCOVERING_SERVICES)
    fun captureExport(): Boolean {
        if (operationBusy()) { event("Export postponed: wait for the result or tap Stop"); return false }
        event("Export requested: snapshot before the Android picker")
        val text = export()
        exportCapture.capture { text }
        // Build 144: Save diagnostics also uploads the same text (semi-auto).
        ReportUploader.enqueue(getApplication(), "diagnostics", text)
        if (ReportUploader.enabled(getApplication()))
            event("Diagnostics also uploading to reports server")
        return true
    }
    fun consumeExport() = exportCapture.consume()
    /** 202: explicit Upload diagnostics with visible status.
     * Same anonymized text as Save diagnostics; Muse fetches the
     * uploaded log from the reports server for investigation, so
     * Naomi need not send the file in chat. */
    fun uploadDiagnostics(onStatus: (String) -> Unit) {
        val text = export()
        event("Upload diagnostics requested (202)")
        ReportUploader.uploadNow(getApplication(), "diagnostics", text) { msg ->
            event(msg); onStatus(msg)
        }
    }
    fun scan(iccoaOnly: Boolean = true) {
        AutoConnectService.stop(getApplication())
        // Build 71: a new attempt re-arms the share gate (and forgets
        // the previous attempt's decline), so each connection asks at
        // most once, and only when it needs a grant.
        prepareHandler.removeCallbacks(shareGateTimeout)
        shareGatedPeerId = null
        shareGateReleased = false
        shareGateFiredThisAttempt = false
        captureDeclinedThisAttempt = false
        clearAutoAuth("Automatic AUTH cancelled by new search"); cancelPrepared(); gatt.cancel(); bootstrap.cancel("New search"); network.stop("New search")
        discovery.stop()
        session.startDiscovery(); event("Modo: ${if (iccoaOnly) "ICCOA FCFB" else "general Classic/BLE"}"); event("Bluetooth discovery requested by the user")
        discovery.start(iccoaOnly) { error ->
            if (error != null) {
                session.transportError(); event(error)
                val wasAuto = autoConnectPending
                autoConnectPending = false; autoAuthDefault = false
                if (wasAuto) onAutoScanFinished()
            } else {
                session.discoveryFinished()
                event("UUID candidates: ${discovery.devices.value.count { it.recognizedServices.isNotEmpty() }}")
                event("Discovery finished: ${discovery.devices.value.size} observations")
                // A tap on the car-found notification sets autoConnectPending and starts this
                // scan; if the scan ends with no car in range, say so instead of going quiet.
                if (autoConnectPending && discovery.devices.value.none { it.recognizedServices.isNotEmpty() }) {
                    autoConnectPending = false; autoAuthDefault = false
                    if (!reconnecting) event("Car not found in this scan; tap Find my car to try again")
                    onAutoScanFinished()
                }
            }
        }
    }
    fun stop() {
        cancelReconnect("stopped by the user")
        stopAll("Stopped by the user")
    }
    private fun stopAll(reason: String, restartWatch: Boolean = true) {
        prepareHandler.removeCallbacks(backgroundExpiry)
        captureRequestPending = false
        cancelCaptureNotification()
        // Build 71: a session end clears the share gate, so the next
        // attempt re-arms it cleanly.
        prepareHandler.removeCallbacks(shareGateTimeout)
        shareGatedPeerId = null
        shareGateReleased = false
        shareGateFiredThisAttempt = false
        captureDeclinedThisAttempt = false
        clearAutoAuth("Automatic AUTH cancelled: $reason")
        cancelPrepared(reason); discovery.stop(); gatt.cancel(); bootstrap.cancel(reason); network.stop(reason)
        projection.stop(reason)
        usb.stop(); session.disconnect(); event(reason)
        // The watch must survive a session ending for any reason (user Stop, the car closing
        // it, background expiry): if the owner left it on, restart it so the next drive
        // auto-connects. start() ignores a refused background start instead of crashing.
        // A reconnect episode keeps the watch off while it retries; it restarts the watch
        // itself if it gives up, so its callers pass restartWatch = false.
        if (restartWatch && projection.quality.autoWatch.value) AutoConnectService.start(getApplication())
    }
    fun inspect(peerId: String) {
        val peer = discovery.observedBleDevice(peerId)
        if (peer == null) { event("Device unavailable; run a new search"); return }
        discovery.stop()
        event("GATT connection requested to temporary ID $peerId")
        gatt.inspect(peerId, peer) { result ->
            if (result.stage == GattStage.INSPECTED) {
                event("GATT checked and closed: services=${result.serviceCount}; UnionShare=${result.unionSharePresent}; no ICCOA session")
            } else event("GATT inspection: ${result.stage}; ${result.error ?: "no detail"}")
        }
    }
    fun prepareConnection(peerId: String, readOnly: Boolean = false, skipQuick: Boolean = false) {
        // Build 166 (owner rule): auto + manual connect must NOT require
        // Wi-Fi / wireless debugging / Bank / shell prerequisites ON
        // before connecting. Every state proceeds directly to car
        // P2P (road mode); shell start runs in background when real
        // Wi-Fi exists, late-shell watcher switches sound. Only truly
        // impossible holds remain: BLE car not found / no BLE permission.
        if (!readOnly) requestCarTouchPromptOnConnect()
        if (!readOnly && projection.quality.mode() != ProjectionMode.LITE) {
            val ws = ShellService.wifiState(getApplication())
            val shell = ShellService.isRunning()
            val bank = BankMode.isOn(getApplication())
            ShellService.pinnedPort(getApplication()) // clears stale pin (194)
            val path = when {
                shell -> "shell-running"
                ShellService.noNetworkBlocker(ws) -> "road-no-real-wifi"
                else -> "shell-dead-real-wifi-background-start"
            }
            event("Connect check shell first: shellOn=$shell path=$path wifi=$ws bankOn=$bank; " + if (shell) "proceed immediately, no wifi/other checks" else "connect car anyway, shell start parallel, sound fallback")
            mutableConnectionNotice.value = if (shell) "Connecting car (shell ready)…"
                else "Shell connecting… please wait"
            if (shell) {
                // ABA-safe: wireless OFF, never turn it on for a running shell.
                ShellService.ensureReadyAndVerify(getApplication(), "connect") { event("Pre-connect shell: $it") }
            } else if (!ShellService.noNetworkBlocker(ws)) {
                // Build176 owner: manual/auto car connect first ensures
                // shell + wireless debugging connecting, before/with car.
                ShellService.ensureReadyAndVerify(getApplication(), "connect-background") {
                    event("Background shell: $it")
                    mutableConnectionNotice.value = if (ShellService.isRunning()) "Shell ready — connecting car…" else "Shell OFF — connecting car, sound fallback"
                }
            }
        }
        val holdForShell = !readOnly && projection.quality.mode() != ProjectionMode.LITE &&
            !ShellService.isRunning() &&
            !ShellService.noNetworkBlocker(ShellService.wifiState(getApplication()))
        if (holdForShell) {
            event("Connect hold: shell connecting, dashboard held until ready/timeout")
            val started = android.os.SystemClock.elapsedRealtime()
            val handler = android.os.Handler(android.os.Looper.getMainLooper())
            fun poll() {
                if (ShellService.isRunning() || android.os.SystemClock.elapsedRealtime() - started > 20000) {
                    event("Connect hold released shell=${ShellService.isRunning()}")
                    prepareConnectionInternal(peerId, readOnly, skipQuick)
                } else handler.postDelayed({ poll() }, 500)
            }
            poll()
        } else prepareConnectionInternal(peerId, readOnly, skipQuick)
    }
    private fun prepareConnectionInternal(peerId: String, readOnly: Boolean = false, skipQuick: Boolean = false) {
        event("Connect mode=${projection.quality.mode()} shell=${ShellService.isRunning()} bank=${BankMode.isOn(getApplication())}")
        if (discovery.observedBleDevice(peerId) == null) { event("Receiver unavailable; search again"); return }
        if (!readOnly) {
            // Build 71, issue 3 — Wi-Fi gate, before ANY connect work:
            // connecting to the car needs direct Wi-Fi, and with Wi-Fi
            // off the attempt must not start at all. The notice says
            // why, and the connection screen's Wi-Fi row offers to open
            // Wi-Fi settings. The watch retries on its next window once
            // Wi-Fi is back on.
            // Build 166: Wi-Fi OFF is not a hold — attempt P2P directly,
            // Android/car result decides; log the state taken.
            mutableWifiOn.value = isWifiEnabled()
            if (!mutableWifiOn.value) event("Connect path: Wi-Fi OFF, proceeding directly to car P2P (no hold)")
            // Build 71, issue 2 — share gate: ask for screen share
            // FIRST and WAIT until the owner finishes the share choice
            // (grants or declines) before connecting to the car. Before
            // this the car-found alert / auto-connect watch started the
            // connection immediately, so the car was already connected
            // before she had picked "single app" or "entire screen".
            // Zero-tap auto-share is still impossible (Android grants
            // capture only through the system dialog); what this fixes
            // is the WAITING. The gate releases on grant, on decline,
            // or after 120 s — never a loop of prompts.
            val audioPermitted = getApplication<Application>().checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            // Build 77: ask fresh on every connection. A grant prepared
            // earlier (and never used) used to let mirror connect with
            // no dialog at all, which read as "no permission request".
            // Release it at the start of a new attempt so the gate
            // below asks again; a released/declined gate this attempt
            // is left alone (one prompt per connection, never a loop).
            if (!shareGateReleased && !captureDeclinedThisAttempt &&
                projection.quality.mode() != ProjectionMode.LITE && ProjectionService.captureReady &&
                captureNeeded(projection.quality.mode(), false, audioPermitted,
                    effectiveSoundRoute(projection.quality.shizukuSound.value, projection.quality.shizukuSoundMode.value, ShizukuAudio.ready(getApplication())))) {
                ProjectionService.releaseGrant()
                event("Released the held screen-share grant so this connection asks fresh")
            }
            if (shareGateNeeded(projection.quality.mode(), ProjectionService.captureReady,
                    audioPermitted, shareGateReleased, captureDeclinedThisAttempt,
                    effectiveSoundRoute(projection.quality.shizukuSound.value, projection.quality.shizukuSoundMode.value, ShizukuAudio.ready(getApplication())))) {
                shareGatedPeerId = peerId
                shareGatedSkipQuick = skipQuick
                shareGateFiredThisAttempt = true
                // Build 72: name the mode, so it is obvious WHY the app is
                // asking — in Lite no share is ever needed (the gate never
                // fires there), so a bare "share the screen" read as a
                // demand out of nowhere.
                mutableConnectionNotice.value = "Share the whole screen once to connect (${modeDisplayName(projection.quality.mode())}) so the sound follows"
                event("Waiting for the screen-share choice before connecting to the car")
                requestCaptureIfNeeded()
                prepareHandler.postDelayed(shareGateTimeout, 120_000L)
                return
            }
        }
        cancelPrepared(); discovery.stop(); gatt.cancel(); bootstrap.reset()
        attemptNumber++; event("Local attempt #$attemptNumber; mode=${if (readOnly) "READ_ONLY_NO_PIN" else "NORMAL_CLIENT_INFO"}")
        event(if (readOnly) "Read query requested: does not use a PIN" else "Local check before requesting a PIN")
        mutableConnectionNotice.value = "Checking local Wi-Fi Direct..."
        // The code dialog opens only on the PIN path below: showing it here put the code box
        // over a QUICK connection that needs no code, and closing it killed the live session.
        if (!readOnly) {
            mutableCodeReadiness.value = CodeReadiness.PREPARING
        }
        network.prepare { local ->
            if (readOnly) {
                mutableConnectionNotice.value = "Diagnostic query without PIN or ClientInfo; not authentication"
                val peer = discovery.observedBleDevice(peerId)
                if (peer == null) { network.stop(); return@prepare }
                bootstrap.readAvailableServerInfo(peer) { info ->
                    event("ServerInfo obtained via READ; network=${info.mode}; port=${info.portStatus}; range=${info.portRange}; no ICCOA session")
                    network.connect(info)
                }
            } else if (local.platformAddress.disclosure == AddressDisclosure.UNAVAILABLE) {
                val message = "Android did not return usable local P2P data. None will be fabricated, and the key will not be sent without that data."
                mutableCodeReadiness.value = CodeReadiness.BLOCKED
                mutableConnectionNotice.value = message; event(message); network.stop("Local requirement unavailable")
            } else {
                quickServerId = try { discovery.observedBleDevice(peerId)?.address } catch (_: SecurityException) { null }
                val record = if (!skipQuick) quickServerId?.let { quickStore.peerRecord(it) } else null
                // A saved key is enough when the local P2P data is usable at all: Android 17 anonymizes
                // the local address (02:00:00:00:00:00), so AVAILABLE is never true on this phone and the
                // shortcut never fired. The QUICK bootstrap accepts the anonymized identity with consent,
                // exactly like the normal exchange; UNAVAILABLE already blocks the whole connection above.
                if (record != null && local.platformAddress.disclosure != AddressDisclosure.UNAVAILABLE) {
                    // Saved key for this car: connect without the code. Any failure falls back to the dialog.
                    quickPeerId = peerId
                    quickPending = true
                    mutableCodeReadiness.value = CodeReadiness.PREPARING
                    mutableConnectionNotice.value = "Saved key found for this car; connecting without the code"
                    event("Quick connect: saved key found for this car; trying without the code")
                    startQuickBootstrap(peerId, local, record)
                } else {
                    prepared = Prepared(peerId, local)
                    val anonymous = local.platformAddress.disclosure == AddressDisclosure.ANDROID_ANONYMIZED
                    mutableCodeReadiness.value = if (anonymous) CodeReadiness.ANONYMIZED_EXPERIMENT else CodeReadiness.READY
                    mutablePinRequest.value = peerId
                    mutableConnectionNotice.value = if (anonymous)
                        ANONYMIZED_EXPERIMENT_DETAIL
                        else "Local requirements available. Enter your receiver's code"
                    event("Local metadata: ${local.platformAddress.disclosure}; valor omitido")
                    prepareHandler.postDelayed(prepareExpiry, 60000)
                }
            }
        }
    }
    fun cancelPrepared(reason: String = "Code entry cancelled") {
        // A QUICK attempt in flight or a live session is not a pending code entry: closing the
        // dialog (or a second auto-connect tap) must never tear it down. Stopping everything
        // still works: stopAll() stops the network and the projection itself.
        if (quickPending || projection.active) return
        prepareHandler.removeCallbacks(prepareExpiry)
        autoAuthDefault = false
        clearQuickState()
        val existed = prepared != null
        val hadDialog = mutablePinRequest.value != null
        val wasPreparing = mutableCodeReadiness.value == CodeReadiness.PREPARING
        prepared = null; mutablePinRequest.value = null; mutableCodeReadiness.value = CodeReadiness.IDLE
        if (existed || hadDialog) network.stop(reason)
        if (existed || wasPreparing) { mutableConnectionNotice.value = reason; event(reason) }
    }
    /** QUICK reconnect: the BLE exchange carries the stored authentication token instead of a PIN,
     * exactly as Xiaomi's client does; the TCP AUTH that follows proves the stored key. */
    private fun startQuickBootstrap(peerId: String, local: LocalP2p, record: QuickConnectStore.PeerRecord) {
        val peer = discovery.observedBleDevice(peerId)
        if (peer == null) { fallbackToPin(peerId); return }
        try {
            val preferences = getApplication<Application>().getSharedPreferences("own-client", 0)
            val id = preferences.getString("id", null) ?: java.util.UUID.randomUUID().toString().replace("-", "").take(6).also {
                preferences.edit().putString("id", it).apply()
            }
            // The saved key only exists because the owner already consented to the anonymized experiment
            // in the PIN connection that stored it, so QUICK reuses that consent; passing false made the
            // ClientInfo constructor reject the anonymized identity before any BLE exchange.
            val hello = ClientInfo(id, Build.MODEL, "000000", local.platformAddress, local.supports5Ghz, true, record.authentication)
            mutableConnectionNotice.value = "Trying saved key; waiting for the car to answer"
            bootstrap.start(peer, hello) { info ->
                quickServerInfo = info
                mutableConnectionNotice.value = "BLE response received; network ${info.mode}; port=${info.portStatus}; quick authentication pending"
                event("ServerInfo received for quick connect; requesting network ${info.mode}; port=${info.portStatus}; range=${info.portRange}")
                network.connect(info)
            }
        } catch (e: IllegalArgumentException) {
            event("Quick connect failed before contacting the car: ${e.message ?: "invalid local data"}")
            fallbackToPin(peerId)
        }
    }
    /** Quick connect did not work out; ask for the code exactly as before. The P2P group is torn down
     * first so the retry prepares from the same state as a fresh attempt. */
    private fun fallbackToPin(peerId: String) {
        // QUICK failed and the code dialog takes over: the automatic reconnect cannot
        // continue without the owner, so the episode ends here.
        if (reconnecting) { reconnectJob?.cancel(); reconnectJob = null; reconnecting = false; reconnectAttempts = 0 }
        clearQuickState()
        event("Quick connect unavailable; asking for the code")
        network.stop("Quick connect failed; asking for the code")
        prepareConnection(peerId, skipQuick = true)
    }
    /** Starts the QUICK AUTH once the P2P group is up. Any problem here falls back to the code dialog. */
    private fun startQuickAuth() {
        val peerId = quickPeerId
        val serverId = quickServerId
        if (peerId == null || serverId == null) {
            clearQuickState()
            event("Quick connect unavailable; asking for the code")
            if (peerId != null) fallbackToPin(peerId)
            return
        }
        val record = quickStore.peerRecord(serverId)
        val keyPair = quickStore.authKeyPair(serverId)
        val preferences = getApplication<Application>().getSharedPreferences("own-client", 0)
        val id = preferences.getString("id", null)
        if (record == null || keyPair == null || id == null) {
            fallbackToPin(peerId)
            return
        }
        if (network.authExchange.value.busy || network.authProbe.value.busy) {
            // Another check owns the AUTH channel; leave it alone. The saved key stays for next time.
            clearQuickState()
            mutableConnectionNotice.value = "Quick connect skipped: another check is running"
            event("Quick connect skipped: another authentication or port check is running")
            return
        }
        try {
            val quick = ExperimentalQuickAuth(keyPair, record.serverAuthPoint, id.toByteArray(Charsets.US_ASCII), Build.MODEL, ExperimentalAuthWire.CLIENT_WORK_MODES)
            quickAttemptActive = true
            network.startQuickAuthExchange(quick, id.toByteArray(Charsets.US_ASCII), Build.MODEL)
        } catch (_: Exception) {
            fallbackToPin(peerId)
        }
    }
    fun submitPin(pin: String, consentToAnonymized: Boolean, automaticAuth: Boolean) {
        val request = prepared ?: return
        AutoConnectService.stop(getApplication())
        autoAuthDefault = false
        // Without capture the car receives no video and closes the session after about 10 s, showing an error.
        if (automaticAuth && !ProjectionService.captureReady && !projection.quality.carMode.value) {
            cancelPrepared(if (displayProbe != null || VirtualProbeService.running.value)
                "Connection not started: a local test is running. Stop it, tap 'Prepare screen and audio capture', and reconnect"
                else "Connection not started: tap 'Prepare screen and audio capture' before each connection. Nothing was sent to the car")
            return
        }
        val disclosure = request.local.platformAddress.disclosure
        val permitted = disclosure == AddressDisclosure.AVAILABLE && mutableCodeReadiness.value == CodeReadiness.READY ||
            disclosure == AddressDisclosure.ANDROID_ANONYMIZED && mutableCodeReadiness.value == CodeReadiness.ANONYMIZED_EXPERIMENT && consentToAnonymized
        if (!permitted || network.state.value.stage != NetworkStage.READY) {
            cancelPrepared("Network preparation is no longer available; code discarded")
            return
        }
        prepareHandler.removeCallbacks(prepareExpiry)
        prepared = null; mutablePinRequest.value = null; mutableCodeReadiness.value = CodeReadiness.IDLE
        val peer = discovery.observedBleDevice(request.peerId)
        if (peer == null || disclosure == AddressDisclosure.UNAVAILABLE) { network.stop(); return }
        quickServerId = try { peer.address } catch (_: SecurityException) { null }
        try {
            val preferences = getApplication<Application>().getSharedPreferences("own-client", 0)
            val id = preferences.getString("id", null) ?: java.util.UUID.randomUUID().toString().replace("-", "").take(6).also {
                preferences.edit().putString("id", it).apply()
            }
            val hello = ClientInfo(id, Build.MODEL, pin, request.local.platformAddress, request.local.supports5Ghz, consentToAnonymized)
            mutableConnectionNotice.value = "Trying normal ClientInfo; waiting for write confirmation"
            event("Local identity=$disclosure; experimental consent=$consentToAnonymized; no address value")
            event("PIN handed to the normal exchange; value omitted, sending not yet confirmed")
            if (automaticAuth) {
                clearAutoAuth()
                pendingAutoPin.set(pin.toByteArray(Charsets.US_ASCII))
                prepareHandler.postDelayed(autoAuthExpiry, 60000)
                event("Automatic AUTH authorized for this attempt; waiting for P2P network; code omitted")
            }
            bootstrap.start(peer, hello) { info ->
                quickServerInfo = info
                mutableConnectionNotice.value = "BLE response received; network ${info.mode}; port=${info.portStatus}; authentication pending"
                event("ServerInfo received after ClientInfo; requesting network ${info.mode}; port=${info.portStatus}; range=${info.portRange}")
                network.connect(info)
            }
        } catch (_: IllegalArgumentException) {
            clearAutoAuth("Automatic AUTH cancelled due to invalid data")
            network.stop(); mutableConnectionNotice.value = "Invalid ClientInfo; no data sent"
            event(mutableConnectionNotice.value)
        }
    }
    fun resumed() {
        activityResumed = true
        // Build 71, issue 3: the Wi-Fi row shows the live state when
        // she comes back from Android's Wi-Fi settings.
        mutableWifiOn.value = isWifiEnabled()
        prepareHandler.removeCallbacks(backgroundExpiry)
        projection.quality.refreshAutoWatch()
        resumeWatchIfIdle()
        maybeCheckForUpdate()
        // If a capture request fired while the app was in the background, the UI could not
        // launch the dialog then; ask again now that the activity is resumed.
        if (captureRequestPending) requestCaptureIfNeeded()
        // Build 73, issue 2: same for a Wi-Fi prompt that fired in the background.
        if (wifiPromptPending) requestWifiPromptIfNeeded()
        // Build 74: Car touch switched off by an app update — ask once
        // per new version (the check records the version as it runs).
        requestCarTouchPromptIfNeeded()
    }

    private val updatePrefs = getApplication<Application>().getSharedPreferences("aionlink_updates", Context.MODE_PRIVATE)
    private val mutableUpdate = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val update = mutableUpdate.asStateFlow()

    /** One check against GitHub Releases. Manual (button) or automatic (once a day on app open);
     * never during a session — the phone is on the car's P2P Wi-Fi then and mobile data is not relied on. */
    fun checkForUpdate() {
        if (mutableUpdate.value is UpdateState.Checking) return
        mutableUpdate.value = UpdateState.Checking
        viewModelScope.launch(Dispatchers.IO) {
            val result = UpdateCheck.check(getApplication())
            updatePrefs.edit().putLong("last_checked_ms", System.currentTimeMillis()).apply()
            mutableUpdate.value = when (result) {
                is UpdateCheckResult.UpToDate -> UpdateState.UpToDate(result.version)
                is UpdateCheckResult.Available -> UpdateState.Available(result.version, result.url)
                is UpdateCheckResult.Failed -> UpdateState.Failed(result.reason)
            }
        }
    }

    private fun maybeCheckForUpdate() {
        if (projection.active) return
        val last = updatePrefs.getLong("last_checked_ms", 0L)
        if (System.currentTimeMillis() - last < 24 * 60 * 60 * 1000L) return
        checkForUpdate()
    }

    /**
     * Restart the car watch when the app comes back and nothing is going on: after an app
     * update, a process kill or a battery kill the service is dead and nothing else restarts
     * it, so opening the app is the moment to bring it back. Only when idle — never during
     * a live session, a prepared connection, a code dialog, a QUICK attempt, a manual scan
     * or an exchange in progress — so the watch can never fight the manual flow.
     */
    private fun resumeWatchIfIdle() {
        if (!projection.quality.autoWatch.value) return
        if (projection.active || quickPending || mutablePinRequest.value != null || prepared != null ||
            discovery.isScanning.value || operationBusy() || reconnecting) return
        AutoConnectService.start(getApplication())
    }

    /**
     * An auto-connect scan that found no car (or errored) must not leave the watch dead:
     * scan() stops the service, so restart it here, and clear the 10-minute alert cooldown
     * so the next watch window can alert again within about a minute instead of 10.
     * Only for auto scans — a manual Find-my-car leaves the watch off until the app is
     * reopened or a session ends, as before.
     */
    private fun restartWatchAfterFailedAutoScan() {
        AutoConnectService.resetAlertCooldown(getApplication())
        resumeWatchIfIdle()
    }

    /** The car ended the session (drive over, CarLink closed on the car): tear the dead
     * session down and try to reconnect automatically. The watch stays off during the
     * episode; it restarts only if the reconnect gives up. Runs on the main thread
     * (ProjectionSession posts the disconnect there). */
    private fun onSessionClosedByCar() {
        stopAll("Car closed the session", restartWatch = false)
        scheduleReconnect("car closed the session")
    }

    /** Schedule the next automatic reconnect attempt after a drop, or give up and hand
     * over to the watch. Called once per drop to start the episode and once per failed
     * scan to continue it; the counter is what bounds the episode to 3 attempts. */
    private fun scheduleReconnect(reason: String) {
        if (!reconnecting) { reconnecting = true; reconnectAttempts = 0 }
        if (reconnectAttempts >= maxReconnectAttempts) {
            reconnecting = false; reconnectAttempts = 0
            event("Auto-reconnect gave up after $maxReconnectAttempts attempts; watching for the car")
            restartWatchAfterFailedAutoScan()
            return
        }
        reconnectAttempts++
        val delayMs = reconnectDelaysMs[reconnectAttempts - 1]
        event("Connection dropped ($reason); reconnecting automatically, attempt $reconnectAttempts of $maxReconnectAttempts${if (delayMs > 0) " in ${delayMs / 1000} s" else ""}")
        reconnectJob?.cancel()
        reconnectJob = viewModelScope.launch {
            delay(delayMs)
            runReconnectScan()
        }
    }

    /** One reconnect attempt: an auto scan, so the car found triggers prepareConnection
     * (QUICK when a key is saved) through the same collector as the watch. If something
     * else already took over — a live session, a code dialog, a manual scan — the
     * episode ends quietly instead of fighting it. */
    private fun runReconnectScan() {
        if (!reconnecting) return
        if (projection.active || quickPending || mutablePinRequest.value != null || prepared != null || discovery.isScanning.value) {
            cancelReconnect("another connection took over")
            return
        }
        autoConnectPending = true
        autoAuthDefault = true
        scan()
    }

    private fun cancelReconnect(reason: String) {
        if (!reconnecting && reconnectJob == null) return
        reconnectJob?.cancel(); reconnectJob = null
        reconnecting = false; reconnectAttempts = 0
        event("Auto-reconnect cancelled: $reason")
    }

    /** An auto scan finished without the car (or errored). During a reconnect episode the
     * next attempt is scheduled instead of restarting the watch; otherwise the watch
     * restarts as before (cooldown reset so the next window can alert again soon). */
    private fun onAutoScanFinished() {
        if (reconnecting) scheduleReconnect("car not found in this scan")
        else restartWatchAfterFailedAutoScan()
    }
    fun background() {
        activityResumed = false
        if (projection.active) {
            discovery.stop(); gatt.cancel(); usb.stop()
            event("Projection session active; kept in the background until Stop")
        } else if (preserveBackgroundHandoff(bootstrap.state.value.busy, network.systemWifiHandoff)) {
            discovery.stop(); gatt.cancel(); usb.stop()
            event("BLE link or network in progress; kept up to 50 s in the background, no ICCOA session")
            prepareHandler.removeCallbacks(backgroundExpiry)
            prepareHandler.postDelayed(backgroundExpiry, 50000)
        } else stopAll("Activity in background (may include file picker or app switch)")
    }
    fun denied() { session.permissionDenied(); event("Discovery permissions denied") }
    fun sendExperimentalAuth(pin: String) = sendExperimentalAuthBytes(pin.toByteArray(Charsets.US_ASCII))
    private fun sendExperimentalAuthBytes(pin: ByteArray) {
        val preferences = getApplication<Application>().getSharedPreferences("own-client", 0)
        val id = preferences.getString("id", null)
        if (id == null) { pin.fill(0); event("No local identity for the attempt; AUTH request not started"); return }
        // A normal AUTH with the stored key lets the next connection skip the code. Without a stored
        // key, or when the Keystore fails, this behaves exactly as before.
        val serverId = quickServerId
        val persistentPair = serverId?.let { quickStore.authKeyPair(it) }
        val serverInfo = quickServerInfo
        network.startAuthExchange(pin, id.toByteArray(Charsets.US_ASCII), Build.MODEL,
            persistentAuthPair = persistentPair,
            onVerifiedPeer = if (serverId != null && persistentPair != null) { peerPoint ->
                quickStore.savePeerRecord(serverId, peerPoint, serverInfo?.authentication, serverInfo?.mac)
                prepareHandler.post { event("Saved key stored for this car; the next connection can skip the code") }
            } else null)
    }
    fun export(): String = buildString {
        appendLine("AionLink Probe " + run {
            try { getApplication<Application>().packageManager.getPackageInfo(getApplication<Application>().packageName, 0).versionName.orEmpty() }
            catch (_: Exception) { "unknown" }
        })
        appendLine("Snapshot UTC: ${java.time.Instant.now()}; captured before the file picker")
        appendLine("Android API ${Build.VERSION.SDK_INT}")
        appendLine("State: ${session.state.value}")
        appendLine("Permissions: ${discovery.hasPermissions()}")
        appendLine("Search active: ${discovery.isScanning.value}")
        appendLine("ICCOA: no verified session")
        appendLine("Current observations: ${discovery.devices.value.size} (not equivalent to unique devices)")
        appendLine("Local process: $runId; events=${mutableEvents.value.size}; earlier events omitted=$droppedEvents")
        appendLine("Form: ${mutableCodeReadiness.value}; request visible=${mutablePinRequest.value != null}; key value omitted")
        appendLine("Local attempt: $attemptNumber")
        appendLine("UUID candidates: ${discovery.devices.value.count { it.recognizedServices.isNotEmpty() }}")
        discovery.devices.value.forEach { peer ->
            appendLine("Temporary ID=${peer.id}; transport=${peer.transport}; RSSI=${peer.rssi}; connectable=${peer.connectable}; advertised services=${peer.observedServiceCount}")
            appendLine("Static UUID hints=${peer.recognizedServices.sorted().joinToString().ifEmpty { "none" }}; compatibility=UNKNOWN")
        }
        appendLine("No names, MAC, PIN, or raw advertisement data are included.")
        val inspection = gatt.state.value
        appendLine("Last GATT inspection: ${inspection.stage}; Temporary ID=${inspection.peerId}; services=${inspection.serviceCount}; UnionShare=${inspection.unionSharePresent}; code=${inspection.statusCode}")
        inspection.knownCharacteristics.forEach {
            appendLine("Known characteristic=${it.uuid}; properties=${it.properties}; no value read")
        }
        appendLine("GATT result is not equivalent to an ICCOA session; the inspection link closes when done.")
        val negotiation = bootstrap.state.value
        appendLine("BLE exchange: ${negotiation.stage}; MTU=${negotiation.mtu}; sent=${negotiation.bytesSent}; received=${negotiation.bytesReceived}")
        appendLine("Exchange mode=${negotiation.mode}; write confirmed=${negotiation.writeConfirmed}")
        appendLine("Exchange detail=${negotiation.message}")
        appendLine("Preparation: ${mutableConnectionNotice.value}")
        appendLine("Network: ${network.state.value.stage}; mode=${network.state.value.mode}; ${network.state.value.message}")
        appendLine("TCP AUTH test: ${network.authProbe.value.stage}; result=${network.authProbe.value.detail}; duration ms=${network.authProbe.value.elapsedMs}; no payload")
        appendLine("TCP AUTH tests in this process: ${network.authProbeCount}; last result kept=${network.lastAuthProbe?.detail ?: "none"}; duration ms=${network.lastAuthProbe?.elapsedMs}")
        appendLine("Automatic AUTH pending: ${pendingAutoPin.pending}; this attempt only; code omitted")
        appendLine("Experimental AUTH request: ${network.authExchange.value.stage}; ${network.authExchange.value.detail}; session not confirmed")
        appendLine("PIN, MAC, SSID, PSK, and ServerInfo content omitted. A connected network does not imply ICCOA authentication.")
        val control = projection.control.value
        appendLine("CONTROL channel: ${control.stage}; received=${control.received}; heartbeats received=${control.heartbeatsReceived}; sent=${control.heartbeatsSent}; ACK=${control.acksSent}; decryption failures=${control.decryptFailures}; category*1000+method=${control.lastMethods}")
        appendLine("Car configuration: ${control.carConfig}")
        val rtsp = projection.rtsp.value
        appendLine("RTSP WFD: ${rtsp.stage}; ${rtsp.detail}")
        appendLine("Receiver wfd_video_formats=${rtsp.sinkVideoFormats}")
        appendLine("Receiver wfd_client_rtp_ports=${rtsp.sinkRtpPorts}")
        appendLine("Receiver other M3 parameters=${rtsp.sinkOther}")
        appendLine("Receiver wfd_audio_codecs=${rtsp.sinkAudioCodecs}; wfd_car_display_mode=${rtsp.carDisplayMode}")
        appendLine("Receiver wfd_uibc_capability=${rtsp.sinkUibc}")
        appendLine(projection.auxiliary.value)
        val video = projection.stream.value
        appendLine("Projection mode: ${if (projection.quality.carMode.value) "CAR MODE (web dashboard, screen off)" else "MIRROR"}; " +
            "music/navigation access=${CarInfoListener.granted(getApplication())}; Android Auto receiver=${OpenHeadunit.label(getApplication())}")
        // Build 73: the Home pill's last decisions (latest last) — what the
        // pill saw and which source it picked, for the YouTube-pill report.
        appendLine("Home pill decisions (latest last):\n${DashboardBridge.pillDiagnostics.ifEmpty { "none recorded" }}")
        appendLine("Dashboard: web; GPS speed=${if (getApplication<android.app.Application>().checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED) "allowed" else "not allowed — gauge shows --"}; navigation=Ferrostar live (Valhalla demo server, no key)")
        // Build 76: GPS fix state, local-music error, display mode and
        // the fallback log — the blue-dot, blue-layer, local-song and
        // kids-video reports must identify themselves in the export.
        val locationManager = getApplication<android.app.Application>()
            .getSystemService(android.location.LocationManager::class.java)
        appendLine("Location: toggle=${locationManager?.isLocationEnabled}; " +
            "gpsProvider=${locationManager?.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)}; " +
            "networkProvider=${locationManager?.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER)}; " +
            "bridge=${DashboardBridge.locationDiagnostics}")
        appendLine("Local music: track=${LocalMusicPlayer.currentTrack?.title ?: "none"}; " +
            "lastError=${LocalMusicPlayer.lastError.ifEmpty { "none" }}")
        appendLine("Dashboard display mode: ${DashboardBridge.displayModeDiagnostics}")
        appendLine("Dashboard home theme: ${DashboardBridge.homeThemeDiagnostics}")
        appendLine("Fallback log (latest last):\n${FallbackLog.snapshot().joinToString("\n").ifEmpty { "none recorded" }}")
        appendLine("Default mode: ${projection.quality.mode()}; auto-connect watch: ${if (projection.quality.autoWatch.value) "ON" else "OFF"}; keep 30 fps when hot: ${if (projection.quality.keepFullFpsWhenHot.value) "ON" else "OFF"}; reduce bass clipping: ${if (projection.quality.reduceClipping.value) "ON" else "OFF"}; mute phone when connected: ${if (projection.quality.mutePhoneWhenConnected.value) "ON" else "OFF"}")
        appendLine("Shell wifi/hotspot: ${ShellService.wifiDetail}; ${ShellService.hotspotDetail}")
        appendLine("Shell diagnose: ${ShellService.diagnoseDetail(getApplication())}")
        appendLine("Shell log (latest last):\n${ShellService.logSnapshot().ifEmpty { "none recorded" }}")
        appendLine(PerfMonitor.snapshot(getApplication())) // 210 performance history
        appendLine(ShellService.survivalPersisted(getApplication()))
        appendLine("Shizuku sound last error: ${ShizukuAudio.lastSoundError}")
        appendLine("Sound route: setting=${if (projection.quality.shizukuSound.value) "SHIZUKU" else "SHARE_SCREEN"}; mode=${projection.quality.shizukuSoundMode.value}; apps=${projection.quality.shizukuSoundApps.value.size}; shizuku=${ShizukuAudio.status(getApplication())}; effective=${effectiveSoundRoute(projection.quality.shizukuSound.value, projection.quality.shizukuSoundMode.value, ShizukuAudio.ready(getApplication()))}")
        appendLine("Last car-found alert: ${AutoConnectService.lastAlertAt(getApplication()).let { if (it == 0L) "never" else java.time.Instant.ofEpochMilli(it).toString() }}")
        appendLine("Auto-reconnect: ${if (reconnecting) "attempt $reconnectAttempts of $maxReconnectAttempts after a drop" else "idle"}")
        appendLine("Quick connect: saved keys=${quickStore.peerCount()}")
        appendLine("Chosen image quality: ${if (projection.quality.high.value) "HIGH (car screen resolution)" else "COMPATIBLE (1280x720)"}")
        appendLine("Video: ${video.stage}; ${video.detail}; units=${video.accessUnits}; RTP datagrams=${video.datagrams}; capture ready=${ProjectionService.projection != null}; frames/s=${video.fps}; slow writes=${video.slowWrites}")
        val captured = ProjectionService.observation.value
        appendLine("Android capture: stage=${captured.stage}; size=${captured.width ?: "unknown"}x${captured.height ?: "unknown"}; visible=${captured.visible ?: "unknown"}; does not identify the app")
        appendLine("Launcher: enabled=${savings.launcher.value}; landscape=${savings.landscape.value}; chosen apps=${CarLauncherActivity.chosenCount(getApplication())}")
        appendLine("Savings: minimum brightness=${savings.enabled.value}; settings permission=${savings.canWrite}; battery: ${savings.summary()}")
        appendLine("Audio: ${video.audio}; AAC frames=${video.audioFrames}")
        val touch = projection.touch.value
        appendLine("UIBC touch: ${touch.stage}; events=${touch.events}; keys=${touch.keys}; car keys=${touch.customKeys}; applied=${touch.injected}; outside image=${touch.outside}; rawBytes=${touch.rawBytes}; decryptFailures=${touch.decryptFailures}; declared touch frame=${if (touch.frameWidth > 0 && touch.frameHeight > 0) "${touch.frameWidth}x${touch.frameHeight}" else "not declared"}; accessibility active=${TouchInjectionService.instance != null}; no coordinates")
        val cable = usb.state.value
        appendLine(MiniAppLog.snapshot())
        // 247: shell keep/screen-off proof ring (serviceInfo keep247)
        appendLine(try { "host247 shell info=" + (ShellService.service?.serviceInfo239() ?: "no-shell") +
            " lastError=" + (ShellService.service?.lastError() ?: "") }
            catch (e: Exception) { "host247 probe FAILED ${e.javaClass.simpleName}" })
        appendLine("USB: stage=${cable.stage}; accessories=${cable.accessories.size}; host-mode devices=${cable.hostDevices}; reported USB power=${cable.usbPower}")
        cable.accessories.forEach { appendLine("Temporary accessory=${it.id}; observed ICCOA identifier=${it.observedIccoa}; permission=${it.permission}") }
        appendLine("USB received=${cable.bytesRead}; frames=${cable.frames}; experimental requests sent=${cable.requestsSent}; known ports=${cable.knownPorts.sorted()}")
        appendLine("USB detail=${cable.message ?: "no incidents recorded"}")
        appendLine("No USB serial or payload is included. An open USB does not imply an ICCOA session.")
        appendLine(virtualProbeJournal.snapshot())
        append(events.value.joinToString("\n"))
    }
    init {
        savings.restorePending()
        // Build 66: a capture grant that lands after PLAY (the owner answered
        // the one-tap request late, or the app was in the background when the
        // car connected) starts dashboard audio into the running stream.
        viewModelScope.launch { ProjectionService.observation.collect {
            if (it.stage == "READY") projection.onCaptureGranted()
        } }
        viewModelScope.launch { bootstrap.state.collect {
            event("BLE exchange: ${it.stage}; ${it.message}")
            if (it.stage in setOf(org.aionlink.bluetooth.BootstrapStage.ERROR, org.aionlink.bluetooth.BootstrapStage.CANCELLED) && bootstrap.state.value == it) {
                clearAutoAuth("Automatic AUTH cancelled because the BLE exchange ended")
                if (quickPending) {
                    val peerId = quickPeerId
                    clearQuickState()
                    if (peerId != null) fallbackToPin(peerId)
                }
                if (network.state.value.stage == NetworkStage.READY) network.stop()
            }
        } }
        viewModelScope.launch { network.state.collect {
            event("Network: ${it.stage}; ${it.message}")
            ShellService.carP2pInterface = network.activeP2pInterface
            // Build 165: Build 164 proved adbd does not advertise mDNS over
            // car P2P alone (p2p-wlan0-0 -> PORT_NOT_FOUND). Only start the
            // shell on P2P connect if real infrastructure Wi-Fi is also up.
            if (it.stage == NetworkStage.CONNECTED && it.mode == org.aionlink.iccoa.NetworkMode.P2P &&
                !ShellService.isRunning() && projection.quality.mode() != ProjectionMode.LITE) {
                val ws = ShellService.wifiState(getApplication())
                if (ShellService.noNetworkBlocker(ws) && !ShellService.lastConnectedWifi) {
                    event("Road route: car P2P connected without real Wi-Fi — skipping 50s ADB retry (Android adbd requires real Wi-Fi)")
                    ShellService.status = "Shell service: skipped on road (car P2P only; start once on real Wi-Fi)"
                } else {
                    event("Road route: car P2P connected with real Wi-Fi ($ws), starting shell")
                    ShellService.start(getApplication()) { msg -> event("Road route shell: $msg") }
                }
            }
            if (network.state.value == it && quickPending) {
                if (it.stage == NetworkStage.CONNECTED && it.mode == org.aionlink.iccoa.NetworkMode.P2P) {
                    quickPending = false
                    event("P2P network ready; starting quick reconnect for attempt #$attemptNumber")
                    startQuickAuth()
                } else if (it.stage in setOf(NetworkStage.ERROR, NetworkStage.CANCELLED) ||
                    (it.stage == NetworkStage.CONNECTED && it.mode != org.aionlink.iccoa.NetworkMode.P2P)) {
                    val peerId = quickPeerId
                    clearQuickState()
                    if (peerId != null) fallbackToPin(peerId)
                    else event("Quick connect cancelled: P2P network unavailable")
                }
            }
            if (network.state.value == it && pendingAutoPin.pending) {
                if (it.stage == NetworkStage.CONNECTED && it.mode == org.aionlink.iccoa.NetworkMode.P2P) {
                    val pin = pendingAutoPin.take() ?: return@collect
                    prepareHandler.removeCallbacks(autoAuthExpiry)
                    event("P2P network ready; starting authorized automatic AUTH for attempt #$attemptNumber")
                    sendExperimentalAuthBytes(pin)
                } else if (it.stage in setOf(NetworkStage.ERROR, NetworkStage.CANCELLED) ||
                    (it.stage == NetworkStage.CONNECTED && it.mode != org.aionlink.iccoa.NetworkMode.P2P)) {
                    clearAutoAuth("Automatic AUTH cancelled: P2P network unavailable")
                }
            }
            if (it.stage == NetworkStage.ERROR && mutablePinRequest.value != null) {
                prepareHandler.removeCallbacks(prepareExpiry); prepared = null
                mutableCodeReadiness.value = CodeReadiness.BLOCKED
                mutableConnectionNotice.value = it.message
            }
            // A connection attempt that died before any session and without the code
            // box open: the local check or the P2P join failed, and until now nothing
            // showed the reason — the home screen kept saying "Checking local Wi-Fi
            // Direct..." forever with no code box. Say why, so the owner can fix it
            // (forget a leftover Wi-Fi Direct group, turn Wi-Fi off and on) and tap
            // Find my car again. The dialog branch above already covers the case
            // where the code box is open, and the live-session branch below covers a
            // drop mid-drive; this is the silent one in between. Clearing `prepared`
            // also lets the next auto-reconnect scan run instead of cancelling the
            // episode as "another connection took over".
            if (it.stage == NetworkStage.ERROR && mutablePinRequest.value == null &&
                !projection.active && !quickPending) {
                prepareHandler.removeCallbacks(prepareExpiry)
                prepared = null
                mutableCodeReadiness.value = CodeReadiness.BLOCKED
                mutableConnectionNotice.value = it.message
                event("Connection failed: ${it.message}")
                // Build 71, issue 2: when the share was requested FOR
                // this attempt (the gate fired), a failed attempt must
                // not leave the phone "sharing screen" with no car
                // connected — stop the share. A pre-started share the
                // gate never asked for is left alone: it is hers to
                // keep for the next attempt (build 68's rule).
                if (shareGateFiredThisAttempt) projection.stop("Connection failed before streaming")
            }
            // A live session whose link just died (the car drove away, Wi-Fi dropped): the
            // session cannot continue, so tear it down cleanly and try to reconnect by
            // itself (QUICK, up to 3 attempts); only if that gives up does the watch take
            // over for the next drive. ERROR only: a user Stop publishes CANCELLED, and
            // stopAll() must not re-enter itself.
            if (it.stage == NetworkStage.ERROR && projection.active && !quickPending &&
                mutablePinRequest.value == null && prepared == null) {
                stopAll("Network lost during the session", restartWatch = false)
                scheduleReconnect("network lost")
            }
        } }
        // The prepared connection is consumed once the session is authenticated: it means
        // "prepared but not started", and the watch-idle check needs it cleared so the watch
        // can restart after a live session ends.
        network.onSessionAuthenticated = { local, key ->
            prepared = null
            // A (re)connection authenticated: any auto-reconnect episode is over.
            if (reconnecting) {
                reconnectJob?.cancel(); reconnectJob = null
                reconnecting = false; reconnectAttempts = 0
                event("Reconnected after the drop")
            }
            projection.onAuthenticated(local, key)
            // Mirror mode needs a capture grant before the car sends PLAY; ask for it now
            // instead of waiting for the Prepare button (build 55, semi-auto share).
            // Build 71: when the share gate already asked for this attempt (granted,
            // declined or timed out), do NOT ask again at auth — one prompt per connection.
            if (!shareGateFiredThisAttempt) requestCaptureIfNeeded()
        }
        viewModelScope.launch { network.authProbe.collect {
            event("TCP AUTH test: ${it.stage}; ${it.detail}; duration ms=${it.elapsedMs}; no payload or ICCOA session")
        } }
        viewModelScope.launch { network.authExchange.collect {
            event("Experimental AUTH request: ${it.stage}; ${it.detail}; session not confirmed")
            if (quickAttemptActive && it.stage == org.aionlink.wifi.AuthProbeStage.FINISHED) {
                quickAttemptActive = false
                if (!it.detail.contains("QUICK_RESPONSE_VERIFIED")) {
                    val peerId = quickPeerId
                    val serverId = quickServerId
                    val rejected = it.detail.contains("QUICK_RESPONSE_REJECTED_TRY_PIN") ||
                        it.detail.contains("QUICK_RESPONSE_SERVER_ERROR") ||
                        it.detail.contains("QUICK_RESPONSE_BAD_SIGNATURE")
                    if (rejected && serverId != null) {
                        quickStore.deletePeerRecord(serverId); quickStore.deleteAuthKey(serverId)
                        event("Quick connect rejected by the car; saved key removed")
                    } else {
                        event("Quick connect did not succeed; asking for the code")
                    }
                    clearQuickState()
                    if (peerId != null) fallbackToPin(peerId)
                } else {
                    val serverId = quickServerId
                    val info = quickServerInfo
                    if (serverId != null && info?.authentication != null) {
                        quickStore.peerRecord(serverId)?.let { record ->
                            quickStore.savePeerRecord(serverId, record.serverAuthPoint, info.authentication, info.mac)
                        }
                    }
                    clearQuickState()
                    event("Quick connect succeeded; no code needed")
                }
            }
        } }
        viewModelScope.launch { discovery.devices.collect { devices ->
        if (devices.isNotEmpty() && session.state.value in setOf(ConnectionState.DISCOVERING, ConnectionState.DEVICE_FOUND)) session.deviceFound()
        if (autoConnectPending && session.state.value in setOf(ConnectionState.DISCOVERING, ConnectionState.DEVICE_FOUND) &&
            mutablePinRequest.value == null && prepared == null) {
            val candidate = devices.firstOrNull { it.recognizedServices.isNotEmpty() }
            if (candidate != null) {
                autoConnectPending = false
                event("Car found by the background watch; preparing the connection")
                prepareConnection(candidate.id)
            }
        }
    } } }
    override fun onCleared() { stopHeadunitPreview(); stopOwnDisplayProbe(); VirtualProbeService.onReport = null; stopAll("ViewModel finished"); usb.close(); ProjectionService.stop(getApplication()) }
}

class MainActivity : ComponentActivity() {
    private lateinit var diagnostics: DiagnosticsViewModel
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ReportUploader.installCrashHandler(this)
        ReportUploader.flush(this)
        diagnostics = ViewModelProvider(this)[DiagnosticsViewModel::class.java]
        setContent { AionLinkTheme { AionLinkScreen(diagnostics) } }
        if (intent?.action == AutoConnectService.ACTION_AUTO_CONNECT) diagnostics.onAutoConnectIntent()
    }
    override fun onResume() { super.onResume(); if (::diagnostics.isInitialized) diagnostics.let { it.resumed(); it.usb.refresh() } }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent); setIntent(intent); diagnostics.usb.refresh()
        if (intent.action == AutoConnectService.ACTION_AUTO_CONNECT) diagnostics.onAutoConnectIntent()
    }
    override fun onStop() { if (::diagnostics.isInitialized) diagnostics.background(); super.onStop() }
}

@Composable internal fun SamsungDexToggle233(
    visible: Boolean, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    if (!visible) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f)) {
            Text("Samsung DeX presentation (beta)", style = MaterialTheme.typography.titleMedium)
            Text(if (checked) "Dashboard mini-apps use Samsung DeX desktop/taskbar."
                 else "Standard mini-app presentation (default).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** 235: Small/Normal/Zoomed selector, saved per mode. */
@Composable internal fun DisplaySizeRow235(
    title: String, selected: DisplaySize235,
    onSelect: (DisplaySize235) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DisplaySize235.values().forEach { size ->
                if (size == selected)
                    Button(onClick = { }, modifier = Modifier.weight(1f)) { Text(size.label) }
                else OutlinedButton(onClick = { onSelect(size) },
                    modifier = Modifier.weight(1f)) { Text(size.label) }
            }
        }
    }
}

@Composable fun AionLinkScreen(model: DiagnosticsViewModel = viewModel()) {
    val state by model.session.state.collectAsStateWithLifecycle()
    val devices by model.discovery.devices.collectAsStateWithLifecycle()
    val events by model.events.collectAsStateWithLifecycle()
    val scanning by model.discovery.isScanning.collectAsStateWithLifecycle()
    val inspection by model.gatt.state.collectAsStateWithLifecycle()
    val cable by model.usb.state.collectAsStateWithLifecycle()
    val negotiation by model.bootstrap.state.collectAsStateWithLifecycle()
    val network by model.network.state.collectAsStateWithLifecycle()
    val authProbe by model.network.authProbe.collectAsStateWithLifecycle()
    val authExchange by model.network.authExchange.collectAsStateWithLifecycle()
    val controlChannel by model.projection.control.collectAsStateWithLifecycle()
    val rtspSession by model.projection.rtsp.collectAsStateWithLifecycle()
    val videoStream by model.projection.stream.collectAsStateWithLifecycle()
    val touchState by model.projection.touch.collectAsStateWithLifecycle()
    val auxiliary by model.projection.auxiliary.collectAsStateWithLifecycle()
    val minBrightness by model.savings.enabled.collectAsStateWithLifecycle()
    val ownProbeRunning by model.probeRunning.collectAsStateWithLifecycle()
    val virtualProbeRunning by VirtualProbeService.running.collectAsStateWithLifecycle()
    val probeRunning = ownProbeRunning || virtualProbeRunning
    val carLauncher by model.savings.launcher.collectAsStateWithLifecycle()
    val highQuality by model.projection.quality.high.collectAsStateWithLifecycle()
    val carMode by model.projection.quality.carMode.collectAsStateWithLifecycle()
    val externalHeadunit by model.projection.quality.externalHeadunit.collectAsStateWithLifecycle()
    val autoWatch by model.projection.quality.autoWatch.collectAsStateWithLifecycle()
    val keepFullFps by model.projection.quality.keepFullFpsWhenHot.collectAsStateWithLifecycle()
    val reduceClipping by model.projection.quality.reduceClipping.collectAsStateWithLifecycle()
    val mutePhone by model.projection.quality.mutePhoneWhenConnected.collectAsStateWithLifecycle()
    val shizukuSound by model.projection.quality.shizukuSound.collectAsStateWithLifecycle()
    val shizukuMode by model.projection.quality.shizukuSoundMode.collectAsStateWithLifecycle()
    val shizukuApps by model.projection.quality.shizukuSoundApps.collectAsStateWithLifecycle()
    val phoneMutedNow by model.projection.phoneMuted.collectAsStateWithLifecycle()
    val updateState by model.update.collectAsStateWithLifecycle()
    val headunitPreview by model.headunitPreview.collectAsStateWithLifecycle()
    val forceLandscape by model.savings.landscape.collectAsStateWithLifecycle()
    val captureObservation by ProjectionService.observation.collectAsStateWithLifecycle()
    val capture = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        model.captureGranted(result.resultCode, result.data)
    }
    val captureContext = androidx.compose.ui.platform.LocalContext.current
    val audioPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        model.event(if (granted) "Audio permission granted for playback capture" else "Audio permission denied; will project without sound")
        val manager = captureContext.getSystemService(android.media.projection.MediaProjectionManager::class.java)
        capture.launch(manager.entireScreenCaptureIntent())
    }
    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        model.event(if (granted) "Location granted; the dashboard speed gauge uses phone GPS" else "Location denied; the dashboard speed shows -- instead of GPS speed")
    }
    val operationBusy = negotiation.busy || network.busy || authProbe.busy || authExchange.busy || cable.busy || inspection.stage in setOf(GattStage.CONNECTING, GattStage.LINK_CONNECTED, GattStage.DISCOVERING_SERVICES)
    val gattBusy = negotiation.busy || network.busy || network.stage == NetworkStage.CONNECTED || inspection.stage in setOf(GattStage.CONNECTING, GattStage.LINK_CONNECTED, GattStage.DISCOVERING_SERVICES)
    var showOthers by remember { mutableStateOf(false) }
    val candidates = devices.filter { it.recognizedServices.isNotEmpty() }
    var pendingPeer by remember { mutableStateOf<String?>(null) }
    val pendingConnect by model.pinRequest.collectAsStateWithLifecycle()
    val codeReadiness by model.codeReadiness.collectAsStateWithLifecycle()
    val connectionNotice by model.connectionNotice.collectAsStateWithLifecycle()
    val scroll = rememberScrollState()
    LaunchedEffect(connectionNotice) { scroll.animateScrollTo(0) }
    // Semi-auto screen share (build 55, extended to dashboard audio in build 66): a session
    // that authenticated without a capture grant asks for capture itself. The dialog only
    // launches while the activity is resumed; if it was in the background when the request
    // fired, the ViewModel re-emits it from resumed() and this runs then (and a notification
    // says so once in the meantime).
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val captureRequest by model.captureRequest.collectAsStateWithLifecycle()
    LaunchedEffect(captureRequest) {
        if (captureRequest != 0L && lifecycleOwner.lifecycle.currentState
                .isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
            val manager = captureContext.getSystemService(android.media.projection.MediaProjectionManager::class.java)
            capture.launch(manager.entireScreenCaptureIntent())
        }
    }
    // Build 73, issue 2: the Wi-Fi prompt — a dialog while resumed (the
    // ViewModel re-emits from resumed() if it fired in the background).
    val wifiPrompt by model.wifiPrompt.collectAsStateWithLifecycle()
    var showWifiPrompt by remember { mutableStateOf(false) }
    LaunchedEffect(wifiPrompt) {
        if (wifiPrompt != 0L && lifecycleOwner.lifecycle.currentState
                .isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
            showWifiPrompt = true
        }
    }
    // Build 74: Car touch switched off by an app update — a dialog once
    // per new version (the ViewModel records the version as it checks).
    val carTouchPrompt by model.carTouchPrompt.collectAsStateWithLifecycle()
    var showCarTouchPrompt by remember { mutableStateOf(false) }
    LaunchedEffect(carTouchPrompt) {
        if (carTouchPrompt != 0L && lifecycleOwner.lifecycle.currentState
                .isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
            showCarTouchPrompt = true
        }
    }
    var pendingRead by remember { mutableStateOf<String?>(null) }
    var pendingAuthProbe by remember { mutableStateOf(false) }
    var pendingAuthExchange by remember { mutableStateOf(false) }
    var showCaptureGuide by remember { mutableStateOf(false) }
    var authorizedConnect by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val networkPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val request = authorizedConnect; authorizedConnect = null
        if (request != null && model.network.hasPermissions()) model.prepareConnection(request.first, request.second)
        else model.event("Wi-Fi permissions not granted; exchange not started")
    }
    var pendingUsb by remember { mutableStateOf<Pair<String,Boolean>?>(null) }
    var requestedIccoaOnly by remember { mutableStateOf(true) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (model.discovery.hasPermissions()) model.scan(requestedIccoaOnly) else model.denied()
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    var shizukuStatus by remember { mutableStateOf(ShizukuAudio.status(context)) }
    var showSoundAppPicker by remember { mutableStateOf(false) }
    // Build 150: shell can start while this screen is open; refresh label.
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(2000); shizukuStatus = ShizukuAudio.status(context) } }
    // Refresh Shizuku state when returning to the app (install/activate/grant happen outside).
    val shizukuLifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(shizukuLifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) shizukuStatus = ShizukuAudio.status(context)
        }
        shizukuLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { shizukuLifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) { model.projection.quality.setAutoWatch(true); AutoConnectService.start(context) }
        else model.event("Notifications denied; the car watch cannot alert you")
    }
    // Build 167 fresh-install pairing: in-app PIN dialog. Notification
    // reply is optional backup only; fresh installs often deny it.
    var showPairDialog by remember { mutableStateOf(false) }
    var pairPin by remember { mutableStateOf("") }
    var pairStatus by remember { mutableStateOf("") }
    val pairNotificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun openPairDialog() {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            pairNotificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        ShellPairing.start(context, openSettings = false)
        pairStatus = ShellPairing.plainStatus(); showPairDialog = true
    }
    if (showPairDialog) {
        LaunchedEffect(showPairDialog) {
            while (showPairDialog) {
                pairStatus = ShellPairing.plainStatus()
                if (ShellPairing.paired && ShellService.isRunning()) { showPairDialog = false; model.event("Shell paired and running") }
                kotlinx.coroutines.delay(1000)
            }
        }
        AlertDialog(
            onDismissRequest = { showPairDialog = false },
            title = { Text("Pair AionLink shell") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("1. Tap Open Developer options.\n2. Wireless debugging ON, then Pair device with pairing code.\n3. Come back here and enter the 6-digit code.\n\nNotifications are not required.")
                Text(pairStatus)
                OutlinedTextField(value = pairPin, onValueChange = { pairPin = it.filter { c -> c.isDigit() }.take(6) },
                    label = { Text("6-digit pairing code") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
            } },
            confirmButton = { TextButton(enabled = pairPin.length == 6, onClick = {
                ShellPairing.submit(context, pairPin) { pairStatus = it; model.event(it) }
            }) { Text("Pair now") } },
            dismissButton = { Row {
                TextButton(onClick = {
                    ShellPairing.start(context, openSettings = false)
                    try { context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    catch (_: Exception) { }
                }) { Text("Open Developer options") }
                TextButton(onClick = { showPairDialog = false }) { Text("Later") }
            } })
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val frozen = model.consumeExport()
        if (uri != null && frozen == null) {
            model.event("The capture was lost when the process was recreated; export again. File not opened")
        } else if (uri != null && frozen != null) try {
            val stream = context.contentResolver.openOutputStream(uri) ?: error("No output stream")
            stream.bufferedWriter().use { writer -> writer.write(frozen) }
            model.event("Pre-picker diagnostics exported without names or Bluetooth addresses")
        } catch (_: Exception) { model.event("Could not export the diagnostics") }

    }
    if (showWifiPrompt) {
        AlertDialog(
            onDismissRequest = { showWifiPrompt = false; model.wifiPromptAnswered() },
            title = { Text("Wi-Fi is off") },
            text = { Text("Connecting to the car needs direct Wi-Fi. Turn it on first — the connection waits until Wi-Fi is back.") },
            confirmButton = { TextButton(onClick = { showWifiPrompt = false; model.wifiPromptAnswered(); context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text("Turn on Wi-Fi") } },
            dismissButton = { TextButton(onClick = { showWifiPrompt = false; model.wifiPromptAnswered() }) { Text("Not now") } }
        )
    }
    if (showCarTouchPrompt) {
        AlertDialog(
            onDismissRequest = { showCarTouchPrompt = false },
            title = { Text("Car touch is off after the update") },
            text = { Text("App updates turn off the Car touch accessibility service — mirror touch won't work until you turn it back on.") },
            confirmButton = { TextButton(onClick = { showCarTouchPrompt = false; context.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text("Open settings") } },
            dismissButton = { TextButton(onClick = { showCarTouchPrompt = false }) { Text("Not now") } }
        )
    }
    pendingPeer?.let { peerId ->
        AlertDialog(
            onDismissRequest = { pendingPeer = null },
            title = { Text("Check the link to your vehicle") },
            text = { Text("Select only your own parked vehicle. A BLE connection will open to discover services and close when done. No PIN or authentication is sent, and there is no projection yet.") },
            confirmButton = { TextButton(onClick = { pendingPeer = null; model.inspect(peerId) }) { Text("Connect to my vehicle") } },
            dismissButton = { TextButton(onClick = { pendingPeer = null }) { Text("Cancel") } }
        )
    }
    if (pendingAuthProbe) AuthProbeDialog(
        onConfirm = { pendingAuthProbe = false; model.network.probeAuthChannel() },
        onDismiss = { pendingAuthProbe = false }
    )
    if (pendingAuthExchange) AuthExchangeDialog(onSubmit = { pin -> pendingAuthExchange = false; model.sendExperimentalAuth(pin) },
        onDismiss = { pendingAuthExchange = false })
    if (showCaptureGuide) CaptureAppGuide(onContinue = {
        showCaptureGuide = false
        audioPermission.launch(android.Manifest.permission.RECORD_AUDIO)
    }, onDismiss = { showCaptureGuide = false })
    pendingConnect?.let {
        ConnectionCodeDialog(codeReadiness, connectionNotice, onSubmit = model::submitPin,
            onClose = { model.cancelPrepared() }, autoAuthDefault = model.autoAuthDefault)
    }
    pendingRead?.let { peerId ->
        AlertDialog(onDismissRequest = { pendingRead = null },
            title = { Text("Diagnostic query to my vehicle") },
            text = { Text("Confirm this is your parked vehicle. ServerInfo will be read for up to 15 seconds, without using a PIN or sending ClientInfo. The previous test got no response. If it returns valid parameters, forming its network will be attempted; this does not authenticate ICCOA.") },
            confirmButton = { TextButton(onClick = {
                pendingRead = null
                if (model.network.hasPermissions()) model.prepareConnection(peerId, true)
                else { authorizedConnect = peerId to true; networkPermission.launch(model.network.requiredPermissions()) }
            }) { Text("Query my receiver") } },
            dismissButton = { TextButton(onClick = { pendingRead = null }) { Text("Cancel") } })
    }
    pendingUsb?.let { (id,bootstrap) ->
        AlertDialog(onDismissRequest = { pendingUsb = null },
            title = { Text(if (bootstrap) "Experimental USB start" else "Open USB accessory") },
            text = { Text(if (bootstrap)
                "Confirm the accessory is your parked vehicle. Two channel requests observed on Samsung, for RTSP and UIBC, will be sent, and responses read for 15 seconds. There is no authentication or projection yet. It has not been validated with the AION."
                else "Confirm this is your parked vehicle. Android will ask for authorization if needed. The AOA channel will open and data observed for 15 seconds, without sending messages. Content will not be saved.") },
            confirmButton = { TextButton(onClick = { pendingUsb = null; model.usb.request(id,bootstrap) }) { Text("Continue with my vehicle") } },
            dismissButton = { TextButton(onClick = { pendingUsb = null }) { Text("Cancel") } })
    }
    // Re-read permissions and services when the owner comes back from Android's settings.
    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycle.addObserver(observer); onDispose { lifecycle.removeObserver(observer) }
    }
    val linkPermissions = remember { (model.discovery.requiredPermissions() + model.network.requiredPermissions()).distinct().toTypedArray() }
    val linkPermissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { resumeTick++ }
    val wifiOn by model.wifiOn.collectAsStateWithLifecycle()
    // 209: one reactive shell state — 1s tick re-reads shell/
    // wireless/Bank/flow everywhere (Before connecting, dashboard,
    // Phone status, Bank button). 208 stale until kill/reopen.
    var shellTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(2000); shellTick++ } } // 209 2s, thermal
    val setup = remember(resumeTick, shellTick, carMode, externalHeadunit, wifiOn, connectionNotice) {
        buildList {
            // Build 71, issue 3: Wi-Fi state on the connection screen —
            // connecting needs direct Wi-Fi, so Wi-Fi off is a visible
            // missing step with a button straight to Wi-Fi settings.
            val wifiState = ShellService.wifiState(context)
            add(SetupItem("Wi-Fi", when (wifiState) {
                    ShellService.WifiState.OFF -> "Wi-Fi off — connect still proceeds directly to car P2P"
                    ShellService.WifiState.ON_NO_CONNECTION -> "Wi-Fi on, no connection — running shell stays alive; dead shell needs a real Wi-Fi network once to start"
                    ShellService.WifiState.P2P_ACTIVE -> "Wi-Fi Direct to the car is active (car P2P alone cannot start a dead shell)"
                    ShellService.WifiState.HOTSPOT_ACTIVE -> "Manual hotspot AP active (AionLink never starts one)"
                    ShellService.WifiState.CONNECTED -> "Connected to Wi-Fi"
                } + " · " + ShellService.wifiDetail + " · " + ShellService.hotspotDetail,
                true, "Open settings") {
                context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            })
            add(SetupItem("Bluetooth and nearby devices", "To find the car and create its Wi-Fi Direct network",
                model.discovery.hasPermissions() && model.network.hasPermissions(), "Allow") { linkPermissionRequest.launch(linkPermissions) })
            // Build 154: live pending checklist like Preview — every blocker
            // for wireless debugging / car connect, each with its fix button.
            // 209: ONE wireless row. Turn on = explicit Resume when
            // Bank intent ON (208 onCarConnected silently refused).
            add(SetupItem("Wireless debugging",
                when {
                    ShellService.flowBusy -> "${ShellService.flowLabel} working ${ShellService.flowElapsedSec()}s/90s — Stop in Advanced Shell dashboard"
                    BankMode.bankIntent(context) -> "Bank ON, wireless OFF, ABA-safe — tap Resume (wireless ON + restart shell)"
                    ShellService.isRunning() -> "ON kept while shell running (wireless OFF kills shell)"
                    BankMode.wirelessOn(context) -> "ON — ready to start shell"
                    else -> "OFF — tap Turn on, or Developer options \u2192 Wireless debugging ON"
                } + " \u00b7 " + ShellService.dashboardStatus(context),
                BankMode.wirelessOn(context) && !BankMode.bankIntent(context),
                if (BankMode.bankIntent(context)) "Resume" else "Turn on") {
                if (ShellService.isRunning() && !BankMode.bankIntent(context)) { model.event("Wireless already ON, shell RUNNING (209)"); resumeTick++ }
                else {
                    model.event("Resume: turning wireless ON + starting shell\u2026 (209)")
                    ShellService.startOrResume(context,
                        onStep = { st -> model.event(st) },
                        onResult = { msg -> model.event(msg); resumeTick++ })
                }
            })
            val shellBlocker = ShellService.blocker(context)
            add(SetupItem("Shell ON (only check that matters)",
                if (ShellService.isRunning()) "Shell ON — connect proceeds immediately, no Wi-Fi/other checks · " + ShellService.pinDetail
                else "Shell OFF — connect still proceeds (road), shell tries in parallel, sound fallback. " + ShellService.blockerText(shellBlocker),
                true,
                if (shellBlocker == ShellService.Blocker.UNPAIRED) "Pair shell" else "Start shell") {
                if (shellBlocker == ShellService.Blocker.UNPAIRED) openPairDialog()
                else ShellService.ensureReady(context, "checklist") { resumeTick++ }
            })
            add(SetupItem("Sound to car", if (ShellService.isRunning()) "Shell sound ready" else "Shell off: Bluetooth/share fallback, switches if shell starts",
                true, "Start shell") {
                ShellService.ensureReady(context, "checklist-sound") { resumeTick++ }
            })
            add(SetupItem("Car touch", "Accessibility → AionLink: touch the car screen",
                TouchInjectionService.instance != null, "Enable") {
                context.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            })
            if (carMode && externalHeadunit) add(SetupItem("OpenHeadunit Lite", "Receives Android Auto on the phone to bring it to the car",
                OpenHeadunit.installed(context), null, null))
        }
    }
    val streaming = videoStream.stage == "STREAMING"
    val connecting = !streaming && (connectionNotice.startsWith("Shell connecting") || negotiation.busy || network.busy || pendingConnect != null || videoStream.stage == "STARTING" ||
        state in setOf(ConnectionState.CONNECTING, ConnectionState.PAIRING, ConnectionState.NEGOTIATING,
            ConnectionState.AUTHENTICATING, ConnectionState.SESSION_ESTABLISHED, ConnectionState.PROJECTION_ACTIVE))
    val status = when {
        streaming -> HomeStatus(if (carMode && externalHeadunit) "Android Auto in the car" else "Projecting to the car",
            "You can turn off the phone screen. ${videoStream.accessUnits} frames sent", HomeTone.LIVE)
        connecting -> HomeStatus("Connecting to the car", connectionNotice, HomeTone.BUSY)
        scanning -> HomeStatus("Looking for your car", "Open CarLink on the car screen, with the car parked", HomeTone.BUSY)
        probeRunning || headunitPreview -> HomeStatus("Local test in progress", "Nothing is sent to the car", HomeTone.BUSY)
        state in setOf(ConnectionState.TIMEOUT, ConnectionState.AUTHENTICATION_FAILED, ConnectionState.TRANSPORT_ERROR,
            ConnectionState.PERMISSION_DENIED, ConnectionState.PROTOCOL_UNSUPPORTED) ->
            HomeStatus("Could not connect", connectionNotice, HomeTone.PROBLEM)
        setup.any { !it.done } -> HomeStatus("A step is missing", "Complete the list below and come back to this screen", HomeTone.IDLE)
        else -> HomeStatus("Ready to connect", "Open CarLink in the car and tap Find my car", HomeTone.IDLE)
    }
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    val appName = remember { context.applicationInfo.loadLabel(context.packageManager).toString() }
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty().substringBefore("-") }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(scroll).padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            HomeHeader(appName, version)
            StatusCard(status, busy = connecting || scanning)
            if (updateState is UpdateState.Available) {
                val available = updateState as UpdateState.Available
                Text("Update available: ${available.version} — open Advanced options below for the download link",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }
            if (events.isNotEmpty()) {
                Text("Recent activity", style = MaterialTheme.typography.titleMedium)
                events.takeLast(3).reversed().forEach { line ->
                    val shown = if (line.length > 28 && line[10] == 'T') "${line.substring(11, 19)}  ${line.substring(28)}" else line
                    Text(shown, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (setup.any { !it.done } || connecting) SetupCard(setup)
            Text("Projection mode", style = MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val currentMode = when {
                    !carMode -> ProjectionMode.MIRROR
                    externalHeadunit -> ProjectionMode.LITE
                    else -> ProjectionMode.DASHBOARD
                }
                // Build 76: while connected (or connecting) the other
                // modes are disabled until disconnect.
                val modeLocked = streaming || connecting
                listOf(ProjectionMode.MIRROR to "Mirror", ProjectionMode.DASHBOARD to "Dashboard", ProjectionMode.LITE to "Lite").forEach { (mode, label) ->
                    if (mode == currentMode) Button(onClick = { }, modifier = Modifier.weight(1f)) { Text(label) }
                    else OutlinedButton(onClick = { model.switchProjectionMode(mode) }, enabled = !modeLocked, modifier = Modifier.weight(1f)) { Text(label) }
                }
            }
            Text("Mirror shows the phone screen; Dashboard is AionLink's panel; Lite is Android Auto. " +
                "This is the default for the next connection; while connected the mode is locked until you disconnect.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            var dex233 by remember { mutableStateOf(SamsungDex233.enabled(context)) }
            SamsungDexToggle233(SamsungDex233.isSamsung(), dex233) { on ->
                dex233 = on; SamsungDex233.setEnabled(context, on)
                model.event("Samsung DeX presentation " + if (on) "ON (beta)" else "OFF — Standard mini-app")
            }
            // 235: display size per mode (DeX Small / Standard
            // Normal defaults; override saved separately).
            var sizeStandard235 by remember { mutableStateOf(DisplaySizePrefs235.standard(context)) }
            DisplaySizeRow235("Display size — Standard", sizeStandard235) { size ->
                sizeStandard235 = size; DisplaySizePrefs235.setStandard(context, size)
                model.event("Display size Standard ${size.label} (${size.dpi}dpi) — Preview now, car next connect")
            }
            if (SamsungDex233.isSamsung()) {
                var sizeDex235 by remember { mutableStateOf(DisplaySizePrefs235.dex(context)) }
                DisplaySizeRow235("Display size — Samsung DeX", sizeDex235) { size ->
                    sizeDex235 = size; DisplaySizePrefs235.setDex(context, size)
                    model.event("Display size DeX ${size.label} (${size.dpi}dpi) — Preview now, car next connect")
                }
            }
            Text("Small shows more on the wide car screen; Zoomed makes text and touch targets bigger. " +
                "Each mode remembers its own size; changes apply on the next connection.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (streaming || connecting) {
                Button(onClick = model::stop, modifier = Modifier.fillMaxWidth().height(56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Disconnect") }
            } else {
                Button(onClick = {
                    requestedIccoaOnly = true
                    if (model.discovery.hasPermissions()) model.scan() else permission.launch(model.discovery.requiredPermissions())
                }, enabled = !scanning && !gattBusy && !probeRunning && !headunitPreview, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                    Text(if (scanning) "Searching…" else "Find my car", style = MaterialTheme.typography.titleMedium)
                }
                candidates.forEach { device ->
                    ReceiverRow(device.name, enabled = !gattBusy && device.connectable != false) {
                        if (model.network.hasPermissions()) model.prepareConnection(device.id)
                        else { authorizedConnect = device.id to false; networkPermission.launch(model.network.requiredPermissions()) }
                    }
                }
                if (carMode && externalHeadunit) Text("If Android Auto does not appear: in its settings, menu ⋮ → “Start head unit server” " +
                    "(again after updating Android Auto or restarting the phone).",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { showAdvanced = !showAdvanced }, modifier = Modifier.fillMaxWidth()) {
                Text(if (showAdvanced) "Hide advanced options ▴" else "Advanced options and diagnostics ▾")
            }
            if (showAdvanced) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Internal state: $state", style = MaterialTheme.typography.titleSmall)
            Text(connectionNotice, style = MaterialTheme.typography.bodyMedium)
            if (network.stage == NetworkStage.CONNECTED && network.mode == org.aionlink.iccoa.NetworkMode.P2P) {
                Button(onClick = { pendingAuthExchange = true }, enabled = !authProbe.busy && !authExchange.busy) { Text("Try experimental AUTH") }
                OutlinedButton(onClick = { pendingAuthProbe = true }, enabled = !authProbe.busy && !authExchange.busy) { Text("Only check port (no authentication)") }
            }
            Text("Automatic connection", style = MaterialTheme.typography.titleLarge)
            OutlinedButton(onClick = {
                if (!autoWatch) {
                    if (android.os.Build.VERSION.SDK_INT >= 33 &&
                        context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    } else { model.projection.quality.setAutoWatch(true); AutoConnectService.start(context) }
                } else { model.projection.quality.setAutoWatch(false); AutoConnectService.stop(context) }
            }, modifier = Modifier.fillMaxWidth()) {
                Text(if (autoWatch) "Watch for my car: ON — tap to turn off" else "Watch for my car in the background: OFF")
            }
            // The alert can only open the app by itself when full-screen alerts are allowed
            // (Android 14+). This opens that exact setting; the button hides once allowed.
            // A plain val, not remember: the permission can change while the app is open.
            val fullScreenAllowed = Build.VERSION.SDK_INT < 34 ||
                (context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() == true)
            if (Build.VERSION.SDK_INT >= 34 && !fullScreenAllowed) {
                OutlinedButton(onClick = {
                    try {
                        context.startActivity(Intent(
                            Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                            Uri.parse("package:" + context.packageName)))
                    } catch (_: Exception) {
                        try {
                            context.startActivity(Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + context.packageName)))
                        } catch (_: Exception) { }
                    }
                }, modifier = Modifier.fillMaxWidth()) {
                    Text("Allow full-screen alerts (lets the app open by itself)")
                }
            }
            Text("While on, the phone listens for the car's signal and notifies you when it is found. Tap the notification and the code box is ready; you still type the 6-digit code once, and authentication then runs by itself. Needs notifications on and uses some battery while listening.")
            Text("Projection", style = MaterialTheme.typography.titleLarge)
            OutlinedButton(onClick = { model.projection.quality.setCarMode(!carMode) }, enabled = !probeRunning,
                modifier = Modifier.fillMaxWidth()) {
                Text(if (carMode) "Mode: CAR (AionLink panel, phone screen off)" else "Mode: MIRROR (what the phone shows)")
            }
            if (carMode) {
                // Build 72: in Lite the sound comes from the Open Headunit
                // bridge and no capture is needed — the "Prepare capture"
                // hint must not appear there (Mirror and Dashboard keep it).
                if (!externalHeadunit) {
                    Text("Car mode: the car shows the web dashboard — clock, GPS speed, music with controls, live navigation, maps and apps. You can turn off the phone screen after connecting. " +
                        "Sound comes through AionLink: each connection asks once to share the whole screen, and the phone stays muted while the car plays.")
                }
                OutlinedButton(onClick = {
                    context.startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (CarInfoListener.granted(context)) "Music and navigation: access granted" else "Allow music and navigation (notification access)")
                }
                val locationGranted = context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
                if (!locationGranted) {
                    OutlinedButton(onClick = { locationPermission.launch(android.Manifest.permission.ACCESS_FINE_LOCATION) },
                        modifier = Modifier.fillMaxWidth()) {
                        Text("Allow GPS speed (location, for the dashboard speed gauge)")
                    }
                }
            } else Text("Before connecting, authorize screen capture. After AUTH, the phone listens on CONTROL and RTSP; video starts when the car sends PLAY.")
            // Build 72: Lite needs no capture at all (its sound comes
            // from the Open Headunit bridge) — hide the Prepare button
            // there. Mirror and Dashboard keep it exactly as before.
            if (!carMode || !externalHeadunit) {
                Button(onClick = { audioPermission.launch(android.Manifest.permission.RECORD_AUDIO) }, enabled = !probeRunning,
                    modifier = Modifier.fillMaxWidth()) { Text(if (carMode) "Prepare audio via AionLink (optional)" else "Prepare screen and audio capture") }
            }
            if (carMode) {
                OutlinedButton(onClick = { model.projection.quality.setExternalHeadunit(!externalHeadunit) },
                    enabled = videoStream.stage != "STREAMING" && videoStream.stage != "STARTING", modifier = Modifier.fillMaxWidth()) {
                    Text(if (externalHeadunit) "Source for next connection: Android Auto (OpenHeadunit Lite on virtual display)" else "Source for next connection: AionLink panel")
                }
                if (externalHeadunit) {
                    Text("Experimental: compatible versions signed with the same key can share video directly, with no virtual-display activity. " +
                        "Video, screen-off, and audio are not yet verified. Touch is not implemented in this mode.")
                    OutlinedButton(onClick = { model.event(model.projection.showHeadunitOnCarDisplay(context)) },
                        modifier = Modifier.fillMaxWidth()) { Text("Retry Android Auto on the virtual display") }
                    OutlinedButton(onClick = { if (headunitPreview) model.stopHeadunitPreview() else model.startHeadunitPreview(context) },
                        enabled = videoStream.stage != "STREAMING" && videoStream.stage != "STARTING", modifier = Modifier.fillMaxWidth()) {
                        Text(if (headunitPreview) "Stop local Android Auto test" else "Local test without the car: Android Auto on virtual display")
                    }
                }
            }
            if (carMode) {
                OutlinedButton(onClick = { context.startActivity(Intent(context, AppsPreviewActivity::class.java)) },
                    modifier = Modifier.fillMaxWidth()) {
                    Text("Preview the dashboard on this phone (no car needed)")
                }
            }
            Text("Android Auto", style = MaterialTheme.typography.titleMedium)
            if (OpenHeadunit.installed(context)) {
                Text("OpenHeadunit Lite shows Android Auto on this phone; in MIRROR mode, AionLink brings it to the car screen with touch and sound. " +
                    "It needs the screen on (uses minimum brightness).")
                OutlinedButton(onClick = { model.event(OpenHeadunit.startSelfMode(context)) }, enabled = !carMode,
                    modifier = Modifier.fillMaxWidth()) { Text("Open Android Auto (OpenHeadunit Lite, self mode)") }
            } else Text("To see Android Auto in the car, install “OpenHeadunit Lite” (built from the fork, same signature as AionLink) and enable the head unit server for developers in Android Auto. " +
                "It is a third-party app; AionLink only opens it and shares its screen.")
            OutlinedButton(onClick = { model.projection.quality.setHigh(!highQuality) }, enabled = !probeRunning,
                modifier = Modifier.fillMaxWidth()) {
                Text(if (highQuality) "Image quality: HIGH (car resolution, sharper)" else "Image quality: COMPATIBLE (1280x720)")
            }
            OutlinedButton(onClick = { model.projection.quality.setKeepFullFpsWhenHot(!keepFullFps) },
                modifier = Modifier.fillMaxWidth()) {
                Text(if (keepFullFps) "Hot phone: keep 30 fps (bitrate still halves)" else "Hot phone: halve frames to 15 fps")
            }
            Text("When the phone gets hot it halves the video bitrate; at severe heat it also drops to 15 fps. " +
                "Keeping 30 fps is smoother but the phone runs hotter, and Android itself may still slow the encoder.")
            OutlinedButton(onClick = { model.projection.quality.setReduceClipping(!reduceClipping) },
                modifier = Modifier.fillMaxWidth()) {
                Text(if (reduceClipping) "Bass clipping: reduce volume −3 dB (softer bass, no breakup)" else "Bass clipping: full volume (breaks up on heavy bass)")
            }
            Text("Heavy bass breaks up on the Android Auto path because the captured signal runs hot and the car's CarLink sound clips it. " +
                "Reducing the volume by 3 dB before encoding gives it headroom; turn the car volume up a notch to compensate. " +
                "Flip it on during a bass-heavy song and compare — the toggle itself is the test.")
            OutlinedButton(onClick = { model.projection.quality.setMutePhoneWhenConnected(!mutePhone) },
                modifier = Modifier.fillMaxWidth()) {
                Text(when {
                    phoneMutedNow -> "Phone sound while connected: muted — phone is muted now for this session"
                    mutePhone -> "Phone sound while connected: muted (the car plays it)"
                    else -> "Phone sound while connected: plays on the phone too"
                })
            }
            Text("Dashboard and mirror sessions play on the car, so the phone speaker is muted while connected and the media volume is restored when the session ends. " +
                "While muted, phone apps play no sound either; alarm and calls still ring. " +
                "Mirror-mode car sound still needs a car test to confirm the capture does not follow the speaker volume.")
            Text("Phone status (210 live): " + ShellService.dashboardStatus(context) + " · tick $shellTick")
            // 204: shell dashboard — status + one-click Start/Resume,
            // Bank Stop, Upload diagnostics.
            var dashStatus by remember { mutableStateOf("") }
            var dashBusy by remember { mutableStateOf(false) }
            var dashUpload by remember { mutableStateOf("") }
            var dashSecs by remember { mutableStateOf(0) }
            var dashDiag by remember { mutableStateOf("") }
            LaunchedEffect(dashBusy) { if (dashBusy) { dashSecs = 0; while (dashBusy) { kotlinx.coroutines.delay(1000); dashSecs++ } } }
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Shell dashboard (211)", style = MaterialTheme.typography.titleMedium)
                    Text(ShellService.dashboardStatus(context))
                    Text("Alive shell needs no Wi-Fi: drive away, Wi-Fi disconnect keeps it running. Wireless OFF (Bank) stops it; restart needs real Wi-Fi once.")
                    Button(onClick = {
                        dashBusy = true; dashStatus = "Start / Resume: checking shell\u2026"; model.event(dashStatus)
                        ShellService.startOrResume(context,
                            onStep = { st -> dashStatus = st; model.event(st) },
                            onResult = { msg -> dashBusy = false; dashStatus = msg; model.event(msg)
                                shizukuStatus = ShizukuAudio.status(context) })
                    }, enabled = !ShellService.flowBusy, modifier = Modifier.fillMaxWidth()) {
                        Text(when {
                            ShellService.flowCancelling -> "Stopping\u2026 wait, then Resume again"
                            ShellService.flowBusy -> "Working\u2026 ${ShellService.flowElapsedSec()}s / 90s hard limit"
                            else -> "Start / Resume shell (one click, auto, 90s hard limit)" })
                    }
                    // 209: clear Stop for Start/Resume (owner could
                    // not find stop, flow ran past 90s).
                    if (ShellService.flowBusy) OutlinedButton(onClick = {
                        ShellService.stopFlow(); dashBusy = false
                        dashStatus = "Stop tapped (209): Start/Resume cancelling, wireless unchanged. Wait for Stopping to clear, then Resume."
                        model.event(dashStatus)
                    }, modifier = Modifier.fillMaxWidth()) { Text("Stop Start / Resume (${ShellService.flowElapsedSec()}s / 90s)") }
                    OutlinedButton(onClick = {
                        ShellSpike.stopHold("Bank Stop (210: hold ends, wireless OFF next)"); ShellService.cancelFlow("Bank Stop tap (207: cancels Start/Resume incl. Wi-Fi wait)"); dashBusy = false
                        if (BankMode.canWrite(context) && BankMode.setManual(context, true, ShellService.isRunning())) {
                            ShellSpike.resetManager("Bank Stop (207: no stale ADB across wireless OFF)")
                            dashStatus = "Bank Stop: cancelled, wireless OFF, shell stopped, ABA-safe (207). Tap Start / Resume on home/car Wi-Fi when done banking."; model.event(dashStatus)
                        } else { dashStatus = "Bank Stop needs the settings grant: Start shell once on Wi-Fi first, then retry."; model.event(dashStatus) }
                    }, modifier = Modifier.fillMaxWidth()) { Text(if (dashBusy) "Bank Stop / Cancel (wireless OFF, ABA-safe)" else "Bank Stop (wireless OFF, ABA-safe)") }
                    OutlinedButton(onClick = {
                        dashDiag = "Diagnose car hotspot running\u2026 gateway ping + mDNS ADB search 12s + id probe (~25s max)"
                        ShellSpike.diagnoseHotspot(context) { msg -> dashDiag = msg; model.event(msg) }
                    }, modifier = Modifier.fillMaxWidth()) { Text("Diagnose car hotspot (local ADB?)") }
                    if (dashDiag.isNotEmpty()) Text(dashDiag)
                    OutlinedButton(onClick = {
                        dashUpload = ReportUploader.uploadStatus202("uploading")
                        model.uploadDiagnostics { msg -> dashUpload = msg }
                    }, modifier = Modifier.fillMaxWidth()) { Text("Upload diagnostics") }
                    if (dashStatus.isNotEmpty()) Text(dashStatus)
                    if (dashUpload.isNotEmpty()) Text(dashUpload)
                }
            }
            // 213 graphical performance: collapsed by default to
            // save screen space; tap to expand bars + sparklines
            // per metric. Polls at the monitor's 10s sample rate.
            var perfExpanded by rememberSaveable { mutableStateOf(false) }
            var perfTick by remember { mutableStateOf(0) }
            LaunchedEffect(perfExpanded) {
                while (true) { kotlinx.coroutines.delay(10_000); perfTick++ }
            }
            val perfSample = remember(perfTick) { PerfMonitor.sample(context) }
            val perfHistory = remember(perfTick) { PerfMonitor.historySnapshot() }
            val perfStatus = PerfMonitor.status(perfSample)
            val perfColor = when (perfStatus) {
                "GREEN" -> Color(0xFF2E7D32); "YELLOW" -> Color(0xFFF9A825); else -> Color(0xFFC62828)
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth().clickable { perfExpanded = !perfExpanded },
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Box(Modifier.size(14.dp).background(perfColor, androidx.compose.foundation.shape.CircleShape))
                        Spacer(Modifier.width(10.dp))
                        Text("Performance (247): $perfStatus", style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f))
                        Text(if (perfExpanded) "\u25BE" else "\u25B8")
                    }
                    if (perfSample != null) {
                        // Collapsed summary bars: CPU / temp / fps.
                        val summary = listOf(
                            Triple("CPU", "${"%.0f".format(perfSample.cpuPct)}%", perfFraction(perfSample.cpuPct, 100.0)),
                            Triple("Temp", "${perfSample.battTempC}\u00B0C", perfFraction(perfSample.battTempC, 50.0)),
                            Triple("Video", "${"%.0f".format(perfSample.videoFps)}/${PerfMonitor.videoTargetFps} fps",
                                perfFraction(perfSample.videoFps, PerfMonitor.videoTargetFps.toDouble())))
                        summary.forEach { (label, value, frac) ->
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Text(label, modifier = Modifier.width(56.dp))
                                LinearProgressIndicator(progress = { frac },
                                    modifier = Modifier.weight(1f).height(10.dp), color = perfColor)
                                Spacer(Modifier.width(10.dp)); Text(value)
                            }
                        }
                    } else Text("No sample yet")
                    if (perfExpanded && perfSample != null) {
                        val metrics: List<Triple<String, String, Pair<Float, List<Double>>>> = listOf(
                            Triple("CPU", "${"%.0f".format(perfSample.cpuPct)}%",
                                perfFraction(perfSample.cpuPct, 100.0) to perfHistory.map { it.cpuPct / 100.0 }),
                            Triple("Battery temp", "${perfSample.battTempC}\u00B0C thermal ${perfSample.thermal}",
                                perfFraction(perfSample.battTempC, 50.0) to perfHistory.map { it.battTempC / 50.0 }),
                            Triple("Video fps", "${"%.1f".format(perfSample.videoFps)}/${PerfMonitor.videoTargetFps}",
                                perfFraction(perfSample.videoFps, PerfMonitor.videoTargetFps.toDouble()) to
                                    perfHistory.map { it.videoFps / PerfMonitor.videoTargetFps.coerceAtLeast(1) }),
                            Triple("Bitrate", "${perfSample.bitrateKbps}/${PerfMonitor.videoTargetBitrate / 1000} kbps",
                                perfFraction(perfSample.bitrateKbps.toDouble(), (PerfMonitor.videoTargetBitrate / 1000).toDouble()) to
                                    perfHistory.map { it.bitrateKbps.toDouble() / (PerfMonitor.videoTargetBitrate / 1000).coerceAtLeast(1) }),
                            Triple("Encode", "${"%.1f".format(perfSample.encodeMsPerFrame)} ms/frame",
                                perfFraction(perfSample.encodeMsPerFrame, 33.0) to perfHistory.map { it.encodeMsPerFrame / 33.0 }),
                            Triple("Memory", "${perfSample.memMb} MB",
                                perfFraction(perfSample.memMb.toDouble(), 1024.0) to perfHistory.map { it.memMb / 1024.0 }),
                            Triple("Battery", "${perfSample.batteryPct}% drain ${PerfMonitor.drainPer10Min()?.let { "%.1f%%/10min".format(it) } ?: "measuring"}",
                                perfFraction(perfSample.batteryPct.toDouble(), 100.0) to perfHistory.map { it.batteryPct / 100.0 }),
                            Triple("Shell alive", "${perfSample.shellAliveSec}s restarts ${perfSample.restarts} mini ${perfSample.miniApp}",
                                perfFraction(perfSample.shellAliveSec.toDouble(), 3600.0) to perfHistory.map { it.shellAliveSec / 3600.0 }))
                        metrics.forEach { (label, value, barAndHistory) ->
                            val (frac, points) = barAndHistory
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row { Text(label, modifier = Modifier.weight(1f)); Text(value) }
                                LinearProgressIndicator(progress = { frac },
                                    modifier = Modifier.fillMaxWidth().height(10.dp), color = perfColor)
                                Canvas(Modifier.fillMaxWidth().height(36.dp)) {
                                    if (points.size < 2) {
                                        drawLine(perfColor, Offset(0f, size.height / 2),
                                            Offset(size.width, size.height / 2), strokeWidth = 3f, cap = StrokeCap.Round)
                                    } else {
                                        val stepX = size.width / (points.size - 1)
                                        for (i in 1 until points.size) {
                                            val y0 = size.height * (1f - points[i - 1].toFloat().coerceIn(0f, 1f))
                                            val y1 = size.height * (1f - points[i].toFloat().coerceIn(0f, 1f))
                                            drawLine(perfColor, Offset(stepX * (i - 1), y0),
                                                Offset(stepX * i, y1), strokeWidth = 3f, cap = StrokeCap.Round)
                                        }
                                    }
                                }
                            }
                        }
                        Text(PerfMonitor.snapshot(context), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Text("Sound via AionLink shell", style = MaterialTheme.typography.titleMedium)
            Text(when (shizukuStatus) {
                ShizukuStatus.NOT_INSTALLED -> "AionLink shell is not running yet. Tap Start shell service below (wireless debugging must be on). Pair only if starting fails."
                ShizukuStatus.NOT_RUNNING -> "AionLink shell service is not running. Tap Start shell service below (wireless debugging must be on). Until then, connections use the share-screen ask."
                ShizukuStatus.NO_PERMISSION -> "Shell service needs pairing. Tap Pair AionLink shell below."
                ShizukuStatus.READY -> "AionLink shell is ready. When the toggle is on, connecting asks no share-screen for sound (mirror still asks, for the picture)."
            })
            OutlinedButton(onClick = {
                shizukuStatus = ShizukuAudio.status(context)
                when {
                    shizukuSound -> model.projection.quality.setShizukuSound(false)
                    shizukuStatus == ShizukuStatus.READY -> model.projection.quality.setShizukuSound(true)
                    shizukuStatus == ShizukuStatus.NO_PERMISSION -> ShizukuAudio.requestPermission { granted ->
                        shizukuStatus = ShizukuAudio.status(context)
                        if (granted) model.projection.quality.setShizukuSound(true)
                        model.event(if (granted) "Shizuku permission granted; sound via Shizuku on" else "Shizuku permission denied")
                    }
                    else -> model.event("Shell service is not ready yet; sound stays on share-screen")
                }
            }, enabled = shizukuSound || shizukuStatus == ShizukuStatus.READY || shizukuStatus == ShizukuStatus.NO_PERMISSION,
                modifier = Modifier.fillMaxWidth()) {
                Text(if (shizukuSound) "Sound via shell: ON (no share-screen ask for sound)"
                     else "Sound via shell: OFF (share-screen ask)")
            }
            var soundTest by remember { mutableStateOf("") }
            var soundTestRunning by remember { mutableStateOf(false) }
            OutlinedButton(onClick = {
                // Build 106: branch on ok first. Before, a real failure
                // (onError, then onStarted(false)) fell into the success
                // branch and the detailed FAILED message was overwritten
                // 5 s later with "started, 0 frames".
                soundTestRunning = true
                soundTest = "Testing… play music now"
                var frames = 0
                // Build 107: once the 5 s window ends, a late error
                // from our own close must not replace the result.
                var testDone = false
                lateinit var cap: ShizukuAudioCapture
                cap = ShizukuAudioCapture(context, intArrayOf(),
                    { _, _ -> frames++ },
                    { err ->
                        if (!testDone) {
                            soundTest = "Sound test FAILED: $err"
                            soundTestRunning = false
                        }
                    },
                    onStarted = { ok ->
                        if (!ok) {
                            if (!soundTest.startsWith("Sound test FAILED:"))
                                soundTest = "Sound test FAILED to start"
                            soundTestRunning = false
                        } else android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                            testDone = true
                            cap.close()
                            soundTestRunning = false
                            if (!soundTest.startsWith("Sound test FAILED:"))
                                soundTest = if (frames > 0) "Sound test OK: $frames frames captured"
                                    else "Sound test: started, 0 frames (play music and retry)"
                        }, 5000)
                    })
                cap.start()
            }, enabled = shizukuStatus == ShizukuStatus.READY && !soundTestRunning,
                modifier = Modifier.fillMaxWidth()) {
                Text(if (soundTest.isEmpty()) "Test shell sound (no car needed)" else soundTest)
            }
            // Build 152: re-read on resume — auto Bank mode can flip while
            // the app is backgrounded and the label used to stay stale.
            var bankMode by remember(resumeTick, shellTick) { mutableStateOf(BankMode.bankIntent(context) || BankMode.isOn(context)) } // 209 live
            var resumeStatus by remember { mutableStateOf("") }
            var bankManual by remember(resumeTick, shellTick) { mutableStateOf(BankMode.manualOverride(context)) }
            OutlinedButton(onClick = {
                if (bankMode) {
                    resumeStatus = "Resume: checking Wi-Fi + grant…"; model.event(resumeStatus)
                    ShellService.resumeFromBank(context,
                        onStep = { s -> resumeStatus = s; model.event(s) },
                        onResult = { msg -> resumeStatus = msg; model.event(msg)
                            bankMode = BankMode.bankIntent(context); bankManual = BankMode.manualOverride(context) })

                } else if (BankMode.canWrite(context)) {
                    ShellSpike.stopHold("Bank ON (210)"); if (BankMode.setManual(context, true, ShellService.isRunning())) { bankMode = true; bankManual = true; model.event("Bank mode ON — wireless OFF, shell stopped, ABA-safe (203). Tap Resume on home Wi-Fi when done.") }
                } else {
                    // Embedded shell first (Shizuku may be absent: binder haven't been received)
                    val svc = ShellService.service
                    if (svc != null) {
                        Thread { val r=try{svc.prepareBankMode(context.packageName)}catch(e:Exception){"${e.javaClass.simpleName}: ${e.message}"}
                            android.os.Handler(android.os.Looper.getMainLooper()).post {
                                if (BankMode.canWrite(context) && BankMode.setManual(context, true, ShellService.isRunning())) {
                                    bankMode = true; bankManual = true; model.event("Bank mode ON — wireless OFF, shell stopped, ABA-safe (203). Tap Resume on home Wi-Fi when done.")
                                } else model.event("Wireless debugging setup: $r / ${BankMode.lastSetDetail} — start shell on Wi-Fi once, then retry")
                            } }.apply{isDaemon=true}.start()
                    } else model.event("Wireless debugging setup: start shell on Wi-Fi once first (it grants the setting), then retry")
                }
            }, modifier = Modifier.fillMaxWidth()) {
                Text(if (bankMode) "Bank mode ON — wireless OFF, ABA-safe — tap Resume (wireless ON + restart shell)"
                    else "Wireless debugging: ON (shell alive) — tap Bank mode (wireless OFF, shell stops)")
            }
            if (resumeStatus.isNotEmpty()) Text(resumeStatus)
            // Embedded-shell spike (branch embedded-shell): pair + id probe.
            var spikeStatus by remember { mutableStateOf("Shell spike: not run") }
            var shellSetupMsg by remember { mutableStateOf<String?>(null) }
            shellSetupMsg?.let { msg ->
                AlertDialog(
                    onDismissRequest = { shellSetupMsg = null },
                    title = { Text("Shell setup needed") },
                    text = { Text(msg) },
                    confirmButton = {
                        TextButton(onClick = {
                            shellSetupMsg = null
                            try {
                                context.startActivity(android.content.Intent(
                                    android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                            } catch (_: Exception) {
                                try { context.startActivity(android.content.Intent(
                                    android.provider.Settings.ACTION_SETTINGS)
                                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                catch (_: Exception) { }
                            }
                        }) { Text("Open Developer options") }
                    },
                    dismissButton = {
                        TextButton(onClick = { shellSetupMsg = null }) { Text("Later") }
                    })
            }
            OutlinedButton(onClick = {
                val problem = ShellService.setupProblem(context)
                if (problem != null) shellSetupMsg = problem
                else openPairDialog()
            }, modifier = Modifier.fillMaxWidth()) { Text("Pair AionLink shell") }
            OutlinedButton(onClick = {
                spikeStatus = "Shell spike: connecting..."
                ShellSpike.connectAndProbe(context) { spikeStatus = it; model.event(it) }
            }, modifier = Modifier.fillMaxWidth()) { Text("Shell spike: connect + run id") }
            var survivalStatus by remember { mutableStateOf(ShellService.survivalPersisted(context) + " — tap to run again (~2 min, wireless toggles)") }
            OutlinedButton(onClick = {
                survivalStatus = "Shell survival test running… plain / setsid / nohup / protect, wireless OFF each, please wait"
                model.event(survivalStatus)
                ShellService.survivalTest(context) { msg -> survivalStatus = msg; model.event(msg) }
            }, enabled = !ShellService.survivalRunning, modifier = Modifier.fillMaxWidth()) {
                Text("Shell survival test (wireless OFF variants)")
            }
            Text(survivalStatus)
            // 198: visible background progress — Start used to look
            // like nothing happened for up to 50s.
            var shellStarting by remember { mutableStateOf(false) }
            var shellStartSecs by remember { mutableStateOf(0) }
            LaunchedEffect(shellStarting) {
                if (shellStarting) { shellStartSecs = 0
                    while (shellStarting) { kotlinx.coroutines.delay(1000); shellStartSecs++ } }
            }
            OutlinedButton(onClick = {
                if (ShellService.isRunning()) {
                    spikeStatus = "Shell service: already RUNNING"; model.event(spikeStatus)
                } else {
                    shellStarting = true
                    spikeStatus = "Shell starting in background… please wait"
                    model.event(spikeStatus)
                    ShellService.ensureReady(context, "start-button") { msg ->
                        shellStarting = false
                        shizukuStatus = ShizukuAudio.status(context)
                        if (!ShellService.isRunning()) shellSetupMsg = msg
                        spikeStatus = msg; model.event(msg)
                    }
                }
            }, enabled = !shellStarting, modifier = Modifier.fillMaxWidth()) {
                Text(when {
                    shellStarting -> "Starting shell… ${shellStartSecs}s (running in background)"
                    ShellService.isRunning() -> "Start shell service (RUNNING)"
                    else -> "Start shell service"
                })
            }
            if (shellStarting) Text("Shell starting… ${shellStartSecs}s — connecting wireless debugging, launching shell, waiting binder. You can leave this screen; it keeps running in background.")
            OutlinedButton(onClick = {
                ShellService.soundTest(context) { spikeStatus = it; model.event(it) }
            }, modifier = Modifier.fillMaxWidth()) { Text("Test sound via shell service") }
            Text(spikeStatus)
            if (shizukuSound) {
                OutlinedButton(onClick = {
                    model.projection.quality.setShizukuSoundMode(
                        if (shizukuMode == ShizukuSoundMode.ALL) ShizukuSoundMode.APPS else ShizukuSoundMode.ALL)
                }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (shizukuMode == ShizukuSoundMode.ALL)
                        "Shell sound: ALL phone sounds to the car, phone silent"
                    else "Shell sound: only chosen apps to the car, rest on phone")
                }
                if (shizukuMode == ShizukuSoundMode.APPS) {
                    OutlinedButton(onClick = { showSoundAppPicker = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Choose apps for car sound (${shizukuApps.size} chosen)")
                    }
                    Text("Chosen apps play only in the car. Everything else — notifications, other apps — plays on the phone speaker as normal.")
                }
            }
            if (showSoundAppPicker) {
                SoundAppPickerDialog(
                    initiallyChosen = shizukuApps,
                    onDismiss = { showSoundAppPicker = false },
                    onSave = { chosen ->
                        model.projection.quality.setShizukuSoundApps(chosen)
                        showSoundAppPicker = false
                        model.event("Shizuku car-sound apps saved: ${chosen.size} chosen")
                    })
            }
            if (Build.VERSION.SDK_INT >= 34) {
                OutlinedButton(onClick = { showCaptureGuide = true }, enabled = !probeRunning, modifier = Modifier.fillMaxWidth()) { Text("Share an app (experimental)") }
            }
            Text("Capture: ${captureObservation.stage} • visibility: ${captureObservation.visible?.toString() ?: "unknown"}")
            OutlinedButton(onClick = {
                context.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }, modifier = Modifier.fillMaxWidth()) { Text(if (TouchInjectionService.instance == null) "Car touch INACTIVE: tap and enable it in accessibility" else "Car touch active (accessibility)") }
            Button(onClick = { context.startActivity(Intent(context, CarLauncherActivity::class.java)) },
                modifier = Modifier.fillMaxWidth()) { Text("Open launcher and choose my apps") }
            OutlinedButton(onClick = { model.savings.setLauncher(!carLauncher) },
                modifier = Modifier.fillMaxWidth()) { Text(if (carLauncher) "Launcher when opening AionLink in the car: enabled" else "Launcher off: screen sharing only") }
            OutlinedButton(onClick = {
                if (forceLandscape || model.savings.canWrite) model.savings.setLandscape(!forceLandscape)
                else context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    android.net.Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }, modifier = Modifier.fillMaxWidth()) { Text(if (forceLandscape) "Landscape while projecting: enabled" else "Landscape while projecting: disabled") }
            OutlinedButton(onClick = {
                if (minBrightness || model.savings.canWrite) model.savings.setEnabled(!minBrightness)
                else context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    android.net.Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }, modifier = Modifier.fillMaxWidth()) { Text(if (minBrightness) "Minimum brightness while projecting: enabled" else "Minimum brightness while projecting: disabled") }
            OutlinedButton(onClick = { if (probeRunning) model.stopDisplayProbe() else model.startDisplayProbe() },
                modifier = Modifier.fillMaxWidth()) { Text(if (probeRunning) "Stop local test" else "Local test (no car): own drawing, up to 11 min") }
            OutlinedButton(onClick = { model.startVirtualDisplayProbe() }, enabled = !probeRunning,
                modifier = Modifier.fillMaxWidth()) { Text("Local test (no car): virtual display with screen off, 12 min") }
            Text("Lab tests: they send NOTHING to the car. They only measure on the phone whether video keeps being generated with the screen off. To see the phone in the car, use “Prepare screen and audio capture” and connect.")
            if (probeRunning) Text("Local test in progress: the car connection is blocked until you stop it. Turn off the screen with the power button, wait, then save the diagnostics.")
            Text("Touch: ${if (TouchInjectionService.instance != null) "service active" else "service not enabled"} • UIBC ${touchState.stage} • events ${touchState.events} • keys ${touchState.keys} • applied ${touchState.injected}")
            Text("CONTROL: ${controlChannel.stage} • received ${controlChannel.received} • heartbeats ${controlChannel.heartbeatsReceived}/${controlChannel.heartbeatsSent}")
            Text(auxiliary)
            Text("RTSP: ${rtspSession.stage} ${rtspSession.detail}")
            Text("Video: ${videoStream.stage} ${videoStream.detail} • ${videoStream.accessUnits} frames • ${videoStream.datagrams} RTP")
            Text("Audio: ${videoStream.audio} • ${videoStream.audioFrames} AAC frames")
            Text("Updates", style = MaterialTheme.typography.titleMedium)
            when (val checked = updateState) {
                is UpdateState.Available -> {
                    Text("A newer build is out: ${checked.version}. It installs over this one in place — same signing key, settings and QUICK keys kept.")
                    Button(onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(checked.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }, modifier = Modifier.fillMaxWidth()) { Text("Open the release page to download ${checked.version}") }
                }
                is UpdateState.UpToDate -> Text("You're on the latest build (${checked.version}).")
                is UpdateState.Failed -> {
                    Text("Could not check for updates: ${checked.reason}. Check the connection and try again.")
                    OutlinedButton(onClick = { model.checkForUpdate() }, modifier = Modifier.fillMaxWidth()) { Text("Check for updates") }
                }
                is UpdateState.Checking -> Text("Checking GitHub Releases…")
                is UpdateState.Idle -> OutlinedButton(onClick = { model.checkForUpdate() }, modifier = Modifier.fillMaxWidth()) { Text("Check for updates") }
            }
            Text("The app also checks once a day when it opens (never during a drive). It only reports a newer build — nothing downloads or installs by itself.")
            Text("AUTH channel: ${authProbe.stage} • ${authProbe.detail}")
            Text("AUTH request: ${authExchange.stage} • ${authExchange.detail}")
            Text("Find ICCOA receiver", style = MaterialTheme.typography.titleLarge)
            Button(onClick = { requestedIccoaOnly = true; if (model.discovery.hasPermissions()) model.scan() else permission.launch(model.discovery.requiredPermissions()) }, enabled = !scanning && !gattBusy, modifier = Modifier.fillMaxWidth()) { Text("Search ICCOA CarLink") }
            if (scanning) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("Searching for 15 seconds...") }
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("ICCOA candidates: ${candidates.size}", style = MaterialTheme.typography.titleLarge)
                    if (candidates.isEmpty()) Text(if (scanning) "Waiting for receiver advertisements..." else "No ICCOA indications. Open ICCOA in the parked car and search again. If it does not appear, try the general search.")
                    candidates.forEach { device ->
                        Text(device.name, style = MaterialTheme.typography.titleMedium)
                        Text("${device.transport} | RSSI ${device.rssi ?: "?"} | ID ${device.id}")
                        Text("Compatible UUID observed; vehicle identity unconfirmed.")
                        Button(onClick = {
                            if (model.network.hasPermissions()) model.prepareConnection(device.id)
                            else { authorizedConnect = device.id to false; networkPermission.launch(model.network.requiredPermissions()) }
                        }, enabled = !gattBusy && device.connectable != false, modifier = Modifier.fillMaxWidth()) { Text("Prepare normal connection") }
                        OutlinedButton(onClick = { pendingPeer = device.id }, enabled = !gattBusy && device.connectable != false, modifier = Modifier.fillMaxWidth()) { Text("Only check BLE services") }
                        if (device.connectable == false) Text("The current advertisement does not allow a BLE connection.")
                        TextButton(onClick = { pendingRead = device.id }, enabled = !gattBusy && device.connectable != false) { Text("Experimental read without PIN") }
                        HorizontalDivider()
                    }
                }
            }
            Text("BLE check: ${inspection.stage}")
            Text("Exchange: ${negotiation.stage} | Network: ${network.stage}", style = MaterialTheme.typography.titleMedium)
            Text(negotiation.message)
            Text(network.message)
            if (negotiation.busy || network.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (operationBusy) Text("Wait for the result to save the diagnostics, or tap Stop to cancel the attempt.")
            OutlinedButton(onClick = model::stop) { Text("Stop search / link") }
            OutlinedButton(onClick = { requestedIccoaOnly = false; if (model.discovery.hasPermissions()) model.scan(false) else permission.launch(model.discovery.requiredPermissions()) }, enabled = !scanning && !gattBusy) { Text("General Classic + BLE search") }
            TextButton(onClick = { showOthers = !showOthers }) { Text("${if (showOthers) "Hide" else "Show"} other observations (${devices.size - candidates.size})") }
            if (showOthers) devices.filter { it.recognizedServices.isEmpty() }.forEach { device ->
                Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                    Text(device.name, style = MaterialTheme.typography.titleMedium)
                    Text("${device.transport} | ID ${device.id} | RSSI ${device.rssi ?: "?"}")
                    Text("No recognized ICCOA UUID. The name does not identify the protocol.")
                    if (device.transport == "BLE") OutlinedButton(onClick = { pendingPeer = device.id }, enabled = !gattBusy && device.connectable != false) { Text("Check BLE services") }
                } }
            }
            OutlinedButton(enabled = !operationBusy, onClick = { if (model.captureExport()) export.launch("aionlink-diagnostics.txt") }) { Text("Save diagnostics") }
            var uploadStatus by remember { mutableStateOf("Diagnostics not uploaded yet (202)") }
            var uploading by remember { mutableStateOf(false) }
            OutlinedButton(enabled = !uploading, onClick = {
                uploading = true; uploadStatus = ReportUploader.uploadStatus202("uploading")
                model.uploadDiagnostics { msg -> uploadStatus = msg; if (!msg.contains("Uploading")) uploading = false }
            }) { Text("Upload diagnostics") }
            Text(uploadStatus)
            var reportsOn by remember(resumeTick) { mutableStateOf(ReportUploader.enabled(context)) }
            OutlinedButton(onClick = { reportsOn = !reportsOn; ReportUploader.setEnabled(context, reportsOn) }) {
                Text(if (reportsOn) "Auto report upload: ON — tap to turn off" else "Auto report upload: OFF")
            }
            Text("Save diagnostics uploads the log; a crash uploads on next start. No location or personal data.", style = MaterialTheme.typography.bodySmall)
            Text("Wired connection", style = MaterialTheme.typography.titleLarge)
            Text("USB: ${cable.stage} • AOA accessories: ${cable.accessories.size}")
            Text("Reported USB power: ${cable.usbPower} • Host-mode devices: ${cable.hostDevices}")
            OutlinedButton(onClick = model.usb::refresh) { Text("Refresh USB") }
            if (cable.accessories.isEmpty()) Text("Waiting for an AOA accessory. Charging the phone or having wired ADB does not prove an ICCOA link; the receiver must start accessory mode.")
            cable.accessories.forEach { accessory ->
                Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                    Text(accessory.label)
                    Text("Temporary ID ${accessory.id} • Permission: ${accessory.permission}")
                    OutlinedButton(onClick = { pendingUsb = accessory.id to false }, enabled = !cable.busy) { Text("Open USB and observe") }
                    if (accessory.observedIccoa) OutlinedButton(onClick = { pendingUsb = accessory.id to true }, enabled = !cable.busy) { Text("Start USB channels (experimental)") }
                } }
            }
            if (cable.busy) OutlinedButton(onClick = { model.usb.stop("Cancelled by the user") }) { Text("Close USB") }
            Text("USB: ${cable.bytesRead} bytes received; ${cable.frames} frames; ${cable.requestsSent} requests sent")
            cable.message?.let { Text(it) }
            Text("ICCOA connection", style = MaterialTheme.typography.titleLarge)
            Text("GATT link: ${inspection.stage}")
            if (inspection.stage == GattStage.INSPECTED) {
                Text("BLE link checked and closed. Services: ${inspection.serviceCount}. UnionShare present: ${inspection.unionSharePresent}.")
                inspection.knownCharacteristics.forEach { Text("${it.uuid} • propiedades ${it.properties}", style = MaterialTheme.typography.bodySmall) }
                Text("ICCOA negotiation pending. This inspection does not enable projection.")
            }
            inspection.error?.let { Text(it) }
            Text("Goal: own interface over ICCOA. Android Auto bridge and Huawei Car not implemented; CarbitLink not identified in this vehicle.")
            Text("Research profile: ${VehicleProfiles.aionI60.brand} ${VehicleProfiles.aionI60.model} — NOT YET VERIFIED")
            Text("Diagnostics", style = MaterialTheme.typography.titleLarge)
            Text("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\nPermissions granted: ${model.discovery.hasPermissions()}\nTransport: Classic/BLE discovery; no session channel")
            OutlinedButton(enabled = !operationBusy, onClick = { if (model.captureExport()) export.launch("aionlink-diagnostics.txt") }) { Text("Export anonymized diagnostics") }
            events.takeLast(20).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

/**
 * Build 80: pick which apps' sound goes to the car in Shizuku APPS
 * mode. Launchable apps, chosen ones first, then by name. Saved only
 * on Save; Cancel keeps the old selection.
 */
@Composable
private fun SoundAppPickerDialog(
    initiallyChosen: Set<String>,
    onDismiss: () -> Unit,
    onSave: (Set<String>) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var chosen by remember { mutableStateOf(initiallyChosen) }
    val apps = remember {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        context.packageManager.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName to it.loadLabel(context.packageManager).toString() }
            .distinctBy { it.first }
            .filter { it.first != context.packageName }
            .sortedWith(compareByDescending<Pair<String, String>> { it.first in initiallyChosen }
                .thenBy { it.second.lowercase() })
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Apps whose sound goes to the car") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Everything not chosen keeps playing on the phone speaker.")
                apps.forEach { (pkg, label) ->
                    Row(Modifier.fillMaxWidth()) {
                        Checkbox(checked = pkg in chosen, onCheckedChange = { checked ->
                            chosen = if (checked) chosen + pkg else chosen - pkg
                        })
                        Text(label, Modifier.padding(top = 12.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(chosen) }) { Text("Save (${chosen.size})") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
