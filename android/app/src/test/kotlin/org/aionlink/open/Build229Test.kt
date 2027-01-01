package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build229Test {
 private fun read(p:String)=listOf(File(p),File("app/$p"),File("android/app/$p")).first{it.exists()}.readText()
 @Test fun wheel229(){
  assertTrue(read("build.gradle.kts").contains("versionCode = 237"))
  val s=read("src/main/kotlin/org/aionlink/open/ProjectionSession.kt")
  assertFalse(s.contains("middleLongRunnable")); assertFalse(s.contains("long-press226"))
  assertTrue(s.contains("WheelKeyDedupe.accept")); assertTrue(s.contains("deliverMediaKey"))
 }
}
