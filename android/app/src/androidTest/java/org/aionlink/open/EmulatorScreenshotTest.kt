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

    @Test fun mainMenus() = captureBoth(MainActivity::class.java, "main")
    @Test fun previewDashboardMedia() = captureBoth(AppsPreviewActivity::class.java, "preview")

    // Build 180 regression: choosing Android Auto must visibly apply.
    @Test fun androidAutoThemeApplies() {
        val intent = Intent(instr.targetContext, AppsPreviewActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<Activity>(intent).use { scenario ->
            Thread.sleep(4000)
            var result = ""
            scenario.onActivity { act ->
                fun findWeb(v: android.view.View): android.webkit.WebView? {
                    if (v is android.webkit.WebView) return v
                    if (v is android.view.ViewGroup) for (i in 0 until v.childCount) findWeb(v.getChildAt(i))?.let { return it }
                    return null
                }
                val web = findWeb(act.window.decorView) ?: error("no WebView")
                web.evaluateJavascript(
                    "document.querySelector('[data-home-theme=auto]').click();" +
                    "document.body.className+'|'+getComputedStyle(document.getElementById('mediaPill')).display+'|'+NightMapTest.homeTheme()"
                ) { result = it }
            }
            Thread.sleep(1500)
            assertTrue("theme result=$result", result.contains("aa-theme") && result.contains("auto"))
            scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            shot("android-auto-landscape")
            scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            shot("android-auto-portrait")
        }
    }
}
