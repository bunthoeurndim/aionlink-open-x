package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build213Test {
    private fun src(name: String): String =
        listOf(File("src/main/kotlin/org/aionlink/open/$name"),
            File("android/app/src/main/kotlin/org/aionlink/open/$name"))
            .firstOrNull { it.exists() }?.readText() ?: ""
    @Test fun dynamicMapping() {
        // Car frame 1920x972 -> display 1920x960 (owner log).
        val (x, y) = mapFramePoint(960f, 972f, 1920, 972, 1920, 960)
        assertEquals(960f, x, 0.01f); assertEquals(959f, y, 0.01f)
        // Smaller negotiated mode scales both axes.
        val (x2, y2) = mapFramePoint(1920f, 972f, 1920, 972, 1280, 720)
        assertEquals(1279f, x2, 0.01f); assertEquals(719f, y2, 0.01f)
        // Unknown frame = identity; mini mapping any sizes.
        assertEquals(5f to 6f, mapFramePoint(5f, 6f, 0, 0, 100, 100))
        val (mx, my) = mapMiniPoint(508f, 468f, 1016, 936, 1016, 936)
        assertEquals(508f, mx, 0.01f); assertEquals(468f, my, 0.01f)
    }
    @Test fun audioUsagesGuidanceAndVoice() {
        val withVoice = shellAudioUsages(true).toList()
        assertTrue(withVoice.contains(android.media.AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE))
        assertTrue(withVoice.contains(android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION))
        val noVoice = shellAudioUsages(false).toList()
        assertTrue(noVoice.contains(android.media.AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE))
        assertFalse(noVoice.contains(android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION))
    }
    @Test fun perfFractionClamps() {
        assertEquals(0.5f, perfFraction(50.0, 100.0), 0.001f)
        assertEquals(1f, perfFraction(150.0, 100.0), 0.001f)
        assertEquals(0f, perfFraction(-5.0, 100.0), 0.001f)
        assertEquals(0f, perfFraction(5.0, 0.0), 0.001f)
    }
    @Test fun screenOffTouchNoPhysicalWake() {
        val svc = src("ShizukuAudioService.kt")
        assertTrue(svc.contains("retry213")); assertTrue(svc.contains("wakeMiniGroup(displayId)")) // 225 renamed recovery entry; requestVirtualDisplayPower is its helper
        assertTrue(svc.contains("panelWoke243=power+userActivity-disabled-session(refocusStillOn)")) // 243 renamed latch log, same no-physical-wake guarantee
        assertFalse(svc.contains("KEYCODE_WAKEUP,"))
        assertFalse(svc.contains("allowPrivilegedPlaybackCapture(true)")) // 222: privileged caps 16k mono, broke 48k stereo
        assertTrue(svc.contains("attemptDenied")) // 222 renamed voiceMixDenied
    }
    @Test fun perfGraphicalExpandable() {
        val main = src("MainActivity.kt")
        assertTrue(main.contains("perfExpanded")); assertTrue(main.contains("LinearProgressIndicator"))
        assertTrue(main.contains("Canvas(Modifier.fillMaxWidth().height(36.dp))"))
        val mini = src("MiniApp.kt")
        assertTrue(mini.contains("AionLink-mini-touch")); assertTrue(mini.contains("setFrameRate(30f"))
    }
}
