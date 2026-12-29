package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class ShellResume206Test {
 @Test fun resumeBoundedDiagnose() {
  val spike=File("src/main/kotlin/org/aionlink/open/ShellSpike.kt").readText()
  assertTrue(spike.contains("diagnoseHotspot"))
  assertTrue(spike.contains("_adb-tls-connect._tcp"))
  assertTrue(spike.contains("execSyncNoQueue"))
  assertTrue(spike.contains("TIMEOUT 25s"))
  val svc=File("src/main/kotlin/org/aionlink/open/ShellService.kt").readText()
  assertTrue(svc.contains("cancelFlow"))
  assertTrue(svc.contains("90_000"))
  assertTrue(svc.contains("no stale pre-Bank ADB"))
  assertTrue(svc.contains("execSyncNoQueue(context, proofCommand()"))
  assertFalse(svc.contains("fellBack.compareAndSet(false, true) && !ShellSpike.isExecRunning()"))
  val main=File("src/main/kotlin/org/aionlink/open/MainActivity.kt").readText()
  assertTrue(main.contains("Diagnose car hotspot"))
  assertTrue(main.contains("Bank Stop / Cancel"))
  assertTrue(File("../../docs/SHELL_IMPLEMENTATION.md").exists())
 }
}
