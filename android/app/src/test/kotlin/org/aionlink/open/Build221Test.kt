package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build221Test {
  private fun read(path:String)=listOf(path,"app/$path","android/app/$path").map(::File).first{it.exists()}.readText()
  private fun kt(name:String)=read("src/main/kotlin/org/aionlink/open/$name")
  @Test fun version221(){
    assertTrue(read("build.gradle.kts").contains("versionCode = 231"))
    assertTrue(read("build.gradle.kts").contains("0.42.0.231-research"))
  }
  @Test fun noBringToFrontFightAndHeal(){
    val mini=kt("MiniApp.kt")
    val raise=mini.substringAfter("fun raiseAboveDashboard").substringBefore("\n    }")
      .lines().filterNot{it.trimStart().startsWith("//")}.joinToString("\n")
    assertFalse(raise.contains("bringToFront()"))
    assertTrue(mini.contains("surface heal"))
    assertTrue(kt("AppsPreviewActivity.kt").contains("preview onDestroy"))
  }
}
