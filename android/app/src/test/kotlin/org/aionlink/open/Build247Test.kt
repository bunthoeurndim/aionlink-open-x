package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build247Test {
 private fun read(p:String)=File(p).readText()
 @Test fun screenOff247(){
  assertTrue(read("build.gradle.kts").contains("versionCode = 247"))
  assertTrue(read("build.gradle.kts").contains("0.42.0.247-research"))
  assertEquals(ShellHandshake239.Decision.PROCEED,
    ShellHandshake239.decide("247 pid=1 stage=none", true))
  assertEquals(ShellHandshake239.Decision.RESTART_OWN_SHELL,
    ShellHandshake239.decide("246 pid=1 stage=none", true))
  // recovery: panel-off dozed only, 2s throttle, latch retry 60s
  assertTrue(screenOffRecover247(false, 4, 3_000, false, 0))
  assertFalse(screenOffRecover247(true, 4, 99_000, false, 0))
  assertFalse(screenOffRecover247(false, 2, 99_000, false, 0))
  assertFalse(screenOffRecover247(false, 4, 1_000, false, 0))
  assertFalse(screenOffRecover247(false, 4, 99_000, true, 30_000))
  assertTrue(screenOffRecover247(false, 4, 99_000, true, 61_000))
  val svc=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
  assertTrue(svc.contains("keep247=["))
  assertTrue(svc.contains("noteKeep247"))
  assertTrue(svc.contains("screenOff247 "))
  assertTrue(svc.contains("userActivity247=screen-off-force"))
  assertTrue(svc.contains("retry247=latch-expired"))
  assertTrue(svc.contains("powerRan247"))
  assertFalse(svc.contains("SCREEN_DIM_WAKE_LOCK"))
  // 245/246 retained: caption flags, Standard separation, delay
  val dex=miniDisplayFlags233(37,true)
  assertTrue(dex and 512 == 0); assertTrue(dex and 131072 != 0); assertTrue(dex and 32768 == 0)
  val std=miniDisplayFlags233(37,false)
  assertTrue(std and 512 == 0); assertTrue(std and 32768 != 0)
  assertTrue(read("src/main/kotlin/org/aionlink/open/ProjectionSession.kt")
    .contains("avSync246 videoDelayMs=900"))
  assertTrue(read("src/main/kotlin/org/aionlink/open/MiniApp.kt")
    .contains("lines.size > 160"))
  assertTrue(read("src/main/kotlin/org/aionlink/open/MainActivity.kt")
    .contains("host247 shell info="))
  assertTrue(read("src/main/kotlin/org/aionlink/open/CarModeDisplay.kt")
    .contains("panelInteractive247="))
 }
}
