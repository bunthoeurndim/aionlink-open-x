package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build226Test {
  private fun read(path:String)=listOf(path,"app/$path","android/app/$path").map(::File).first{it.exists()}.readText()
  @Test fun version226(){
    assertTrue(read("build.gradle.kts").contains("versionCode = 233"))
    assertTrue(read("src/main/kotlin/org/aionlink/open/ShizukuAudio.kt").contains("SERVICE_VERSION = 233"))
  }
  @Test fun dozeWake226(){
    val svc=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
    assertTrue(svc.contains("wakeMiniGroup")) // 233 group wake-up removed, woke panel
    assertFalse(svc.contains("wakeUpWithDisplayId("))
    assertTrue(svc.contains("parameterTypes.size == 4")) // 233 userActivity(displayId) exact
    assertTrue(svc.contains("userActivity230"))
    assertTrue(svc.contains("lastMiniUserActivityAt"))
    assertFalse(svc.contains("KEYCODE_WAKEUP,"))
  }
  @Test fun toolbarKeyboardWheel226(){
    val svc=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
    assertTrue(svc.contains("setDisplayImePolicy"))
    assertTrue(svc.contains("policyAfter="))
    assertTrue(svc.contains("com.google.android.inputmethod.latin"))
    assertTrue(svc.contains("injectKey226"))
    val tb=read("src/main/kotlin/org/aionlink/open/AssistiveTouch227.kt") // 227 replaced bar
    listOf("\"Back\"","\"Home\"","\"Keyboard\"","\"Close\"","IDLE_ALPHA").forEach{assertTrue(tb.contains(it))}
    // 229 removed wheel-middle long-press Back; AssistiveTouch Back remains.
    val car=read("src/main/kotlin/org/aionlink/open/CarModeDisplay.kt")
    assertTrue(car.contains("assistive227.show227()"))
    assertTrue(car.contains("policyAfter=0"))
    assertTrue(car.contains("toolbarBack226"))
    val proj=read("src/main/kotlin/org/aionlink/open/ProjectionSession.kt")
    assertFalse(proj.contains("middle long-press226"))
    assertFalse(proj.contains("middleLongRunnable"))
    assertTrue(proj.contains("WheelKeyDedupe.accept"))
    assertTrue(proj.contains("deliverMediaKey"))
    val aidl=read("src/main/aidl/org/aionlink/open/IShizukuAudioService.aidl")
    assertTrue(aidl.contains("prepareKeyboard226"))
  }
  @Test fun build223TestCompiles(){
    val t=read("src/test/kotlin/org/aionlink/open/Build223Test.kt")
    assertTrue(t.contains("screenOffPreflight224"))
    assertFalse(t.contains("screenOffPreflight223"))
  }
}
