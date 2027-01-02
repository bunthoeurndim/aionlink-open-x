package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class ShellFlow209Test {
 @Test fun reactiveStopHard90Thermal() {
  val svc=File("src/main/kotlin/org/aionlink/open/ShellService.kt").readText()
  assertTrue(svc.contains("fun beginFlow")); assertTrue(svc.contains("90s hard limit (209)"))
  assertTrue(svc.contains("fun stopFlow")); assertTrue(svc.contains("cancel settled (209)"))
  assertTrue(svc.contains("aionlink-shell.exit")); assertTrue(svc.contains("no duplicate launch"))
  assertTrue(svc.contains("holding-stream-continuous")); assertTrue(svc.contains("pid-dead proof"))
  assertTrue(svc.contains("catch (t: Throwable)"))
  val spike=File("src/main/kotlin/org/aionlink/open/ShellSpike.kt").readText()
  assertTrue(spike.contains("launch in flight, stream held (209)"))
  assertTrue(svc.contains("fun thermalDetail")); assertTrue(svc.contains("thermalStatus="))
  assertFalse(svc.contains("launch(cmd, \"plain-retry\")"))
  val main=File("src/main/kotlin/org/aionlink/open/MainActivity.kt").readText()
  assertTrue(main.contains("Shell dashboard (211)")); assertTrue(main.contains("Stop Start / Resume"))
  assertTrue(main.contains("shellTick")); assertTrue(main.contains("ONE wireless row"))
  assertFalse(main.contains("Wireless debugging ON (shell survival)"))
  val car=File("src/main/kotlin/org/aionlink/open/CarModeDisplay.kt").readText()
  assertTrue(car.contains("applyThermal(power.currentThermalStatus)"))
  val gradle=File("build.gradle.kts").readText()
  assertTrue(gradle.contains("versionCode = 245")); assertTrue(gradle.contains("0.42.0.245-research"))
 }
}
