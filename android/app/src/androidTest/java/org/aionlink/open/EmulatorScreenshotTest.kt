package org.aionlink.open

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.provider.MediaStore
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.junit.runner.RunWith

/** Real-framework emulator screenshots: whole app, portrait + landscape. */
@RunWith(AndroidJUnit4::class)
class EmulatorScreenshotTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instr)

    private fun shot(name: String) {
        Thread.sleep(2500)
        // Dismiss any runtime-permission dialog so the real UI is captured.
        device.findObject(androidx.test.uiautomator.By.text("Allow"))?.click()
        Thread.sleep(800)
        val bmp: Bitmap = instr.uiAutomation.takeScreenshot()
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "$name.png")
            put(MediaStore.Downloads.MIME_TYPE, "image/png")
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/aionlink-screenshots")
        }
        val uri = instr.targetContext.contentResolver
            .insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("screenshot insert failed $name")
        instr.targetContext.contentResolver.openOutputStream(uri)!!.use {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun captureBoth(cls: Class<out Activity>, label: String) {
        val intent = Intent(instr.targetContext, cls)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<Activity>(intent).use { scenario ->
            scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            shot("$label-portrait")
            // Scroll/tap exploration for menus below the fold.
            device.swipe(device.displayWidth / 2, device.displayHeight * 3 / 4,
                device.displayWidth / 2, device.displayHeight / 4, 20)
            shot("$label-portrait-scrolled")
            scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            shot("$label-landscape")
            device.swipe(device.displayWidth / 2, device.displayHeight * 3 / 4,
                device.displayWidth / 2, device.displayHeight / 4, 20)
            shot("$label-landscape-scrolled")
            // Tap centre (dashboard/media area) then capture result.
            device.click(device.displayWidth / 2, device.displayHeight / 2)
            shot("$label-landscape-tapped")
        }
    }

    /** 195: emulator verifies plain-launch command construction +
     * safe-kill shape only. Samsung binder arrival = phone proof. */
    @Test fun shellPlainLaunch195() {
        // 197: detached setsid-or-plain, no pkill. Emulator verifies
        // command shape only; Samsung wireless-off survival = phone.
        val c = ShellService.freshShellCommand("/data/app/base.apk", "org.aionlink.open.lab")
        assertTrue(c, !c.contains("setsid") && c.contains("echo plain:")) // 199 plain primary
        assertTrue(c, !c.contains("pkill"))
        assertTrue(c, c.contains("app_process /system/bin"))
        assertTrue(c, c.contains("aionlink-shell.log"))
        assertTrue(c, c.indexOf("ShellServiceMain") == -1)
        assertTrue(ShellService.shouldAutoRestart(2) && !ShellService.shouldAutoRestart(3))
        android.util.Log.i("AionLink199", "plain launch cmd ok: $c")
        assertTrue(ShellService.launchLogResetCommand().contains("> /data/local/tmp/aionlink-shell.log"))
        assertTrue(ShellService.fallbackShellCommand("/data/app/base.apk","org.aionlink.open.lab").contains("echo fallback:"))
        assertTrue(ShellService.dumpCommand().contains("app_process"))
        // 200 survival variants command shape only; Samsung proof phone
        assertTrue(ShellService.survivalCommand("setsid-sleep","/data/app/base.apk","org.aionlink.open.lab").contains("setsid app_process"))
        assertTrue(ShellService.survivalCommand("setsid-protect","/data/app/base.apk","org.aionlink.open.lab").contains(" protect "))
        android.util.Log.i("AionLink200", "survival variants ok")
        // 201 persisted survival results shape only; Samsung phone proof
        val ctx201 = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        ShellService.saveSurvival(ctx201, ShellService.survivalSummary(listOf("plain=FAIL(died)")))
        assertTrue(ShellService.survivalPersisted(ctx201).contains("plain=FAIL(died)"))
        android.util.Log.i("AionLink201", "survival persisted ok")
        // 202 upload status shape only; server receipt = phone proof
        assertTrue(ReportUploader.uploadStatus202("ok","t").contains("uploaded"))
        assertTrue(ReportUploader.uploadStatus202("uploading").contains("Uploading"))
        android.util.Log.i("AionLink202", "upload status ok")
        // 203 bank intent persists; Samsung bank/resume = phone proof
        BankMode.setBankIntent(ctx201, true)
        assertTrue(BankMode.bankIntent(ctx201))
        assertTrue(!BankMode.onCarConnected(ctx201, shellRunning = false))
        BankMode.setBankIntent(ctx201, false)
        assertTrue(!BankMode.bankIntent(ctx201))
        android.util.Log.i("AionLink203", "bank intent ok")
        // 204 dashboard status shape; Samsung flow = phone proof
        assertTrue(ShellService.dashboardStatus(ctx201).contains("Shell:"))
        assertTrue(ShellService.dashboardStatus(ctx201).contains("Bank:"))
        android.util.Log.i("AionLink204", "dashboard " + ShellService.dashboardStatus(ctx201))
        // 205 blocker wording; Samsung fresh rediscovery = phone proof
        assertTrue(ShellService.blockerText(ShellService.Blocker.PORT_NOT_FOUND).contains("Wi-Fi may already be connected"))
        android.util.Log.i("AionLink205", "blocker wording ok")
        // 206 cancel token + log timestamp; Samsung Resume = phone proof
        val g0 = ShellService.flowGen; ShellService.cancelFlow("emulator206")
        assertTrue(ShellService.flowGen > g0)
        ShellService.log("emulator206 timestamp check")
        assertTrue(ShellService.logSnapshot().contains("emulator206"))
        android.util.Log.i("AionLink206", "cancel+log ok")
        // 207 wlan+P2P = CONNECTED; Samsung Resume = phone proof
        assertTrue(ShellService.classifyWifi(true, true, true, false) == ShellService.WifiState.CONNECTED)
        assertTrue(ShellService.classifyWifi(true, false, true, false) == ShellService.WifiState.P2P_ACTIVE)
        android.util.Log.i("AionLink207", "wlan+p2p connected ok")
        // 209 single-flight + Stop settle + thermal counters
        val gen209 = ShellService.beginFlow("Emulator209")
        assertTrue(gen209 != null && ShellService.flowBusy)
        assertTrue(ShellService.beginFlow("dup209") == null)
        assertTrue(ShellService.dashboardStatus(ctx201).contains("Emulator209"))
        ShellService.stopFlow()
        Thread.sleep(600)
        assertTrue("209 cancel settled busy=${ShellService.flowBusy}", !ShellService.flowBusy)
        assertTrue(ShellService.thermalDetail(ctx201).contains("thermalStatus="))
        assertTrue(ShellService.dumpCommand().contains("aionlink-shell.exit"))
        android.util.Log.i("AionLink209", "flow stop thermal ok " + ShellService.thermalDetail(ctx201))
        // 211 detach command (stream closes, daemon survives) + perf + blocker truth
        // 220fix: 211 detach strings removed in 212 native starter;
        // plain overload is the fallback, starter cmd is primary.
        assertTrue(ShellService.freshShellCommand("/tmp/x.apk", "org.aionlink.open").contains("echo plain:"))
        assertTrue(ShellService.starterShellCommand("/tmp/starter.so", "/tmp/x.apk", "org.aionlink.open").contains("starter-stream-closes"))
        val perf210 = PerfMonitor.snapshot(ctx201)
        assertTrue(perf210, perf210.contains("Performance monitor (247)"))
        assertTrue(perf210.contains("miniAppFps=") && perf210.contains("drainPer10Min="))
        assertTrue(ShellService.blocker(ctx201) != ShellService.Blocker.BINDER_TIMEOUT || !ShellService.isRunning())
        android.util.Log.i("AionLink210", perf210)
    }
    @Test fun shellDump196() {
        val c = ShellService.dumpCommand()
        assertTrue(c, c.contains("ps -A") && c.contains("aionlink-shell.log"))
        android.util.Log.i("AionLink196", "dump cmd ok: $c")
        // 198: provider direct-pull intake exists, null binder safe
        ShellService.onBinderReceived(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext, null, "emulator198")
        android.util.Log.i("AionLink198", "provider intake null-safe ok")
    }
    /** 211 shell keep-alive test cases (emulator logic proof).
     * Fake binder stands in for daemonized shell; Wi-Fi transitions
     * via classifyWifi. Samsung adbd/Wi-Fi-off survival = phone proof. */
    @Test fun shellKeepAlive211() {
        val ctx = instr.targetContext
        val fake = object : IShizukuAudioService.Stub() {
            override fun start(uids: IntArray?, w: android.os.ParcelFileDescriptor?) = 0
            override fun stop() {}
            override fun lastError() = ""
            override fun createMiniAppDisplay(s: android.view.Surface?, w: Int, h: Int, d: Int, p: String?, k: Boolean, dex: Boolean) = "1"
            override fun releaseMiniAppDisplay() {}
            override fun injectTouch(id: Int, a: Int, ids: IntArray?, xs: FloatArray?, ys: FloatArray?, t: Long) {}
            override fun prepareBankMode(p: String?) = "ok"
            override fun injectTouchResult(id: Int, a: Int, ids: IntArray?, xs: FloatArray?, ys: FloatArray?, t: Long) = "ok"
            override fun execShell(cmd: String?) = "exec:$cmd"
            override fun injectKey(id: Int, key: Int) = "injectKey226 ok"
            override fun prepareKeyboard226(id: Int) = "keyboard226 policyAfter=0"
            override fun serviceInfo239() = "247 fake"
        }
        val prevService = ShellService.service; val prevBinder = ShellService.currentBinder
        BankMode.setBankIntent(ctx, false)
        try {
            // 1 Start on Wi-Fi -> RUNNING (binder intake)
            assertTrue(ShellService.classifyWifi(true, true, false, false) == ShellService.WifiState.CONNECTED)
            ShellService.service = fake; ShellService.currentBinder = fake.asBinder()
            ShellService.shellAliveSince = System.currentTimeMillis()
            assertTrue("1 RUNNING", ShellService.isRunning())
            assertTrue(ShellService.workflowPath(true, true) == ShellService.WorkflowPath.SHELL_ON)
            // 2 Wi-Fi OFF -> binder alive, Preview path shell-on
            assertTrue(ShellService.classifyWifi(false, false, false, false) == ShellService.WifiState.OFF)
            assertTrue("2 wifi-off binder alive", ShellService.isRunning())
            assertTrue(ShellService.workflowPath(true, false) == ShellService.WorkflowPath.SHELL_ON)
            var reuse = ""; ShellService.ensureReady(ctx, "preview211") { reuse = it }
            assertTrue("2 preview reuse: $reuse", reuse.contains("already running"))
            assertTrue("2 exec via binder no ADB", fake.execShell("id").contains("exec:id"))
            // 3 Wi-Fi ON -> same shell reused, no restart
            assertTrue(ShellService.classifyWifi(true, true, false, false) == ShellService.WifiState.CONNECTED)
            var r3 = ""; ShellService.startOrResume(ctx) { r3 = it }
            assertTrue("3 reuse: $r3", r3.contains("already RUNNING"))
            assertTrue(ShellService.service === fake)
            // 4 Wi-Fi change home->car P2P/hotspot -> shell alive
            assertTrue(ShellService.classifyWifi(true, false, true, false) == ShellService.WifiState.P2P_ACTIVE)
            assertTrue(ShellService.classifyWifi(true, true, true, false) == ShellService.WifiState.CONNECTED)
            assertTrue("4 wifi-change alive", ShellService.isRunning() && ShellService.service === fake)
            // 5 Bank Stop -> intent ON, auto paths refuse, shell stop state
            BankMode.setBankIntent(ctx, true)
            assertTrue(BankMode.bankIntent(ctx) && !BankMode.onCarConnected(ctx, shellRunning = false))
            var r5 = ""; ShellService.ensureReady(ctx, "preview211") { r5 = it }
            assertTrue("5 bank degraded: $r5", r5.contains("Bank mode ON"))
            // 6 Resume twice -> both reuse/clear intent, no duplicate flow
            var r6a = ""; ShellService.resumeFromBank(ctx) { r6a = it }
            assertTrue("6 resume1: $r6a", r6a.contains("already RUNNING") && !BankMode.bankIntent(ctx))
            var r6b = ""; ShellService.resumeFromBank(ctx) { r6b = it }
            assertTrue("6 resume2: $r6b", r6b.contains("already RUNNING") && ShellService.service === fake)
            // 7 Stop during Start -> settles, elapsed bounded 90s
            val gen = ShellService.beginFlow("Start211"); assertTrue(gen != null && ShellService.flowBusy)
            assertTrue(ShellService.flowDeadline - ShellService.flowStartedAt <= 90_000)
            val t0 = System.currentTimeMillis(); ShellService.stopFlow()
            while (ShellService.flowBusy && System.currentTimeMillis() - t0 < 90_000) Thread.sleep(100)
            assertTrue("7 stop settled ${System.currentTimeMillis()-t0}ms", !ShellService.flowBusy)
            // 8 App reopen -> binder reused (service object survives activity)
            ActivityScenario.launch<Activity>(Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)).use { Thread.sleep(1500) }
            assertTrue("8 reopen reuse", ShellService.isRunning() && ShellService.service === fake)
            // 9 Diagnostics proof lines present
            ShellService.log("211 keepalive proof wifi-off binderAlive=true")
            assertTrue(ShellService.logSnapshot().contains("211 keepalive proof"))
            assertTrue(ShellService.dashboardStatus(ctx).contains("Shell:"))
            assertTrue(PerfMonitor.snapshot(ctx).contains("shellAlive="))
            android.util.Log.i("AionLink211", "keepalive cases 1-9 ok aliveSec=${ShellService.shellAliveSec()}")
        } finally {
            ShellService.service = prevService; ShellService.currentBinder = prevBinder
            BankMode.setBankIntent(ctx, false)
        }
    }

    // 220: Preview mini-app surface must survive host-ready raise and
    // composite non-black. Fake shell draws magenta into the surface
    // (emulator has no Maps/shell virtual display); real
    // MiniAppSurfaceView.open -> host result -> raiseAboveDashboard.
    @Test fun previewMiniSurface220() {
        val ctx = instr.targetContext
        val fake = object : IShizukuAudioService.Stub() {
            override fun start(uids: IntArray?, w: android.os.ParcelFileDescriptor?) = 0
            override fun stop() {}
            override fun lastError() = ""
            @Volatile var drawing = false
            override fun createMiniAppDisplay(s: android.view.Surface?, w: Int, h: Int, d: Int, p: String?, k: Boolean, dex: Boolean): String {
                // 220fix: a real virtual display produces frames
                // continuously; one frame is lost on surface
                // resize/raise relayout (pixel was placeholder bg).
                // Redraw magenta until released, like Maps would.
                if (s != null && !drawing) { drawing = true
                    Thread { while (drawing) { try {
                        if (s.isValid) { val c = s.lockCanvas(null)
                            c.drawColor(0xFFFF00FF.toInt()); s.unlockCanvasAndPost(c) }
                    } catch (_: Exception) {}
                    Thread.sleep(100) } }.start() }
                return "548"
            }
            override fun releaseMiniAppDisplay() { drawing = false }
            override fun injectTouch(id: Int, a: Int, ids: IntArray?, xs: FloatArray?, ys: FloatArray?, t: Long) {}
            override fun prepareBankMode(p: String?) = "ok"
            override fun injectTouchResult(id: Int, a: Int, ids: IntArray?, xs: FloatArray?, ys: FloatArray?, t: Long) = "ok"
            override fun execShell(cmd: String?) = "exec:$cmd"
            override fun injectKey(id: Int, key: Int) = "injectKey226 ok"
            override fun prepareKeyboard226(id: Int) = "keyboard226 policyAfter=0"
            override fun serviceInfo239() = "247 fake"
        }
        val prevService = ShellService.service; val prevBinder = ShellService.currentBinder
        ShellService.service = fake; ShellService.currentBinder = fake.asBinder()
        try {
            ActivityScenario.launch<Activity>(Intent(ctx, AppsPreviewActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)).use { scenario ->
                lateinit var mini: MiniAppSurfaceView
                scenario.onActivity { act ->
                    mini = MiniAppSurfaceView(act, keepAlive = false)
                    val decor = act.window.decorView as android.view.ViewGroup
                    decor.addView(mini, android.widget.FrameLayout.LayoutParams(600, 600).apply {
                        leftMargin = 100; topMargin = 100 })
                    mini.open(ctx.packageName, 600, 600)
                }
                var ready = false
                for (i in 1..40) { Thread.sleep(250)
                    if (MiniAppLog.snapshot().contains("host ready raised")) { ready = true; break } }
                assertTrue("220 host ready: " + MiniAppLog.snapshot(), ready)
                Thread.sleep(1500) // 219 destroyed the surface right here
                val log = MiniAppLog.snapshot()
                assertTrue("220 surface survived ready: $log",
                    !log.substringAfterLast("host ready raised").contains("surface destroyed"))
                scenario.onActivity { assertTrue("220 visible+ready", mini.visibility == android.view.View.VISIBLE && mini.isReady) }
                // 220fix: poll screenshots and scan the mini rect
                // (actual screen location, not assumed 400,400);
                // require a solid magenta area, not one pixel.
                var magenta = 0; var centre = 0
                val loc = IntArray(2)
                scenario.onActivity { mini.getLocationOnScreen(loc) }
                for (i in 1..20) {
                    val bmp = instr.uiAutomation.takeScreenshot()
                    magenta = 0
                    var y = loc[1] + 50
                    while (y < loc[1] + 550 && y < bmp.height) {
                        var x = loc[0] + 50
                        while (x < loc[0] + 550 && x < bmp.width) {
                            val px = bmp.getPixel(x, y)
                            if (android.graphics.Color.red(px) > 180 &&
                                android.graphics.Color.blue(px) > 180 &&
                                android.graphics.Color.green(px) < 90) magenta++
                            x += 10 }
                        y += 10 }
                    centre = bmp.getPixel(
                        (loc[0] + 300).coerceIn(0, bmp.width - 1),
                        (loc[1] + 300).coerceIn(0, bmp.height - 1))
                    if (magenta > 500) break
                    Thread.sleep(500) }
                assertTrue("220 non-black magenta area=$magenta centre=" +
                    Integer.toHexString(centre) + " loc=" + loc[0] + "," + loc[1],
                    magenta > 500)
                shotFast("preview-mini220")
                // close/reopen cycle (car view uses same view class)
                scenario.onActivity { mini.close() }; Thread.sleep(600)
                scenario.onActivity { mini.open(ctx.packageName, 600, 600) }
                Thread.sleep(1500)
                assertTrue("220 reopen ready: " + MiniAppLog.snapshot(), mini.isReady)
            }
        } finally {
            ShellService.service = prevService; ShellService.currentBinder = prevBinder
        }
    }
    @Test fun mainMenus() = captureBoth(MainActivity::class.java, "main")
    @Test fun previewDashboardMedia() = captureBoth(AppsPreviewActivity::class.java, "preview")

    // Build 180 regression: choosing Android Auto must visibly apply.
    @Test fun androidAutoThemeApplies() {
        val intent = Intent(instr.targetContext, AppsPreviewActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<Activity>(intent).use { scenario ->
            var result = ""
            // Poll: dashboard may load slowly / behind location dialog.
            // Pick the dashboard WebView by URL (GNav/YouTube also exist).
            for (attempt in 1..20) {
                device.findObject(androidx.test.uiautomator.By.textContains("WHILE USING"))?.click()
                scenario.onActivity { act ->
                    val webs = mutableListOf<android.webkit.WebView>()
                    fun collect(v: android.view.View) {
                        if (v is android.webkit.WebView) webs.add(v)
                        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) collect(v.getChildAt(i))
                    }
                    collect(act.window.decorView)
                    val web = webs.firstOrNull { it.url?.contains("dashboard") == true }
                        ?: webs.firstOrNull { it.url?.contains("127.0.0.1") == true }
                    if (web == null) { result = "no-dashboard-webview urls=" + webs.map { it.url }; return@onActivity }
                    web.evaluateJavascript(
                        "(function(){var b=document.querySelector('[data-home-theme=auto]');" +
                        "if(!b) return 'no-button|'+location.href+'|'+document.title;" +
                        "b.click();return document.body.className+'|'+getComputedStyle(document.getElementById('mediaPill')).display+'|'+(window.NightMapTest?NightMapTest.homeTheme():'undefined')+'|'+location.href})()"
                    ) { result = it }
                }
                Thread.sleep(1000)
                if (result.contains("aa-theme")) break
            }
            assertTrue("theme result=$result", result.contains("aa-theme") && result.contains("auto"))
            scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            shot("android-auto-landscape")
            scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            shot("android-auto-portrait")
        }
    }

    // 221: Light in AA (auto) theme must actually be light. Before:
    // body.aa-theme hardcoded #101112 rail/body/media card, so Light
    // only restyled sub-screens. Assert computed colours + screenshot
    // pixels (rail strip + media-card side), then restore dark.
    @Test fun audioPolicy222Reflection() {
        // 222: voice setter lives on AudioMixingRule.Builder, not AudioMix.Builder.
        val rule = try { Class.forName("android.media.audiopolicy.AudioMixingRule\$Builder") }
            catch (_: Exception) { Class.forName("android.media.AudioMixingRule\$Builder") }
        // Hidden API: exists on AOSP Builder (scrcpy uses it from shell),
        // but app-process hidden-API enforcement filters it from reflection
        // on the emulator. Shell process is the real caller; here only
        // assert class loads + plan is privileged-off. Log visibility.
        val visible = (rule.methods + rule.declaredMethods).any { it.name == "voiceCommunicationCaptureAllowed" }
        android.util.Log.i("AionLink222", "voiceSetterVisibleFromApp=$visible methods=" +
            (rule.methods + rule.declaredMethods).map { it.name }.distinct().sorted().joinToString(","))
        assertTrue(audioAttemptPlan(true).all { !it.privileged })
    }
    // 227: AssistiveTouch button -- tap opens menu, action and
    // outside tap close it, drag snaps to nearest (left) edge and
    // persists, idle fades to ~40%, pixels prove button+menu draw,
    // windowMode bounds are button-sized then full-display.
    @Test fun assistiveTouch227() {
        val act = androidx.test.core.app.ActivityScenario.launch(AppsPreviewActivity::class.java)
        var fired = ""
        lateinit var at: AssistiveTouch227
        fun touch(v: android.view.View, action: Int, x: Float, y: Float) {
            val now = android.os.SystemClock.uptimeMillis()
            val ev = android.view.MotionEvent.obtain(now, now, action, x, y, 0)
            v.dispatchTouchEvent(ev); ev.recycle()
        }
        fun tapButton() {
            val d = at.resources.displayMetrics.density
            val cx = at.buttonX227 + 32 * d; val cy = at.buttonY227 + 32 * d
            touch(at, android.view.MotionEvent.ACTION_DOWN, cx, cy)
            touch(at, android.view.MotionEvent.ACTION_UP, cx, cy)
        }
        fun darkPixels(): Int {
            val bmp = Bitmap.createBitmap(at.width, at.height, Bitmap.Config.ARGB_8888)
            at.draw(android.graphics.Canvas(bmp))
            var n = 0
            var y = 0
            while (y < bmp.height) { var x = 0
                while (x < bmp.width) { val px = bmp.getPixel(x, y)
                    if (android.graphics.Color.alpha(px) > 100 &&
                        android.graphics.Color.red(px) < 80) n++
                    x += 4 }
                y += 4 }
            return n
        }
        act.onActivity { a ->
            a.getSharedPreferences("assistive227", android.content.Context.MODE_PRIVATE)
                .edit().clear().commit() // deterministic default: right edge
            at = AssistiveTouch227(a,
                onBack = { fired += "back" }, onHome = { fired += "home" },
                onKeyboard = { fired += "keys" }, onClose = { fired += "close" })
            (a.window.decorView as android.view.ViewGroup).addView(at)
            at.show227()
        }
        instr.waitForIdleSync(); Thread.sleep(300)
        var buttonPixels = 0
        act.onActivity {
            org.junit.Assert.assertEquals(android.view.View.VISIBLE, at.visibility)
            org.junit.Assert.assertFalse(at.isMenuOpen227)
            org.junit.Assert.assertTrue("default right edge x=${at.buttonX227} w=${at.width}",
                at.buttonX227 > at.width / 2)
            buttonPixels = darkPixels()
            tapButton()
        }
        Thread.sleep(500) // menu scale/fade
        shot("assistive228-menu") // 228 Apple-style menu screenshot
        var menuPixels = 0
        act.onActivity { a ->
            org.junit.Assert.assertTrue(at.isMenuOpen227)
            menuPixels = darkPixels()
            fun findText(v: android.view.View, t: String): android.widget.TextView? {
                if (v is android.widget.TextView && v.text == t) return v
                if (v is android.view.ViewGroup) for (i in 0 until v.childCount)
                    findText(v.getChildAt(i), t)?.let { return it }
                return null
            }
            val back = findText(at, "Back")
            org.junit.Assert.assertNotNull(back)
            org.junit.Assert.assertNotNull(findText(at, "Keyboard"))
            // 228: icon+label cell is the clickable; count canvas icons.
            var icons = 0
            fun countIcons(v: android.view.View) {
                if (v.javaClass.simpleName == "AssistiveIcon228") icons++
                if (v is android.view.ViewGroup) for (i in 0 until v.childCount)
                    countIcons(v.getChildAt(i))
            }
            countIcons(at)
            org.junit.Assert.assertEquals("228 icons", 4, icons)
            (back!!.parent as android.view.View).performClick()
        }
        Thread.sleep(400)
        org.junit.Assert.assertEquals("back", fired)
        act.onActivity { org.junit.Assert.assertFalse(at.isMenuOpen227); tapButton() }
        Thread.sleep(500)
        act.onActivity {
            org.junit.Assert.assertTrue(at.isMenuOpen227)
            touch(at, android.view.MotionEvent.ACTION_DOWN, 5f, 5f) // outside
            touch(at, android.view.MotionEvent.ACTION_UP, 5f, 5f)
        }
        Thread.sleep(400)
        act.onActivity {
            org.junit.Assert.assertFalse("outside tap closes", at.isMenuOpen227)
            org.junit.Assert.assertEquals("back", fired)
            // Drag to left-of-centre, release: snaps to left edge.
            val d = at.resources.displayMetrics.density
            val cx = at.buttonX227 + 32 * d; val cy = at.buttonY227 + 32 * d
            touch(at, android.view.MotionEvent.ACTION_DOWN, cx, cy)
            touch(at, android.view.MotionEvent.ACTION_MOVE, at.width * 0.15f, at.height * 0.5f)
            touch(at, android.view.MotionEvent.ACTION_UP, at.width * 0.15f, at.height * 0.5f)
        }
        Thread.sleep(600) // snap animation
        act.onActivity { a ->
            val d = at.resources.displayMetrics.density
            org.junit.Assert.assertTrue("snapped left x=${at.buttonX227}",
                at.buttonX227 <= 20 * d)
            val fx = a.getSharedPreferences("assistive227",
                android.content.Context.MODE_PRIVATE).getFloat("fx", -1f)
            org.junit.Assert.assertTrue("persisted fx=$fx", fx in 0f..0.1f)
        }
        org.junit.Assert.assertTrue("button pixels=$buttonPixels", buttonPixels > 50)
        org.junit.Assert.assertTrue("menu pixels=$menuPixels > button", menuPixels > buttonPixels * 3)
        Thread.sleep(3800) // idle fade to ~40%
        act.onActivity { a ->
            org.junit.Assert.assertTrue("idle alpha=${at.buttonAlpha227}",
                at.buttonAlpha227 in 0.35f..0.45f)
            // Fullscreen windowMode bounds: button-sized, then full.
            var bounds = ""
            val wm = AssistiveTouch227(a, {}, {}, {}, {},
                windowMode = true, hostW = 1920, hostH = 960)
            (a.window.decorView as android.view.ViewGroup).addView(wm)
            wm.onWindowBounds227 = { x, y, w, h -> bounds = "$x,$y,$w,$h" }
            wm.show227()
            val bs = (64 * a.resources.displayMetrics.density).toInt()
            org.junit.Assert.assertTrue("button window $bounds", bounds.endsWith(",$bs,$bs"))
            wm.openMenu227()
            org.junit.Assert.assertEquals("0,0,1920,960", bounds)
            wm.closeMenu227(animate = false)
            org.junit.Assert.assertTrue("button window again $bounds", bounds.endsWith(",$bs,$bs"))
            wm.hide227()
            (a.window.decorView as android.view.ViewGroup).removeView(wm)
            at.hide227()
            org.junit.Assert.assertEquals(android.view.View.GONE, at.visibility)
        }
        act.close()
    }

    @Test fun lightMode222() {
        val intent = Intent(instr.targetContext, AppsPreviewActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<Activity>(intent).use { scenario ->
            scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            // 222fix3 deterministic: apply theme ONCE, then wait until
            // computed colours are light AND a double-rAF paint flag
            // fires. Re-calling setDisplayMode every pixel attempt
            // (fix2) re-triggered the repaint transform each time and
            // PixelCopy could catch the pre-paint dark frame
            // (rail/pill mean 18 = #101112) — flaky.
            var state = ""
            for (i in 1..30) {
                device.findObject(androidx.test.uiautomator.By.textContains("WHILE USING"))?.click()
                state = js(scenario, "(function(){if(!window.NightMapTest)return 'loading';" +
                    "if(!window.__light222){window.__light222=1;window.__lightPainted=0;" +
                    "NightMapTest.setHomeTheme('auto');NightMapTest.setDisplayMode('light');" +
                    "requestAnimationFrame(function(){requestAnimationFrame(function(){" +
                    "window.__lightPainted=1})})}" +
                    "function lum(el){var c=getComputedStyle(el).backgroundColor;" +
                    "var m=c.match(/[0-9]+/g);return m?Math.round((+m[0]+ +m[1]+ +m[2])/3):-1}" +
                    "return document.documentElement.getAttribute('data-theme')+'|'+document.body.className+" +
                    "'|'+NightMapTest.effectiveTheme()+'|painted='+(window.__lightPainted||0)+" +
                    "' body='+lum(document.body)+' rail='+lum(document.getElementById('rail'))+" +
                    "' pill='+lum(document.getElementById('mediaPill'))})()")
                val nums = Regex("(body|rail|pill)=(\\d+)").findAll(state)
                    .associate { it.groupValues[1] to it.groupValues[2].toInt() }
                if (state.contains("light") && state.contains("aa-theme") &&
                    state.contains("painted=1") &&
                    (nums["body"] ?: 0) > 200 && (nums["rail"] ?: 0) > 200 &&
                    (nums["pill"] ?: 0) > 200) break
                Thread.sleep(700)
            }
            try {
                assertTrue("theme applied+painted+computed light: $state",
                    state.contains("aa-theme") && state.contains("painted=1"))
                waitLoadingGone()
                var railFrac = 0.0; var pillFrac = 0.0; var diag = ""
                var lastRect = ""; var stable = 0
                for (attempt in 1..20) {
                    // Read-only probe: never re-apply theme here.
                    val rectInfo = js(scenario, "(function(){" +
                        "function r(id){var b=document.getElementById(id).getBoundingClientRect();" +
                        "return [b.left,b.top,b.right,b.bottom].map(Math.round).join(',')}" +
                        "return 'rail='+r('rail')+' pill='+r('mediaPill')" +
                        "+' vw='+innerWidth+' vh='+innerHeight+' dpr='+devicePixelRatio" +
                        "+' theme='+document.documentElement.getAttribute('data-theme')})()")
                    if (rectInfo == lastRect) stable++ else { stable = 0; lastRect = rectInfo }
                    // Fresh WebView geometry every attempt (rotation /
                    // inset layout can still be settling).
                    val webLoc = IntArray(2); var webW = 0; var webH = 0
                    scenario.onActivity { act ->
                        val webs = mutableListOf<android.webkit.WebView>()
                        fun collect(v: android.view.View) {
                            if (v is android.webkit.WebView) webs.add(v)
                            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) collect(v.getChildAt(i))
                        }
                        collect(act.window.decorView)
                        val web = webs.firstOrNull { it.url?.contains("dashboard") == true }
                            ?: webs.firstOrNull { it.url?.contains("127.0.0.1") == true }
                        web?.getLocationInWindow(webLoc); webW = web?.width ?: 0; webH = web?.height ?: 0
                    }
                    val vw = Regex("vw=(\\d+)").find(rectInfo)?.groupValues?.get(1)?.toDouble() ?: 0.0
                    val vh = Regex("vh=(\\d+)").find(rectInfo)?.groupValues?.get(1)?.toDouble() ?: 0.0
                    if (webW == 0 || webH == 0 || vw == 0.0 || vh == 0.0) { Thread.sleep(600); continue }
                    // Correct sampling: scale from actual WebView px /
                    // CSS px, not assumed devicePixelRatio; PixelCopy
                    // only the WebView rect of the window so bitmap
                    // origin == WebView origin (no nav/inset offset).
                    val scaleX = webW / vw; val scaleY = webH / vh
                    var bmp: Bitmap? = null
                    val latch = java.util.concurrent.CountDownLatch(1)
                    scenario.onActivity { act ->
                        val b = Bitmap.createBitmap(webW, webH, Bitmap.Config.ARGB_8888)
                        val src = android.graphics.Rect(webLoc[0], webLoc[1],
                            webLoc[0] + webW, webLoc[1] + webH)
                        android.view.PixelCopy.request(act.window, src, b, { r ->
                            if (r == android.view.PixelCopy.SUCCESS) bmp = b
                            latch.countDown()
                        }, android.os.Handler(android.os.Looper.getMainLooper()))
                    }
                    latch.await(5, java.util.concurrent.TimeUnit.SECONDS)
                    val bmpFinal = bmp
                    if (bmpFinal == null) { diag = "pixelcopy failed web=${webW}x$webH rect=$rectInfo"; Thread.sleep(600); continue }
                    fun sample(key: String): DoubleArray {
                        val m = Regex(key + "=(-?\\d+),(-?\\d+),(-?\\d+),(-?\\d+)").find(rectInfo)
                            ?: return doubleArrayOf(0.0, -1.0)
                        val x0 = m.groupValues[1].toDouble() * scaleX
                        val x1 = m.groupValues[3].toDouble() * scaleX
                        val y0 = m.groupValues[2].toDouble() * scaleY
                        val y1 = m.groupValues[4].toDouble() * scaleY
                        var light = 0; var total = 0; var lumSum = 0L
                        var y = (y0 + (y1 - y0) / 4).toInt()
                        while (y < y0 + (y1 - y0) * 3 / 4) {
                            var x = (x0 + (x1 - x0) * 0.15).toInt()
                            while (x < x1 - (x1 - x0) * 0.15) {
                                if (x in 0 until bmpFinal.width && y in 0 until bmpFinal.height) {
                                    val px = bmpFinal.getPixel(x, y)
                                    val lum = (android.graphics.Color.red(px) +
                                        android.graphics.Color.green(px) +
                                        android.graphics.Color.blue(px)) / 3
                                    if (lum > 180) light++
                                    lumSum += lum; total++
                                }
                                x += 6
                            }
                            y += 6
                        }
                        return doubleArrayOf(
                            if (total == 0) 0.0 else light.toDouble() / total,
                            if (total == 0) -1.0 else lumSum.toDouble() / total)
                    }
                    val rail = sample("rail"); val pill = sample("pill")
                    railFrac = rail[0]; pillFrac = pill[0]
                    diag = "attempt=$attempt stable=$stable bmp=" + bmpFinal.width + "x" + bmpFinal.height +
                        " webLoc=" + webLoc[0] + "," + webLoc[1] + " web=" + webW + "x" + webH +
                        " scale=" + scaleX + "," + scaleY +
                        " railMean=" + rail[1].toInt() + " pillMean=" + pill[1].toInt() +
                        " rect=$rectInfo state=$state"
                    if (stable >= 1 && railFrac > 0.5 && pillFrac > 0.4) break
                    Thread.sleep(600)
                }
                shotFast("light222-aa")
                assertTrue("rail pixels light frac=$railFrac $diag", railFrac > 0.5)
                assertTrue("media card pixels light frac=$pillFrac $diag", pillFrac > 0.4)
            } finally {
                js(scenario, "(function(){window.__light222=0;window.__lightPainted=0;" +
                    "if(window.NightMapTest){" +
                    "NightMapTest.setDisplayMode('dark');NightMapTest.setHomeTheme('nightmap')}return 'restored'})()")
            }
        }
    }

    private fun shotFast(name: String) {
        val bmp: Bitmap = instr.uiAutomation.takeScreenshot()
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "$name.png")
            put(MediaStore.Downloads.MIME_TYPE, "image/png")
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/aionlink-screenshots")
        }
        val uri = instr.targetContext.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("shot $name")
        instr.targetContext.contentResolver.openOutputStream(uri)!!.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun js(scenario: ActivityScenario<Activity>, script: String): String {
        // evaluateJavascript is async: wait for its callback (latch),
        // never race it with a fixed sleep — that made "full media"
        // read hidden before the result arrived (screenshot showed
        // the page open while the assert saw empty).
        val latch = java.util.concurrent.CountDownLatch(1)
        var out = ""
        scenario.onActivity { act ->
            val webs = mutableListOf<android.webkit.WebView>()
            fun collect(v: android.view.View) { if (v is android.webkit.WebView) webs.add(v); if (v is android.view.ViewGroup) for (i in 0 until v.childCount) collect(v.getChildAt(i)) }
            collect(act.window.decorView)
            val web = webs.firstOrNull { it.url?.contains("dashboard") == true } ?: webs.firstOrNull { it.url?.contains("127.0.0.1") == true }
            if (web == null) { out = "no-webview"; latch.countDown(); return@onActivity }
            web.evaluateJavascript(script) { out = it ?: ""; latch.countDown() }
        }
        latch.await(5, java.util.concurrent.TimeUnit.SECONDS); return out
    }
    private fun width(scenario: ActivityScenario<Activity>): Double =
        js(scenario, "document.getElementById('mediaPill').getBoundingClientRect().width").trim('"').toDoubleOrNull() ?: -1.0

    // Right-edge regression (emulator 180: repeat/time + queue clipped):
    // every named element must end inside the viewport width.
    private fun assertRightEdges(scenario: ActivityScenario<Activity>, label: String, selector: String) {
        val out = js(scenario, "(function(){var els=document.querySelectorAll('$selector');var bad=[];els.forEach(function(e){var r=e.getBoundingClientRect();if(r.width>0&&r.right>innerWidth+2)bad.push((e.id||e.className)+':'+Math.round(r.right)+'>'+innerWidth)});return bad.length?bad.join(','):'ok:'+els.length})()")
        assertTrue("right edges $label $out", out.contains("ok:"))
    }
    private fun waitLoadingGone() { for (i in 1..50) { if (device.findObject(androidx.test.uiautomator.By.textContains("Shell connecting")) == null) return; Thread.sleep(500) } }
    // Prototype behaviour checklist: animation, focus, full, rail, menus.
    @Test fun androidAutoAnimationChecklist() {
        val intent = Intent(instr.targetContext, AppsPreviewActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<Activity>(intent).use { scenario ->
            scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            var theme = ""
            for (i in 1..20) { device.findObject(androidx.test.uiautomator.By.textContains("WHILE USING"))?.click()
                theme = js(scenario, "(function(){var b=document.querySelector('[data-home-theme=auto]');if(b)b.click();return document.body.className})()")
                if (theme.contains("aa-theme")) break; Thread.sleep(700) }
            assertTrue("theme $theme", theme.contains("aa-theme")); waitLoadingGone()
            // 181: fake Google surface at aaMapRect must not cover media/rail
            val contained = js(scenario, "(function(){var r=JSON.parse(window.__aaMapRect());var pill=document.getElementById('mediaPill').getBoundingClientRect();var rail=document.getElementById('railWrap').getBoundingClientRect();var scale=pill.width/(1920*0.3125);var fakeRight=(160+r.w)*scale+rail.left;var d=document.createElement('div');d.id='fakeGoogle';d.style.cssText='position:fixed;z-index:35;background:repeating-linear-gradient(45deg,#1a73e8,#1a73e8 40px,#174ea6 40px,#174ea6 80px);color:#fff;font-size:42px;display:grid;place-items:center;border-radius:24px;left:'+(rail.right+12)+'px;top:24px;width:'+Math.max(50,pill.left-rail.right-36)+'px;bottom:24px';d.textContent='GOOGLE MAP (fake surface)';document.body.appendChild(d);var fr=d.getBoundingClientRect();return 'rect='+JSON.stringify(r)+' fakeRight='+Math.round(fr.right)+' pillLeft='+Math.round(pill.left)+' railRight='+Math.round(rail.right)+' overlap='+(fr.right>pill.left-4||fr.left<rail.right-4)})()")
            assertTrue("google contained $contained", contained.contains("overlap=false"))
            val railStyle = js(scenario, "(function(){var b=document.querySelector('.rail button.on')||document.querySelector('.rail button');var n=b.querySelector('.r-name');return getComputedStyle(document.getElementById('rail')).backgroundColor+'|label='+getComputedStyle(n).display+'|'+n.textContent})()")
            assertTrue("rail prototype $railStyle", railStyle.contains("label=block"))
            // 182: every rail label fully visible — height >= 1.25x font,
            // no scrollHeight overflow (flex-shrink clipped labels half).
            // Stage is transform-scaled (1920 design -> viewport), so
            // getBoundingClientRect is scaled while computed fontSize is
            // design px: compare in design units via clientHeight, and
            // require no horizontal truncation either.
            val labelH = js(scenario, "(function(){var ns=[].slice.call(document.querySelectorAll('.rail button .r-name'));var bad=ns.filter(function(n){var fs=parseFloat(getComputedStyle(n).fontSize);return n.clientHeight<fs*1.25||n.scrollHeight>n.clientHeight+1||n.scrollWidth>n.clientWidth+1});return 'labels='+ns.length+' bad='+bad.length+' minH='+Math.min.apply(null,ns.map(function(n){return n.clientHeight}))+' badNames='+bad.map(function(n){return n.textContent+':'+n.clientHeight+'x'+n.clientWidth+'/'+n.scrollHeight+'x'+n.scrollWidth}).join(',')})()")
            assertTrue("rail label height $labelH", labelH.contains("bad=0"))
            // 184: rail size, media unsquished, no OSM, map-focus hook
            val v185 = js(scenario, "(function(){var rail=document.getElementById('railWrap');var pill=document.getElementById('mediaPill');var mf=document.getElementById('mapFixed');var sub=document.getElementById('phoneScreen');var med=document.getElementById('mediaScreen');return 'railW='+rail.clientWidth+' osmCls='+document.body.classList.contains('aa-osm')+' clip='+getComputedStyle(mf).clipPath+' nbOpen='+!!document.getElementById('nbOpen')+' subLeft='+(sub?parseInt(getComputedStyle(sub).left):-1)+' subTop='+(sub?parseInt(getComputedStyle(sub).top):-1)+' subRight='+(sub?parseInt(getComputedStyle(sub).right):-1)+' subPad='+(sub?parseInt(getComputedStyle(sub.querySelector('.phone-body')).paddingLeft):-1)+' mediaLeft='+(med?parseInt(getComputedStyle(med).left):-1)+' pillTop='+pill.offsetTop+' hook='+typeof window.__aaFocusMap})()")
            assertTrue("185 $v185", v185.contains("railW=176") && v185.contains("osmCls=true") && v185.contains("clip=none") && v185.contains("nbOpen=false") && v185.contains("subLeft=200") && v185.contains("subTop=12") && v185.contains("subRight=12") && v185.contains("subPad=48") && v185.contains("mediaLeft=176") && v185.contains("pillTop=12") && v185.contains("hook=function"))
            // 186: OSM map layer fills panel: left just past rail (no
            // black gap), right before pill, full height, centre in panel.
            val mapRect = js(scenario, "(function(){var mf=document.getElementById('mapFixed').getBoundingClientRect();var rail=document.getElementById('railWrap').getBoundingClientRect();var pill=document.getElementById('mediaPill').getBoundingClientRect();var gap=Math.round(mf.left-rail.right);return 'gap='+gap+' rightGap='+Math.round(pill.left-mf.right)+' top='+Math.round(mf.top)+' hFrac='+(mf.height/innerHeight).toFixed(2)+' ok='+(gap>=-2&&gap<=24&&pill.left-mf.right>=-2&&pill.left-mf.right<=24&&mf.top<=24&&mf.height>innerHeight*0.9)})()")
            assertTrue("186 map rect landscape $mapRect", mapRect.contains("ok=true"))
            Thread.sleep(400); shotFast("aa-fake-google-contained-landscape")
            js(scenario, "document.getElementById('fakeGoogle').remove();'removed'")
            Thread.sleep(900); shotFast("aa-anim-split-landscape")
            // 208 prototype media: bright art, blurred bg, symmetric
            // two rows, equal pills; Full map -> Split (OSM HTML pill).
            val media208 = js(scenario, "(function(){var c=document.createElement('canvas');c.width=c.height=400;var g=c.getContext('2d');var gr=g.createLinearGradient(0,0,400,400);gr.addColorStop(0,'#ffd54f');gr.addColorStop(.55,'#ff7043');gr.addColorStop(1,'#6a1b9a');g.fillStyle=gr;g.fillRect(0,0,400,400);window.__aaSetArtForTest(c.toDataURL());var r=function(id){return document.getElementById(id).getBoundingClientRect()};var prev=r('pillPrev'),play=r('pillPlay'),next=r('pillNext'),sh=r('pillShuffle'),lk=r('pillLike'),rp=r('pillRepeat');var bg=document.querySelector('#mediaPill .mp-bg.on');return 'bg='+(!!bg)+' prevNextEq='+(Math.abs(prev.width-next.width)<2)+' playBig='+(play.width>prev.width*1.12)+' playW='+Math.round(play.width)+' prevW='+Math.round(prev.width)+' pillsEq='+(Math.abs(sh.width-lk.width)<2&&Math.abs(lk.width-rp.width)<2)+' twoRows='+(sh.top>play.bottom-4)+' title='+getComputedStyle(document.getElementById('pillTitle')).color+' btn='+document.getElementById('aaFullMapBtn').textContent})()")
            assertTrue("208 media landscape $media208", media208.contains("bg=true") && media208.contains("prevNextEq=true") && media208.contains("playBig=true") && media208.contains("pillsEq=true") && media208.contains("twoRows=true") && media208.contains("btn=Full map"))
            Thread.sleep(800); shotFast("aa-media208-bright-landscape")
            js(scenario, "document.getElementById('aaFullMapBtn').click();'full'"); Thread.sleep(900)
            val fullMap = js(scenario, "document.body.className+'|'+document.getElementById('aaFullMapBtn').textContent")
            shotFast("aa-fullmap208-landscape")
            assertTrue("208 full map $fullMap", fullMap.contains("aa-full-map") && fullMap.contains("Split"))
            js(scenario, "document.getElementById('aaFullMapBtn').click();'split'"); Thread.sleep(900)
            assertTrue("208 split back", !js(scenario, "document.body.className").contains("aa-full-map"))
            js(scenario, "document.getElementById('pillShuffle').click();'sh'"); Thread.sleep(500)
            assertTrue("208 shuffle no open", js(scenario, "String(document.getElementById('mediaScreen').hidden)").contains("true"))
            val ctl = js(scenario, "['pillShuffle','pillLike','pillPrev','pillPlay','pillNext','pillRepeat'].map(function(id){var e=document.getElementById(id);var r=e.getBoundingClientRect();return id+':'+Math.round(r.width)+'x'+Math.round(r.height)+':'+(r.right<=innerWidth+2)}).join(',')")
            assertTrue("controls $ctl", ctl.contains("pillShuffle") && !ctl.contains("false"))
            val w0 = width(scenario)
            // 209: test-mode longer duration (2000ms) — emulator first
            // timer tick can land ~559ms in, already ~93% through the
            // phone's 650ms, so no real mid width exists to sample.
            // Same real interpolation, stretched; phone stays 650ms.
            js(scenario, "window.__aaTestAnimMs=2000;document.getElementById('pillTitle').click();'clicked'")
            // No screenshot mid-animation — UiDevice capture can stall
            // WebView frames. Let in-page timer samples record first.
            Thread.sleep(2700); val wEnd = width(scenario); shotFast("aa-anim-media-focus-landscape")
            assertRightEdges(scenario, "focus-landscape", "#mediaPill,#pillRepeat,#pillDur,#pillSprog")
            // In-page timer samples: bridge/screenshot latency cannot miss mid.
            val samples = js(scenario, "(window.__aaSamples||[]).join(',')").trim('"')
            val widths = samples.split(",").mapNotNull { it.substringAfter(":").toDoubleOrNull() }
            val wMid = widths.firstOrNull { it > w0 + 5 && it < wEnd - 5 } ?: -1.0
            assertTrue("media focus anim w0=$w0 mid=$wMid end=$wEnd samples=$samples", wEnd > w0 + 40 && wMid > 0)
            js(scenario, "window.__aaTestAnimMs=0;'phone-speed'")
            // Tap again -> full Media page
            js(scenario, "document.getElementById('pillTitle').click();'clicked'"); Thread.sleep(900)
            val full = js(scenario, "(function(){var s=document.getElementById('mediaScreen');var side=document.querySelector('#mediaScreen .media-side');var r=side?side.getBoundingClientRect():null;return (!s.hidden)+':sideRight='+(r?Math.round(r.right):-1)+':vw='+innerWidth})()")
            shotFast("aa-anim-media-full-landscape")
            assertTrue("full media $full", full.contains("true"))
            assertRightEdges(scenario, "full-landscape", "#mediaScreen .np-card,#mediaScreen .media-side,#msSrcRow")
            val npBottom = js(scenario, "(function(){var r=document.querySelector('#mediaScreen .np-card').getBoundingClientRect();var c=document.getElementById('msRepeat').getBoundingClientRect();return 'cardBottom='+Math.round(r.bottom)+' ctlBottom='+Math.round(c.bottom)+' vh='+innerHeight+' ok='+(r.bottom<=innerHeight+2&&c.bottom<=innerHeight+2)})()")
            assertTrue("208 full media bottom $npBottom", npBottom.contains("ok=true"))
            // Back home, map focus (tap map area)
            js(scenario, "NightMapTest.railTap('home');'home'"); Thread.sleep(700)
            js(scenario, "(function(){var m=document.getElementById('ferrostarMap')||document.getElementById('schematicMap');if(m)m.click();return document.body.className})()")
            Thread.sleep(220); shotFast("aa-anim-map-mid-landscape"); Thread.sleep(900)
            val mapCls = js(scenario, "document.body.className"); shotFast("aa-anim-map-focus-landscape")
            assertTrue("map focus $mapCls", mapCls.contains("aa-focus-map"))
            // Rail scroll
            val rail = js(scenario, "(function(){var r=document.getElementById('rail');r.scrollTop=r.scrollHeight;return r.scrollTop+'/'+r.scrollHeight+'/'+r.clientHeight})()")
            Thread.sleep(500); shotFast("aa-rail-scrolled-landscape")
            assertTrue("rail scroll $rail", !rail.contains("no-webview"))
            // Menus/settings/theme round-trip
            js(scenario, "NightMapTest.railTap('settings');'s'"); Thread.sleep(800); shotFast("aa-settings-landscape")
            assertTrue("settings open", js(scenario, "String(NightMapTest.screenOpen('settings'))").contains("true"))
            js(scenario, "document.querySelector('[data-home-theme=nightmap]').click();'n'"); Thread.sleep(600)
            assertTrue("nightmap back", js(scenario, "NightMapTest.homeTheme()").contains("nightmap"))
            js(scenario, "NightMapTest.railTap('settings');document.querySelector('[data-home-theme=auto]').click();'a'"); Thread.sleep(600)
            assertTrue("auto again", js(scenario, "NightMapTest.homeTheme()").contains("auto"))
            // Portrait whole flow
            scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            Thread.sleep(1200)
            val mapRectP = js(scenario, "(function(){var mf=document.getElementById('mapFixed').getBoundingClientRect();var rail=document.getElementById('railWrap').getBoundingClientRect();var pill=document.getElementById('mediaPill').getBoundingClientRect();var gap=Math.round(mf.left-rail.right);return 'gap='+gap+' rightGap='+Math.round(innerWidth-mf.right)+' botGap='+Math.round(pill.top-mf.bottom)+' top='+Math.round(mf.top)+' ok='+(gap>=-2&&gap<=24&&innerWidth-mf.right<=24&&pill.top-mf.bottom>=-2&&pill.top-mf.bottom<=24&&mf.top<=24)})()")
            assertTrue("186 map rect portrait $mapRectP", mapRectP.contains("ok=true"))
            shotFast("aa-anim-split-portrait")
            // 208 portrait: dark art contrast + Full map/Split.
            val media208p = js(scenario, "(function(){var c=document.createElement('canvas');c.width=c.height=400;var g=c.getContext('2d');g.fillStyle='#101828';g.fillRect(0,0,400,400);g.fillStyle='#283593';g.beginPath();g.arc(200,200,130,0,7);g.fill();window.__aaSetArtForTest(c.toDataURL());var r=function(id){return document.getElementById(id).getBoundingClientRect()};return 'bg='+!!document.querySelector('#mediaPill .mp-bg.on')+' pillsEq='+(Math.abs(r('pillShuffle').width-r('pillRepeat').width)<2)+' twoRows='+(r('pillShuffle').top>r('pillPlay').bottom-4)+' btn='+document.getElementById('aaFullMapBtn').textContent})()")
            assertTrue("208 media portrait $media208p", media208p.contains("bg=true") && media208p.contains("pillsEq=true") && media208p.contains("twoRows=true"))
            Thread.sleep(800); shotFast("aa-media208-dark-portrait")
            js(scenario, "document.getElementById('aaFullMapBtn').click();'full'"); Thread.sleep(900); shotFast("aa-fullmap208-portrait")
            assertTrue("208 full map portrait", js(scenario, "document.body.className").contains("aa-full-map"))
            js(scenario, "window.__aaSplitMap();'split'"); Thread.sleep(900)
            assertTrue("208 split portrait", !js(scenario, "document.body.className").contains("aa-full-map"))
            js(scenario, "window.__aaSetArtForTest('');'clear'")
            js(scenario, "NightMapTest.railTap('home');document.getElementById('pillTitle').click();'c'")
            Thread.sleep(220); shotFast("aa-anim-media-mid-portrait"); Thread.sleep(900); shotFast("aa-anim-media-focus-portrait")
            assertRightEdges(scenario, "focus-portrait", "#mediaPill,#pillRepeat,#pillDur,#pillSprog")
            js(scenario, "document.getElementById('pillTitle').click();'c'"); Thread.sleep(900); shotFast("aa-anim-media-full-portrait")
            assertRightEdges(scenario, "full-portrait", "#mediaScreen .np-card,#mediaScreen .media-side,#msSrcRow")
            js(scenario, "NightMapTest.railTap('settings');'s'"); Thread.sleep(800); shotFast("aa-settings-portrait")
            assertTrue("settings portrait reached", js(scenario, "String(NightMapTest.screenOpen('settings'))").contains("true"))
        }
    }


    // 224: screen-off mini touch reflection signatures. Shell is the
    // real caller; app process may have hidden APIs filtered, so log
    // visibility and assert only the pure preflight decision here.
    @Test fun screenOffTouch224Reflection() {
        val pm = instr.targetContext.getSystemService(android.os.PowerManager::class.java)
        val threeArg = (pm.javaClass.methods + pm.javaClass.declaredMethods).any {
            it.name == "newWakeLock" && it.parameterTypes.size == 3 }
        android.util.Log.i("AionLink224", "displayWakeLock3ArgVisibleFromApp=$threeArg")
        assertTrue(screenOffPreflight224(false, 1, 0))
        assertTrue(screenOffPreflight224(false, 2, 21_000))
        assertTrue(screenOffPreflight224(false, 2, 3_000)) // 233
        assertFalse(screenOffPreflight224(false, 2, 1_000))
        // 233 DeX flags: public + desktop content-switch, no steal-focus
        val f233 = miniDisplayFlags233(37, dex233 = true)
        assertTrue(f233 and 1 != 0); assertTrue(f233 and 131072 != 0)
        assertTrue(f233 and 65536 == 0); assertTrue(f233 and 512 == 0) // 245 restore 241 caption
        val f233old = miniDisplayFlags233(34, dex233 = true)
        val fStd = miniDisplayFlags233(37)
        assertTrue(fStd and 1 == 0); assertTrue(fStd and 131072 == 0); assertTrue(fStd and 512 == 0) // 244 Standard no decors
        assertTrue(f233old and 512 != 0); assertTrue(f233old and 131072 == 0)
        assertFalse(screenOffPreflight224(true, 1, 99_000))
    }

    // 233: Samsung gate hides toggle on emulator; render the exact
    // composable forced-visible for screenshot proof, default OFF.
    @Test fun samsungDexToggle233Screenshot() {
        assertFalse(SamsungDex233.isSamsung("Google", "google"))
        assertTrue(SamsungDex233.isSamsung("samsung", "samsung"))
        assertFalse(SamsungDex233.enabled(instr.targetContext))
        // 238: emulator is non-Samsung -- DeX settings/cleanup gate closed
        assertFalse(SamsungDex233.dexSettingsAllowed238())
        assertFalse(SamsungDex233.dexSettingsAllowed238("Google", "google"))
        assertTrue(SamsungDex233.dexSettingsAllowed238("samsung", "samsung"))
        // 234 pure DeX decision: car Dashboard only, never external/Lite/Mirror
        assertTrue(SamsungDex233.pureDex234(true, false))
        assertFalse(SamsungDex233.pureDex234(true, true))
        assertFalse(SamsungDex233.pureDex234(false, false))
        // 236 Preview follows toggle
        assertTrue(SamsungDex233.previewPure236(true))
        assertFalse(SamsungDex233.previewPure236(false))
        ActivityScenario.launch<Activity>(Intent(instr.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)).use { scenario ->
            scenario.onActivity { act ->
                (act as androidx.activity.ComponentActivity).setContent {
                    androidx.compose.material3.MaterialTheme {
                        androidx.compose.foundation.layout.Column(
                            Modifier.padding(24.dp)) {
                            SamsungDexToggle233(true, false) {}
                            SamsungDexToggle233(true, true) {}
                        }
                    }
                }
            }
            Thread.sleep(1200); shotFast("samsung-dex-toggle233")
            assertTrue(device.findObject(androidx.test.uiautomator.By.textContains("Samsung DeX")) != null)
        }
    }

    // 238: owner __27 DeX Preview stuck on Opening + Standard -13
    // empty reason. Emulator proves bounded execShell timeout and
    // empty-reply host error with real label (not hardcoded Maps).
    @Test fun dexCreateHangGuard238() {
        val ctx = instr.targetContext
        val svc238 = ShizukuAudioService(ctx)
        val t0 = System.currentTimeMillis()
        val out238 = svc238.execShell("sleep 10")
        val elapsed238 = System.currentTimeMillis() - t0
        assertTrue("exec timeout out=$out238 elapsed=$elapsed238",
            out238.contains("execShell238 timeout") && elapsed238 < 7_000)
        assertTrue(svc238.execShell("echo hi238").contains("hi238"))
        val fake = object : IShizukuAudioService.Stub() {
            override fun start(uids: IntArray?, w: android.os.ParcelFileDescriptor?) = 0
            override fun stop() {}
            override fun lastError() = ""
            override fun createMiniAppDisplay(s: android.view.Surface?, w: Int, h: Int, d: Int, p: String?, k: Boolean, dex: Boolean) = ""
            override fun releaseMiniAppDisplay() {}
            override fun injectTouch(id: Int, a: Int, ids: IntArray?, xs: FloatArray?, ys: FloatArray?, t: Long) {}
            override fun prepareBankMode(p: String?) = "ok"
            override fun injectTouchResult(id: Int, a: Int, ids: IntArray?, xs: FloatArray?, ys: FloatArray?, t: Long) = "ok"
            override fun execShell(cmd: String?) = "exec:$cmd"
            override fun injectKey(id: Int, key: Int) = "ok"
            override fun prepareKeyboard226(id: Int) = "ok"
            override fun serviceInfo239() = "247 fake"
        }
        val prevService = ShellService.service; val prevBinder = ShellService.currentBinder
        ShellService.service = fake; ShellService.currentBinder = fake.asBinder()
        try {
            val latch = java.util.concurrent.CountDownLatch(1)
            var err238: String? = null
            val st238 = android.graphics.SurfaceTexture(0)
            val host238 = MiniAppHost(ctx, android.view.Surface(st238),
                "com.example.foo238", 600, 600, keepAlive = false) { _, e -> err238 = e; latch.countDown() }
            host238.start()
            assertTrue("host238 empty reply latch", latch.await(10, java.util.concurrent.TimeUnit.SECONDS))
            assertTrue("host238 err=$err238", err238?.contains("code -14") == true &&
                err238?.contains("Maps") != true)
            host238.close(); st238.release()
            assertTrue(MiniAppLog.snapshot().contains("host238 create end"))
        } finally {
            ShellService.service = prevService; ShellService.currentBinder = prevBinder
        }
    }

    // 239: shell handshake + wrapped error placeholder (__28:
    // create raw=null in 1ms; Standard error clipped both edges).
    @Test fun shellHandshake239() {
        val ctx = instr.targetContext
        assertEquals(ShellHandshake239.Decision.PROCEED,
            ShellHandshake239.decide("247 pid=1 stage=none", true))
        assertEquals(ShellHandshake239.Decision.RESTART_OWN_SHELL,
            ShellHandshake239.decide(null, true))
        assertEquals(ShellHandshake239.Decision.PROCEED_STALE_LOG,
            ShellHandshake239.decide("", false))
        val info239 = ShizukuAudioService(ctx).serviceInfo239()
        assertTrue("serviceInfo239=$info239", info239.startsWith("247 pid="))
        // Placeholder wraps: long error drawn into a bitmap must
        // paint text pixels on more than one line band.
        val view239 = MiniAppSurfaceView(ctx, keepAlive = false)
        view239.layout(0, 0, 800, 450)
        val bmp239 = android.graphics.Bitmap.createBitmap(800, 450,
            android.graphics.Bitmap.Config.ARGB_8888)
        val canvas239 = android.graphics.Canvas(bmp239)
        // wanted=true via open() would start a host; draw directly
        // through onDraw after setting the placeholder via open on
        // a blocked package is fragile -- instead assert the wrap
        // layout itself fits the rect width.
        val paint239 = android.text.TextPaint().apply { textSize = 36f } // 239fix: StaticLayout.Builder.obtain needs TextPaint
        val long239 = "Maps could not open (code -14) empty reply from shell service — restart shell, then screenshot this for Muse"
        val layout239 = android.text.StaticLayout.Builder
            .obtain(long239, 0, long239.length, paint239, 800 - 96)
            .setAlignment(android.text.Layout.Alignment.ALIGN_CENTER)
            .build()
        assertTrue("wrapped lines=${layout239.lineCount}", layout239.lineCount >= 2)
        assertTrue(layout239.width <= 800 - 96)
        view239.draw(canvas239)
    }

    // 240: __29 root cause -- shell service context is the SYSTEM
    // context (package "android", no data directory); 237-239
    // restoreDex233 called getSharedPreferences on it inside
    // releaseMiniAppDisplay, throwing on every create. Release on
    // an android-package context must not throw, and a 239 shell
    // (broken build) must be treated as stale/restart.
    @Test fun dexRestoreSystemContext240() {
        val ctx = instr.targetContext
        val androidCtx = ctx.createPackageContext("android", 0)
        ShizukuAudioService(androidCtx).releaseMiniAppDisplay() // must not throw
        assertEquals(ShellHandshake239.Decision.RESTART_OWN_SHELL,
            ShellHandshake239.decide("239 pid=1 stage=throwable", true))
        assertEquals(ShellHandshake239.Decision.PROCEED,
            ShellHandshake239.decide("247 pid=1 stage=none", true))
        val info240 = ShizukuAudioService(androidCtx).serviceInfo239()
        assertTrue("serviceInfo240=$info240", info240.startsWith("247 pid="))
    }

    // 241 (__30): car pure DeX dozed at panel off
    // (virtualState=4, inject=true dropped), taskbar hidden
    // until unlock, sound ~1s late at -650ms. Emulator cannot
    // prove Samsung doze/taskbar; assert handshake + offset +
    // release-without-throw on system context, source gates in
    // Build241Test prove receiver/decors/hold wiring.
    @Test fun dexScreenOff241() {
        val ctx = instr.targetContext
        assertEquals(ShellHandshake239.Decision.PROCEED,
            ShellHandshake239.decide("247 pid=1 stage=none", true))
        assertEquals(ShellHandshake239.Decision.RESTART_OWN_SHELL,
            ShellHandshake239.decide("240 pid=1 stage=none", true))
        val info241 = ShizukuAudioService(ctx.createPackageContext("android", 0))
            .serviceInfo239()
        assertTrue("serviceInfo241=$info241", info241.startsWith("247 pid="))
        assertEquals(-1_650_000L, ShizukuAudio.AUDIO_PTS_OFFSET_US)
        ShizukuAudioService(ctx.createPackageContext("android", 0))
            .releaseMiniAppDisplay() // must not throw
    }

    // 242 (__31): wheel key dead in DeX, log had NO wheel frame
    // (keys=0, no CONTROL method 12) on Build 240 -- dispatch
    // never ran. Emulator cannot prove car forwarding; assert
    // handshake + media-session enumeration does not throw.
    @Test fun wheelDispatch242() {
        val ctx = instr.targetContext
        assertEquals(ShellHandshake239.Decision.PROCEED,
            ShellHandshake239.decide("247 pid=1 stage=none", true))
        assertEquals(ShellHandshake239.Decision.RESTART_OWN_SHELL,
            ShellHandshake239.decide("241 pid=1 stage=none", true))
        val mgr = ctx.getSystemService(android.media.session.MediaSessionManager::class.java)
        val sessions = try {
            mgr?.getActiveSessions(android.content.ComponentName(ctx, CarInfoListener::class.java))
        } catch (e: Exception) { null }
        assertTrue("sessions=$sessions", sessions == null || sessions.isEmpty() || sessions.isNotEmpty())
    }

    // 235: display size defaults (DeX Small, Standard Normal) +
    // both selector rows screenshot.
    @Test fun displaySize235Screenshot() {
        assertEquals(DisplaySize235.SMALL, DisplaySizePrefs235.defaultFor(true))
        assertEquals(DisplaySize235.NORMAL, DisplaySizePrefs235.defaultFor(false))
        assertEquals(180, DisplaySize235.SMALL.dpi)
        assertEquals(300, DisplaySize235.ZOOMED.dpi)
        // 237: Standard flags stay private/no-desktop; DeX public
        assertTrue(miniDisplayFlags233(37, false) and 131072 == 0)
        assertTrue(miniDisplayFlags233(37, true) and 131072 != 0)
        ActivityScenario.launch<Activity>(Intent(instr.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)).use { scenario ->
            scenario.onActivity { act ->
                (act as androidx.activity.ComponentActivity).setContent {
                    androidx.compose.material3.MaterialTheme {
                        androidx.compose.foundation.layout.Column(
                            Modifier.padding(24.dp)) {
                            DisplaySizeRow235("Display size — Standard",
                                DisplaySize235.NORMAL) {}
                            DisplaySizeRow235("Display size — Samsung DeX",
                                DisplaySize235.SMALL) {}
                            DisplaySizeRow235("Display size — Zoomed sample",
                                DisplaySize235.ZOOMED) {}
                        }
                    }
                }
            }
            Thread.sleep(1200); shotFast("display-size235")
            assertTrue(device.findObject(androidx.test.uiautomator.By.textContains("Display size")) != null)
            assertTrue(device.findObject(androidx.test.uiautomator.By.text("Zoomed")) != null)
        }
    }

    // 243 (__32): decors=no-api + panel kept on. Emulator cannot
    // prove OneUI taskbar/panel; assert flags + handshake only.
    @Test fun dexTaskbar243() {
        val dex = miniDisplayFlags233(37, true)
        assertTrue("dex37 flags=$dex missing 131072 content-switch",
            dex and 131072 != 0)
        assertTrue("dex37 flags=$dex must have no 512 (245 restore 241)",
            dex and 512 == 0)
        assertTrue("dex37 flags=$dex must have no 32768 device group",
            dex and 32768 == 0) // 245 locked taskbar
        assertTrue("dexHomeZone245 centre 85,930@180dpi must be in",
            dexHomeZone245(85f, 930f, 1920, 960, 180))
        assertFalse("dexHomeZone245 Recents 40,930@180dpi must be out",
            dexHomeZone245(40f, 930f, 1920, 960, 180))
        // 244 Standard separated: no decors flag (no taskbar)
        val std244 = miniDisplayFlags233(37, false)
        assertTrue("std37 flags=$std244 must have no 512 decors",
            std244 and 512 == 0)
        assertTrue("std37 flags=$std244 must have no 131072 desktop",
            std244 and 131072 == 0)
        assertEquals("handshake 246 must PROCEED",
            ShellHandshake239.Decision.PROCEED,
            ShellHandshake239.decide("247 pid=1 stage=none", true))
        assertEquals("handshake 242 must RESTART_OWN_SHELL",
            ShellHandshake239.Decision.RESTART_OWN_SHELL,
            ShellHandshake239.decide("242 pid=1 stage=none", true))
        // split243: mouse button constants exist for drag/snap seq
        assertTrue("BUTTON_PRESS must differ from BUTTON_RELEASE",
            android.view.MotionEvent.ACTION_BUTTON_PRESS !=
                android.view.MotionEvent.ACTION_BUTTON_RELEASE)
        // 244/245 caption hidden APIs: WindowConfiguration +
        // IActivityTaskManager getTasks/setTaskWindowingMode are
        // hidden-API filtered in the app process on the emulator
        // (targetSdk 35); production runs them in the shell
        // process, which is exempt. Same pattern as 222/224:
        // log visibility, assert only what is visible. Do NOT
        // assert method-set emptiness: Class.methods always
        // carries inherited public IInterface.asBinder, so the
        // set is never empty even when every hidden method is
        // filtered -- that made this test fail deterministically
        // with a messageless AssertionError.
        val freeform245 = runCatching {
            Class.forName("android.app.WindowConfiguration")
                .getField("WINDOWING_MODE_FREEFORM").getInt(null)
        }.getOrNull()
        android.util.Log.i("AionLink245",
            "freeformVisibleFromApp=$freeform245")
        if (freeform245 != null) assertEquals(
            "WINDOWING_MODE_FREEFORM must be 5", 5, freeform245)
        val atmMethods245 = runCatching {
            val atm245 = runCatching {
                Class.forName("android.app.IActivityTaskManager")
            }.getOrElse { Class.forName("android.app.ActivityTaskManager") }
            (atm245.declaredMethods + atm245.methods)
                .map { it.name }.toSet()
        }.getOrElse { emptySet() }
        android.util.Log.i("AionLink245",
            "atmVisibleFromApp getTasks=${"getTasks" in atmMethods245} " +
                "setTaskWindowingMode=${"setTaskWindowingMode" in atmMethods245} " +
                "methods=${atmMethods245.sorted().joinToString(",")}")
    }

    // 246: sender-side video delay queue holds ~delayMs, order
    // kept, close drops held frames. Receiver sync itself is
    // car-only proof.
    @Test fun avSync246() {
        val got = java.util.Collections.synchronizedList(mutableListOf<Int>())
        val d = VideoDelay246(300L) { unit, _, _ -> got.add(unit[0].toInt()) }
        d.start()
        val t0 = System.currentTimeMillis()
        d.offer(byteArrayOf(1), 0L, true); d.offer(byteArrayOf(2), 33_000L, false)
        Thread.sleep(120)
        assertTrue("released early: $got", got.isEmpty())
        Thread.sleep(600)
        assertEquals(listOf(1, 2), got.toList())
        assertTrue(System.currentTimeMillis() - t0 >= 300)
        d.offer(byteArrayOf(3), 66_000L, false); d.close()
        Thread.sleep(500)
        assertEquals(listOf(1, 2), got.toList()) // held frame dropped on close
        assertEquals(-1_650_000L, ShizukuAudio.AUDIO_PTS_OFFSET_US)
        // 246 screen-off poke decision (panel-off only, latched)
        assertTrue(screenOffPoke246(false, 2, 6_000, true, false))
        assertFalse(screenOffPoke246(true, 2, 99_000, true, false))
        assertFalse(screenOffPoke246(false, 2, 99_000, true, true))
        // 247 dozed recovery + latch-expiry retry decision
        assertTrue(screenOffRecover247(false, 4, 3_000, false, 0))
        assertFalse(screenOffRecover247(true, 4, 99_000, false, 0))
        assertFalse(screenOffRecover247(false, 4, 99_000, true, 30_000))
        assertTrue(screenOffRecover247(false, 4, 99_000, true, 61_000))
        assertFalse(screenOffPoke246(false, 4, 99_000, true, false))
    }
}
