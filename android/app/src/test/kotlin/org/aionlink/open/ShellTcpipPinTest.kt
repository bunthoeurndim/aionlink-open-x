package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
/** Build 194: pin-arm removed entirely (killed binder). */
class ShellTcpipPinTest {
 @Test fun noPinArm() {
  val svc=java.io.File("src/main/kotlin/org/aionlink/open/ShellService.kt").readText()
  val spike=java.io.File("src/main/kotlin/org/aionlink/open/ShellSpike.kt").readText()
  assertFalse(svc.contains("fun pinTcpip"))
  assertFalse(svc.contains("pinTcpip(app)"))
  assertFalse(spike.contains("fun tcpipPin"))
  assertFalse(spike.contains("fun execLoopback"))
  assertTrue(svc.contains("pin-arm REMOVED"))
 }
}
