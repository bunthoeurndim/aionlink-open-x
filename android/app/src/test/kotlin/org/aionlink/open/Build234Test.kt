package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build234Test {
 private fun read(p:String)=listOf(File(p),File("app/$p"),File("android/app/$p")).first{it.exists()}.readText()
 @Test fun pureDex234(){
  assertTrue(read("build.gradle.kts").contains("versionCode = 245"))
  assertTrue(read("src/main/kotlin/org/aionlink/open/ShizukuAudio.kt").contains("SERVICE_VERSION = 245"))
  // Pure decision: toggle ON + car Dashboard only
  assertTrue(SamsungDex233.pureDex234(true,false))
  assertFalse(SamsungDex233.pureDex234(true,true))
  assertFalse(SamsungDex233.pureDex234(false,false))
  val car=read("src/main/kotlin/org/aionlink/open/CarModeDisplay.kt")
  val mini=read("src/main/kotlin/org/aionlink/open/MiniApp.kt")
  val svc=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
  // No dashboard/rail in DeX: pure branch returns before Presentation
  assertTrue(car.contains("dexPure234 && startPureDex234(input)"))
  assertTrue(car.indexOf("startPureDex234(input)") < car.indexOf("object : Presentation"))
  assertTrue(car.contains("SamsungDex233.DEX_HOME_PKG"))
  assertTrue(car.contains("dex234 = true"))
  assertTrue(car.contains("if (dexPure234) return false"))
  // Embedded mini-apps never DeX (default false, only pure host true)
  assertTrue(mini.contains("private val dex234: Boolean = false"))
  assertFalse(mini.contains("SamsungDex233.enabled(context))"))
  // DeX home once, no relaunch over Recents/multitask
  assertTrue(svc.contains("launchDexHome234"))
  assertTrue(svc.contains("reuse+dex234-no-relaunch"))
  assertTrue(svc.contains("if (pkg == SamsungDex233.DEX_HOME_PKG) return // 234"))
  // Audio/touch/screen-off parity with Standard
  val ps=read("src/main/kotlin/org/aionlink/open/ProjectionSession.kt")
  assertTrue(ps.contains("dexPure234 && ShizukuAudio.ready(context)) SoundRoute.SHIZUKU_ALL"))
  assertTrue(ps.contains("quality.shizukuSound.value || dexPure234"))
  assertTrue(car.contains("miniAppHost?.touch(displayId, action"))
  assertTrue(svc.contains("refocus=dex234-skip-relaunch(own-focus)"))
  assertTrue(svc.contains("pokeMs234"))
  assertTrue(svc.contains("screenOffPreflight224"))
  // Standard flags unchanged
  val std=miniDisplayFlags233(37)
  assertTrue(std and 1 == 0); assertTrue(std and 512 == 0) // 244 Standard no decors
 }
}
