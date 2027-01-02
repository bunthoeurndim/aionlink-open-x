package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build235Test {
 private fun read(p:String)=listOf(File(p),File("app/$p"),File("android/app/$p")).first{it.exists()}.readText()
 @Test fun displaySize235(){
  assertTrue(read("build.gradle.kts").contains("versionCode = 240"))
  assertTrue(read("src/main/kotlin/org/aionlink/open/ShizukuAudio.kt").contains("SERVICE_VERSION = 240"))
  // Dynamic rule: DeX Small, Standard Normal; dpi ladder
  assertEquals(DisplaySize235.SMALL, DisplaySizePrefs235.defaultFor(true))
  assertEquals(DisplaySize235.NORMAL, DisplaySizePrefs235.defaultFor(false))
  assertEquals(180, DisplaySize235.SMALL.dpi)
  assertEquals(240, DisplaySize235.NORMAL.dpi)
  assertEquals(300, DisplaySize235.ZOOMED.dpi)
  // Saved override per mode; bad/missing value falls back to mode default
  assertEquals(DisplaySize235.ZOOMED, DisplaySizePrefs235.parse("ZOOMED", true))
  assertEquals(DisplaySize235.SMALL, DisplaySizePrefs235.parse("SMALL", false))
  assertEquals(DisplaySize235.SMALL, DisplaySizePrefs235.parse(null, true))
  assertEquals(DisplaySize235.NORMAL, DisplaySizePrefs235.parse("bogus", false))
  val mini=read("src/main/kotlin/org/aionlink/open/MiniApp.kt")
  assertTrue(mini.contains("display_size_standard_235"))
  assertTrue(mini.contains("display_size_dex_235"))
  assertTrue(mini.contains("DisplaySizePrefs235.forMode(context, dex234)"))
  assertTrue(mini.contains("size235.dpi"))
  val car=read("src/main/kotlin/org/aionlink/open/CarModeDisplay.kt")
  assertTrue(car.contains("DisplaySizePrefs235.standard(context)"))
  assertTrue(car.contains("displaySize235 standard="))
  // Reuse identity includes dpi: size change recreates display
  val svc=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
  assertTrue(svc.contains("miniDpi235 == dpi"))
  assertTrue(svc.contains("displaySize235 dpi="))
  // UI: both selectors, DeX row Samsung-only
  val main=read("src/main/kotlin/org/aionlink/open/MainActivity.kt")
  assertTrue(main.contains("Display size — Standard"))
  assertTrue(main.contains("Display size — Samsung DeX"))
  assertTrue(main.contains("DisplaySizeRow235"))
 }
}
