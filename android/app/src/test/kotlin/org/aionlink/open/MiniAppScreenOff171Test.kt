package org.aionlink.open
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
        val raw = roots.firstOrNull { it.exists() }?.readText() ?: return
        // 224: strip comment lines (they name the forbidden APIs).
        val src = raw.lines().filterNot { it.trimStart().let { s -> s.startsWith("//") || s.startsWith("*") } }
            .joinToString("\n")
        assertFalse(src.contains("KEYCODE_WAKEUP"))
        if (src.contains("\"wakeUpWithDisplayId\"")) assertTrue(src.contains("parameterTypes.size == 5")) // 226 group-scoped only
        // 224 allows ONLY display-scoped userActivity(displayId,...)
        // 4-arg IPowerManager; the 3-arg form wakes the panel.
        if (src.contains("\"userActivity\""))
            assertTrue(src.contains("parameterTypes.size == 4"))
        assertFalse(src.contains("ACQUIRE_CAUSES_WAKEUP"))
        assertFalse(src.contains("FULL_WAKE_LOCK"))
    }
}
