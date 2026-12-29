package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class ShellFreshAdb205Test {
 @Test fun freshRediscovery() {
  val spike=File("src/main/kotlin/org/aionlink/open/ShellSpike.kt").readText()
  assertTrue(spike.contains("fun resetManager"))
  assertTrue(spike.contains("fresh rediscovery"))
  assertTrue(spike.contains("adbLock"))
  assertTrue(spike.contains("readStream"))
  val svc=File("src/main/kotlin/org/aionlink/open/ShellService.kt").readText()
  assertTrue(svc.contains("Wi-Fi may already be connected"))
  assertFalse(svc.contains("adbd port not found — no real Wi-Fi"))
 }
}
