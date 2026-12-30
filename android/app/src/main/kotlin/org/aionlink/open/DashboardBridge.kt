package org.aionlink.open

import android.Manifest
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.provider.CalendarContract
import android.provider.CallLog
import android.provider.Settings
import android.util.Base64
import android.webkit.JavascriptInterface
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * The dashboard's bridge to the phone. The web dashboard (assets/carhome/dashboard.html)
 * is a local page that cannot read the phone by itself; this object is the one native
 * object it talks to, through the `window.AndroidBridge` the page wraps as PhoneBridge.
 *
 * Only the local dashboard page ever sees it: the dashboard WebView pins its main frame
 * to the local file (AppsWebView), so no third-party page can load there. The pages the
 * dashboard opens run in the dashboard's own iframe, a different origin that cannot reach
 * the bridge — and Maps and YouTube run in their own native views with NO bridge at all
 * (AppsWebView.createGnavWebView, YouTubeScreenView). The bridge exposes reads and media
 * controls only — it never runs code, opens the car session, or touches the car.
 *
 * Methods are synchronous getters returning JSON, because the page polls them every few
 * seconds; the native side also pushes "media" through PhoneBridge._push when playback
 * starts, so the Dynamic Island pill pops up promptly instead of waiting for the next poll.
 */
class DashboardBridge(
    context: Context,
    /** What the Media page reports as the sound route ("Car speakers via Bluetooth" by default). */
    private val audioRoute: () -> String = { "Car speakers via Bluetooth" },
    /** True in the on-phone preview; the car dashboard is never a preview. */
    private val isPreviewMode: Boolean = false,
    /** Finish the preview activity (called from the page's rail ✕ button). */
    private val onExitPreview: () -> Unit = {},
    /** Open a URL as the WebView's main document, without the bridge (dashboard browser). */
    private val onOpenBrowser: (String) -> Unit = {},
    /** Show the native YouTube screen (branch feature/native-youtube), embedded in the
     * dashboard's fitted stage at the rect the page passes (CSS px == dp: x, y, w, h),
     * scaled by the fit scale about the stage origin (stageX, stageY) — the native
     * view is laid out at design size and scaled, the same way the stage itself is. */
    private val onShowYouTube: (Double, Double, Double, Double, Double, Double, Double) -> Unit = { _, _, _, _, _, _, _ -> },
    /** Hide the native YouTube screen; playback continues as audio. */
    private val onHideYouTube: () -> Unit = {},
    /** Show the native GNav WebView (full Google Maps page) at the rect the page passes. */
    private val onShowGnav: (Double, Double, Double, Double, Double, Double, Double) -> Unit = { _, _, _, _, _, _, _ -> },
    /** Hide the native GNav WebView (the page keeps its place while hidden). */
    private val onHideGnav: () -> Unit = {},
    /** Navigate the native GNav WebView to a full google.com/maps URL. */
    private val onGnavNavigate: (String) -> Unit = {},
    /** The dashboard language changed (the page's Settings toggle, or its
     * load-time read): the host re-texts native chrome that lives outside
     * the WebView — the native YouTube screen. The host posts to main;
     * bridge calls arrive on a WebView thread, never the UI thread. */
    private val onLanguageChanged: () -> Unit = {},
    /** The page's Local tab asked for the audio-files permission
     * (READ_MEDIA_AUDIO / READ_EXTERNAL_STORAGE): the host shows the
     * system dialog — from the preview activity directly, from the
     * car host activity in the car. The page re-polls
     * [localPermission] and sees the grant; the result needs no
     * callback here. */
    private val onRequestLocalMusicPermission: () -> Unit = {},
    /** Build 78: voice result from the phone's SpeechRecognizer --
     * (heard text, error). The host pushes it into the page as
     * window.__voiceResult; the car WebView has no recogniser. */
    private val onVoiceText: (String, String) -> Unit = { _, _ -> },
    /** Build 81: open a real installed app on this display (mini-app).
     * Returns false when the app is missing or refuses the display. */
    private val onOpenMiniApp: (String) -> Boolean = { false },
    /** Build 87: mini-app embedded in the stage rect (replaces GNav). */
    private val onShowMiniApp: (String, Double, Double, Double, Double, Double, Double, Double) -> Unit =
        { _, _, _, _, _, _, _, _ -> },
    private val onHideMiniApp: () -> Unit = {},
    private val onCloseMiniApp: (String) -> Unit = {},
) {
    companion object {
        /** Build 73: the Home pill's last decisions (one line each, latest
         * last) — the diagnostics export carries them, so a car test can
         * show exactly which source the pill picked and why. */
        @Volatile var pillDiagnostics: String = ""
        private val pillLogEntries = ArrayDeque<String>()
        /** Build 76: last location answer + display mode the page
         * reported, for the diagnostics export (blue-dot / blue-layer
         * reports must identify themselves next time). */
        @Volatile var locationDiagnostics: String = "no dashboard poll yet"
        @Volatile var displayModeDiagnostics: String = "not reported"
        @Volatile var homeThemeDiagnostics: String = "not reported"
        @Volatile var aaMediaFocused: Boolean = false
        @Volatile var aaMapTapListener: (() -> Unit)? = null
        @Volatile var aaFullMap: Boolean = false
        @Volatile var aaMapButtonListener: ((String, Boolean, Double, Double, Double, Double, Double, Double, Double) -> Unit)? = null
        /** 221: native chrome (root bg, Back/Home/status pills, loading)
         *  follows the dashboard's effective theme. Hosts register here;
         *  reportDisplayMode notifies. A set, not one slot: Preview and
         *  car can both be alive. */
        val displayThemeListeners: MutableSet<(Boolean) -> Unit> =
            java.util.Collections.synchronizedSet(mutableSetOf())
        /** Phone night mode. applicationContext config tracks the system;
         *  a car Presentation context's uiMode need not. */
        fun systemDark(context: Context): Boolean =
            (context.applicationContext.resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
        /** Effective light from native prefs (153) + phone system. */
        fun effectiveLight(context: Context): Boolean {
            val mode = context.applicationContext
                .getSharedPreferences("dashboard", Context.MODE_PRIVATE)
                .getString("displayMode", "") ?: ""
            return mode == "light" || (mode == "system" && !systemDark(context))
        }
    }

    private val appContext = context.applicationContext

    /**
     * Build 71, issue 4 — one last fix per provider. The bridge used to
     * keep only the GPS provider's last fix: with the phone activity
     * backgrounded (the car display is active, the phone screen is off)
     * Android throttles GPS updates, and the car-mode foreground service
     * was declared connectedDevice-only, so the feed could freeze
     * entirely — the map dot froze and the speed meter read 0 while
     * driving. The bridge now feeds from GPS *and* network and always
     * serves the freshest fix ([freshestFix]). [prevFix] is the
     * freshest fix before the latest one, for the computed-speed
     * fallback when the provider reports no speed.
     */
    @Volatile private var lastGpsFix: FixPoint? = null
    @Volatile private var lastNetFix: FixPoint? = null
    @Volatile private var prevFix: FixPoint? = null
    private val locationManager = appContext.getSystemService(LocationManager::class.java)
    private fun Location.toFixPoint() = FixPoint(
        latitude, longitude,
        if (hasSpeed()) (speed * 3.6f).toInt().coerceAtLeast(0) else -1,
        time, provider == LocationManager.GPS_PROVIDER,
    )
    private val locationListener = LocationListener { location ->
        prevFix = freshestFix(lastGpsFix, lastNetFix)
        val fix = location.toFixPoint()
        if (fix.fromGps) lastGpsFix = fix else lastNetFix = fix
    }

    /** Phone GPS speed for the gauge. Start with the dashboard, stop with it. */
    fun start() {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED) return
        try {
            locationManager?.requestLocationUpdates(
                LocationManager.GPS_PROVIDER, 1000L, 0f, locationListener, Looper.getMainLooper())
            // Build 71: network fixes keep the feed alive when GPS is
            // throttled (phone backgrounded, car display active).
            locationManager?.requestLocationUpdates(
                LocationManager.NETWORK_PROVIDER, 1000L, 0f, locationListener, Looper.getMainLooper())
            lastGpsFix = locationManager?.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.toFixPoint()
            lastNetFix = locationManager?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)?.toFixPoint()
        } catch (_: Exception) { }
    }

    fun stop() {
        try { locationManager?.removeUpdates(locationListener) } catch (_: Exception) { }
        try { tts?.stop(); tts?.shutdown() } catch (_: Exception) { }
        tts = null; ttsReady = false
    }

    /** Build 152: phone TTS for the Read-notifications-aloud setting. */
    @Volatile private var tts: android.speech.tts.TextToSpeech? = null
    @Volatile private var ttsReady = false
    private val pendingSpeech = ArrayDeque<String>()

    @JavascriptInterface
    fun speak(text: String): Boolean {
        val clean = text.trim().take(300)
        if (clean.isEmpty()) return false
        val engine = tts
        if (engine != null && ttsReady) {
            return engine.speak(clean, android.speech.tts.TextToSpeech.QUEUE_ADD, null, "aionlink-notif") ==
                android.speech.tts.TextToSpeech.SUCCESS
        }
        synchronized(pendingSpeech) { pendingSpeech.addLast(clean); while (pendingSpeech.size > 5) pendingSpeech.removeFirst() }
        if (engine == null) {
            tts = android.speech.tts.TextToSpeech(appContext) { status ->
                ttsReady = status == android.speech.tts.TextToSpeech.SUCCESS
                if (ttsReady) {
                    val queued = synchronized(pendingSpeech) { pendingSpeech.toList().also { pendingSpeech.clear() } }
                    queued.forEach { line ->
                        tts?.speak(line, android.speech.tts.TextToSpeech.QUEUE_ADD, null, "aionlink-notif")
                    }
                }
            }
        }
        return true
    }

    /**
     * Build 152: the dashboard Auto-mute toggle was a dead pref (saved,
     * never applied). It now reads/writes the same native setting the
     * phone UI uses (mute phone while connected), so both stay in sync.
     */
    @JavascriptInterface
    fun getAutoMute(): Boolean = VideoQuality(appContext).mutePhoneWhenConnected.value

    @JavascriptInterface
    fun setAutoMute(on: Boolean): Boolean {
        VideoQuality(appContext).setMutePhoneWhenConnected(on)
        return VideoQuality(appContext).mutePhoneWhenConnected.value == on
    }

    private fun hasLocationPermission() =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    /** Top-right pills: phone name, battery, signal, network, Wi-Fi, Bluetooth. */
    @JavascriptInterface
    fun getStatus(): String {
        val battery = try {
            val manager = appContext.getSystemService(BatteryManager::class.java)
            val level = manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            val plugged = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                ?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
            JSONObject().put("level", level).put("charging", plugged != 0)
        } catch (_: Exception) { JSONObject().put("level", -1).put("charging", false) }
        val wifi = wifiStatus()
        val mobile = isMobileConnected()
        val network = when {
            wifi.connected -> "Wi-Fi"
            mobile -> "Mobile"
            else -> "Offline"
        }
        return JSONObject()
            .put("name", deviceName())
            .put("battery", battery.optInt("level", -1))
            .put("charging", battery.optBoolean("charging", false))
            .put("signalBars", if (wifi.connected) wifi.level else -1)
            .put("network", network)
            .put("wifi", wifi.label)
            .put("bluetooth", bluetoothLabel())
            .toString()
    }

    /** The track playing on the phone, from the media session AionLink already reads. */
    @JavascriptInterface
    fun getMedia(): String {
        val info = CarInfoListener.info.value
        val positionSec = if (info.mediaDurationMs > 0L) {
            val pos = if (info.mediaPlaying) info.mediaPositionMs + (android.os.SystemClock.elapsedRealtime() - info.mediaPositionAtMs)
                else info.mediaPositionMs
            (pos / 1000L).coerceIn(0L, info.mediaDurationMs / 1000L)
        } else (info.mediaPositionMs / 1000L).coerceAtLeast(0L)
        return JSONObject()
            .put("title", info.mediaTitle ?: "")
            .put("artist", info.mediaArtist ?: "")
            .put("album", "")
            .put("app", info.mediaApp ?: "")
            .put("isPlaying", info.mediaPlaying)
            .put("positionSec", positionSec)
            .put("durationSec", (info.mediaDurationMs / 1000L).coerceAtLeast(0L))
            .put("route", audioRoute())
            .put("art", artDataUri(info.mediaArt))
            // Build 74: label the phone source — the pill log used to
            // carry source "" for phone media, so the diagnostics
            // export could not tell phone from unknown.
            .put("source", "phone")
            // Build 68: repeat/shuffle state + support, for the Media page's buttons.
            .put("repeatMode", info.mediaRepeatMode)
            .put("shuffleMode", info.mediaShuffleMode)
            .put("repeatSupported", info.mediaRepeatSupported)
            .put("shuffleSupported", info.mediaShuffleSupported)
            .toString()
    }

    /**
     * GPS speed in km/h; -1 when the location permission is not granted.
     * Build 65: the provider's own speed is missing on some fixes (a stale
     * last-known fix never carries one, and some ROMs report it only
     * intermittently), so a moving phone read 0 km/h while the dot moved.
     * When the provider gives no speed, derive it from the distance
     * between the previous and the current fix ([speedKmhFromFixes]).
     * Build 71: the feed is dual-provider ([freshestFix]) and the JSON
     * now carries hasFix/fixAgeMs, so the page can tell a lost fix
     * (speed "--", map stays put) from a real one — the old JSON had no
     * freshness, and the page fell back to the HOME coordinates, dragging
     * the map back to Phnom Penh centre on a lost fix.
     */
    @JavascriptInterface
    fun getLocation(): String {
        if (!hasLocationPermission()) {
            return locationJson(0.0, 0.0, -1, "", hasFix = false, fixAgeMs = -1L)
        }
        // Build 73: start() read last-known once — if the permission landed
        // after that (granted from the dashboard), the page still saw
        // nothing until the first live fix. Re-read here so the launch
        // shows the current location at once instead of waiting.
        var fix = freshestFix(lastGpsFix, lastNetFix)
        if (fix == null) {
            try {
                lastGpsFix = locationManager?.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.toFixPoint()
                lastNetFix = locationManager?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)?.toFixPoint()
            } catch (_: Exception) { }
            fix = freshestFix(lastGpsFix, lastNetFix)
        }
        val speedKmh = when {
            fix == null -> -1
            fix.speedKmh >= 0 -> fix.speedKmh
            prevFix != null -> {
                val derived = speedKmhFromFixes(
                    prevFix!!.lat, prevFix!!.lng, prevFix!!.timeMs,
                    fix.lat, fix.lng, fix.timeMs,
                )
                derived?.toInt()?.coerceAtLeast(0) ?: 0
            }
            else -> 0
        }
        val place = when {
            fix == null -> ""
            kotlin.math.abs(fix.lat - 11.55) < 0.5 && kotlin.math.abs(fix.lng - 104.92) < 0.5 -> "Phnom Penh"
            else -> "On the road"
        }
        val ageMs = fixAgeMs(fix?.timeMs, System.currentTimeMillis())
        locationDiagnostics = "hasFix=${fix != null}; fixAgeMs=$ageMs; " +
            "provider=${if (fix == null) "none" else if (fix.fromGps) "gps" else "network"}; speedKmh=$speedKmh"
        return locationJson(
            fix?.lat ?: 0.0, fix?.lng ?: 0.0, speedKmh, place,
            hasFix = fix != null,
            fixAgeMs = ageMs,
        )
    }

    /** The navigation notification Maps or Waze is showing, if any. */
    @JavascriptInterface
    fun getNav(): String {
        val info = CarInfoListener.info.value
        val active = info.navTitle != null || info.navText != null
        return JSONObject()
            .put("active", active)
            .put("title", info.navTitle ?: "")
            .put("text", info.navText ?: "")
            .toString()
    }

    @JavascriptInterface fun mediaPlayPause() = CarInfoListener.playPause()
    @JavascriptInterface fun mediaNext() = CarInfoListener.next()
    @JavascriptInterface fun mediaPrev() = CarInfoListener.previous()
    @JavascriptInterface fun mediaSeek(seconds: Int) = CarInfoListener.seekTo(seconds.coerceAtLeast(0) * 1000L)
    @JavascriptInterface fun mediaLike(): Boolean = CarInfoListener.toggleLike()

    /**
     * Build 68 — repeat / shuffle for the Media page's buttons. Modes are
     * the [REPEAT_MODE_*] / [SHUFFLE_MODE_*] values (see DashboardBridgeData
     * for why the framework cannot read the session's own mode: the page
     * shows the last mode the dashboard set, and "supported" in getMedia()
     * means a session is active). The setters return false when there is
     * no session; the command itself is fire-and-forget.
     */
    @JavascriptInterface fun getRepeatMode(): Int = CarInfoListener.info.value.mediaRepeatMode
    @JavascriptInterface fun setRepeatMode(mode: Int): Boolean = CarInfoListener.setRepeatMode(mode)
    @JavascriptInterface fun getShuffleMode(): Int = CarInfoListener.info.value.mediaShuffleMode
    @JavascriptInterface fun setShuffleMode(mode: Int): Boolean = CarInfoListener.setShuffleMode(mode)

    /**
     * Build 68 — dashboard language (English / Khmer toggle in Settings).
     * English is the default: no saved choice reads "en"; Khmer only when
     * explicitly picked, and the choice persists. The native YouTube screen
     * reads the same value through [DashboardLanguage].
     */
    @JavascriptInterface fun getLanguage(): String = DashboardLanguage.get(appContext)

    @Volatile private var voiceRecognizer: SpeechRecognizer? = null

    /**
     * Build 78: listen with the phone's SpeechRecognizer. The car
     * WebView offers no webkitSpeechRecognition, so the Voice screen
     * could never hear anything. Runs on the main thread (the
     * recogniser requires it), one utterance, result through
     * [onVoiceText]. False when the permission or a recognition
     * service is missing -- the page then says so honestly.
     */
        /** Build 81: mini-app — launch an installed app on this screen. */
    @JavascriptInterface
    fun miniAppShow(pkg: String, x: Double, y: Double, w: Double, h: Double, scale: Double, stageX: Double, stageY: Double) {
        if (pkg.isBlank() || pkg.length > 200) return
        onShowMiniApp(pkg, x, y, w, h, scale, stageX, stageY)
    }

    /** "" when mini-apps can open, else the plain-words reason. */
    @JavascriptInterface
    fun miniAppBlocked(): String = when (ShizukuAudio.status(appContext)) {
        ShizukuStatus.READY -> ""
        ShizukuStatus.NOT_INSTALLED -> "Mini-app needs AionLink shell — pair it in settings (one time, Wi-Fi), turn Bank mode OFF, then try again"
        ShizukuStatus.NOT_RUNNING -> "Mini-app needs shell service — turn Bank mode OFF in AionLink, then try again"
        ShizukuStatus.NO_PERMISSION -> "Mini-app needs shell pairing — pair AionLink shell in settings, then try again"
    }

    @JavascriptInterface
    fun getHomeMapMode(): String =
        appContext.getSharedPreferences("dashboard", android.content.Context.MODE_PRIVATE)
            .getString("homeMapMode", "osm") ?: "osm"

    @JavascriptInterface
    fun setHomeMapMode(mode: String) {
        appContext.getSharedPreferences("dashboard", android.content.Context.MODE_PRIVATE)
            .edit().putString("homeMapMode", if (mode == "google") "google" else "osm").apply()
    }

    /** Build 153: display mode in native prefs so Preview and car share it
     *  even if the dashboard origin/port differs (localStorage is per-origin). */
    @JavascriptInterface
    fun getDisplayMode(): String =
        appContext.getSharedPreferences("dashboard", android.content.Context.MODE_PRIVATE)
            .getString("displayMode", "") ?: ""

    @JavascriptInterface
    fun setDisplayMode(mode: String) {
        val ok = if (mode in listOf("light", "dark", "system")) mode else "dark"
        appContext.getSharedPreferences("dashboard", android.content.Context.MODE_PRIVATE)
            .edit().putString("displayMode", ok).apply()
    }

    /** 221: System display mode follows the phone, not the WebView's
     *  prefers-color-scheme (unreliable on the car Presentation). */
    @JavascriptInterface
    fun getSystemDark(): Boolean = systemDark(appContext)

    @JavascriptInterface
    fun appInstalled(pkg: String): Boolean =
        pkg.isNotBlank() && pkg.length <= 200 && try { appContext.packageManager.getPackageInfo(pkg, 0); true } catch (_: Exception) { false }

    /** Build 95: dynamic mini-apps — scan launchable phone apps. */
    @JavascriptInterface
    fun listApps(): String {
        val pm = appContext.packageManager
        val main = android.content.Intent(android.content.Intent.ACTION_MAIN)
            .addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        val seen = HashSet<String>()
        val arr = org.json.JSONArray()
        pm.queryIntentActivities(main, 0).forEach { ri ->
            val pkg = ri.activityInfo.packageName
            if (pkg == appContext.packageName || !seen.add(pkg)) return@forEach
            val appInfo = ri.activityInfo.applicationInfo
            if (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0) return@forEach
            val resizeMode = try { ri.activityInfo.javaClass.getField("resizeMode").getInt(ri.activityInfo) } catch (_: Exception) { -1 }
            if (resizeMode == 0) return@forEach // RESIZE_MODE_UNRESIZEABLE
            arr.put(org.json.JSONObject().put("pkg", pkg)
                .put("name", ri.loadLabel(pm).toString()))
        }
        return arr.toString()
    }

    @JavascriptInterface
    fun getMiniApps(): String =
        appContext.getSharedPreferences("dashboard", android.content.Context.MODE_PRIVATE)
            .getString("miniApps", "[]") ?: "[]"

    @JavascriptInterface
    fun setMiniApps(json: String) {
        if (json.length > 20000) return
        appContext.getSharedPreferences("dashboard", android.content.Context.MODE_PRIVATE)
            .edit().putString("miniApps", json).apply()
    }

    /** Build 96: real app logo as data URI (96px PNG). */
    @JavascriptInterface
    fun appIcon(pkg: String): String {
        if (pkg.isBlank() || pkg.length > 200) return ""
        return try {
            val d = appContext.packageManager.getApplicationIcon(pkg)
            val bmp = android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bmp)
            d.setBounds(0, 0, 96, 96); d.draw(canvas)
            val out = java.io.ByteArrayOutputStream()
            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            "data:image/png;base64," + android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
        } catch (_: Exception) { "" }
    }

    @JavascriptInterface
    fun miniAppHide() { onHideMiniApp() }

    /** Build 98: really close/kill a mini-app (Recents-style). */
    @JavascriptInterface
    fun miniAppClose(pkg: String) { if (pkg.isNotBlank()) onCloseMiniApp(pkg) }

    @JavascriptInterface
    fun openMiniApp(pkg: String): Boolean {
        if (pkg.isBlank() || pkg.length > 200) return false
        return try { onOpenMiniApp(pkg) } catch (_: Exception) { false }
    }

    @JavascriptInterface
    fun startVoice(): Boolean {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) return false
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) return false
        Handler(Looper.getMainLooper()).post {
            try {
                voiceRecognizer?.destroy()
                val recognizer = SpeechRecognizer.createSpeechRecognizer(appContext)
                voiceRecognizer = recognizer
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: android.os.Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) {
                        onVoiceText("", "speech error $error")
                        recognizer.destroy()
                        if (voiceRecognizer === recognizer) voiceRecognizer = null
                    }
                    override fun onResults(results: android.os.Bundle?) {
                        val text = results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull().orEmpty()
                        onVoiceText(text, "")
                        recognizer.destroy()
                        if (voiceRecognizer === recognizer) voiceRecognizer = null
                    }
                    override fun onPartialResults(partialResults: android.os.Bundle?) {}
                    override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
                })
                val lang = if (DashboardLanguage.get(appContext) == "km") "km-KH" else "en-US"
                recognizer.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                })
            } catch (e: Exception) {
                onVoiceText("", "speech unavailable: ${e.javaClass.simpleName}")
            }
        }
        return true
    }
    @JavascriptInterface fun setLanguage(lang: String) {
        DashboardLanguage.set(appContext, lang)
        onLanguageChanged()
    }

    /**
     * Play the media session queue row at [i]. False when there is no queue or the
     * row is out of range — the page's PhoneBridge.playIndex treats the result as
     * the answer, so a void return used to read as "nothing happened" for every
     * queue tap (the same void-returns-false trap [dial] had below).
     */
    /** Queue tap: play the row at [i]. [currentHint] is the row the page
     * rendered as playing — the walk's start row when the session itself
     * will not say which row is current (YT Music, build 65). */
    @JavascriptInterface fun mediaPlayIndex(i: Int): Boolean = mediaPlayIndex(i, -1)

    @JavascriptInterface
    fun mediaPlayIndex(i: Int, currentHint: Int): Boolean =
        CarInfoListener.playQueueIndex(i, currentHint, appContext)

    /**
     * Recent phone notifications, newest first: [{id, app, pkg, sender, text, when}].
     * `id` is the system's stable notification key, so dismiss and the page's
     * local-hide map work across polls; `when` is a relative display string
     * ("now", "2 min", "1 h"). Empty when the listener has seen nothing yet.
     */
    @JavascriptInterface
    fun getNotifications(): String {
        val now = System.currentTimeMillis()
        val arr = JSONArray()
        CarInfoListener.recentNotifications().forEach { n ->
            arr.put(JSONObject()
                .put("id", n.key)
                .put("app", n.app)
                .put("pkg", n.pkg)
                .put("sender", n.sender)
                .put("text", n.text)
                .put("when", formatRelativeTime(n.postTimeMs, now))
                .put("icon", appIcon(n.pkg)))
        }
        return arr.toString()
    }

    /** Dismiss one notification (also cancels it on the phone). False when unknown. */
    @JavascriptInterface
    fun dismissNotification(id: String): Boolean = CarInfoListener.dismissNotification(id)

    /** Clear every captured notification (also cancels them on the phone). */
    @JavascriptInterface
    fun clearNotifications(): Boolean {
        val ok = CarInfoListener.clearNotifications()
        if (!ok) CarInfoListener.requestRebind(appContext)
        return ok
    }

    /**
     * Recent calls, newest first (max 30): [{name, number, when, type, dur}].
     * `type` is "in" / "out" / "missed", `dur` seconds (0 for missed/unanswered),
     * `when` a relative display string. [] when READ_CALL_LOG is not granted —
     * the page then shows its honest empty state; no permission prompt here.
     */
    @JavascriptInterface
    fun getCalls(): String {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_CALL_LOG)
            != PackageManager.PERMISSION_GRANTED) return "[]"
        val now = System.currentTimeMillis()
        val arr = JSONArray()
        try {
            val projection = arrayOf(
                CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.DATE,
                CallLog.Calls.DURATION, CallLog.Calls.TYPE)
            appContext.contentResolver.query(
                CallLog.Calls.CONTENT_URI, projection, null, null,
                "${CallLog.Calls.DATE} DESC")?.use { cursor ->
                val numIdx = cursor.getColumnIndex(CallLog.Calls.NUMBER)
                val nameIdx = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME)
                val dateIdx = cursor.getColumnIndex(CallLog.Calls.DATE)
                val durIdx = cursor.getColumnIndex(CallLog.Calls.DURATION)
                val typeIdx = cursor.getColumnIndex(CallLog.Calls.TYPE)
                while (cursor.moveToNext() && arr.length() < 30) {
                    val number = if (numIdx >= 0) cursor.getString(numIdx) ?: "" else ""
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                    val date = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L
                    val dur = if (durIdx >= 0) cursor.getLong(durIdx).coerceAtLeast(0L) else 0L
                    val type = if (typeIdx >= 0) cursor.getInt(typeIdx) else CallLog.Calls.INCOMING_TYPE
                    arr.put(JSONObject()
                        .put("name", name?.takeIf { it.isNotBlank() } ?: number)
                        .put("number", number)
                        .put("when", formatRelativeTime(date, now))
                        .put("type", callTypeLabel(type))
                        .put("dur", dur))
                }
            }
        } catch (_: Exception) { return "[]" }
        return arr.toString()
    }

    /**
     * Calendar events from today for the next 30 days, by start time (max 50):
     * [{date, title, sub, tag}] where `date` is "yyyy-MM-dd" (renderCalendar
     * marks the month grid from it), `sub` the time range ("10:00 – 11:00")
     * or "All day", `tag` "Today" / "Tomorrow" / weekday ("Mon").
     * [] when READ_CALENDAR is not granted — the page then says the phone is
     * not sharing events; no permission prompt here.
     */
    @JavascriptInterface
    fun getEvents(): String {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_CALENDAR)
            != PackageManager.PERMISSION_GRANTED) return "[]"
        val arr = JSONArray()
        try {
            val now = System.currentTimeMillis()
            val zone = java.time.ZoneId.systemDefault()
            val startOfToday = java.time.LocalDate.now(zone).atStartOfDay(zone)
                .toInstant().toEpochMilli()
            val endRange = startOfToday + 30L * 24 * 60 * 60 * 1000
            val projection = arrayOf(
                CalendarContract.Events.TITLE, CalendarContract.Events.DTSTART,
                CalendarContract.Events.DTEND, CalendarContract.Events.ALL_DAY)
            val selection = "${CalendarContract.Events.DTSTART} >= ? AND " +
                "${CalendarContract.Events.DTSTART} < ? AND ${CalendarContract.Events.DELETED} = 0"
            appContext.contentResolver.query(
                CalendarContract.Events.CONTENT_URI, projection, selection,
                arrayOf(startOfToday.toString(), endRange.toString()),
                "${CalendarContract.Events.DTSTART} ASC")?.use { cursor ->
                val titleIdx = cursor.getColumnIndex(CalendarContract.Events.TITLE)
                val startIdx = cursor.getColumnIndex(CalendarContract.Events.DTSTART)
                val endIdx = cursor.getColumnIndex(CalendarContract.Events.DTEND)
                val allDayIdx = cursor.getColumnIndex(CalendarContract.Events.ALL_DAY)
                while (cursor.moveToNext() && arr.length() < 50) {
                    val start = if (startIdx >= 0) cursor.getLong(startIdx) else continue
                    val allDay = allDayIdx >= 0 && cursor.getInt(allDayIdx) == 1
                    val end = if (endIdx >= 0 && !cursor.isNull(endIdx)) cursor.getLong(endIdx)
                        else start + 60 * 60 * 1000L
                    val title = if (titleIdx >= 0) cursor.getString(titleIdx) ?: "" else ""
                    val shape = calendarEventShape(start, end, allDay, title, now)
                    arr.put(JSONObject()
                        .put("date", shape.date)
                        .put("title", shape.title)
                        .put("sub", shape.sub)
                        .put("tag", shape.tag))
                }
            }
        } catch (_: Exception) { return "[]" }
        return arr.toString()
    }

    /** Phone media volume as {level: 0..100}. No permission needed. */
    @JavascriptInterface
    fun getVolume(): String {
        val audio = appContext.getSystemService(AudioManager::class.java)
        val level = if (audio == null) 0 else {
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            (audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max).coerceIn(0, 100)
        }
        return JSONObject().put("level", level).toString()
    }

    /** Set the phone media volume (0..100, clamped). True when applied. */
    @JavascriptInterface
    fun setVolume(level: Int): Boolean {
        return try {
            val audio = appContext.getSystemService(AudioManager::class.java) ?: return false
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val target = (level.coerceIn(0, 100) * max / 100).coerceIn(0, max)
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
            true
        } catch (_: Exception) { false }
    }

    /**
     * The phone media session's queue: {queue: [{title, artist, durationSec}], index}.
     * The session's own queue when it shares one, else just the current track
     * (the page's own fallback shape); empty when nothing is playing.
     */
    @JavascriptInterface
    fun getQueue(): String {
        val info = CarInfoListener.info.value
        val current = if (info.mediaTitle.isNullOrBlank() && info.mediaArtist.isNullOrBlank()) null
            else QueueTrack(
                info.mediaTitle ?: "",
                info.mediaArtist ?: "",
                (info.mediaDurationMs / 1000L).coerceAtLeast(0L))
        val shared = CarInfoListener.mediaQueue()
        val (queue, index) = buildQueue(current, shared?.first, shared?.second ?: 0)
        val arr = JSONArray()
        queue.forEach { t ->
            arr.put(JSONObject()
                .put("title", t.title)
                .put("artist", t.artist)
                .put("durationSec", t.durationSec)
                .put("mediaId", t.mediaId))
        }
        return JSONObject().put("queue", arr).put("index", index).toString()
    }

    /**
     * The curated Featured stations/episodes: [{title, sub, live, durationSec, url}].
     * The dashboard plays the streams itself with its own audio element — the
     * bridge only supplies the list. (Cambodian stations come from the page's
     * own Radio Browser fetch, not here.)
     */
    @JavascriptInterface
    fun getStations(): String {
        val arr = JSONArray()
        featuredStations().forEach { s ->
            arr.put(JSONObject()
                .put("title", s.title)
                .put("sub", s.sub)
                .put("live", s.live)
                .put("durationSec", s.durationSec)
                .put("url", s.url))
        }
        return arr.toString()
    }

    /**
     * Phone-side fallback for a Featured row with no stream url: pause the
     * phone's media (audio focus — the station is about to play) and report
     * whether the index exists. All five curated stations carry a url, so the
     * page plays them itself and this path is currently unreachable for
     * Featured rows; it exists for a url-less row, which the page calls
     * WITHOUT pausing first (unlike playStreamFrom), so the pause here is the
     * actual focus handover, not belt-and-braces. True iff in range.
     */
    @JavascriptInterface
    fun playStation(i: Int): Boolean {
        if (i !in featuredStations().indices) return false
        CarInfoListener.pause()
        return true
    }

    /**
     * Open a real app on the phone (the dashboard's fallback for sites that refuse framing).
     * Returns true when the app was launched — the page's PhoneBridge.openApp
     * treats the result as the answer, so a void return used to read as "cannot
     * be opened" for every tap (e.g. a notification row).
     */
    @JavascriptInterface
    fun openApp(pkg: String): Boolean {
        if (pkg.isBlank()) return false
        return try {
            val intent = appContext.packageManager.getLaunchIntentForPackage(pkg) ?: return false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(intent)
            true
        } catch (_: Exception) { false }
    }

    /**
     * Open the phone's dialer with the number typed on the dashboard keypad.
     * Returns true when the dialer was opened: the page's dialNumber wraps the
     * result in `!!`, so a void return read as false and the page toasted
     * "Couldn't open the phone dialer" even though ACTION_DIAL had fired.
     */
    @JavascriptInterface
    fun dial(number: String): Boolean {
        val digits = number.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        if (digits.isBlank()) return false
        return try {
            appContext.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$digits"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: Exception) { false }
    }

    /** True only in the on-phone preview; the car dashboard is never a preview. */
    @JavascriptInterface
    fun isPreview(): Boolean = isPreviewMode

    /** Finish the preview activity (the dashboard page's rail ✕ button). */
    @JavascriptInterface
    fun exitPreview() {
        if (isPreviewMode) onExitPreview()
    }

    /** Open a URL as the WebView's main document, without the bridge (dashboard browser). */
    @JavascriptInterface
    fun openBrowser(url: String) {
        if (url.isBlank()) return
        onOpenBrowser(url)
    }

    /**
     * Native YouTube screen (branch feature/native-youtube): the dashboard's YouTube rail
     * item calls [ytShow] with the rect the page passes (CSS px == dp), so the screen
     * sits embedded in the dashboard's fitted stage — right of the rail, below the top
     * chrome — instead of covering the whole display. The rail stays visible and
     * tappable beside it, so the user can jump to another menu while a video plays.
     * Hiding the screen never stops playback (audio continues, video resumes on return).
     * The GNav screen below is the same pattern for the full Google Maps page.
     */
    @JavascriptInterface fun ytAvailable(): Boolean = true

    /** Show the native YouTube screen embedded in the stage at the design rect
     * (x, y, w, h) in dp, scaled by the fit [scale] about the stage origin
     * ([stageX], [stageY]) — the same design-size + scale placement as GNav. */
    @JavascriptInterface
    fun ytShow(x: Double, y: Double, w: Double, h: Double, scale: Double, stageX: Double, stageY: Double) =
        onShowYouTube(x, y, w, h, scale, stageX, stageY)

    @JavascriptInterface fun ytHide() = onHideYouTube()

    /**
     * YouTube as a media source for the dashboard's Home pill and Media screen
     * (build 62, fix #4): the same transport the phone session and the radio
     * stream get. [ytNowPlaying] is what the page's currentMedia() reads when
     * YouTube is the current source; the rest drive the shared YouTubeSession.
     * Next/Prev step through the list the screen last rendered (search results
     * / Trending / Up next) and report honestly when there is nothing in that
     * direction. [ytPause] is the audio-focus side of the same rule: starting
     * phone music or radio pauses YouTube, and starting a video pauses the phone.
     */
    @JavascriptInterface
    fun ytNowPlaying(): String {
        val video = YouTubeSession.nowPlaying
        return ytNowPlayingJson(
            title = video?.title ?: "",
            isPlaying = YouTubeSession.isPlaying,
            // Build 67: the page must tell a paused video from a
            // re-buffering one — both report isPlaying=false, but only
            // the paused one yields the pill to the phone (see the
            // yield in renderMediaFromBridge). A buffering video still
            // owns the sound.
            isBuffering = YouTubeSession.isBuffering,
            // Build 71: a suppressed video (transient audio-focus loss)
            // reports isPlaying=false with playWhenReady still true —
            // the page treats that as YouTube-owned (see ytCurrent()).
            playWhenReady = YouTubeSession.playWhenReady,
            positionSec = (YouTubeSession.positionMs / 1000L).coerceAtLeast(0L),
            durationSec = (YouTubeSession.durationMs / 1000L).coerceAtLeast(0L),
            hasVideo = video != null,
            art = video?.thumbnailUrl ?: "",
            ended = YouTubeSession.isEnded,
            hasNext = YouTubeSession.hasNext(),
            hasPrev = YouTubeSession.hasPrev(),
        )
    }

    @JavascriptInterface fun ytPlayPause() {
        if (YouTubeSession.isPlaying) YouTubeSession.pause() else YouTubeSession.play()
    }

    @JavascriptInterface fun ytPause() = YouTubeSession.pause()

    @JavascriptInterface
    fun ytNext(): Boolean = YouTubeSession.playNext(appContext)

    @JavascriptInterface
    fun ytPrev(): Boolean = YouTubeSession.playPrev(appContext)

    @JavascriptInterface fun ytSeek(seconds: Int) = YouTubeSession.seekTo(seconds.coerceAtLeast(0))

    /**
     * Local music (build 72): the dashboard's own player for audio files
     * on the phone. The library is MediaStore's IS_MUSIC list — real
     * files only, never other apps' offline downloads. The list is
     * re-read on each call (the page calls it only when the Local tab
     * opens or after the permission lands, not on its 1 s poll).
     * [localNowPlaying] is what the page's currentMedia() reads when
     * Local is the current source; the rest drive [LocalMusicPlayer].
     * [localPlayIndex] takes an optional start position (seconds) so
     * the page can resume a saved track where it stopped.
     */
    @JavascriptInterface
    fun getLocalTracks(): String =
        localTracksJson(LocalMusicPlayer.loadTracks(appContext))

    @JavascriptInterface
    fun localNowPlaying(): String = LocalMusicPlayer.stateJson(appContext)

    @JavascriptInterface
    fun localPlayIndex(i: Int, positionSec: Int): Boolean =
        LocalMusicPlayer.playTrack(appContext, i, positionSec.coerceAtLeast(0) * 1000L)

    @JavascriptInterface
    fun localPlayPause(): Boolean = LocalMusicPlayer.playPause(appContext)

    @JavascriptInterface fun localPause() = LocalMusicPlayer.pause()

    @JavascriptInterface
    fun localNext(): Boolean = LocalMusicPlayer.next(appContext)

    @JavascriptInterface
    fun localPrev(): Boolean = LocalMusicPlayer.prev(appContext)

    @JavascriptInterface fun localSeek(seconds: Int) = LocalMusicPlayer.seekTo(seconds.coerceAtLeast(0))

    /** "granted" / "denied" / "unknown" — see [LocalMusicPlayer.permissionState]. */
    @JavascriptInterface
    fun localPermission(): String = LocalMusicPlayer.permissionState(appContext)

    /**
     * Ask the host to show the system audio-files permission dialog.
     * True when the request was fired; the page then waits for the
     * next poll of [localPermission] to see granted/denied — the
     * dialog itself may appear on the car screen or the phone, so
     * the page says to check both.
     */
    @JavascriptInterface
    fun localRequestPermission(): Boolean {
        return try {
            LocalMusicPlayer.markPermissionRequested(appContext)
            onRequestLocalMusicPermission()
            true
        } catch (_: Exception) { false }
    }

    /**
     * Build 73: the Local tab's permission was declined — the system dialog
     * will not show again, so the page offers the app's settings page
     * instead, where the permission can be turned back on.
     */
    @JavascriptInterface
    fun openAppSettings(): Boolean {
        return try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:" + appContext.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
            true
        } catch (_: Exception) { false }
    }

    /**
     * Build 73: the page reports each Home pill decision change (which
     * source won, and the YouTube/phone states behind it) plus any pill
     * render failure. Build 74: kept to the last 30 lines — 10 was too
     * few: the YouTube pill moment scrolled out of the window before
     * the diagnostics export was taken. The diagnostics export
     * carries them.
     */
    /** Build 76: the page reports its display mode (light/dark/system
     * + effective theme) so a diagnostics export names it. */
    @JavascriptInterface
    fun reportDisplayMode(mode: String) {
        displayModeDiagnostics = mode.take(40)
        // 221: "light (effective light)" -> restyle native chrome live.
        val light = mode.contains("effective light")
        synchronized(displayThemeListeners) { displayThemeListeners.toList() }
            .forEach { runCatching { it(light) } }
    }
    @JavascriptInterface
    fun reportAaFocus(mode: String) { aaMediaFocused = mode == "media"; aaFullMap = mode == "full" }
    /** 208: native Full map/Split pill above Google mini-app surface
     *  (HTML button is eaten by the native surface in Google mode). */
    @JavascriptInterface
    fun reportAaMapButton(label: String, visible: Boolean, x: Double, y: Double, w: Double, h: Double, scale: Double, stageX: Double, stageY: Double) {
        aaMapButtonListener?.invoke(label.take(20), visible, x, y, w, h, scale, stageX, stageY)
    }
    @JavascriptInterface
    fun reportHomeTheme(theme: String) {
        homeThemeDiagnostics = theme.take(40)
        if (homeThemeDiagnostics != "auto") { aaFullMap = false; aaMediaFocused = false }
        android.util.Log.i("AionLink", "home theme=$homeThemeDiagnostics")
    }

    @JavascriptInterface
    fun pillLog(json: String) {
        synchronized(pillLogEntries) {
            pillLogEntries.addLast(json)
            while (pillLogEntries.size > 30) pillLogEntries.removeFirst()
            pillDiagnostics = pillLogEntries.joinToString("\n")
        }
    }

    /**
     * Local repeat / shuffle: the dashboard's own modes (ExoPlayer),
     * always readable — unlike the phone session, whose mode the
     * framework cannot read. Values are the REPEAT_MODE_* /
     * SHUFFLE_MODE_* constants (see DashboardBridgeData).
     */
    @JavascriptInterface fun localGetRepeatMode(): Int = LocalMusicPlayer.repeatMode
    @JavascriptInterface
    fun localSetRepeatMode(mode: Int): Boolean = LocalMusicPlayer.setRepeatMode(mode)
    @JavascriptInterface fun localGetShuffleMode(): Int = LocalMusicPlayer.shuffleMode
    @JavascriptInterface
    fun localSetShuffleMode(on: Int): Boolean = LocalMusicPlayer.setShuffleMode(on != 0)

    /**
     * GNav (build 61): the full google.com/maps page in its OWN separate WebView
     * (AppsWebView.createGnavWebView) — the framed output=embed iframe answered
     * ERR_BLOCKED_BY_RESPONSE in the car's WebView. That view has NO JavascriptInterface:
     * these methods only position it and tell it where to go; Google never sees the
     * bridge. The rect is the stage's viewable area (right of the rail, below the top
     * chrome, above the bottom stack), in CSS px == dp, re-sent from the page's fit()
     * while GNav is open. Google draws its own blue dot from the geolocation the
     * native view grants it, and its own place cards / Directions — the dashboard
     * keeps only its Find-a-place pill, Directions sheet and Your-location pill.
     */
    @JavascriptInterface
    fun gnavShow(x: Double, y: Double, w: Double, h: Double, scale: Double, stageX: Double, stageY: Double) =
        onShowGnav(x, y, w, h, scale, stageX, stageY)

    @JavascriptInterface fun gnavHide() = onHideGnav()

    @JavascriptInterface
    fun gnavNavigate(url: String) {
        if (url.isBlank()) return
        onGnavNavigate(url)
    }

    private fun deviceName(): String {
        val named = try {
            Settings.Global.getString(appContext.contentResolver, Settings.Global.DEVICE_NAME)
        } catch (_: Exception) { null }
        return named?.takeIf { it.isNotBlank() } ?: Build.MODEL ?: "Phone"
    }

    private data class Wifi(val connected: Boolean, val level: Int, val label: String)

    private fun wifiStatus(): Wifi {
        return try {
            val manager = appContext.getSystemService(android.net.wifi.WifiManager::class.java) ?: return Wifi(false, -1, "—")
            @Suppress("DEPRECATION") val info = manager.connectionInfo
            val connected = info != null && info.networkId >= 0
            if (!connected) return Wifi(false, -1, "—")
            val level = android.net.wifi.WifiManager.calculateSignalLevel(info.rssi, 5).coerceIn(0, 4)
            val ssid = info.ssid?.trim('"')?.takeIf { it.isNotBlank() && it != "<unknown ssid>" } ?: "Wi-Fi"
            Wifi(true, level, ssid)
        } catch (_: Exception) { Wifi(false, -1, "—") }
    }

    private fun isMobileConnected(): Boolean {
        return try {
            val manager = appContext.getSystemService(ConnectivityManager::class.java) ?: return false
            val caps = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        } catch (_: Exception) { false }
    }

    private fun bluetoothLabel(): String {
        return try {
            val manager = appContext.getSystemService(BluetoothManager::class.java) ?: return "—"
            if (manager.adapter?.getProfileConnectionState(BluetoothProfile.A2DP) != BluetoothProfile.STATE_CONNECTED) return "—"
            manager.getConnectedDevices(BluetoothProfile.A2DP).firstOrNull()?.name ?: "Connected"
        } catch (_: SecurityException) { "—" }
        catch (_: Exception) { "—" }
    }

    /** Album art as a small data URI, or "" when the track has none. */
    private fun artDataUri(art: Bitmap?): String {
        if (art == null) return ""
        return try {
            val out = ByteArrayOutputStream()
            art.compress(Bitmap.CompressFormat.JPEG, 80, out)
            "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } catch (_: Exception) { "" }
    }
}

/**
 * Build 68 — dashboard language storage, shared by the page (via
 * [DashboardBridge.getLanguage]/[DashboardBridge.setLanguage]) and the
 * native YouTube screen. English is the default: no saved choice reads
 * "en"; Khmer only when explicitly picked ([resolveLanguage] enforces
 * that on both read and write, so a stray value can never flip the
 * default).
 */
object DashboardLanguage {
    private const val PREFS = "aionlink-dashboard"
    private const val KEY = "language"

    fun get(context: Context): String =
        resolveLanguage(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))

    fun set(context: Context, lang: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, resolveLanguage(lang)).apply()
    }
}
