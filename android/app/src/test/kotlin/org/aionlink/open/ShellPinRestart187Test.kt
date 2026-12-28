package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
class ShellPinRestart187Test {
 @Test fun shellPathRestored178_187() {
  val svc=java.io.File("src/main/kotlin/org/aionlink/open/ShellService.kt").readText()
  val spike=java.io.File("src/main/kotlin/org/aionlink/open/ShellSpike.kt").readText()
  // 192: no post-178 pin-before / loopback-timeout / launch-log machinery
  assertFalse(svc.contains("pinTcpipBeforeShell"))
  assertTrue(svc.contains("SHELL_LOG")) // 195 launch log
  assertFalse(spike.contains("readStreamTolerant"))
 }
}
