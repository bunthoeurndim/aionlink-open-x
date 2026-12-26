package org.aionlink.open
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File
class MiniAppScreenOff171Test {
    @Test fun matrix() {
        assertEquals("observe-on", keepAwakeAction171(true, 2, false))
        assertEquals("observe-on", keepAwakeAction171(true, 1, false))
        assertEquals("observe-off-virtual-on", keepAwakeAction171(false, 2, false))
        assertEquals("request-virtual-power-only", keepAwakeAction171(false, 1, false))
        assertEquals("observe-off-virtual-off-no-poke", keepAwakeAction171(false, 1, true))
    }
    @Test fun noPhysicalWakeMechanisms() {
        val roots = listOf(File("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt"),
            File("android/app/src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt"))
        val src = roots.firstOrNull { it.exists() }?.readText() ?: return
        assertFalse(src.contains("KEYCODE_WAKEUP,"))
        assertFalse(src.contains("wakeUpWithDisplayId\""))
        assertFalse(src.contains("\"userActivity\""))
        assertFalse(src.contains("SCREEN_BRIGHT_WAKE_LOCK"))
        assertFalse(src.contains("FULL_WAKE_LOCK"))
    }
}
