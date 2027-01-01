package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build232Test {
 private fun read(p:String)=listOf(File(p),File("app/$p"),File("android/app/$p")).first{it.exists()}.readText()
 @Test fun swipeLag232(){
  assertTrue(read("build.gradle.kts").contains("versionCode = 235"))
  val svc=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
  assertTrue(svc.contains("mode232"))
  assertTrue(svc.contains("MotionEvent.ACTION_MOVE) 0 else 1"))
  assertTrue(svc.contains("inject232.invoke"))
  assertTrue(svc.contains("setDisplayId232"))
  val mini=read("src/main/kotlin/org/aionlink/open/MiniApp.kt")
  assertTrue(mini.contains("THREAD_PRIORITY_URGENT_DISPLAY"))
  val ps=read("src/main/kotlin/org/aionlink/open/ProjectionSession.kt")
  assertTrue(ps.contains("isMove232"))
  assertTrue(ps.contains("if (!isMove232)"))
 }
}
