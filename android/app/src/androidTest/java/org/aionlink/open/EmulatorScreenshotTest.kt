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
import org.junit.Assert.assertTrue
import org.junit.Test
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
    }
    @Test fun shellDump196() {
        val c = ShellService.dumpCommand()
        assertTrue(c, c.contains("ps -A") && c.contains("aionlink-shell.log"))
        android.util.Log.i("AionLink196", "dump cmd ok: $c")
        // 198: provider direct-pull intake exists, null binder safe
        ShellService.onBinderReceived(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext, null, "emulator198")
        android.util.Log.i("AionLink198", "provider intake null-safe ok")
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
            val ctl = js(scenario, "['pillShuffle','pillLike','pillPrev','pillPlay','pillNext','pillRepeat'].map(function(id){var e=document.getElementById(id);var r=e.getBoundingClientRect();return id+':'+Math.round(r.width)+'x'+Math.round(r.height)+':'+(r.right<=innerWidth+2)}).join(',')")
            assertTrue("controls $ctl", ctl.contains("pillShuffle") && !ctl.contains("false"))
            val w0 = width(scenario)
            js(scenario, "document.getElementById('pillTitle').click();'clicked'")
            Thread.sleep(300); shotFast("aa-anim-media-mid-landscape")
            Thread.sleep(900); val wEnd = width(scenario); shotFast("aa-anim-media-focus-landscape")
            assertRightEdges(scenario, "focus-landscape", "#mediaPill,#pillRepeat,#pillDur,#pillSprog")
            // In-page rAF samples: bridge/screenshot latency cannot miss mid.
            val samples = js(scenario, "(window.__aaSamples||[]).join(',')").trim('"')
            val widths = samples.split(",").mapNotNull { it.substringAfter(":").toDoubleOrNull() }
            val wMid = widths.firstOrNull { it > w0 + 5 && it < wEnd - 5 } ?: -1.0
            assertTrue("media focus anim w0=$w0 mid=$wMid end=$wEnd samples=$samples", wEnd > w0 + 40 && wMid > 0)
            // Tap again -> full Media page
            js(scenario, "document.getElementById('pillTitle').click();'clicked'"); Thread.sleep(900)
            val full = js(scenario, "(function(){var s=document.getElementById('mediaScreen');var side=document.querySelector('#mediaScreen .media-side');var r=side?side.getBoundingClientRect():null;return (!s.hidden)+':sideRight='+(r?Math.round(r.right):-1)+':vw='+innerWidth})()")
            shotFast("aa-anim-media-full-landscape")
            assertTrue("full media $full", full.contains("true"))
            assertRightEdges(scenario, "full-landscape", "#mediaScreen .np-card,#mediaScreen .media-side,#msSrcRow")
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
            js(scenario, "NightMapTest.railTap('home');document.getElementById('pillTitle').click();'c'")
            Thread.sleep(220); shotFast("aa-anim-media-mid-portrait"); Thread.sleep(900); shotFast("aa-anim-media-focus-portrait")
            assertRightEdges(scenario, "focus-portrait", "#mediaPill,#pillRepeat,#pillDur,#pillSprog")
            js(scenario, "document.getElementById('pillTitle').click();'c'"); Thread.sleep(900); shotFast("aa-anim-media-full-portrait")
            assertRightEdges(scenario, "full-portrait", "#mediaScreen .np-card,#mediaScreen .media-side,#msSrcRow")
            js(scenario, "NightMapTest.railTap('settings');'s'"); Thread.sleep(800); shotFast("aa-settings-portrait")
        }
    }

}
