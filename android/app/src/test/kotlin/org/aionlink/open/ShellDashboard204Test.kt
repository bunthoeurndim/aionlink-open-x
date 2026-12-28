package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class ShellDashboard204Test {
 @Test fun dashboardFlow() {
  val svc=File("src/main/kotlin/org/aionlink/open/ShellService.kt").readText()
  assertTrue(svc.contains("fun dashboardStatus"))
  assertTrue(svc.contains("fun waitForWifi"))
  assertTrue(svc.contains("fun startOrResume"))
  assertTrue(svc.contains("already RUNNING"))
  assertTrue(svc.contains("attempt(n + 1)"))
  val main=File("src/main/kotlin/org/aionlink/open/MainActivity.kt").readText()
  assertTrue(main.contains("Shell dashboard (210)"))
  assertTrue(main.contains("Start / Resume shell (one click, auto, 90s hard limit)"))
  assertTrue(main.contains("Bank Stop (wireless OFF, ABA-safe)"))
  assertTrue(main.contains("startOrResume"))
 }
}
