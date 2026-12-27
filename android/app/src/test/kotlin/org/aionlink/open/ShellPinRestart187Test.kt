package org.aionlink.open
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
/** Build187 diag30: pin-arm binder death must restart via loopback
 * immediately, never queue behind 50s waiter. */
class ShellPinRestart187Test {
    private fun src(name: String): String {
        val roots = listOf("android/app/src/main/kotlin/org/aionlink/open", "app/src/main/kotlin/org/aionlink/open", "src/main/kotlin/org/aionlink/open")
        return roots.map { File(it, name) }.firstOrNull { it.exists() }?.readText() ?: ""
    }
    @Test fun pinRestartImmediateLoopback() {
        val s = src("ShellService.kt")
        assertTrue(s.contains("watchdog after pin: loopback restart"))
        assertFalse(s.contains("binder not received in 50s"))
        assertTrue(s.contains("binder not received in 25s"))
        assertTrue(s.contains("isPinning()"))
    }
    @Test fun loopbackExecReadsStream() {
        assertTrue(src("ShellSpike.kt").contains("loopback exec output"))
    }
}
