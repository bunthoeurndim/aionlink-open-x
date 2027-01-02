package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build245Test {
 private fun read(p:String)=File(p).readText()
 @Test fun dexCaptionWatchdog245(){
  assertTrue(read("build.gradle.kts").contains("versionCode = 247"))
  assertTrue(read("build.gradle.kts").contains("0.42.0.247-research"))
  val svc=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
  // caption watchdog: launcher-launched DeX tasks forced freeform
  assertTrue(svc.contains("startCaptionWatchdog245"))
  assertTrue(svc.contains("captionForceFreeform245"))
  assertTrue(svc.contains("setTaskWindowingMode"))
  assertTrue(svc.contains("caption245 display="))
  assertTrue(svc.contains("mode != 5"))
  assertTrue(svc.contains("setLaunchBounds"))
  assertTrue(svc.contains("decors245=route-"))
  assertTrue(svc.contains("WindowManagerGlobal"))
  assertTrue(svc.contains("findMethod245"))
  // Standard separation + DeX decors retained from 244
  val std=miniDisplayFlags233(37,false)
  assertTrue(std and 512 == 0)
  val dex=miniDisplayFlags233(37,true)
  assertTrue(dex and 512 == 0); assertTrue(dex and 131072 != 0) // restore 241 caption flags
  // locked taskbar: DeX no DEVICE_DISPLAY_GROUP, Standard keeps it
  assertTrue(dex and 32768 == 0); assertTrue(dex and 4096 != 0); assertTrue(dex and 2048 != 0)
  assertTrue(std and 32768 != 0)
  assertTrue(svc.contains("route-binder-transact"))
  assertTrue(svc.contains("taskbarHide245="))
  assertTrue(svc.contains("dexHome245=moveTaskToFront"))
  assertTrue(svc.contains("dexHomeZone245"))
  // Home zone: Preview Small 180dpi + car Zoomed 300dpi centres in,
  // Recents/Back neighbours and app area out
  assertTrue(dexHomeZone245(85f,930f,1920,960,180))
  assertTrue(dexHomeZone245(150f,900f,1920,960,300))
  assertFalse(dexHomeZone245(40f,930f,1920,960,180))
  assertFalse(dexHomeZone245(140f,930f,1920,960,180))
  assertFalse(dexHomeZone245(85f,500f,1920,960,180))
  assertTrue(svc.contains("presentation244=standard"))
  assertEquals(ShellHandshake239.Decision.PROCEED,
    ShellHandshake239.decide("247 pid=1 stage=none", true))
  assertEquals(ShellHandshake239.Decision.RESTART_OWN_SHELL,
    ShellHandshake239.decide("244 pid=1 stage=none", true))
  assertEquals(-1_650_000L, ShizukuAudio.AUDIO_PTS_OFFSET_US)
 }
}
