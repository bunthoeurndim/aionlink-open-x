package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build217Test {
  private fun read(path:String)=listOf(path,"app/$path","android/app/$path").map(::File).first{it.exists()}.readText()
  @Test fun previewHideNoGone(){
    val mini=read("src/main/kotlin/org/aionlink/open/MiniApp.kt")
    val close=mini.substringAfterLast("fun close()").substringBefore("fun destroy()")
    assertFalse(close.contains("visibility = GONE")); assertTrue(close.contains("INVISIBLE"))
    val stage=read("src/main/kotlin/org/aionlink/open/StageOverlay.kt")
    val hide=stage.substringAfter("fun hideKeepAlive()").substringBefore("fun release()")
    assertFalse(hide.contains("View.GONE")); assertTrue(hide.contains("View.INVISIBLE"))
    assertTrue(read("build.gradle.kts").contains("versionCode = 247"))
  }
}
