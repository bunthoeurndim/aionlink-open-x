package org.aionlink.open
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File
class MiniAppScreenOff171Test {
    @Test fun matrix() {
        val svc = ShizukuAudioService(null)
        assertEquals("observe-on", svc.keepAwakeAction(true, 2, false))
        assertEquals("observe-on", svc.keepAwakeAction(true, 1, false))
        assertEquals("observe-off-virtual-on", svc.keepAwakeAction(false, 2, false))
        assertEquals("request-virtual-power-only", svc.keepAwakeAction(false, 1, false))
        assertEquals("observe-off-virtual-off-no-poke", svc.keepAwakeAction(false, 1, true))
    }
    @Test fun noPhysicalWakeMechanisms() {
        val roots = listOf(File("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt"),
            File("android/app/src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt"))
        val src = roots.first { it.exists() }.readText()
        assertFalse(src.contains("KEYCODE_WAKEUP,"))
        assertFalse(src.contains("wakeUpWithDisplayId\""))
        assertFalse(src.contains("\"userActivity\""))
        assertFalse(src.contains("SCREEN_BRIGHT_WAKE_LOCK"))
        assertFalse(src.contains("FULL_WAKE_LOCK"))
    }
}
