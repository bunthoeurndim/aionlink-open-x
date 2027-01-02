package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build220Test {
  private fun read(path:String)=listOf(path,"app/$path","android/app/$path").map(::File).first{it.exists()}.readText()
  private fun kt(name:String)=read("src/main/kotlin/org/aionlink/open/$name")
  @Test fun zOrderSetOnceInInitOnly(){
    val mini=kt("MiniApp.kt")
    // 219 re-called setZOrderMediaOverlay in open()/host-ready,
    // destroying the live surface. Exactly one call, in init.
    assertEquals(1, mini.split("setZOrderMediaOverlay(true)").size-1)
    assertTrue(mini.indexOf("setZOrderMediaOverlay(true)") < mini.indexOf("fun open("))
    assertTrue(mini.contains("fun raiseAboveDashboard()"))
    assertTrue(read("build.gradle.kts").contains("versionCode = 241"))
  }
  @Test fun emulatorPreviewMiniTestPresent(){
    val t=read("src/androidTest/java/org/aionlink/open/EmulatorScreenshotTest.kt")
    assertTrue(t.contains("previewMiniSurface220"))
    assertTrue(t.contains("surface survived ready"))
    assertTrue(t.contains("non-black magenta"))
  }
}
