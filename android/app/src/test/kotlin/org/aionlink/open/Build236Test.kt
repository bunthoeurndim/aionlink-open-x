package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Build236Test {
 private fun read(p:String)=listOf(File(p),File("app/$p"),File("android/app/$p")).first{it.exists()}.readText()
 @Test fun previewPureDex236(){
  assertTrue(read("build.gradle.kts").contains("versionCode = 236"))
  assertTrue(SamsungDex233.previewPure236(true))
  assertFalse(SamsungDex233.previewPure236(false))
  val preview=read("src/main/kotlin/org/aionlink/open/AppsPreviewActivity.kt")
  assertTrue(preview.contains("previewPure236(SamsungDex233.enabled(this))"))
  assertTrue(preview.contains("initPureDexPreview236(); return"))
  assertTrue(preview.contains("SamsungDex233.DEX_HOME_PKG"))
  assertTrue(preview.contains("dex234 = true"))
  assertTrue(preview.contains("preview236 standard dashboard"))
  val svc=read("src/main/kotlin/org/aionlink/open/ShizukuAudioService.kt")
  assertTrue(svc.contains("enableDex233(id, true)"))
  assertTrue(svc.contains("restoreDex233(); \"presentation236=standard\""))
 }
}
