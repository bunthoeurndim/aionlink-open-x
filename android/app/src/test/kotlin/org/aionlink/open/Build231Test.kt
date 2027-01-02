package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build231Test {
 private fun read(p:String)=listOf(File(p),File("app/$p"),File("android/app/$p")).first{it.exists()}.readText()
 @Test fun fullMapAndMapsAi231(){
  assertTrue(read("build.gradle.kts").contains("versionCode = 246"))
  val car=read("src/main/kotlin/org/aionlink/open/CarModeDisplay.kt")
  assertTrue(car.contains("aaMapContains231"))
  assertTrue(car.contains("onToolbar || onAaPill231"))
  assertTrue(car.contains("aaMapButton231 click"))
  val svc=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
  assertTrue(svc.contains("miniWatchdog231"))
  assertTrue(svc.contains("topResumedActivity"))
  assertTrue(svc.contains("watchdog231 display="))
 }
 @Test fun avSync231(){
  val audio=read("src/main/kotlin/org/aionlink/open/ShizukuAudio.kt")
  assertTrue(audio.contains("AUDIO_PTS_OFFSET_US = -1_650_000L"))
  assertTrue(audio.contains("ptsOffsetUs = ShizukuAudio.AUDIO_PTS_OFFSET_US"))
  assertFalse(audio.contains("-150_000"))
 }
}
