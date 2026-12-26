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
}
