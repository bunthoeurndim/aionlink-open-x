package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build246Test {
 private fun read(p:String)=File(p).readText()
 @Test fun videoDelay246(){
  assertTrue(read("build.gradle.kts").contains("versionCode = 247"))
  assertTrue(read("build.gradle.kts").contains("0.42.0.247-research"))
  val ps=read("src/main/kotlin/org/aionlink/open/ProjectionSession.kt")
  // sender-side video delay, car AAC only, Lite/Mirror untouched
  assertTrue(ps.contains("class VideoDelay246"))
  assertTrue(ps.contains("VideoDelay246(900L)"))
  assertTrue(ps.contains("carMode && !externalHeadunit"))
  assertTrue(ps.contains("audioState.startsWith(\"AAC\")"))
  assertTrue(ps.contains("avSync246 videoDelayMs=900"))
  assertTrue(ps.contains("ptsUs + 900_000L"))
  assertTrue(ps.contains("videoDelay246?.close()"))
  assertTrue(ps.contains("16_000_000L")) // bounded queue flush
  // audio offset unchanged (receiver clamps past PTS; delay is video-side)
  assertEquals(-1_650_000L, ShizukuAudio.AUDIO_PTS_OFFSET_US)
  // 245 DeX caption/locked-taskbar/Home retained
  val dex=miniDisplayFlags233(37,true)
  assertTrue(dex and 512 == 0); assertTrue(dex and 131072 != 0); assertTrue(dex and 32768 == 0)
  val std=miniDisplayFlags233(37,false)
  assertTrue(std and 512 == 0); assertTrue(std and 32768 != 0)
  assertEquals(ShellHandshake239.Decision.PROCEED,
    ShellHandshake239.decide("247 pid=1 stage=none", true))
  assertEquals(ShellHandshake239.Decision.RESTART_OWN_SHELL,
    ShellHandshake239.decide("246 pid=1 stage=none", true))
  // 246 screen-off image: poke panel-off only, own latch,
  // doze recovery not blocked by power latch, proof logs
  assertTrue(screenOffPoke246(false, 2, 6_000, true, false))
  assertFalse(screenOffPoke246(false, 2, 6_000, false, false)) // Standard 10s
  assertTrue(screenOffPoke246(false, 2, 11_000, false, false))
  assertFalse(screenOffPoke246(true, 2, 99_000, true, false)) // never panel-on
  assertFalse(screenOffPoke246(false, 4, 99_000, true, false)) // dozed = wakeMiniGroup
  assertFalse(screenOffPoke246(false, 2, 99_000, true, true)) // poke latch
  val svc=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
  assertTrue(svc.contains("userActivityWakesPanel246"))
  assertTrue(svc.contains("keep246 panel=off"))
  assertTrue(svc.contains("poke-woke-panel"))
  assertFalse(svc.contains("SCREEN_DIM_WAKE_LOCK"))
  val car=read("src/main/kotlin/org/aionlink/open/CarModeDisplay.kt")
  assertTrue(car.contains("imageWatchdog246 noAccessUnitMs="))
  assertTrue(car.contains("!externalContent && now246 - lastAccessUnit246At > 3_000"))
 }
}
