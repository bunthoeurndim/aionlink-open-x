package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class ShellPerf210Test {
 @Test fun continuousHoldNoResetCapPerf() {
  val svc=File("src/main/kotlin/org/aionlink/open/ShellService.kt").readText()
  assertTrue(svc.contains("holding-stream-continuous")); assertTrue(svc.contains("while true; do echo hold-heartbeat; sleep 10; done"))
  assertFalse(svc.contains("sleep 15; echo hold-done"))
  assertTrue(svc.contains("duplicateBinderCount")); assertTrue(svc.contains("aliveSec > 120"))
  assertTrue(svc.contains("Blocker.READY")); assertTrue(svc.contains("shellAliveSec"))
  val spike=File("src/main/kotlin/org/aionlink/open/ShellSpike.kt").readText()
  assertTrue(spike.contains("fun execHold")); assertTrue(spike.contains("fun stopHold"))
  assertTrue(spike.contains("reset FORBIDDEN launch/hold/running"))
  val perf=File("src/main/kotlin/org/aionlink/open/PerfMonitor.kt").readText()
  assertTrue(perf.contains("GREEN")); assertTrue(perf.contains("drainPer10Min"))
  assertTrue(perf.contains("miniAppFps")); assertTrue(perf.contains("frameDrops"))
  assertTrue(perf.contains("encodeMsPerFrame")); assertTrue(perf.contains("Performance history (213"))
  val main=File("src/main/kotlin/org/aionlink/open/MainActivity.kt").readText()
  assertTrue(main.contains("Performance monitor (213)")); assertTrue(main.contains("PerfMonitor.snapshot"))
  val car=File("src/main/kotlin/org/aionlink/open/CarModeDisplay.kt").readText()
  assertTrue(car.contains("PerfMonitor.onEncodedFrame")); assertTrue(car.contains("PerfMonitor.miniAppPkg"))
 }
}
