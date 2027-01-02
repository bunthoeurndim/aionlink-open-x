package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build230Test {
 private fun read(p:String)=listOf(File(p),File("app/$p"),File("android/app/$p")).first{it.exists()}.readText()
 @Test fun screenOff230(){
  assertTrue(read("build.gradle.kts").contains("versionCode = 246"))
  val s=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
  // 233 superseded private: public desktop/DeX display (see Build233Test)
  assertTrue(s.contains("VIRTUAL_DISPLAY_FLAG_PUBLIC"))
  assertTrue(s.contains("registerScreenOffReceiver230"))
  assertTrue(s.contains("ACTION_SCREEN_OFF"))
  assertTrue(s.contains("userActivity246"))
  assertFalse(s.contains("KEYCODE_WAKEUP,"))
  // keyboard: system decorations flag + refocus + IMMS proof
  assertTrue(s.contains("512 /* SHOULD_SHOW_SYSTEM_DECORATIONS pre-37 only */")) // 245 restore 241
  assertTrue(s.contains("miniDisplayFlags233"))
  assertTrue(s.contains("decors245=")) // 245 validated decors routes (was decors=)
  assertTrue(s.contains("refocus="))
  assertTrue(s.contains("dumpsys input_method"))
 }
}
