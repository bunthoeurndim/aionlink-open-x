package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build233Test {
 private fun read(p:String)=listOf(File(p),File("app/$p"),File("android/app/$p")).first{it.exists()}.readText()
 @Test fun dexAndScreenOff233(){
  assertTrue(read("build.gradle.kts").contains("versionCode = 245"))
  assertTrue(read("src/main/kotlin/org/aionlink/open/ShizukuAudio.kt").contains("SERVICE_VERSION = 245"))
  val s=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
  // DeX/desktop flags: public, content-mode-switch on API37, no steal-focus
  val f37=miniDisplayFlags233(37,true)
  assertTrue(f37 and 1 != 0); assertTrue(f37 and 131072 != 0)
  assertTrue(f37 and 65536 == 0); assertTrue(f37 and 512 == 0) // 245 restore 241 caption: no decors flag with content-switch
  assertTrue(f37 and 1024 != 0); assertTrue(f37 and 2048 != 0)
  assertTrue(f37 and 4096 != 0); assertTrue(f37 and 16384 != 0)
  assertTrue(f37 and 32768 == 0) // 245 DeX locked taskbar
  val f34=miniDisplayFlags233(34,true)
  assertTrue(f34 and 512 != 0); assertTrue(f34 and 131072 == 0)
  // Standard default: private never-blank, decors, no desktop switch
  val std=miniDisplayFlags233(37)
  assertTrue(std and 1 == 0); assertTrue(std and 131072 == 0)
  assertTrue(std and 512 == 0) // 244 Standard no decors; assertTrue(std and 65536 == 0)
  // Samsung-only toggle, default off, gated before DeX enable
  val mini=read("src/main/kotlin/org/aionlink/open/MiniApp.kt")
  val main=read("src/main/kotlin/org/aionlink/open/MainActivity.kt")
  assertTrue(mini.contains("object SamsungDex233"))
  assertTrue(mini.contains("getBoolean(KEY, false)"))
  assertTrue(mini.contains("dex234")) // 234 embedded mini never DeX
  assertTrue(main.contains("Samsung DeX presentation (beta)"))
  assertTrue(main.contains("SamsungDexToggle233(SamsungDex233.isSamsung()"))
  assertTrue(s.contains("if (dex238) enableDex233(displayId, true)"))
  assertTrue(s.contains("presentation244=standard"))
  // DeX enable: freeform windowing, decors readback, settings save/restore
  assertTrue(s.contains("enableDex233"))
  assertTrue(s.contains("wm set-display-windowing-mode -d \$displayId 5"))
  assertTrue(s.contains("dex_on_external_display"))
  assertTrue(s.contains("force_desktop_mode_on_external_displays"))
  assertTrue(s.contains("restoreDex233"))
  assertTrue(s.contains("hasNavBar="))
  // Panel must be allowed to turn off: no bright lock, no group wake-up,
  // userActivity poke only while panel off. 241 adds a display-scoped
  // DIM lock (acquireDisplayWakeLock241, panel-off only, no wake-up flag)
  // to hold the DeX group; the banned 233 lock is the exact old name.
  assertFalse(s.contains("acquireDisplayWakeLock("))
  assertFalse(s.contains("SCREEN_BRIGHT"))
  assertFalse(s.contains("acquireDisplayWakeLock241(")) // 243 removed
  assertFalse(s.contains("SCREEN_DIM_WAKE_LOCK")) // 243 removed
  assertFalse(s.contains("\"wakeUpWithDisplayId\""))
  assertTrue(s.contains("if (!interactive && state == 2"))
  assertTrue(s.contains("screen=off virtualState=2 userActivity243=none")) // 243 decors-only panel-off
  assertTrue(s.contains("reassertDexDecors241(\"keep-loop-panel-off\", force = true)")) // 244 forced locked re-assert
  // Screen-off touch: refocus preflight after 2s, latch never blocks refocus
  assertTrue(screenOffPreflight224(false, 2, 3_000))
  assertFalse(screenOffPreflight224(false, 2, 1_000))
  assertFalse(screenOffPreflight224(true, 2, 99_000))
  assertTrue(s.contains("refocusStillOn"))
 }
}
