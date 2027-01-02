package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build243Test {
 private fun read(p:String)=File(p).readText()
 @Test fun dexTaskbarPanel243(){
  assertTrue(read("build.gradle.kts").contains("versionCode = 247"))
  assertTrue(read("build.gradle.kts").contains("0.42.0.247-research"))
  assertTrue(read("src/main/kotlin/org/aionlink/open/ShizukuAudio.kt").contains("SERVICE_VERSION = 246"))
  val svc=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
  // __32: decors=no-api, panel-woke latch, physicalInteractive=true locked
  assertTrue(svc.contains("decors243=iwm-set"))
  assertTrue(svc.contains("android.view.IWindowManager"))
  assertFalse(svc.contains("SCREEN_DIM_WAKE_LOCK"))
  assertFalse(svc.contains("acquireDisplayWakeLock241"))
  assertTrue(svc.contains("userActivity246=skipped-virtual-on")) // 246 own poke latch
  assertTrue(svc.contains("screenOff243 decors-only"))
  assertTrue(svc.contains("keep246 screen=off virtualState=")) // 246 poke restored panel-off
  // DeX flags: content-switch + decors both
  val dex=miniDisplayFlags233(37,true)
  assertTrue(dex and 131072 != 0); assertTrue(dex and 512 == 0) // 245 restore 241
  val std=miniDisplayFlags233(37,false)
  assertTrue(std and 131072 == 0)
  assertEquals(ShellHandshake239.Decision.PROCEED,
    ShellHandshake239.decide("247 pid=1 stage=none", true))
  assertEquals(ShellHandshake239.Decision.RESTART_OWN_SHELL,
    ShellHandshake239.decide("242 pid=1 stage=none", true))
  // split/side-by-side: full MOVE path + mouse button sequence
  val mini=read("src/main/kotlin/org/aionlink/open/MiniApp.kt")
  assertTrue(mini.contains("if (isMove && !dex234) touchQueue.removeCallbacksAndMessages"))
  assertTrue(mini.contains("dexMoves243"))
  assertTrue(svc.contains("ACTION_BUTTON_PRESS"))
  assertTrue(svc.contains("ACTION_BUTTON_RELEASE"))
  assertTrue(svc.contains("split243 windowing="))
  // wheel 242 retained
  val proj=read("src/main/kotlin/org/aionlink/open/ProjectionSession.kt")
  assertTrue(proj.contains("wheel242 session pkg="))
  assertEquals(-1_650_000L, ShizukuAudio.AUDIO_PTS_OFFSET_US)
 }
}
