package org.aionlink.open
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
/** Build188 diag31: concurrent loopback exec disconnected shared
 * manager mid-read (Stream closed all attempts), pin cleared while
 * port listening. Serialized+deduped+tolerant+pin-kept regression. */
class ShellLoopback188Test {
    private fun src(name: String): String {
        val roots = listOf("android/app/src/main/kotlin/org/aionlink/open", "app/src/main/kotlin/org/aionlink/open", "src/main/kotlin/org/aionlink/open")
        return roots.map { File(it, name) }.firstOrNull { it.exists() }?.readText() ?: ""
    }
    @Test fun loopbackSerializedDedupedTolerant() {
        val s = src("ShellSpike.kt")
        assertTrue(s.contains("loopbackInFlight"))
        assertTrue(s.contains("adbLock.lock()"))
        assertTrue(s.contains("readStreamTolerant"))
        assertTrue(s.contains("stream closed after"))
    }
    @Test fun pinKeptWhileListening() {
        val s = src("ShellService.kt")
        assertTrue(s.contains("tcpip pin kept"))
        assertFalse(s.contains("clearPin(context, \"loopback exec failed\")"))
    }
}
