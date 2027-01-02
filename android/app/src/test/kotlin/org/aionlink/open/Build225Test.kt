package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build225Test {
  private fun read(path:String)=listOf(path,"app/$path","android/app/$path").map(::File).first{it.exists()}.readText()
  @Test fun version225(){
    assertTrue(read("build.gradle.kts").contains("versionCode = 241"))
    assertTrue(read("src/main/kotlin/org/aionlink/open/ShizukuAudio.kt").contains("SERVICE_VERSION = 241"))
  }
  @Test fun dozeWake225(){
    val svc=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
    assertTrue(svc.contains("wakeMiniGroup")) // 233 group wake-up removed, woke panel
    assertFalse(svc.contains("wakeUpWithDisplayId("))
    assertTrue(svc.contains("parameterTypes.size == 4")) // 233 userActivity(displayId) exact
    assertTrue(svc.contains("userActivityMini"))
    assertTrue(svc.contains("lastMiniUserActivityAt"))
    assertFalse(svc.contains("KEYCODE_WAKEUP,"))
  }
  @Test fun build223TestCompiles(){
    val t=read("src/test/kotlin/org/aionlink/open/Build223Test.kt")
    assertTrue(t.contains("screenOffPreflight224"))
    assertFalse(t.contains("screenOffPreflight223"))
  }
}
