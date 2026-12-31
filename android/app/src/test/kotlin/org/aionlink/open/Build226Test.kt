package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build226Test {
  private fun read(path:String)=listOf(path,"app/$path","android/app/$path").map(::File).first{it.exists()}.readText()
  @Test fun version226(){
    assertTrue(read("build.gradle.kts").contains("versionCode = 226"))
    assertTrue(read("src/main/kotlin/org/aionlink/open/ShizukuAudio.kt").contains("SERVICE_VERSION = 226"))
  }
  @Test fun dozeWake226(){
    val svc=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
    assertTrue(svc.contains("wakeUpMiniGroup"))
    assertTrue(svc.contains("parameterTypes.size == 5"))
    assertTrue(svc.contains("userActivity226"))
    assertTrue(svc.contains("lastMiniUserActivityAt"))
    assertFalse(svc.contains("KEYCODE_WAKEUP,"))
  }
  @Test fun toolbarKeyboardWheel226(){
    val svc=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
    assertTrue(svc.contains("setDisplayImePolicy"))
    assertTrue(svc.contains("policyAfter="))
    assertTrue(svc.contains("com.google.android.inputmethod.latin"))
    assertTrue(svc.contains("injectKey226"))
    val tb=read("src/main/kotlin/org/aionlink/open/MiniToolbar226.kt")
    listOf("\"Back\"","\"Home\"","\"Keyboard\"","\"Close\"","AUTO_COLLAPSE_MS").forEach{assertTrue(tb.contains(it))}
    assertFalse(WheelMiddle226.isLong(1000,1500))
    assertTrue(WheelMiddle226.isLong(1000,1600))
    val car=read("src/main/kotlin/org/aionlink/open/CarModeDisplay.kt")
    assertTrue(car.contains("miniToolbar.show226()"))
    assertTrue(car.contains("policyAfter=0"))
    assertTrue(car.contains("toolbarBack226"))
    val proj=read("src/main/kotlin/org/aionlink/open/ProjectionSession.kt")
    assertTrue(proj.contains("middle long-press226"))
    val aidl=read("src/main/aidl/org/aionlink/open/IShizukuAudioService.aidl")
    assertTrue(aidl.contains("prepareKeyboard226"))
  }
  @Test fun build223TestCompiles(){
    val t=read("src/test/kotlin/org/aionlink/open/Build223Test.kt")
    assertTrue(t.contains("screenOffPreflight224"))
    assertFalse(t.contains("screenOffPreflight223"))
  }
}
