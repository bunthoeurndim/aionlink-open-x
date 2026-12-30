package org.aionlink.open

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 221 part2: Add mini-app picker loading state, driven via the
 * window.__miniPickTest hook in dashboard.html. Asserts the picker
 * reaches a terminal state (ready/empty/error), the spinner clears,
 * the Add tile re-enables, and a double-open does not toggle it shut.
 * Run: connectedAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=org.aionlink.open.MiniPickLoading221EmulatorTest
 */
@RunWith(AndroidJUnit4::class)
class MiniPickLoading221EmulatorTest {
    private val instr = InstrumentationRegistry.getInstrumentation()

    private fun js(scenario: ActivityScenario<Activity>, script: String): String {
        val latch = CountDownLatch(1)
        var out = ""
        scenario.onActivity { act ->
            val webs = mutableListOf<android.webkit.WebView>()
            fun collect(v: android.view.View) {
                if (v is android.webkit.WebView) webs.add(v)
                if (v is android.view.ViewGroup) for (i in 0 until v.childCount) collect(v.getChildAt(i))
            }
            collect(act.window.decorView)
            val web = webs.firstOrNull { it.url?.contains("dashboard") == true }
                ?: webs.firstOrNull { it.url?.contains("127.0.0.1") == true }
            if (web == null) { out = "no-webview"; latch.countDown(); return@onActivity }
            web.evaluateJavascript(script) { out = it ?: ""; latch.countDown() }
        }
        latch.await(5, TimeUnit.SECONDS)
        return out
    }

    private fun state(scenario: ActivityScenario<Activity>): String =
        js(scenario, "JSON.stringify(window.__miniPickTest?window.__miniPickTest.state():{panelState:'no-hook'})")

    @Test fun miniPickLoadingClears() {
        val intent = Intent(instr.targetContext, AppsPreviewActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<Activity>(intent).use { scenario ->
            scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            // Wait for dashboard + hook.
            var ready = ""
            for (i in 1..30) {
                ready = state(scenario)
                if (!ready.contains("no-hook") && !ready.contains("no-webview")) break
                Thread.sleep(1000)
            }
            assertTrue("hook state=$ready", ready.contains("panelState"))

            // Open, then immediately double-open: must not toggle shut.
            js(scenario, "window.__miniPickTest.open();window.__miniPickTest.open();'opened'")
            var s = state(scenario)
            assertTrue("after open $s", s.contains("loading") || s.contains("ready") ||
                s.contains("empty") || s.contains("error"))
            assertTrue("panel visible $s", s.contains("\\\"hidden\\\":false"))

            // Poll to a terminal state; spinner + tile busy must clear.
            for (i in 1..40) {
                s = state(scenario)
                if (s.contains("ready") || s.contains("empty") || s.contains("error")) break
                Thread.sleep(500)
            }
            assertTrue("terminal $s", s.contains("ready") || s.contains("empty") || s.contains("error"))
            assertTrue("not loading $s", s.contains("\\\"loading\\\":false"))
            assertTrue("spinner gone $s", s.contains("\\\"spinner\\\":false"))
            assertTrue("tile enabled $s", s.contains("\\\"tileDisabled\\\":false"))
            if (s.contains("ready")) assertTrue("rows $s", !s.contains("\\\"rows\\\":0"))

            js(scenario, "window.__miniPickTest.close();'closed'")
            s = state(scenario)
            assertTrue("closed $s", s.contains("closed") && s.contains("\\\"hidden\\\":true"))
        }
    }
}
